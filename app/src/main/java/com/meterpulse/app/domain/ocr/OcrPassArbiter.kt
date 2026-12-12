package com.meterpulse.app.domain.ocr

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
) {
    fun isBetterThan(other: OcrPassAssessment): Boolean {
        if (isPlausibleMainCandidate != other.isPlausibleMainCandidate) {
            return isPlausibleMainCandidate
        }
        if (hasCandidate != other.hasCandidate) {
            return hasCandidate
        }
        return hasCandidate && topScore > other.topScore
    }
}

/**
 * Pure-Kotlin arbitration policy between Pass 1 (Raw ML Kit, optimal for mechanical roller dials)
 * and Pass 2 ([SevenSegmentDecoder], optimal for reflective 7-segment LCD displays).
 *
 * Guarantees:
 * - Mechanical roller dials with valid Pass-1 reads (especially with explicit decimal separators
 *   or printed non-7-segment glyphs) stay on Pass 1.
 * - QUNDIS/Iskra 7-segment LCD reads where ML Kit confuses thin hookless `'7'` with `'1'`
 *   (e.g. `12113` instead of `12713`) are cross-checked by [SevenSegmentDecoder] and cleanly
 *   overridden only when every decoded 7-segment digit is high-confidence and digit count matches.
 */
object OcrPassArbiter {

    const val OVERRIDE_MIN_AVG_CONFIDENCE: Float = 0.90f
    const val OVERRIDE_MIN_DIGIT_CONFIDENCE: Float = 0.85f
    private const val MAX_SCORE_DROP_FOR_OVERRIDE: Int = 10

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

        // Require exact digit count consistency with Pass 1.
        val pass1Digits = pass1Eval.topRawDigits
        val segDigits = sevenSegDecode.text
        if (pass1Digits.isEmpty() || segDigits.length != pass1Digits.length) {
            return false
        }

        // If digits are already identical, keep Pass 1 (no reason to switch).
        if (segDigits == pass1Digits) return false

        // Only override a plausible Pass-1 reading when differences are strictly classic
        // 7-segment '1' <-> '7' confusions (e.g. QUNDIS "12113" -> "12713") and the parser score
        // does not degrade significantly.
        var diffCount = 0
        for (i in pass1Digits.indices) {
            val a = pass1Digits[i]
            val b = segDigits[i]
            if (a != b) {
                diffCount++
                val isOneSevenPair = (a == '1' && b == '7') || (a == '7' && b == '1')
                if (!isOneSevenPair) return false
            }
        }
        if (diffCount !in 1..2) return false

        return sevenSegEval.topScore >= pass1Eval.topScore - MAX_SCORE_DROP_FOR_OVERRIDE
    }
}
