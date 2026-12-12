package com.meterpulse.app.domain.ocr

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OcrReadingStabilizerTest {

    private fun frameWith(
        value: String?,
        score: Int = 100,
        obis: List<String> = emptyList(),
        status: OcrPlausibilityStatus = OcrPlausibilityStatus.PLAUSIBLE,
    ): OcrParseResult {
        val candidates = if (value != null) {
            val bd = BigDecimal(value)
            listOf(
                OcrReadingCandidate(
                    value = bd,
                    canonicalKey = MeterOcrParser.canonicalKey(bd),
                    rawMatchedText = value,
                    inferredDecimal = false,
                    matchedObisCode = obis.firstOrNull(),
                    score = score,
                    plausibilityStatus = status,
                    plausibilityReport = null,
                ),
            )
        } else {
            emptyList()
        }
        return OcrParseResult(
            candidates = candidates,
            detectedObisCodes = obis,
            wasTruncated = false,
        )
    }

    @Test
    fun `locks after 3 consistent canonical readings even with trailing-zero formatting differences`() {
        val stabilizer = OcrReadingStabilizer(windowSize = 5, requiredMatches = 3)

        val s1 = stabilizer.pushFrame(frameWith("1234.50"))
        assertEquals(OcrStabilityState.STABILIZING, s1.state)
        assertEquals(1, s1.consistentHitCount)

        val s2 = stabilizer.pushFrame(frameWith("1234.5"))
        assertEquals(OcrStabilityState.STABILIZING, s2.state)
        assertEquals(2, s2.consistentHitCount)

        val s3 = stabilizer.pushFrame(frameWith("01234.500"))
        assertEquals(OcrStabilityState.LOCKED, s3.state)
        assertEquals(3, s3.consistentHitCount)
        assertEquals("1234.5", s3.bestCandidate!!.canonicalKey)
    }

    @Test
    fun `tolerates single-frame OCR flicker inside sliding window`() {
        val stabilizer = OcrReadingStabilizer(windowSize = 5, requiredMatches = 3)

        stabilizer.pushFrame(frameWith("14820.4"))
        stabilizer.pushFrame(frameWith("14828.4")) // single-frame misread
        stabilizer.pushFrame(frameWith("14820.4"))
        val locked = stabilizer.pushFrame(frameWith("14820.4"))

        assertEquals(OcrStabilityState.LOCKED, locked.state)
        assertEquals("14820.4", locked.bestCandidate!!.canonicalKey)
    }

    @Test
    fun `clears window after max consecutive empty frames and on explicit reset`() {
        val stabilizer = OcrReadingStabilizer(windowSize = 5, requiredMatches = 3, maxConsecutiveMisses = 2)

        stabilizer.pushFrame(frameWith("4500.1"))
        val miss1 = stabilizer.pushFrame(frameWith(null))
        assertEquals(OcrStabilityState.STABILIZING, miss1.state)

        val miss2 = stabilizer.pushFrame(frameWith(null))
        assertEquals(OcrStabilityState.SCANNING, miss2.state)
        assertNull(miss2.bestCandidate)
        assertEquals(0, miss2.consistentHitCount)

        stabilizer.pushFrame(frameWith("4500.1"))
        stabilizer.reset()
        val afterReset = stabilizer.pushFrame(frameWith("4500.1"))
        assertEquals(1, afterReset.consistentHitCount)
    }

    @Test
    fun `never prioritizes cycling backwards 0 kWh over plausible non-zero reading when previousReading is positive`() {
        val stabilizer = OcrReadingStabilizer(windowSize = 5, requiredMatches = 3)

        // Simulate Iskra meter cycling on 2.8.0 ("000000" -> WARNING because previousReading = 7412)
        stabilizer.pushFrame(frameWith("0", score = -20, status = OcrPlausibilityStatus.WARNING))
        stabilizer.pushFrame(frameWith("0", score = -20, status = OcrPlausibilityStatus.WARNING))
        stabilizer.pushFrame(frameWith("0", score = -20, status = OcrPlausibilityStatus.WARNING))

        // Display switches to 1.8.0 ("007413" -> PLAUSIBLE) -> immediately beats 3 WARNING 0 frames
        val afterPlausible = stabilizer.pushFrame(frameWith("7413", score = 125, status = OcrPlausibilityStatus.PLAUSIBLE))
        assertEquals("7413", afterPlausible.bestCandidate!!.canonicalKey)

        // Even when both are WARNING (e.g. jump vs backwards zero), non-zero 7413 beats backwards 0
        val warningStabilizer = OcrReadingStabilizer(windowSize = 5, requiredMatches = 3)
        warningStabilizer.pushFrame(frameWith("0", score = -20, status = OcrPlausibilityStatus.WARNING))
        warningStabilizer.pushFrame(frameWith("0", score = -20, status = OcrPlausibilityStatus.WARNING))
        val nonZeroWins = warningStabilizer.pushFrame(frameWith("7413", score = 35, status = OcrPlausibilityStatus.WARNING))
        assertEquals("7413", nonZeroWins.bestCandidate!!.canonicalKey)

        // Genuine 0 kWh reading (e.g. unused PV feed-in with PLAUSIBLE status) still locks normally
        val pvZeroStabilizer = OcrReadingStabilizer(windowSize = 5, requiredMatches = 3)
        pvZeroStabilizer.pushFrame(frameWith("0", score = 110, status = OcrPlausibilityStatus.PLAUSIBLE))
        pvZeroStabilizer.pushFrame(frameWith("0", score = 110, status = OcrPlausibilityStatus.PLAUSIBLE))
        val lockedZero = pvZeroStabilizer.pushFrame(frameWith("0", score = 110, status = OcrPlausibilityStatus.PLAUSIBLE))
        assertEquals(OcrStabilityState.LOCKED, lockedZero.state)
        assertEquals("0", lockedZero.bestCandidate!!.canonicalKey)
    }
}
