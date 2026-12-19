package com.meterpulse.app.domain.ocr

import kotlin.math.abs

/**
 * Lightweight domain verdict for a single OCR pass so the analyzer can compare Pass 1 (Raw ML Kit),
 * Pass 2 ([SevenSegmentDecoder]), and Pass 3 (LCD ML Kit fallback) deterministically.
 */
data class OcrPassAssessment(
    val hasCandidate: Boolean,
    val isPlausibleMainCandidate: Boolean,
    val topScore: Int = Int.MIN_VALUE,
    val topRawDigits: String = "",
    val topHasExplicitDecimal: Boolean = false,
    val magnitudeDiffFromLatest: Int? = null,
    val relativeDistanceFromLatest: Float? = null,
) {
    fun isBetterThan(other: OcrPassAssessment): Boolean {
        if (isPlausibleMainCandidate != other.isPlausibleMainCandidate) {
            return isPlausibleMainCandidate
        }
        if (hasCandidate != other.hasCandidate) {
            return hasCandidate
        }
        if (!hasCandidate) return false

        // When both passes are unplausible ("Check value"), prefer the candidate whose integer
        // digit count and magnitude are closer to the previous reading rather than blindly letting
        // a truncated 3-digit (757) or inflated 5-digit (70757) hit beat a 4-digit hit (7516).
        if (!isPlausibleMainCandidate && !other.isPlausibleMainCandidate) {
            val magA = magnitudeDiffFromLatest
            val magB = other.magnitudeDiffFromLatest
            if (magA != null && magB != null && magA != magB) {
                return magA < magB
            }
            val relA = relativeDistanceFromLatest
            val relB = other.relativeDistanceFromLatest
            if (relA != null && relB != null && abs(relA - relB) >= 0.05f) {
                return relA < relB
            }
        }
        return topScore > other.topScore
    }
}

/**
 * Pure-Kotlin arbitration policy between Pass 1 (Raw ML Kit, optimal for mechanical roller dials),
 * Pass 2 ([SevenSegmentDecoder], optimal for reflective 7-segment LCD displays), and Pass 3
 * (morphologically closed LCD B&W -> ML Kit).
 *
 * Guarantees:
 * - Mechanical roller dials with valid Pass-1 reads (especially with explicit decimal separators
 *   or printed non-7-segment glyphs) stay on Pass 1.
 * - QUNDIS/Iskra 7-segment LCD reads where ML Kit confuses thin hookless `'7'` with `'1'`
 *   (e.g. `12113` -> `12713`, `7513` -> `007573`, or `1574` -> `7574`) are cross-checked against
 *   leading-zero-normalized significant digits so real plausible 7-segment reads reliably beat
 *   unplausible (`Check value`) or `'1'`/`'7'`-confused Pass-1 reads without ever inventing digits.
 */
object OcrPassArbiter {

    const val OVERRIDE_MIN_AVG_CONFIDENCE: Float = 0.90f
    const val OVERRIDE_MIN_DIGIT_CONFIDENCE: Float = 0.85f
    private const val MAX_SCORE_DROP_FOR_OVERRIDE: Int = 10

    /**
     * Normalizes leading zeros for significant-digit comparison (`"007573"` -> `"7573"`, `"000"` -> `"0"`).
     */
    internal fun stripLeadingZeros(digits: String): String {
        if (digits.isEmpty()) return ""
        val trimmed = digits.trimStart('0')
        return trimmed.ifEmpty { "0" }
    }

    /**
     * Returns `true` when Pass 2 ([SevenSegmentDecoder]) should run even if Pass 1 produced a
     * plausible candidate. Triggers only on pure integer Pass-1 hits containing `'1'` or `'7'`
     * (the classic ML Kit 7-segment `7` <-> `1` confusion pair).
     */
    fun shouldCrossCheckPass1WithSevenSegment(pass1: OcrPassAssessment): Boolean {
        if (!pass1.isPlausibleMainCandidate) return true
        if (pass1.topHasExplicitDecimal) return false
        val digits = pass1.topRawDigits
        if (digits.length < 3) return false
        return digits.indexOf('1') >= 0 || digits.indexOf('7') >= 0
    }

    /**
     * Returns `true` when Pass 3 (preprocessed LCD B&W -> ML Kit) should run after Pass 1 & Pass 2.
     *
     * - Always runs as fallback when neither Pass 1 nor Pass 2 produced a plausible main candidate.
     * - In exhaustive modes (Photo Snap & Gallery), also runs when Pass 1 remained the winner with
     *   a pure integer `'1'`/`'7'` candidate (e.g. Iskra LCD where Pass 1 read `7513` or `1574`
     *   and [SevenSegmentDecoder] could not lock cleanly).
     * - In Live mode, stays strictly fallback-only when Pass 1 is already plausible (zero extra latency
     *   for clear QUNDIS or mechanical roller dials).
     */
    fun shouldRunPreprocessedLcdMlKit(
        pass1Eval: OcrPassAssessment,
        winningPass: OcrPassKind,
        winningEval: OcrPassAssessment,
        isExhaustive: Boolean,
    ): Boolean {
        if (!winningEval.isPlausibleMainCandidate) return true
        if (!isExhaustive) return false
        if (winningPass != OcrPassKind.RAW) return false
        return shouldCrossCheckPass1WithSevenSegment(pass1Eval)
    }

