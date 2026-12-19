package com.meterpulse.app.domain.ocr

import com.meterpulse.app.domain.math.PlausibilityFinding
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeterOcrParserTest {

    private val today = LocalDate.of(2026, 12, 9)

    private fun contextFor(
        role: RegisterRole = RegisterRole.SINGLE_TARIFF,
        obisCode: String? = role.defaultObisCode,
        rolloverDigits: Int? = 6,
        existingReadings: List<Reading> = emptyList(),
    ) = OcrParseContext(
        registerId = 1L,
        registerRole = role,
        obisCode = obisCode,
        rolloverDigits = rolloverDigits,
        existingReadings = existingReadings,
        candidateDate = today,
        asOfDate = today,
    )

    private fun prevReading(
        value: String,
        daysAgo: Long = 30L,
        id: Long = 1L,
    ) = Reading(
        id = id,
        registerId = 1L,
        readingDate = today.minusDays(daysAgo),
        recordedAtEpochMillis = 1L,
        value = BigDecimal(value),
    )

    @Test
    fun `parses mechanical roller dial with leading zeros and German comma`() {
        val ctx = contextFor(
            rolloverDigits = 6,
            existingReadings = listOf(prevReading("4410.0")),
        )
        val result = MeterOcrParser.parse("004521,3 kWh", ctx)

        val top = result.topCandidate
        assertNotNull(top)
        assertEquals(0, BigDecimal("4521.3").compareTo(top!!.value))
        assertEquals(OcrPlausibilityStatus.PLAUSIBLE, top.plausibilityStatus)
        assertFalse(top.inferredDecimal)
    }

    @Test
    fun `filters OBIS codes and ranks matching target OBIS register highest on LCD display`() {
        val rawLcd = """
            1.8.0   014820.5 kWh
            2.8.0   003910.2 kWh
        """.trimIndent()

        val importCtx = contextFor(
            role = RegisterRole.GRID_IMPORT,
            obisCode = "1.8.0",
            existingReadings = listOf(prevReading("14600.0")),
        )
        val importResult = MeterOcrParser.parse(rawLcd, importCtx)
        assertEquals(listOf("1.8.0", "2.8.0"), importResult.detectedObisCodes)
        assertEquals(0, BigDecimal("14820.5").compareTo(importResult.topCandidate!!.value))
        assertEquals("1.8.0", importResult.topCandidate!!.matchedObisCode)
        // Ensure OBIS codes themselves are never returned as candidate readings
        assertTrue(importResult.candidates.none { it.rawMatchedText.contains("1.8.0") || it.rawMatchedText.contains("2.8.0") })

        val feedInCtx = contextFor(
            role = RegisterRole.PV_FEED_IN,
            obisCode = "2.8.0",
            existingReadings = listOf(prevReading("3800.0")),
        )
        val feedInResult = MeterOcrParser.parse(rawLcd, feedInCtx)
        assertEquals(0, BigDecimal("3910.2").compareTo(feedInResult.topCandidate!!.value))
        assertEquals("2.8.0", feedInResult.topCandidate!!.matchedObisCode)
    }

    @Test
    fun `filters serial numbers, DIN server IDs, electrical specs, dates, and metrology markings`() {
        val noisyPlate = """
            EMH metering GmbH
            1EMH0012345678
            Nr. 987654321
            CE M23 0102   Baujahr 2023
            3x230V/400V 50Hz 0,25-5(60)A 10000imp/kWh
            15.06.2026  14:32
            1.8.0   014820,4 kWh
        """.trimIndent()

        val ctx = contextFor(
            rolloverDigits = 6,
            existingReadings = listOf(prevReading("14550.0")),
        )
        val result = MeterOcrParser.parse(noisyPlate, ctx)

        assertNotNull(result.topCandidate)
        assertEquals(0, BigDecimal("14820.4").compareTo(result.topCandidate!!.value))
        assertTrue(result.candidates.none { it.value.compareTo(BigDecimal("987654321")) == 0 })
        assertTrue(result.candidates.none { it.value.compareTo(BigDecimal("2023")) == 0 })
        assertTrue(result.candidates.none { it.value.compareTo(BigDecimal("230")) == 0 })
    }

    @Test
    fun `normalizes OCR character confusions conservatively without hallucinating numbers from prose`() {
        val ctx = contextFor(
            rolloverDigits = 6,
            existingReadings = listOf(prevReading("4500.0")),
        )

        // O -> 0, S -> 5, B -> 8, l -> 1 inside digit-dominant token
        val confused = MeterOcrParser.parse("OBIS BOSCH SIEMENS SOLAR\nO4S2B,l kWh", ctx)
        assertNotNull(confused.topCandidate)
        assertEquals(0, BigDecimal("4528.1").compareTo(confused.topCandidate!!.value))
        assertEquals(1, confused.candidates.size)

        // Pure words containing only confusable letters must return zero candidates
        val pureProse = MeterOcrParser.parse("OBIS BILL SOIL BOSCH SOL", ctx)
        assertTrue(pureProse.candidates.isEmpty())
    }

    @Test
    fun `refinement 1 - generates secondary decimal candidate for continuous gas roller digits using rolloverDigits`() {
        // Gas meter with 5 black integer rollers + 3 red fractional rollers: ML Kit missed the decimal separator
        val ctx = contextFor(
            role = RegisterRole.GAS_VOLUME,
            obisCode = null,
            rolloverDigits = 5,
            existingReadings = listOf(prevReading("1210.400", daysAgo = 30L)),
        )

        val result = MeterOcrParser.parse("01234567 m3", ctx)
        val top = result.topCandidate
        assertNotNull(top)
        assertEquals(0, BigDecimal("1234.567").compareTo(top!!.value))
        assertTrue(top.inferredDecimal)
        assertEquals(OcrPlausibilityStatus.PLAUSIBLE, top.plausibilityStatus)
        // Raw 1234567 exceeds 5-digit rollover capacity and must rank below the plausible decimal candidate
        val rawCandidate = result.candidates.firstOrNull { it.value.compareTo(BigDecimal("1234567")) == 0 }
        assertNotNull(rawCandidate)
        assertEquals(OcrPlausibilityStatus.IMPLAUSIBLE, rawCandidate!!.plausibilityStatus)
        assertTrue(top.score > rawCandidate.score)
    }

    @Test
    fun `refinement 1 - generates secondary decimal candidate without rolloverDigits using previous reading width`() {
        // No rolloverDigits configured, previous water reading = 1210.400 m³
        val ctx = contextFor(
            role = RegisterRole.WATER_VOLUME,
            obisCode = null,
            rolloverDigits = null,
            existingReadings = listOf(prevReading("1210.400", daysAgo = 30L)),
        )

        val result = MeterOcrParser.parse("01234567", ctx)
        val top = result.topCandidate
        assertNotNull(top)
        assertEquals(0, BigDecimal("1234.567").compareTo(top!!.value))
        assertTrue(top.inferredDecimal)
        assertEquals(OcrPlausibilityStatus.PLAUSIBLE, top.plausibilityStatus)
    }

    @Test
    fun `refinement 1 - handles space-separated roller dials like 01234 567 and ranks decimal first`() {
        val ctx = contextFor(
            role = RegisterRole.GAS_VOLUME,
            obisCode = null,
            rolloverDigits = 5,
            existingReadings = listOf(prevReading("1210.400", daysAgo = 30L)),
        )

        val result = MeterOcrParser.parse("01234 567 m³", ctx)
        val top = result.topCandidate
        assertNotNull(top)
        assertEquals(0, BigDecimal("1234.567").compareTo(top!!.value))
        assertEquals(OcrPlausibilityStatus.PLAUSIBLE, top.plausibilityStatus)
    }

    @Test
    fun `ranks plausible progression above backwards reading and extreme jump`() {
        val ctx = contextFor(
            rolloverDigits = 6,
            existingReadings = listOf(
                prevReading("14000.0", daysAgo = 60L, id = 1L),
                prevReading("14300.0", daysAgo = 30L, id = 2L),
            ),
        )
        val raw = """
            11200
            998000
            14590,5
        """.trimIndent()

        val result = MeterOcrParser.parse(raw, ctx)
        assertEquals(0, BigDecimal("14590.5").compareTo(result.topCandidate!!.value))
        assertEquals(OcrPlausibilityStatus.PLAUSIBLE, result.topCandidate!!.plausibilityStatus)
    }

    @Test
    fun `recognizes likely rollover candidate on 5-digit meter`() {
        val ctx = contextFor(
            rolloverDigits = 5,
            existingReadings = listOf(prevReading("99910.0", daysAgo = 15L)),
        )

        val result = MeterOcrParser.parse("00045,2 kWh", ctx)
        val top = result.topCandidate
        assertNotNull(top)
        assertEquals(0, BigDecimal("45.2").compareTo(top!!.value))
        assertTrue(
            top.plausibilityReport!!.findings.any { it is PlausibilityFinding.LikelyRolloverDetected },
        )
    }

    @Test
    fun `enforces untrusted input bounds safely without throwing or ReDoS slowdown`() {
        val adversarial = buildString {
            repeat(5_000) { append("1.1.1.1.1.1.1.1.1.1.1.1 ") }
            append('\u0000')
            append("\u0007\u001B")
            repeat(2_000) { append("\nline_$it 9999999999999999999999999999999") }
        }

        val startNanos = System.nanoTime()
        val result = MeterOcrParser.parse(adversarial, contextFor())
        val elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L

        assertTrue(result.wasTruncated)
        assertTrue("Parser took too long (${elapsedMillis}ms) on adversarial input", elapsedMillis < 250L)
    }

    @Test
    fun `rejects dotless and half-dotted OBIS codes at left edge or as solitary small hits`() {
        val ctx = contextFor(
            role = RegisterRole.SINGLE_TARIFF,
            obisCode = "1.8.0",
            rolloverDigits = 6,
            existingReadings = emptyList(),
        )

        val dotlessObisTokens = listOf("180", "181", "182", "280", "18.0", "1.80", "28.0", "2.80")
        for (token in dotlessObisTokens) {
            // Exact 1x zoom failure mode: small dotless OBIS at left margin as the sole ML Kit element.
            val leftEdgeResult = MeterOcrParser.parse(
                rawText = "$token kWh",
                context = ctx,
                elements = listOf(
                    OcrTextElement(token, NormalizedRect(left = 0.04f, top = 0.30f, right = 0.17f, bottom = 0.54f)),
                    OcrTextElement("kWh", NormalizedRect(left = 0.84f, top = 0.44f, right = 0.95f, bottom = 0.66f)),
                ),
            )
            assertTrue(
                "Dotless OBIS '$token' at left edge must produce 0 candidates, got ${leftEdgeResult.candidates}",
                leftEdgeResult.candidates.isEmpty(),
            )
            assertTrue(
                "Dotless OBIS '$token' should still populate detectedObisCodes",
                leftEdgeResult.detectedObisCodes.isNotEmpty(),
            )

            // Solitary small centered hit (height < 0.36) should also be rejected as OBIS artifact.
            val smallSolitaryResult = MeterOcrParser.parse(
                rawText = token,
                context = ctx,
                elements = listOf(
                    OcrTextElement(token, NormalizedRect(left = 0.38f, top = 0.36f, right = 0.52f, bottom = 0.60f)),
                ),
            )
            assertTrue(
                "Small solitary dotless OBIS '$token' must be rejected, got ${smallSolitaryResult.candidates}",
                smallSolitaryResult.candidates.isEmpty(),
            )
        }

        // Plain-text solitary dotless OBIS on electricity register without boxes must also be rejected.
        val plainDotless = MeterOcrParser.parse("180", ctx)
        assertTrue(plainDotless.candidates.isEmpty())

        // Genuine 6-digit leading-zero reading "000180" in large centered digits must NOT be rejected.
        val realZeroPadded = MeterOcrParser.parse(
            rawText = "000180 kWh",
            context = ctx,
            elements = listOf(
                OcrTextElement("000180", NormalizedRect(left = 0.25f, top = 0.16f, right = 0.78f, bottom = 0.80f)),
                OcrTextElement("kWh", NormalizedRect(left = 0.81f, top = 0.46f, right = 0.94f, bottom = 0.72f)),
            ),
        )
        assertNotNull(realZeroPadded.topCandidate)
        assertEquals(0, BigDecimal("180").compareTo(realZeroPadded.topCandidate!!.value))
    }

    @Test
    fun `merges horizontally adjacent same-baseline 7-segment fragments into single reading`() {
        val ctx = contextFor(
            role = RegisterRole.SINGLE_TARIFF,
            obisCode = "1.8.0",
            rolloverDigits = 6,
            existingReadings = emptyList(),
        )

        // Simulates Iskra eHZ-MS2020 displaying small left "180" + split big LCD "00" "74" "12" + "kWh"
        val elements = listOf(
            OcrTextElement("180", NormalizedRect(left = 0.04f, top = 0.32f, right = 0.16f, bottom = 0.54f)),
            OcrTextElement("00", NormalizedRect(left = 0.24f, top = 0.18f, right = 0.38f, bottom = 0.78f)),
            OcrTextElement("74", NormalizedRect(left = 0.41f, top = 0.19f, right = 0.55f, bottom = 0.79f)),
            OcrTextElement("12", NormalizedRect(left = 0.58f, top = 0.18f, right = 0.72f, bottom = 0.78f)),
            OcrTextElement("kWh", NormalizedRect(left = 0.78f, top = 0.50f, right = 0.94f, bottom = 0.76f)),
        )

        val result = MeterOcrParser.parse(
            rawText = "180 00 74 12 kWh",
            context = ctx,
            elements = elements,
        )

        val top = result.topCandidate
        assertNotNull(top)
        assertEquals(0, BigDecimal("7412").compareTo(top!!.value))
        assertEquals("1.8.0", top.matchedObisCode)
        assertFalse(top.inferredDecimal)
        assertEquals(listOf("1.8.0"), result.detectedObisCodes)
        // Stray 2-digit fragments and dotless OBIS 180 must not pollute the candidate list.
        assertEquals(1, result.candidates.size)
    }

    @Test
    fun `prioritizes large centered digit block over small left-edge number even without history`() {
        val ctx = contextFor(
            role = RegisterRole.SINGLE_TARIFF,
            obisCode = "1.8.0",
            rolloverDigits = 6,
            existingReadings = emptyList(),
        )

        val elements = listOf(
            // Small left-edge non-OBIS number (e.g. tariff/info code)
            OcrTextElement("425", NormalizedRect(left = 0.03f, top = 0.34f, right = 0.16f, bottom = 0.56f)),
            // Main centered 7-segment LCD reading
            OcrTextElement("007412", NormalizedRect(left = 0.26f, top = 0.18f, right = 0.78f, bottom = 0.80f)),
        )

        val result = MeterOcrParser.parse(
            rawText = "425 007412",
            context = ctx,
            elements = elements,
        )

        val top = result.topCandidate
        assertNotNull(top)
        assertEquals(0, BigDecimal("7412").compareTo(top!!.value))
        val smallCandidate = result.candidates.firstOrNull { it.value.compareTo(BigDecimal("425")) == 0 }
        assertNotNull(smallCandidate)
        assertTrue(
            "Main centered block (${top.score}) must strongly outrank small left-edge token (${smallCandidate!!.score})",
            top.score >= smallCandidate.score + 40,
        )
    }

    @Test
    fun `preserves mechanical roller decimal inference when structured element boxes are supplied`() {
        val ctx = contextFor(
            role = RegisterRole.GAS_VOLUME,
            obisCode = null,
            rolloverDigits = 5,
            existingReadings = listOf(prevReading("1210.400", daysAgo = 30L)),
        )

        val elements = listOf(
            OcrTextElement("01234", NormalizedRect(left = 0.18f, top = 0.20f, right = 0.54f, bottom = 0.78f)),
            OcrTextElement("567", NormalizedRect(left = 0.57f, top = 0.21f, right = 0.78f, bottom = 0.78f)),
            OcrTextElement("m3", NormalizedRect(left = 0.82f, top = 0.48f, right = 0.94f, bottom = 0.74f)),
        )

        val result = MeterOcrParser.parse(
            rawText = "01234 567 m3",
            context = ctx,
            elements = elements,
        )

        val top = result.topCandidate
        assertNotNull(top)
        assertEquals(0, BigDecimal("1234.567").compareTo(top!!.value))
        assertEquals(OcrPlausibilityStatus.PLAUSIBLE, top.plausibilityStatus)
    }

    @Test
    fun `filters clipped left OBIS 8_0 and right unit k on Iskra 007573 and normalizes leading zeros`() {
        val ctx = contextFor(
            role = RegisterRole.SINGLE_TARIFF,
            obisCode = "1.8.0",
            rolloverDigits = 6,
            existingReadings = listOf(prevReading("7412", daysAgo = 14L)),
        )

        val elements = listOf(
            OcrTextElement("8.0", NormalizedRect(left = 0.02f, top = 0.28f, right = 0.14f, bottom = 0.50f)),
            OcrTextElement("007573k", NormalizedRect(left = 0.22f, top = 0.16f, right = 0.84f, bottom = 0.80f)),
        )

        val structured = MeterOcrParser.parse(
            rawText = "8.0 007573k",
            context = ctx,
            elements = elements,
        )
        assertTrue(structured.candidates.none { it.value.compareTo(BigDecimal("8.0")) == 0 })
        assertEquals(0, BigDecimal("7573").compareTo(structured.topCandidate!!.value))
        assertEquals("7573", structured.topCandidate!!.canonicalKey)
        assertEquals(OcrPlausibilityStatus.PLAUSIBLE, structured.topCandidate!!.plausibilityStatus)

        val plain = MeterOcrParser.parse(
            rawText = "8.0 007573 k",
            context = ctx,
        )
        assertTrue(plain.candidates.none { it.value.compareTo(BigDecimal("8.0")) == 0 })
        assertEquals(0, BigDecimal("7573").compareTo(plain.topCandidate!!.value))
        assertEquals("7573", plain.topCandidate!!.canonicalKey)

        // Genuine low decimal water meter reading "8.0" centered on screen must NOT be discarded.
        val waterCtx = contextFor(
            role = RegisterRole.WATER_VOLUME,
            obisCode = null,
            rolloverDigits = 5,
            existingReadings = listOf(prevReading("6.5", daysAgo = 14L)),
        )
        val waterResult = MeterOcrParser.parse(
            rawText = "8.0",
            context = waterCtx,
            elements = listOf(
                OcrTextElement("8.0", NormalizedRect(left = 0.32f, top = 0.18f, right = 0.68f, bottom = 0.82f)),
            ),
        )
        assertNotNull(waterResult.topCandidate)
        assertEquals(0, BigDecimal("8.0").compareTo(waterResult.topCandidate!!.value))
    }

    @Test
    fun `parses Iskra 7574 kWh with L1 phase indicator cleanly and merges plausible Pass 2 over Check-value 1574`() {
        val ctx = contextFor(
            role = RegisterRole.SINGLE_TARIFF,
            obisCode = "1.8.0",
            rolloverDigits = 6,
            existingReadings = listOf(prevReading("7007", daysAgo = 30L)),
        )

        val pass2Elements = listOf(
            OcrTextElement("7574", NormalizedRect(left = 0.24f, top = 0.18f, right = 0.70f, bottom = 0.80f)),
            OcrTextElement("kWh", NormalizedRect(left = 0.74f, top = 0.48f, right = 0.92f, bottom = 0.76f)),
            OcrTextElement("L1", NormalizedRect(left = 0.04f, top = 0.68f, right = 0.14f, bottom = 0.86f)),
        )
        val pass2Result = MeterOcrParser.parse(
            rawText = "7574 kWh\nL1",
            context = ctx,
            elements = pass2Elements,
        )

        assertEquals(1, pass2Result.candidates.size)
        assertEquals(0, BigDecimal("7574").compareTo(pass2Result.topCandidate!!.value))
        assertEquals(OcrPlausibilityStatus.PLAUSIBLE, pass2Result.topCandidate!!.plausibilityStatus)

        // Pass 1 flipped leading 7 -> 1 ("1574" -> WARNING/Check value against 7007)
        val pass1Result = MeterOcrParser.parse(
            rawText = "1574 kWh\nL1",
            context = ctx,
        )
        assertEquals(OcrPlausibilityStatus.WARNING, pass1Result.topCandidate!!.plausibilityStatus)

        // Merging Pass 1 + Pass 2 reliably puts plausible 7574 first while keeping 1574 as secondary.
        val merged = MeterOcrParser.mergePassResults(primary = pass1Result, secondary = pass2Result)
        assertEquals(0, BigDecimal("7574").compareTo(merged.topCandidate!!.value))
        assertEquals(OcrPlausibilityStatus.PLAUSIBLE, merged.topCandidate!!.plausibilityStatus)
        assertEquals(2, merged.candidates.size)
    }

    @Test
    fun `parses QUNDIS 12937 kWh and Iskra 007573 without history cleanly`() {
        val qundisCtx = contextFor(
            role = RegisterRole.HEAT_ENERGY,
            obisCode = null,
            rolloverDigits = 5,
            existingReadings = listOf(prevReading("12713", daysAgo = 20L)),
        )
        val qundis = MeterOcrParser.parse(rawText = "12937 kWh", context = qundisCtx)
        assertEquals(0, BigDecimal("12937").compareTo(qundis.topCandidate!!.value))
        assertEquals(OcrPlausibilityStatus.PLAUSIBLE, qundis.topCandidate!!.plausibilityStatus)

        val noHistoryCtx = contextFor(
            role = RegisterRole.SINGLE_TARIFF,
            obisCode = "1.8.0",
            rolloverDigits = 6,
            existingReadings = emptyList(),
        )
        val noHistory = MeterOcrParser.parse(rawText = "007573 kWh", context = noHistoryCtx)
        assertEquals(0, BigDecimal("7573").compareTo(noHistory.topCandidate!!.value))
        assertEquals("7573", noHistory.topCandidate!!.canonicalKey)
        assertEquals(OcrPlausibilityStatus.NO_HISTORY, noHistory.topCandidate!!.plausibilityStatus)
    }
}
