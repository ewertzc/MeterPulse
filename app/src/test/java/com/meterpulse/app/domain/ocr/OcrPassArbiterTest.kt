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
