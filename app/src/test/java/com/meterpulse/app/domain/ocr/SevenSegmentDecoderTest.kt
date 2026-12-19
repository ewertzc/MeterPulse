package com.meterpulse.app.domain.ocr

import com.meterpulse.app.data.ocr.LcdOcrPreprocessor
import com.meterpulse.app.data.ocr.LcdPreprocessProfile
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate
import javax.imageio.ImageIO
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SevenSegmentDecoderTest {

    @Test
    fun `decodes all upright and 7-degree slanted digits 0 through 9 including European hooked 7`() {
        val slants = listOf(0.0f, 0.123f) // 0° upright and ~7° italic

        for (slant in slants) {
            for (digit in '0'..'9') {
                val (pixels, w, h) = renderSequenceBinary(
                    digits = digit.toString(),
                    slant = slant,
                    hookedSeven = false,
                )
                val decoded = SevenSegmentDecoder.decode(pixels, w, h, minDigits = 1)
                assertNotNull("Expected decode for digit '$digit' (slant=$slant)", decoded)
                assertEquals("Mismatch for digit '$digit' (slant=$slant)", digit.toString(), decoded!!.text)
            }

            // Explicitly test European hooked '7' (segments a, f, b, c) — common on Iskra / EMH meters.
            val (hookedPixels, hw, hh) = renderSequenceBinary(
                digits = "7",
                slant = slant,
                hookedSeven = true,
            )
            val decodedHooked7 = SevenSegmentDecoder.decode(hookedPixels, hw, hh, minDigits = 1)
            assertNotNull("Expected decode for European hooked '7' (slant=$slant)", decodedHooked7)
            assertEquals("7", decodedHooked7!!.text)

            // Test alternate 6 (without top bar 'a') and alternate 9 (without bottom bar 'd').
            val (alt6, w6, h6) = renderCustomMaskBinary(SEG_F or SEG_G or SEG_E or SEG_C or SEG_D, slant)
            assertEquals("6", SevenSegmentDecoder.decode(alt6, w6, h6, minDigits = 1)?.text)

            val (alt9, w9, h9) = renderCustomMaskBinary(SEG_A or SEG_F or SEG_B or SEG_G or SEG_C, slant)
            assertEquals("9", SevenSegmentDecoder.decode(alt9, w9, h9, minDigits = 1)?.text)
        }
    }

    @Test
    fun `decodes narrow 1 and vertically split 2-part slanted 1 cleanly`() {
        // Solid narrow 1 (width/height < 0.34)
        val (solidPixels, sw, sh) = renderSequenceBinary(digits = "1", slant = 0.123f, segmentGapPx = 0)
        val solidResult = SevenSegmentDecoder.decode(solidPixels, sw, sh, minDigits = 1)
        assertNotNull(solidResult)
        assertEquals("1", solidResult!!.text)

        // Vertically split 2-part slanted 1 (b and c separated by an explicit 6 px vertical gap at midY)
        val pw = 160
        val ph = 160
        val splitPixels = IntArray(pw * ph)
        val digitH = 92
        val y0 = (ph - digitH) / 2
        val halfH = digitH * 0.5f
        val stroke = 11
        val xBase = 76
        val slant = 0.123f
        for (ly in 0 until digitH) {
            if (ly in (digitH / 2 - 3)..(digitH / 2 + 2)) continue // 6 px clean vertical split
            val shearX = ((halfH - ly) * slant).roundToInt()
            val py = y0 + ly
            for (lx in 0 until stroke) {
                splitPixels[py * pw + xBase + lx + shearX] = 1
            }
        }
        val splitResult = SevenSegmentDecoder.decode(splitPixels, pw, ph, minDigits = 1)
        assertNotNull("Vertically split 2-part '1' must merge via overlapping X-intervals", splitResult)
        assertEquals("1", splitResult!!.text)
    }

    @Test
    fun `decodes 007412 with thick top bezel bar, small 1_8_0 on left, and kWh on right via full LCD pipeline`() {
        for (hookedSeven in listOf(false, true)) {
            val width = 460
            val height = 160
            val argb = renderRealisticSyntheticMeterRoi(
                digits = "007412",
                width = width,
                height = height,
                slant = 0.123f,
                hookedSeven = hookedSeven,
                includeTopBezelBar = true,
                includeLeftObis = true,
                includeRightUnit = true,
            )

            val processed = LcdOcrPreprocessor.preprocessPixels(
                sourcePixels = argb,
                srcWidth = width,
                srcHeight = height,
                profile = LcdPreprocessProfile.MILD,
            )
            val decoded = SevenSegmentDecoder.decode(
                binaryPixels = processed.binaryPixels,
                width = processed.contentWidth,
                height = processed.contentHeight,
                minDigits = 3,
            )
            assertNotNull("Expected 7-segment decode for 007412 (hookedSeven=$hookedSeven)", decoded)
            assertEquals("007412", decoded!!.text)
            assertEquals(6, decoded.digits.size)
        }
    }

    @Test
    fun `decodes 000000 with thick top bezel bar cleanly via full LCD pipeline`() {
        val width = 460
        val height = 160
        val argb = renderRealisticSyntheticMeterRoi(
            digits = "000000",
            width = width,
            height = height,
            slant = 0.123f,
            hookedSeven = false,
            includeTopBezelBar = true,
            includeLeftObis = true,
            includeRightUnit = true,
        )

        val processed = LcdOcrPreprocessor.preprocessPixels(
            sourcePixels = argb,
            srcWidth = width,
            srcHeight = height,
            profile = LcdPreprocessProfile.MILD,
        )
        val decoded = SevenSegmentDecoder.decode(
            binaryPixels = processed.binaryPixels,
            width = processed.contentWidth,
            height = processed.contentHeight,
            minDigits = 3,
        )
        assertNotNull("Expected 7-segment decode for 000000", decoded)
        assertEquals("000000", decoded!!.text)
        assertEquals(6, decoded.digits.size)
    }

    @Test
    fun `decodes clean bezel-free QUNDIS-style LCD 12710 across 1x to 4x zoom and varied vertical framing without clipping segment a`() {
        val context = OcrParseContext(
            registerId = 2L,
            registerRole = RegisterRole.SINGLE_TARIFF,
            obisCode = null,
            rolloverDigits = 5,
            existingReadings = emptyList(),
            candidateDate = LocalDate.of(2026, 12, 9),
        )

        // Test 1x..4x ROI resolutions, upright & 7-degree slant, and high/center/low vertical framing
        // to confirm strictly proportional thresholds and zero damage to top segment 'a' of 2, 7, 0.
        data class CleanLcdCase(
            val srcHeight: Int,
            val topFraction: Float,
            val digitHeightFraction: Float,
            val slant: Float,
            val hookedSeven: Boolean,
        )

        val cases = listOf(
            CleanLcdCase(srcHeight = 96, topFraction = 0.22f, digitHeightFraction = 0.56f, slant = 0.0f, hookedSeven = false),
            CleanLcdCase(srcHeight = 160, topFraction = 0.10f, digitHeightFraction = 0.62f, slant = 0.0f, hookedSeven = false),
            CleanLcdCase(srcHeight = 160, topFraction = 0.30f, digitHeightFraction = 0.56f, slant = 0.123f, hookedSeven = true),
            CleanLcdCase(srcHeight = 240, topFraction = 0.14f, digitHeightFraction = 0.68f, slant = 0.0f, hookedSeven = false),
            CleanLcdCase(srcHeight = 320, topFraction = 0.12f, digitHeightFraction = 0.74f, slant = 0.123f, hookedSeven = false),
        )

        for (c in cases) {
            val srcW = (c.srcHeight * 2.75f).roundToInt()
            val argb = renderCleanBezelFreeLcd(
                digits = "12710",
                width = srcW,
                height = c.srcHeight,
                topFraction = c.topFraction,
                digitHeightFraction = c.digitHeightFraction,
                slant = c.slant,
                hookedSeven = c.hookedSeven,
            )

            val processed = LcdOcrPreprocessor.preprocessPixels(
                sourcePixels = argb,
                srcWidth = srcW,
                srcHeight = c.srcHeight,
                profile = LcdPreprocessProfile.MILD,
            )
            val decoded = SevenSegmentDecoder.decode(
                binaryPixels = processed.binaryPixels,
                width = processed.contentWidth,
                height = processed.contentHeight,
                minDigits = 3,
            )
            assertNotNull("Expected clean bezel-free LCD decode for $c", decoded)
            assertEquals("Clean LCD '12710' mismatch for $c", "12710", decoded!!.text)
            assertEquals(5, decoded.digits.size)

            val parsed = MeterOcrParser.parse(
                rawText = decoded.text,
                context = context,
                elements = listOf(OcrTextElement(decoded.text, decoded.overallBounds)),
                roiAspectRatio = srcW.toFloat() / c.srcHeight.toFloat(),
            )
            assertNotNull("Expected parsed candidate for $c", parsed.topCandidate)
            assertEquals(0, BigDecimal("12710").compareTo(parsed.topCandidate!!.value))
        }
    }

    @Test
    fun `rejects solid non-7-segment blobs instead of emitting bogus readings`() {
        val width = 400
        val height = 160
        val binary = IntArray(width * height)
        // Draw 5 solid black rectangles (filled interior holes -> not valid 7-segment digits).
        for (i in 0 until 5) {
            val x0 = 50 + i * 62
            for (y in 32 until 122) {
                for (x in x0 until x0 + 44) {
                    binary[y * width + x] = 1
                }
            }
        }
        val decoded = SevenSegmentDecoder.decode(binary, width, height, minDigits = 1)
        assertNull("Solid blobs must be rejected by interior-hole & margin checks", decoded)
    }

    @Test
    fun `real cropped LCD fixture integration test decodes all Iskra and QUNDIS fixtures end-to-end`() {
        data class FixtureExpectation(
            val resourcePath: String,
            val expectedRawDigits: String,
            val expectedNumericValue: BigDecimal,
            val registerRole: RegisterRole,
            val obisCode: String?,
            val rolloverDigits: Int,
        )

        val fixtures = listOf(
            FixtureExpectation("/ocr_fixtures/iskra_007412.jpeg", "007412", BigDecimal("7412"), RegisterRole.GRID_IMPORT, "1.8.0", 6),
            FixtureExpectation("/ocr_fixtures/iskra_007412_1.jpeg", "007412", BigDecimal("7412"), RegisterRole.GRID_IMPORT, "1.8.0", 6),
            FixtureExpectation("/ocr_fixtures/iskra_000000.jpeg", "000000", BigDecimal.ZERO, RegisterRole.GRID_IMPORT, "1.8.0", 6),
            FixtureExpectation("/ocr_fixtures/iskra_1.png", "007413", BigDecimal("7413"), RegisterRole.GRID_IMPORT, "1.8.0", 6),
            FixtureExpectation("/ocr_fixtures/iskra_2.png", "000000", BigDecimal.ZERO, RegisterRole.GRID_IMPORT, "1.8.0", 6),
            FixtureExpectation("/ocr_fixtures/iskra_4.png", "007414", BigDecimal("7414"), RegisterRole.GRID_IMPORT, "1.8.0", 6),
            FixtureExpectation("/ocr_fixtures/gas1.png", "12710", BigDecimal("12710"), RegisterRole.HEAT_ENERGY, null, 5),
            FixtureExpectation("/ocr_fixtures/gas2.png", "3804", BigDecimal("3804"), RegisterRole.HEAT_ENERGY, null, 5),
            FixtureExpectation("/ocr_fixtures/gas3.png", "12713", BigDecimal("12713"), RegisterRole.HEAT_ENERGY, null, 5),
            FixtureExpectation("/ocr_fixtures/gas4.png", "12717", BigDecimal("12717"), RegisterRole.HEAT_ENERGY, null, 5),
        )

        val failures = mutableListOf<String>()
        for (fixture in fixtures) {
            val stream = javaClass.getResourceAsStream(fixture.resourcePath)
            assertNotNull("Missing test fixture resource ${fixture.resourcePath}", stream)
            val roiImage = stream!!.use { ImageIO.read(it) }
            assertNotNull("Failed to decode image ${fixture.resourcePath}", roiImage)

            val roiW = roiImage.width
            val roiH = roiImage.height
            assertTrue("Expected positive ROI dimensions for ${fixture.resourcePath}", roiW > 100 && roiH > 50)

            val roiPixels = IntArray(roiW * roiH)
            roiImage.getRGB(0, 0, roiW, roiH, roiPixels, 0, roiW)

            // Execute the exact production Pass-2 pipeline: LcdOcrPreprocessor (MILD -> STRONG) -> SevenSegmentDecoder.
            val mildProcessed = LcdOcrPreprocessor.preprocessPixels(
                sourcePixels = roiPixels,
                srcWidth = roiW,
                srcHeight = roiH,
                profile = LcdPreprocessProfile.MILD,
            )
            val mildDecoded = SevenSegmentDecoder.decode(
                binaryPixels = mildProcessed.binaryPixels,
                width = mildProcessed.contentWidth,
                height = mildProcessed.contentHeight,
                minDigits = 3,
            )
            val strongProcessed = LcdOcrPreprocessor.preprocessPixels(
                sourcePixels = roiPixels,
                srcWidth = roiW,
                srcHeight = roiH,
                profile = LcdPreprocessProfile.STRONG,
            )
            val strongDecoded = SevenSegmentDecoder.decode(
                binaryPixels = strongProcessed.binaryPixels,
                width = strongProcessed.contentWidth,
                height = strongProcessed.contentHeight,
                minDigits = 3,
            )
            val decoded = mildDecoded ?: strongDecoded

            if (decoded == null || decoded.text != fixture.expectedRawDigits) {
                val mildInfo = mildDecoded?.let { "${it.text} (conf=${"%.2f".format(it.averageConfidence)}, slant=${it.appliedSlant})" } ?: "null"
                val strongInfo = strongDecoded?.let { "${it.text} (conf=${"%.2f".format(it.averageConfidence)}, slant=${it.appliedSlant})" } ?: "null"
                failures.add("${fixture.resourcePath}: expected=${fixture.expectedRawDigits}, mild=$mildInfo, strong=$strongInfo")
                continue
            }

            val context = OcrParseContext(
                registerId = 1L,
                registerRole = fixture.registerRole,
                obisCode = fixture.obisCode,
                rolloverDigits = fixture.rolloverDigits,
                existingReadings = emptyList(),
                candidateDate = LocalDate.of(2026, 12, 9),
            )
            // Pass decoded string + normalized bounding box into MeterOcrParser.
            val parseResult = MeterOcrParser.parse(
                rawText = decoded.text,
                context = context,
                elements = listOf(OcrTextElement(text = decoded.text, normalizedBounds = decoded.overallBounds)),
                roiAspectRatio = roiW.toFloat() / roiH.toFloat(),
            )
            val topCandidate = parseResult.topCandidate
            if (topCandidate == null || fixture.expectedNumericValue.compareTo(topCandidate.value) != 0) {
                failures.add("${fixture.resourcePath}: parser mismatch expected=${fixture.expectedNumericValue}, got=${topCandidate?.value}")
            }
        }
        assertTrue("Fixture failures:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun `splits rightmost 6 cleanly from fused kWh unit block to decode 007576`() {
        // 1. Direct binary stress test: physically fuse a lower-aligned "kWh" blob directly onto
        //    the lower-right corner of the final '6' in "007576" with a 3 px connecting bridge.
        val digitH = 90
        val digitW = 44
        val stroke = 9
        val interGap = 14
        val padX = 28
        val width = 460
        val height = 160
        val y0 = (height - digitH) / 2
        val binary = IntArray(width * height)

        var cursorX = padX
        var lastDigitRightX = 0
        for (ch in "007576") {
            drawSevenSegmentMaskBinary(
                binary = binary,
                width = width,
                height = height,
                x0 = cursorX,
                y0 = y0,
                digitW = digitW,
                digitH = digitH,
                stroke = stroke,
                gap = 0,
                slant = 0.10f,
                mask = digitMask(ch, hookedSeven = true),
            )
            lastDigitRightX = cursorX + digitW
            cursorX += digitW + interGap
        }

        // Fuse a realistic lower-aligned "kWh" block (occupying bottom ~55 % of digit height)
        // directly to the right edge of '6' via a bottom ink bridge so it forms 1 connected blob.
        val unitTop = y0 + (digitH * 0.48f).roundToInt()
        val unitBottom = y0 + digitH
        for (y in (unitBottom - 12) until unitBottom) {
            for (x in (lastDigitRightX - 6)..(lastDigitRightX + 6)) {
                binary[y * width + x] = 1
            }
        }
        // "k", "W", "h" strokes touching at the base
        val unitLeft = lastDigitRightX + 3
        for (y in unitTop until unitBottom) {
            for (x in unitLeft until (unitLeft + 46).coerceAtMost(width - 4)) {
                val localX = x - unitLeft
                val isStem = localX in 0..5 || localX in 14..19 || localX in 26..31 || localX in 38..43
                val isBottomBar = y >= unitBottom - 7
                if (isStem || isBottomBar) {
                    binary[y * width + x] = 1
                }
            }
        }

        val decoded = SevenSegmentDecoder.decode(binary, width, height, minDigits = 3)
        assertNotNull("Fused 6kWh blob must split cleanly into 6 digits", decoded)
        assertEquals("007576", decoded!!.text)
        assertEquals(6, decoded.digits.size)

        // 2. Full LcdOcrPreprocessor pipeline with tight 3 px gap between '6' and 'kWh':
        //    low-horizontal-dilation segmentationBinaryPixels + split fallback yields 007576.
        val argb = renderRealisticSyntheticMeterRoi(
            digits = "007576",
            width = 480,
            height = 160,
            slant = 0.10f,
            hookedSeven = true,
            includeTopBezelBar = true,
            includeLeftObis = true,
            includeRightUnit = true,
        )
        val processed = LcdOcrPreprocessor.preprocessPixels(
            sourcePixels = argb,
            srcWidth = 480,
            srcHeight = 160,
            profile = LcdPreprocessProfile.MILD,
        )
        val segDecoded = SevenSegmentDecoder.decode(
            binaryPixels = processed.segmentationBinaryPixels,
            width = processed.contentWidth,
            height = processed.contentHeight,
            minDigits = 3,
        )
        assertNotNull("Expected full-pipeline decode for 007576", segDecoded)
        assertEquals("007576", segDecoded!!.text)
    }

    @Test
    fun `never misclassifies leftmost 0 with partially faint lower-left and bottom strokes as 7`() {
        val (binary, width, height) = renderSequenceBinary(
            digits = "007576",
            slant = 0.10f,
            hookedSeven = true,
            segmentGapPx = 0,
        )

        // Simulate partial contrast drop / thin erosion on the leftmost '0' lower-left ('e') and
        // bottom ('d') segments (~50 % of pixels missing in lower-left & bottom of digit 0),
        // which previously caused bitmask fallback to European hooked '7' ("707576").
        val digitH = 92
        val y0 = (height - digitH) / 2
        val firstDigitX0 = 36
        for (y in (y0 + digitH / 2 + 4) until (y0 + digitH)) {
            for (x in (firstDigitX0 - 6) until (firstDigitX0 + 36)) {
                if (x in 0 until width && y in 0 until height && ((x + y) % 2 == 0)) {
                    binary[y * width + x] = 0
                }
            }
        }

        val decoded = SevenSegmentDecoder.decode(binary, width, height, minDigits = 3)
        assertNotNull("Faint leftmost '0' must still decode cleanly as 007576", decoded)
        assertEquals("007576", decoded!!.text)
    }

    // --- Synthetic 7-segment LCD test renderers ---

    private fun renderSequenceBinary(
        digits: String,
        slant: Float,
        hookedSeven: Boolean = false,
        segmentGapPx: Int = 0,
    ): Triple<IntArray, Int, Int> {
        val digitH = 92
        val digitW = 48
        val stroke = 10
        val interGap = 18
        val padX = 36
        val height = 160
        val width = maxOf(160, padX * 2 + digits.length * (digitW + interGap))
        val binary = IntArray(width * height)

        var cursorX = padX
        val y0 = (height - digitH) / 2
        for (ch in digits) {
            val mask = digitMask(ch, hookedSeven)
            val isNarrowOne = ch == '1'
            drawSevenSegmentMaskBinary(
                binary = binary,
                width = width,
                height = height,
                x0 = cursorX,
                y0 = y0,
                digitW = digitW,
                digitH = digitH,
                stroke = stroke,
                gap = segmentGapPx,
                slant = slant,
                mask = mask,
            )
            cursorX += (if (isNarrowOne) digitW - 10 else digitW) + interGap
        }
        return Triple(binary, width, height)
    }

    private fun renderCustomMaskBinary(
        mask: Int,
        slant: Float,
    ): Triple<IntArray, Int, Int> {
        val width = 160
        val height = 160
        val binary = IntArray(width * height)
        drawSevenSegmentMaskBinary(
            binary = binary,
            width = width,
            height = height,
            x0 = 54,
            y0 = 34,
            digitW = 50,
            digitH = 92,
            stroke = 10,
            gap = 0,
            slant = slant,
            mask = mask,
        )
        return Triple(binary, width, height)
    }

    private fun renderCleanBezelFreeLcd(
        digits: String,
        width: Int,
        height: Int,
        topFraction: Float,
        digitHeightFraction: Float,
        slant: Float,
        hookedSeven: Boolean,
    ): IntArray {
        val pixels = IntArray(width * height) { grayArgb(192) }
        val digitH = (height * digitHeightFraction).roundToInt().coerceAtLeast(32)
        val digitW = (digitH * 0.50f).roundToInt().coerceAtLeast(16)
        val stroke = (digitH * 0.11f).roundToInt().coerceAtLeast(3)
        val gap = (digitH * 0.03f).roundToInt().coerceAtLeast(1)
        val interGap = (digitH * 0.18f).roundToInt().coerceAtLeast(6)
        val totalW = digits.length * digitW + (digits.length - 1) * interGap
        val startX = ((width - totalW) / 2).coerceAtLeast(8)
        val digitTop = (height * topFraction).roundToInt().coerceIn(4, (height - digitH - 4).coerceAtLeast(4))

        var x = startX
        for (ch in digits) {
            drawSevenSegmentMaskArgb(
                pixels = pixels,
                width = width,
                height = height,
                x0 = x,
                y0 = digitTop,
                digitW = digitW,
                digitH = digitH,
                stroke = stroke,
                gap = gap,
                slant = slant,
                mask = digitMask(ch, hookedSeven),
            )
            x += digitW + interGap
        }
        return pixels
    }

    private fun renderRealisticSyntheticMeterRoi(
        digits: String,
        width: Int,
        height: Int,
        slant: Float,
        hookedSeven: Boolean,
        includeTopBezelBar: Boolean,
        includeLeftObis: Boolean,
        includeRightUnit: Boolean,
    ): IntArray {
        val pixels = IntArray(width * height)
        // Reflective greenish-gray LCD background with mild upper shadow gradient.
        for (y in 0 until height) {
            val shadow = if (y < 42) ((42 - y) * 35) / 42 else 0
            val baseLuma = (175 - shadow).coerceIn(70, 210)
            val argb = grayArgb(baseLuma)
            val row = y * width
            for (x in 0 until width) {
                pixels[row + x] = argb
            }
        }

        // Thick continuous dark bezel bar across the top touching/grazing the digit tops.
        if (includeTopBezelBar) {
            for (y in 24..34) {
                val row = y * width
                for (x in 6 until width - 6) {
                    pixels[row + x] = grayArgb(28)
                }
            }
        }

        val digitH = 88
        val digitW = 42
        val stroke = 9
        val interGap = 12
        val startX = 68
        val digitTop = 35 // Directly beneath the thick bezel bar (y=24..34)!

        // Small "1.8.0" on the left margin (height ~ 38 px < 50% of main digits)
        if (includeLeftObis) {
            drawSevenSegmentMaskArgb(pixels, width, height, 6, 76, 16, 36, 4, 1, slant, digitMask('1', false))
            drawSevenSegmentMaskArgb(pixels, width, height, 24, 76, 16, 36, 4, 1, slant, digitMask('8', false))
            drawSevenSegmentMaskArgb(pixels, width, height, 44, 76, 16, 36, 4, 1, slant, digitMask('0', false))
        }

        // Main 6 large LCD digits
        var x = startX
        for (ch in digits) {
            drawSevenSegmentMaskArgb(
                pixels = pixels,
                width = width,
                height = height,
                x0 = x,
                y0 = digitTop,
                digitW = digitW,
                digitH = digitH,
                stroke = stroke,
                gap = 3,
                slant = slant,
                mask = digitMask(ch, hookedSeven),
            )
            x += digitW + interGap
        }

        // Trailing small "kWh" block on the right (height ~ 40 px, bottom aligned) + "L1" top right
        if (includeRightUnit) {
            fillRectArgb(pixels, width, height, x + 4, digitTop + 48, x + 12, digitTop + digitH, 25)
            fillRectArgb(pixels, width, height, x + 16, digitTop + 56, x + 36, digitTop + digitH, 25)
            fillRectArgb(pixels, width, height, x + 40, digitTop + 48, x + 52, digitTop + digitH, 25)
            // Small "L1" marker at top right
            fillRectArgb(pixels, width, height, x + 20, digitTop + 2, x + 34, digitTop + 28, 25)
        }

        return pixels
    }

    private fun digitMask(ch: Char, hookedSeven: Boolean): Int = when (ch) {
        '0' -> SEG_A or SEG_B or SEG_C or SEG_D or SEG_E or SEG_F
        '1' -> SEG_B or SEG_C
        '2' -> SEG_A or SEG_B or SEG_G or SEG_E or SEG_D
        '3' -> SEG_A or SEG_B or SEG_G or SEG_C or SEG_D
        '4' -> SEG_F or SEG_G or SEG_B or SEG_C
        '5' -> SEG_A or SEG_F or SEG_G or SEG_C or SEG_D
        '6' -> SEG_A or SEG_F or SEG_G or SEG_E or SEG_C or SEG_D
        '7' -> if (hookedSeven) (SEG_A or SEG_F or SEG_B or SEG_C) else (SEG_A or SEG_B or SEG_C)
        '8' -> SEG_A or SEG_B or SEG_C or SEG_D or SEG_E or SEG_F or SEG_G
        '9' -> SEG_A or SEG_F or SEG_B or SEG_G or SEG_C or SEG_D
        else -> 0
    }

    private fun drawSevenSegmentMaskBinary(
        binary: IntArray,
        width: Int,
        height: Int,
        x0: Int,
        y0: Int,
        digitW: Int,
        digitH: Int,
        stroke: Int,
        gap: Int,
        slant: Float,
        mask: Int,
    ) {
        drawSevenSegmentMaskGeneric(x0, y0, digitW, digitH, stroke, gap, slant, mask) { px, py ->
            if (px in 0 until width && py in 0 until height) {
                binary[py * width + px] = 1
            }
        }
    }

    private fun drawSevenSegmentMaskArgb(
        pixels: IntArray,
        width: Int,
        height: Int,
        x0: Int,
        y0: Int,
        digitW: Int,
        digitH: Int,
        stroke: Int,
        gap: Int,
        slant: Float,
        mask: Int,
    ) {
        drawSevenSegmentMaskGeneric(x0, y0, digitW, digitH, stroke, gap, slant, mask) { px, py ->
            if (px in 0 until width && py in 0 until height) {
                val idx = py * width + px
                val bg = pixels[idx] and 0xFF
                pixels[idx] = grayArgb((bg - 115).coerceAtLeast(18))
            }
        }
    }

    private fun drawSevenSegmentMaskGeneric(
        x0: Int,
        y0: Int,
        digitW: Int,
        digitH: Int,
        stroke: Int,
        gap: Int,
        slant: Float,
        mask: Int,
        plot: (Int, Int) -> Unit,
    ) {
        val halfGap = (gap + 1) / 2
        val midY = digitH / 2
        val halfH = digitH * 0.5f

        fun fillSlantedLocal(l: Int, t: Int, r: Int, b: Int) {
            for (ly in t until b) {
                val shearX = ((halfH - ly) * slant).roundToInt()
                val py = y0 + ly
                for (lx in l until r) {
                    plot(x0 + lx + shearX, py)
                }
            }
        }

        val hInset = if (gap == 0) 0 else stroke + halfGap
        val vTopInset = if (gap == 0) 0 else stroke + halfGap
        val vMidInset = if (gap == 0) 0 else stroke / 2 + halfGap

        if ((mask and SEG_A) != 0) fillSlantedLocal(hInset, 0, digitW - hInset, stroke)
        if ((mask and SEG_G) != 0) fillSlantedLocal(hInset, midY - stroke / 2, digitW - hInset, midY + (stroke + 1) / 2)
        if ((mask and SEG_D) != 0) fillSlantedLocal(hInset, digitH - stroke, digitW - hInset, digitH)
        if ((mask and SEG_F) != 0) fillSlantedLocal(0, vTopInset, stroke, midY - vMidInset)
        if ((mask and SEG_B) != 0) fillSlantedLocal(digitW - stroke, vTopInset, digitW, midY - vMidInset)
        if ((mask and SEG_E) != 0) fillSlantedLocal(0, midY + vMidInset, stroke, digitH - vTopInset)
        if ((mask and SEG_C) != 0) fillSlantedLocal(digitW - stroke, midY + vMidInset, digitW, digitH - vTopInset)
    }

    private fun fillRectArgb(
        pixels: IntArray,
        width: Int,
        height: Int,
        l: Int,
        t: Int,
        r: Int,
        b: Int,
        luma: Int,
    ) {
        val argb = grayArgb(luma)
        for (y in t.coerceIn(0, height) until b.coerceIn(0, height)) {
            val row = y * width
            for (x in l.coerceIn(0, width) until r.coerceIn(0, width)) {
                pixels[row + x] = argb
            }
        }
    }

    private fun grayArgb(luma: Int): Int {
        val g = luma.coerceIn(0, 255)
        return (0xFF shl 24) or (g shl 16) or (g shl 8) or g
    }

    companion object {
        private const val SEG_A: Int = 1 shl 0
        private const val SEG_B: Int = 1 shl 1
        private const val SEG_C: Int = 1 shl 2
        private const val SEG_D: Int = 1 shl 3
        private const val SEG_E: Int = 1 shl 4
        private const val SEG_F: Int = 1 shl 5
        private const val SEG_G: Int = 1 shl 6
    }
}