    /**
     * Decides whether a [SevenSegmentDecoder] result ([sevenSegDecode] / [sevenSegEval]) may
     * replace Pass 1 ([pass1Eval]).
     */
    fun shouldSevenSegmentOverridePass1(
        pass1Eval: OcrPassAssessment,
        sevenSegDecode: SevenSegmentDecodeResult?,
        sevenSegEval: OcrPassAssessment,
    ): Boolean {
        if (sevenSegDecode == null || !sevenSegEval.hasCandidate) return false

        // When Pass 1 did not yield a plausible main reading, normal ranking applies.
        if (!pass1Eval.isPlausibleMainCandidate) {
            return sevenSegEval.isBetterThan(pass1Eval)
        }

        // Never override a plausible Pass-1 reading that already captured an explicit decimal
        // separator (e.g. mechanical gas/water roller dial `04521,3`).
        if (pass1Eval.topHasExplicitDecimal) return false

        // Require high per-digit & overall 7-segment confidence so printed roller fonts never
        // override a clean Pass-1 ML Kit reading.
        val minDigitConf = sevenSegDecode.digits.minOfOrNull { it.confidence } ?: 0f
        if (sevenSegDecode.averageConfidence < OVERRIDE_MIN_AVG_CONFIDENCE ||
            minDigitConf < OVERRIDE_MIN_DIGIT_CONFIDENCE
        ) {
            return false
        }

        // Compare significant digits after stripping leading zeros so Pass-2 `"007573"` can
        // cleanly override Pass-1 `"7513"` while mismatched lengths like `"2713"` vs `"12113"`
        // are still rejected.
        val pass1Sig = stripLeadingZeros(pass1Eval.topRawDigits)
        val segSig = stripLeadingZeros(sevenSegDecode.text)
        if (!isStrictOneSevenSubstitution(pass1Sig, segSig)) return false

        return sevenSegEval.topScore >= pass1Eval.topScore - MAX_SCORE_DROP_FOR_OVERRIDE
    }

    /**
     * Decides whether Pass 3 (preprocessed 7-segment LCD -> ML Kit) should replace the current
     * winning pass ([currentEval]).
     *
     * Guarantees:
     * - Any plausible real OCR hit from Pass 3 always beats an unplausible (`Check value`) hit.
     * - A plausible Pass-1 reading (e.g. QUNDIS `12937` or a mechanical roller dial) is preserved
     *   unless Pass 3 yields a strictly higher-scoring `'1'`/`'7'`-only correction (or captures
     *   the full leading-zero display such as `"007573"` over `"7513"` with at least equal score).
     */
    fun shouldPreprocessedLcdOverride(
        currentEval: OcrPassAssessment,
        lcdEval: OcrPassAssessment,
    ): Boolean {
        if (!lcdEval.hasCandidate) return false

        if (!currentEval.isPlausibleMainCandidate) {
            return lcdEval.isBetterThan(currentEval)
        }

        if (currentEval.topHasExplicitDecimal || !lcdEval.isPlausibleMainCandidate) {
            return false
        }

        val currentSig = stripLeadingZeros(currentEval.topRawDigits)
        val lcdSig = stripLeadingZeros(lcdEval.topRawDigits)
        if (!isStrictOneSevenSubstitution(currentSig, lcdSig)) {
            return false
        }

        if (lcdEval.topScore > currentEval.topScore) return true

        val capturedLeadingZeros = lcdEval.topRawDigits.length > currentEval.topRawDigits.length
        return capturedLeadingZeros && lcdEval.topScore >= currentEval.topScore
    }

    private fun isStrictOneSevenSubstitution(
        baseSigDigits: String,
        candidateSigDigits: String,
    ): Boolean {
        if (baseSigDigits.isEmpty() || baseSigDigits.length != candidateSigDigits.length) {
            return false
        }
        if (baseSigDigits == candidateSigDigits) return false

        var diffCount = 0
        for (i in baseSigDigits.indices) {
            val a = baseSigDigits[i]
            val b = candidateSigDigits[i]
            if (a != b) {
                diffCount++
                val isOneSevenPair = (a == '1' && b == '7') || (a == '7' && b == '1')
                if (!isOneSevenPair) return false
            }
        }
        return diffCount in 1..2
    }
}
