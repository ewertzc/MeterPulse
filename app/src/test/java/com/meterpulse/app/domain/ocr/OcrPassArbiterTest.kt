package com.meterpulse.app.domain.ocr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrPassArbiterTest {

    @Test
    fun `overrides Pass 1 QUNDIS 12113 with high-confidence 7-segment 12713 when digit count matches`() {
        val pass1 = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = true,
            topScore = 95,
            topRawDigits = "12113",
            topHasExplicitDecimal = false,
        )
        assertTrue(OcrPassArbiter.shouldCrossCheckPass1WithSevenSegment(pass1))

        val sevenSeg = fakeSevenSegResult("12713", listOf(0.96f, 1.00f, 0.94f, 0.96f, 1.00f))
        val sevenSegEval = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = true,
            topScore = 95,
            topRawDigits = "12713",
            topHasExplicitDecimal = false,
        )

        assertTrue(
            OcrPassArbiter.shouldSevenSegmentOverridePass1(
                pass1Eval = pass1,
                sevenSegDecode = sevenSeg,
                sevenSegEval = sevenSegEval,
            ),
        )
    }

    @Test
    fun `preserves Pass 1 for mechanical roller dials with explicit decimal or lower-confidence or mismatched 7-seg`() {
        // 1. Roller dial with explicit decimal separator -> never cross-check or override.
        val rollerDecimalPass1 = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = true,
            topScore = 120,
            topRawDigits = "045213",
            topHasExplicitDecimal = true,
        )
        assertFalse(OcrPassArbiter.shouldCrossCheckPass1WithSevenSegment(rollerDecimalPass1))
        assertFalse(
            OcrPassArbiter.shouldSevenSegmentOverridePass1(
                pass1Eval = rollerDecimalPass1,
                sevenSegDecode = fakeSevenSegResult("045273", List(6) { 0.98f }),
                sevenSegEval = rollerDecimalPass1.copy(topHasExplicitDecimal = false),
            ),
        )

        // 2. Integer roller dial where 7-segment has a low-confidence digit (< 0.85) -> Pass 1 stays.
        val rollerIntPass1 = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = true,
            topScore = 110,
            topRawDigits = "12113",
            topHasExplicitDecimal = false,
        )
        val lowConfSevenSeg = fakeSevenSegResult("12713", listOf(0.95f, 0.95f, 0.78f, 0.95f, 0.95f))
        assertFalse(
            OcrPassArbiter.shouldSevenSegmentOverridePass1(
                pass1Eval = rollerIntPass1,
                sevenSegDecode = lowConfSevenSeg,
                sevenSegEval = rollerIntPass1.copy(topRawDigits = "12713"),
            ),
        )

        // 3. Mismatched digit count (4 vs 5) -> Pass 1 stays.
        val shortSevenSeg = fakeSevenSegResult("2713", List(4) { 0.97f })
        assertFalse(
            OcrPassArbiter.shouldSevenSegmentOverridePass1(
                pass1Eval = rollerIntPass1,
                sevenSegDecode = shortSevenSeg,
                sevenSegEval = rollerIntPass1.copy(topRawDigits = "2713"),
            ),
        )

        // 4. Non-1/7 substitution (e.g. 2 -> 8) -> Pass 1 stays.
        val nonOneSevenDiff = fakeSevenSegResult("18113", List(5) { 0.97f })
        assertFalse(
            OcrPassArbiter.shouldSevenSegmentOverridePass1(
                pass1Eval = rollerIntPass1,
                sevenSegDecode = nonOneSevenDiff,
                sevenSegEval = rollerIntPass1.copy(topRawDigits = "18113"),
            ),
        )
    }

    @Test
    fun `overrides Pass 1 Iskra 7513 with leading-zero 7-segment 007573`() {
        val pass1 = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = true,
            topScore = 95,
            topRawDigits = "7513",
            topHasExplicitDecimal = false,
        )
        assertTrue(OcrPassArbiter.shouldCrossCheckPass1WithSevenSegment(pass1))

        val sevenSeg = fakeSevenSegResult("007573", List(6) { 0.96f })
        val sevenSegEval = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = true,
            topScore = 95,
            topRawDigits = "007573",
            topHasExplicitDecimal = false,
        )

        assertTrue(
            OcrPassArbiter.shouldSevenSegmentOverridePass1(
                pass1Eval = pass1,
                sevenSegDecode = sevenSeg,
                sevenSegEval = sevenSegEval,
            ),
        )
    }

    @Test
    fun `prefers plausible Pass 2 and Pass 3 Iskra 7574 over Check-value Pass 1 1574`() {
        val pass1Warning = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = false,
            topScore = 35,
            topRawDigits = "1574",
            topHasExplicitDecimal = false,
        )
        val plausible7574 = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = true,
            topScore = 135,
            topRawDigits = "7574",
            topHasExplicitDecimal = false,
        )

        val sevenSeg7574 = fakeSevenSegResult("7574", List(4) { 0.88f })
        assertTrue(
            OcrPassArbiter.shouldSevenSegmentOverridePass1(
                pass1Eval = pass1Warning,
                sevenSegDecode = sevenSeg7574,
                sevenSegEval = plausible7574,
            ),
        )
        assertTrue(
            OcrPassArbiter.shouldPreprocessedLcdOverride(
                currentEval = pass1Warning,
                lcdEval = plausible7574,
            ),
        )
    }

    @Test
    fun `preserves plausible Pass 1 QUNDIS 12937 against Pass 3 LCD ML Kit and gates Photo vs Live Pass 3`() {
        val qundisPass1 = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = true,
            topScore = 130,
            topRawDigits = "12937",
            topHasExplicitDecimal = false,
        )

        // Photo mode cross-checks Pass 1 integer containing 1/7; Live mode keeps zero extra Pass-3 latency.
        assertTrue(
            OcrPassArbiter.shouldRunPreprocessedLcdMlKit(
                pass1Eval = qundisPass1,
                winningPass = OcrPassKind.RAW,
                winningEval = qundisPass1,
                isExhaustive = true,
            ),
        )
        assertFalse(
            OcrPassArbiter.shouldRunPreprocessedLcdMlKit(
                pass1Eval = qundisPass1,
                winningPass = OcrPassKind.RAW,
                winningEval = qundisPass1,
                isExhaustive = false,
            ),
        )

        // Identical or lower/equal-score Pass 3 never overrides clean QUNDIS 12937.
        assertFalse(
            OcrPassArbiter.shouldPreprocessedLcdOverride(
                currentEval = qundisPass1,
                lcdEval = qundisPass1.copy(topRawDigits = "12937", topScore = 135),
            ),
        )
        assertFalse(
            OcrPassArbiter.shouldPreprocessedLcdOverride(
                currentEval = qundisPass1,
                lcdEval = qundisPass1.copy(topRawDigits = "12931", topScore = 130),
            ),
        )

        // Pass 3 capturing full leading-zero Iskra "007573" with at least equal score beats "7513".
        val iskraPass1 = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = true,
            topScore = 95,
            topRawDigits = "7513",
            topHasExplicitDecimal = false,
        )
        val iskraPass3 = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = true,
            topScore = 95,
            topRawDigits = "007573",
            topHasExplicitDecimal = false,
        )
        assertTrue(
            OcrPassArbiter.shouldPreprocessedLcdOverride(
                currentEval = iskraPass1,
                lcdEval = iskraPass3,
            ),
        )
    }

    @Test
    fun `prevents unplausible truncated 757 or inflated 70757 from beating 7576 or same-magnitude 7516 and forces Pass 3`() {
        // Latest reading = 7574 (4 integer digits).
        // 1. Plausible Pass 1 "7576" must never be overridden by unplausible 7-Seg "00757".
        val plausible7576 = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = true,
            topScore = 135,
            topRawDigits = "7576",
            topHasExplicitDecimal = false,
            magnitudeDiffFromLatest = 0,
            relativeDistanceFromLatest = 0.0003f,
        )
        val unplausible757 = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = false,
            topScore = 70,
            topRawDigits = "00757",
            topHasExplicitDecimal = false,
            magnitudeDiffFromLatest = 1,
            relativeDistanceFromLatest = 0.90f,
        )
        assertFalse(
            OcrPassArbiter.shouldSevenSegmentOverridePass1(
                pass1Eval = plausible7576,
                sevenSegDecode = fakeSevenSegResult("00757", List(5) { 0.96f }),
                sevenSegEval = unplausible757,
            ),
        )

        // 2. When both Pass 1 "7516" and Pass 2 "00757" / "70757" are Check-value, the candidate
        //    matching the previous reading's digit length / magnitude ("7516") wins over "757" & "70757".
        val warning7516 = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = false,
            topScore = 52,
            topRawDigits = "7516",
            topHasExplicitDecimal = false,
            magnitudeDiffFromLatest = 0,
            relativeDistanceFromLatest = 0.008f,
        )
        val warning70757 = OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = false,
            topScore = 72,
            topRawDigits = "70757",
            topHasExplicitDecimal = false,
            magnitudeDiffFromLatest = 1,
            relativeDistanceFromLatest = 8.34f,
        )
        assertFalse(
            OcrPassArbiter.shouldSevenSegmentOverridePass1(
                pass1Eval = warning7516,
                sevenSegDecode = fakeSevenSegResult("00757", List(5) { 0.95f }),
                sevenSegEval = unplausible757,
            ),
        )
        assertFalse(
            OcrPassArbiter.shouldSevenSegmentOverridePass1(
                pass1Eval = warning7516,
                sevenSegDecode = fakeSevenSegResult("70757", List(5) { 0.95f }),
                sevenSegEval = warning70757,
            ),
        )

        // 3. Even if Pass 2 won over empty Pass 1 with unplausible "00757", Pass 3 MUST still run
        //    and a plausible Pass 3 "007576" reliably replaces "00757".
        val emptyPass1 = OcrPassAssessment(hasCandidate = false, isPlausibleMainCandidate = false)
        assertTrue(
            OcrPassArbiter.shouldRunPreprocessedLcdMlKit(
                pass1Eval = emptyPass1,
                winningPass = OcrPassKind.SEVEN_SEGMENT,
                winningEval = unplausible757,
                isExhaustive = true,
            ),
        )
        assertTrue(
            OcrPassArbiter.shouldRunPreprocessedLcdMlKit(
                pass1Eval = emptyPass1,
                winningPass = OcrPassKind.SEVEN_SEGMENT,
                winningEval = unplausible757,
                isExhaustive = false,
            ),
        )
        assertTrue(
            OcrPassArbiter.shouldPreprocessedLcdOverride(
                currentEval = unplausible757,
                lcdEval = plausible7576.copy(topRawDigits = "007576"),
            ),
        )
    }

    private fun fakeSevenSegResult(text: String, confidences: List<Float>): SevenSegmentDecodeResult {
        val box = IntCropRect(0, 0, 20, 60)
        val norm = NormalizedRect(0.1f, 0.2f, 0.8f, 0.8f)
        val digits = text.mapIndexed { idx, ch ->
            DecodedSevenSegmentDigit(
                digit = ch,
                confidence = confidences[idx],
                pixelBounds = box,
                normalizedBounds = norm,
            )
        }
        return SevenSegmentDecodeResult(
            text = text,
            digits = digits,
            overallBounds = norm,
            averageConfidence = confidences.average().toFloat(),
            appliedSlant = 0.10f,
        )
    }
}
