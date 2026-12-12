package com.meterpulse.app.data.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LcdOcrPreprocessorTest {

    @Test
    fun `closes 7-segment gaps and strips upper bezel shadow into separate connected digits`() {
        val width = 420
        val height = 160
        val pixels = renderSyntheticTwoDigitSevenSegmentLcd(
            width = width,
            height = height,
            segmentGapPx = 4,
            interDigitGapPx = 22,
            includeUpperShadowGradient = true,
        )

        val result = LcdOcrPreprocessor.preprocessPixels(
            sourcePixels = pixels,
            srcWidth = width,
            srcHeight = height,
            profile = LcdPreprocessProfile.MILD,
        )

        assertEquals(LcdOcrPreprocessor.TARGET_HEIGHT_PX, result.contentHeight)
        assertEquals(width, result.contentWidth)
        assertEquals(width + LcdOcrPreprocessor.QUIET_ZONE_PX * 2, result.width)
        assertEquals(height + LcdOcrPreprocessor.QUIET_ZONE_PX * 2, result.height)

        // Quiet-zone border must be pure white.
        assertEquals(WHITE, result.pixels[0])
        assertEquals(WHITE, result.pixels[result.width * result.height - 1])

        // Upper shadowed background (above digits, inside content area) must be clean white (shadow stripped).
        val shadowSampleY = result.contentTop + 8
        var darkInShadowMargin = 0
        for (x in result.contentLeft until result.contentLeft + result.contentWidth) {
            if (result.pixels[shadowSampleY * result.width + x] == BLACK) {
                darkInShadowMargin++
            }
        }
        assertEquals("Upper bezel shadow gradient leaked as dark pixels", 0, darkInShadowMargin)

        // Each 7-segment "8" digit starts with 7 disconnected bar segments; after MILD closing,
        // each digit must fuse into 1 single connected dark component while remaining separated from its neighbor.
        val components = countConnectedDarkComponents(result.pixels, result.width, result.height)
        assertEquals("Expected exactly 2 fused digit components (one per 7-segment digit)", 2, components.size)

        // Both digits must span from the top shadowed bar all the way to the bottom lit bar.
        for (comp in components) {
            assertTrue("Top segment under shadow should survive (minY=${comp.minY})", comp.minY <= result.contentTop + 34)
            assertTrue("Bottom segment should survive (maxY=${comp.maxY})", comp.maxY >= result.contentTop + 120)
            assertTrue("Component area should represent a full digit (${comp.area})", comp.area >= 900)
        }
    }

    @Test
    fun `scales resolution-independently across 1x, 2x, and 4x input heights`() {
        val heights = listOf(80, 160, 320)

        for (srcH in heights) {
            val srcW = (srcH * 2.625f).toInt()
            val gapPx = (srcH / 40).coerceAtLeast(2)
            val interDigitGap = (srcH * 24) / 160

            val pixels = renderSyntheticTwoDigitSevenSegmentLcd(
                width = srcW,
                height = srcH,
                segmentGapPx = gapPx,
                interDigitGapPx = interDigitGap,
                includeUpperShadowGradient = true,
            )

            val result = LcdOcrPreprocessor.preprocessPixels(
                sourcePixels = pixels,
                srcWidth = srcW,
                srcHeight = srcH,
                profile = LcdPreprocessProfile.MILD,
            )

            assertEquals("Output content height must normalize to 160px (srcH=$srcH)", 160, result.contentHeight)
            val components = countConnectedDarkComponents(result.pixels, result.width, result.height)
            assertEquals("Expected 2 connected digit components for srcH=$srcH", 2, components.size)
        }
    }

    @Test
    fun `strong profile bridges wider 6px 7-segment gaps while keeping adjacent digits distinct`() {
        val width = 420
        val height = 160
        val pixels = renderSyntheticTwoDigitSevenSegmentLcd(
            width = width,
            height = height,
            segmentGapPx = 6,
            interDigitGapPx = 28,
            includeUpperShadowGradient = true,
        )

        val result = LcdOcrPreprocessor.preprocessPixels(
            sourcePixels = pixels,
            srcWidth = width,
            srcHeight = height,
            profile = LcdPreprocessProfile.STRONG,
        )

        val components = countConnectedDarkComponents(result.pixels, result.width, result.height)
        assertEquals("STRONG profile must bridge 6px segment gaps into 2 distinct digits", 2, components.size)
    }

    @Test
    fun `strips continuous upper bezel bar touching digits and removes tiny speckles`() {
        val width = 420
        val height = 160
        val pixels = renderSyntheticTwoDigitSevenSegmentLcd(
            width = width,
            height = height,
            segmentGapPx = 4,
            interDigitGapPx = 22,
            includeUpperShadowGradient = true,
        )

        // Overlay a thick continuous dark bezel bar across the top directly touching the digit tops (y=28).
        for (y in 20..28) {
            val row = y * width
            for (x in 12 until width - 12) {
                pixels[row + x] = grayArgb(24)
            }
        }
        // Scatter small noise speckles along the bottom margin.
        for (sx in 40 until width - 40 step 35) {
            for (dy in 0..4) {
                for (dx in 0..4) {
                    pixels[(height - 14 + dy) * width + sx + dx] = grayArgb(30)
                }
            }
        }

        val result = LcdOcrPreprocessor.preprocessPixels(
            sourcePixels = pixels,
            srcWidth = width,
            srcHeight = height,
            profile = LcdPreprocessProfile.MILD,
        )

        val components = countConnectedDarkComponents(result.pixels, result.width, result.height)
        assertEquals("Bezel bar and speckles must be stripped, leaving only the 2 digits", 2, components.size)
        for (comp in components) {
            assertTrue("No digit component may merge into a wide bezel bar (w=${comp.maxX - comp.minX})", (comp.maxX - comp.minX) < 90)
        }
    }

    @Test
    fun `strips thin near-full-height vertical LCD housing edge bars on left and right margins`() {
        val width = 460
        val height = 160
        val pixels = renderSyntheticTwoDigitSevenSegmentLcd(
            width = width,
            height = height,
            segmentGapPx = 4,
            interDigitGapPx = 22,
            includeUpperShadowGradient = false,
        )

        // Draw a thin vertical black bezel line on the far right (~82% height, 4 px wide — Iskra style)
        // and a vertical edge bezel bar on the far left touching the bottom (~72% height, 10 px wide — QUNDIS style).
        for (y in 12..144) {
            for (x in (width - 18)..(width - 15)) {
                pixels[y * width + x] = grayArgb(20)
            }
        }
        for (y in 44 until height) {
            for (x in 12..21) {
                pixels[y * width + x] = grayArgb(20)
            }
        }

        val result = LcdOcrPreprocessor.preprocessPixels(
            sourcePixels = pixels,
            srcWidth = width,
            srcHeight = height,
            profile = LcdPreprocessProfile.MILD,
        )

        val components = countConnectedDarkComponents(result.pixels, result.width, result.height)
        assertEquals("Both vertical LCD bezel edges must be stripped, leaving only the 2 digits", 2, components.size)
    }

    @Test
    fun `handles empty or degenerate input safely without throwing`() {
        val result = LcdOcrPreprocessor.preprocessPixels(
            sourcePixels = IntArray(0),
            srcWidth = 0,
            srcHeight = 0,
        )
        assertTrue(result.width > 0 && result.height > 0)
        assertTrue(result.pixels.all { it == WHITE })
    }

    /**
     * Synthesizes a realistic reflective gray-on-gray LCD image containing two 7-segment "8" digits
     * with explicit white gaps between all 7 bars plus a dark bezel shadow gradient across the top 35%.
     */
    private fun renderSyntheticTwoDigitSevenSegmentLcd(
        width: Int,
        height: Int,
        segmentGapPx: Int,
        interDigitGapPx: Int,
        includeUpperShadowGradient: Boolean,
    ): IntArray {
        val pixels = IntArray(width * height)
        val shadowBandPx = (height * 0.36f).toInt().coerceAtLeast(1)

        // Base reflective LCD background + upper bezel shadow gradient.
        for (y in 0 until height) {
            val shadowDrop = if (includeUpperShadowGradient && y < shadowBandPx) {
                ((shadowBandPx - y) * 72) / shadowBandPx
            } else {
                0
            }
            val bgLuma = (176 - shadowDrop).coerceIn(50, 220)
            val argb = grayArgb(bgLuma)
            val row = y * width
            for (x in 0 until width) {
                pixels[row + x] = argb
            }
        }

        // Draw two 7-segment "8" digits centered horizontally, spanning y = 18%..82% of height.
        val digitTop = (height * 0.18f).toInt()
        val digitBottom = (height * 0.82f).toInt()
        val digitH = digitBottom - digitTop
        val digitW = (digitH * 0.58f).toInt().coerceAtLeast(24)
        val stroke = (digitH * 0.11f).toInt().coerceAtLeast(4)

        val totalDigitsW = digitW * 2 + interDigitGapPx
        val startX = (width - totalDigitsW) / 2

        drawSevenSegmentEight(
            pixels = pixels,
            width = width,
            height = height,
            x0 = startX,
            y0 = digitTop,
            digitW = digitW,
            digitH = digitH,
            stroke = stroke,
            gap = segmentGapPx,
        )
        drawSevenSegmentEight(
            pixels = pixels,
            width = width,
            height = height,
            x0 = startX + digitW + interDigitGapPx,
            y0 = digitTop,
            digitW = digitW,
            digitH = digitH,
            stroke = stroke,
            gap = segmentGapPx,
        )

        return pixels
    }

    private fun drawSevenSegmentEight(
        pixels: IntArray,
        width: Int,
        height: Int,
        x0: Int,
        y0: Int,
        digitW: Int,
        digitH: Int,
        stroke: Int,
        gap: Int,
    ) {
        val halfGap = (gap + 1) / 2
        val midY = y0 + digitH / 2

        // Darken relative to local LCD background (realistic reflective LCD contrast ~65 luma drop).
        fun fillSegment(left: Int, top: Int, right: Int, bottom: Int) {
            val l = left.coerceIn(0, width)
            val r = right.coerceIn(0, width)
            val t = top.coerceIn(0, height)
            val b = bottom.coerceIn(0, height)
            for (y in t until b) {
                val row = y * width
                for (x in l until r) {
                    val bg = pixels[row + x] and 0xFF
                    val segLuma = (bg - 68).coerceAtLeast(18)
                    pixels[row + x] = grayArgb(segLuma)
                }
            }
        }

        // Top horizontal bar (a)
        fillSegment(x0 + stroke + halfGap, y0, x0 + digitW - stroke - halfGap, y0 + stroke)
        // Middle horizontal bar (g)
        fillSegment(x0 + stroke + halfGap, midY - stroke / 2, x0 + digitW - stroke - halfGap, midY + (stroke + 1) / 2)
        // Bottom horizontal bar (d)
        fillSegment(x0 + stroke + halfGap, y0 + digitH - stroke, x0 + digitW - stroke - halfGap, y0 + digitH)

        // Upper-left vertical bar (f)
        fillSegment(x0, y0 + stroke + halfGap, x0 + stroke, midY - stroke / 2 - halfGap)
        // Upper-right vertical bar (b)
        fillSegment(x0 + digitW - stroke, y0 + stroke + halfGap, x0 + digitW, midY - stroke / 2 - halfGap)
        // Lower-left vertical bar (e)
        fillSegment(x0, midY + (stroke + 1) / 2 + halfGap, x0 + stroke, y0 + digitH - stroke - halfGap)
        // Lower-right vertical bar (c)
        fillSegment(x0 + digitW - stroke, midY + (stroke + 1) / 2 + halfGap, x0 + digitW, y0 + digitH - stroke - halfGap)
    }

    private data class ComponentBounds(
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int,
        val area: Int,
    )

    private fun countConnectedDarkComponents(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): List<ComponentBounds> {
        val visited = BooleanArray(width * height)
        val queueX = IntArray(width * height)
        val queueY = IntArray(width * height)
        val components = mutableListOf<ComponentBounds>()

        for (y in 0 until height) {
            for (x in 0 until width) {
                val startIdx = y * width + x
                if (visited[startIdx] || pixels[startIdx] != BLACK) continue

                var head = 0
                var tail = 0
                queueX[tail] = x
                queueY[tail] = y
                tail++
                visited[startIdx] = true

                var minX = x
                var maxX = x
                var minY = y
                var maxY = y
                var area = 0

                while (head < tail) {
                    val cx = queueX[head]
                    val cy = queueY[head]
                    head++
                    area++
                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    for (dy in -1..1) {
                        val ny = cy + dy
                        if (ny !in 0 until height) continue
                        val rowOffset = ny * width
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val nx = cx + dx
                            if (nx !in 0 until width) continue
                            val nIdx = rowOffset + nx
                            if (!visited[nIdx] && pixels[nIdx] == BLACK) {
                                visited[nIdx] = true
                                queueX[tail] = nx
                                queueY[tail] = ny
                                tail++
                            }
                        }
                    }
                }
                components.add(ComponentBounds(minX, minY, maxX, maxY, area))
            }
        }
        return components
    }

    private fun grayArgb(luma: Int): Int {
        val g = luma.coerceIn(0, 255)
        return (0xFF shl 24) or (g shl 16) or (g shl 8) or g
    }

    companion object {
        private const val BLACK: Int = 0xFF000000.toInt()
        private const val WHITE: Int = 0xFFFFFFFF.toInt()
    }
}
