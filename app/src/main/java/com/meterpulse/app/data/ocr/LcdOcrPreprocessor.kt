package com.meterpulse.app.data.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.meterpulse.app.domain.ocr.IntCropRect
import com.meterpulse.app.domain.ocr.OcrPassKind
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Morphological gap-closing strength for 7-segment LCD preprocessing.
 *
 * - [MILD]: 5×5 dark dilation + 3×3 cross erosion — bridges ~4–5 px segment gaps while keeping
 *   inter-digit spacing wide.
 * - [STRONG]: 7×7 dark dilation + 3×3 cross erosion with slightly more sensitive adaptive offset —
 *   bridges wider ~6–8 px LCD gaps and faint segments under heavy bezel shadow.
 */
enum class LcdPreprocessProfile(
    val dilationRadius: Int,
    val relativePercent: Int,
    val minDelta: Int,
    val passKind: OcrPassKind,
) {
    MILD(
        dilationRadius = 2,
        relativePercent = 10,
        minDelta = 10,
        passKind = OcrPassKind.LCD_MILD,
    ),
    STRONG(
        dilationRadius = 3,
        relativePercent = 9,
        minDelta = 10,
        passKind = OcrPassKind.LCD_STRONG,
    ),
    ;

    fun alternate(): LcdPreprocessProfile = if (this == MILD) STRONG else MILD
}

/**
 * Pure pixel-buffer result from [LcdOcrPreprocessor.preprocessPixels], usable directly inside
 * JVM unit tests without Android [Bitmap] mocking.
 *
 * - [pixels]: ARGB black-on-white image of size `[width] × [height]` including white quiet-zone padding.
 * - [binaryPixels]: Cleaned foreground mask (`1` = black digit ink, `0` = white background) of size
 *   `[contentWidth] × [contentHeight]` with bezel bars and speckles removed, ready for
 *   [com.meterpulse.app.domain.ocr.SevenSegmentDecoder].
 */
class ProcessedLcdPixelBuffer(
    val pixels: IntArray,
    val width: Int,
    val height: Int,
    val contentLeft: Int,
    val contentTop: Int,
    val contentWidth: Int,
    val contentHeight: Int,
    val binaryPixels: IntArray,
    val segmentationBinaryPixels: IntArray = binaryPixels,
)

/**
 * Android [Bitmap] output from [LcdOcrPreprocessor.preprocess] with exact content bounds inside
 * the white quiet-zone border and cleaned [binaryPixels] (`[contentWidth] × [contentHeight]`).
 */
class ProcessedLcdBitmap(
    val bitmap: Bitmap,
    val contentLeft: Int,
    val contentTop: Int,
    val contentWidth: Int,
    val contentHeight: Int,
    val binaryPixels: IntArray,
    val segmentationBinaryPixels: IntArray = binaryPixels,
)

/**
 * Zero-dependency, resolution-independent preprocessor tailored for reflective 7-segment LCD
 * utility meters (e.g. Iskra eHZ / mME displays):
 *
 * 1. Aspect-preserving bilinear scale to a fixed target height ([TARGET_HEIGHT_PX] = `160 px`) so
 *    adaptive windows and dilation kernels behave identically from 1× to 4× camera zoom.
 * 2. Edge-clamping of the outer 5 % top/bottom bezel margin when bezel contrast is present,
 *    followed by light 3×3 separable smoothing to suppress sensor grain.
 * 3. Integral-image local adaptive thresholding (`33×33` box mean) to remove upper bezel shadow
 *    gradients and convert gray-on-gray LCD segments to crisp black-on-white.
 * 4. Isolated-pixel despeckling, horizontal bezel-bar severing (breaks continuous metallic bezel
 *    lines that physically touch top digit edges before dilation), and pre-dilation 8-connected
 *    component filtering (pure `IntArray`).
 * 5. Separable dark dilation + 3×3 cross closing to fuse fine white inter-segment gaps into solid
 *    digits, followed by a second post-dilation 8-connected component cleanup pass that strips wide
 *    frame bars, border-touching artifacts, and tiny speckles (`height < 14 %`).
 * 6. Pure white quiet-zone padding so digits never clip against the image boundary.
 */
object LcdOcrPreprocessor {

    const val TARGET_HEIGHT_PX: Int = 160
    const val MIN_TARGET_WIDTH_PX: Int = 32
    const val MAX_TARGET_WIDTH_PX: Int = 960
    const val QUIET_ZONE_PX: Int = 16
    const val ADAPTIVE_WINDOW_RADIUS: Int = 16

    private const val BORDER_MARGIN_RATIO: Float = 0.05f
    private const val HORIZONTAL_BAR_GAP_BRIDGE_PX: Int = 2
    private const val MIN_PRE_DILATION_AREA_RATIO: Float = 0.000625f // ~16 px at 160 px height
    private const val MIN_POST_DILATION_AREA_RATIO: Float = 0.0019f  // ~49 px at 160 px height
    private const val POST_MIN_HEIGHT_RATIO: Float = 0.14f
    private const val MAX_COMPONENT_WIDTH_RATIO: Float = 0.25f
    private const val MAX_COMPONENT_ASPECT_RATIO: Float = 2.0f
    private const val BEZEL_BAR_MIN_HEIGHT_RATIO: Float = 0.42f
    private const val BEZEL_BAR_MIN_WIDTH_RATIO: Float = 0.18f
    private const val BEZEL_WHISKER_DEPTH_RATIO: Float = 0.025f // ~4 px at 160 px height

    private const val BLACK_ARGB: Int = 0xFF000000.toInt()
    private const val WHITE_ARGB: Int = 0xFFFFFFFF.toInt()
    private const val DEBUG_BOX_GREEN_ARGB: Int = 0xFF16A34A.toInt()

    fun preprocess(
        source: Bitmap,
        profile: LcdPreprocessProfile = LcdPreprocessProfile.MILD,
    ): ProcessedLcdBitmap {
        val srcW = source.width
        val srcH = source.height
        val srcPixels = IntArray(srcW * srcH)
        source.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)

        val buffer = preprocessPixels(
            sourcePixels = srcPixels,
            srcWidth = srcW,
            srcHeight = srcH,
            profile = profile,
        )

        val outBitmap = Bitmap.createBitmap(
            buffer.pixels,
            buffer.width,
            buffer.height,
            Bitmap.Config.ARGB_8888,
        )

        return ProcessedLcdBitmap(
            bitmap = outBitmap,
            contentLeft = buffer.contentLeft,
            contentTop = buffer.contentTop,
            contentWidth = buffer.contentWidth,
            contentHeight = buffer.contentHeight,
            binaryPixels = buffer.binaryPixels,
            segmentationBinaryPixels = buffer.segmentationBinaryPixels,
        )
    }

    /**
     * Produces a compact independent copy of [processed] for the optional live diagnostic overlay.
     * When [digitBoxes] (in inner-ROI `0..contentWidth × 0..contentHeight` coordinates) are supplied,
     * crisp green rectangles are drawn around each recognized 7-segment digit.
     * Ownership transfers to the UI so the analyzer can safely recycle [processed.bitmap].
     */
    fun createDebugPreviewCopy(
        processed: ProcessedLcdBitmap,
        digitBoxes: List<IntCropRect> = emptyList(),
        maxWidth: Int = 360,
    ): Bitmap {
        val src = processed.bitmap
        val srcW = src.width.coerceAtLeast(1)
        val srcH = src.height.coerceAtLeast(1)

        val previewBitmap = if (srcW <= maxWidth) {
            src.copy(Bitmap.Config.RGB_565, true)
        } else {
            val scaledH = ((srcH.toFloat() * maxWidth) / srcW.toFloat()).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(src, maxWidth, scaledH, true)
            if (scaled === src) {
                src.copy(Bitmap.Config.RGB_565, true)
            } else {
                val compact = scaled.copy(Bitmap.Config.RGB_565, true)
                scaled.recycle()
                compact
            }
        }

        if (digitBoxes.isNotEmpty()) {
            val scaleX = previewBitmap.width.toFloat() / srcW.toFloat()
            val scaleY = previewBitmap.height.toFloat() / srcH.toFloat()
            val canvas = Canvas(previewBitmap)
            val paint = Paint().apply {
                color = DEBUG_BOX_GREEN_ARGB
                style = Paint.Style.STROKE
                strokeWidth = 2f
                isAntiAlias = false
            }
            val maxX = (previewBitmap.width - 1).coerceAtLeast(1).toFloat()
            val maxY = (previewBitmap.height - 1).coerceAtLeast(1).toFloat()
            for (box in digitBoxes) {
                val l = ((processed.contentLeft + box.left) * scaleX).coerceIn(0f, maxX)
                val t = ((processed.contentTop + box.top) * scaleY).coerceIn(0f, maxY)
                val r = ((processed.contentLeft + box.right) * scaleX).coerceIn(l + 1f, previewBitmap.width.toFloat())
                val b = ((processed.contentTop + box.bottom) * scaleY).coerceIn(t + 1f, previewBitmap.height.toFloat())
                canvas.drawRect(l, t, r, b, paint)
            }
        }

        return previewBitmap
    }

    /**
     * Pure-Kotlin pixel pipeline operating on ARGB `IntArray` buffers (directly testable on JVM).
     */
    fun preprocessPixels(
        sourcePixels: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        profile: LcdPreprocessProfile = LcdPreprocessProfile.MILD,
    ): ProcessedLcdPixelBuffer {
        if (srcWidth <= 0 || srcHeight <= 0 || sourcePixels.size < srcWidth * srcHeight) {
            val fallbackW = MIN_TARGET_WIDTH_PX + QUIET_ZONE_PX * 2
            val fallbackH = TARGET_HEIGHT_PX + QUIET_ZONE_PX * 2
            return ProcessedLcdPixelBuffer(
                pixels = IntArray(fallbackW * fallbackH) { WHITE_ARGB },
                width = fallbackW,
                height = fallbackH,
                contentLeft = QUIET_ZONE_PX,
                contentTop = QUIET_ZONE_PX,
                contentWidth = MIN_TARGET_WIDTH_PX,
                contentHeight = TARGET_HEIGHT_PX,
                binaryPixels = IntArray(MIN_TARGET_WIDTH_PX * TARGET_HEIGHT_PX),
            )
        }

        val targetH = TARGET_HEIGHT_PX
        val targetW = ((srcWidth.toFloat() * targetH) / srcHeight.toFloat())
            .roundToInt()
            .coerceIn(MIN_TARGET_WIDTH_PX, MAX_TARGET_WIDTH_PX)

        // 1. Bilinear rescale + BT.601 grayscale luma extraction in one pass.
        val gray = resizeToGrayscale(sourcePixels, srcWidth, srcHeight, targetW, targetH)

        // 2. Clamp outer 5 % top/bottom bezel strips when housing/bezel edge contrast is detected
        //    so raw bezel edges never pollute the local adaptive window while preserving ROI geometry.
        clampVerticalBezelMargins(gray, targetW, targetH)

        // 3. Separable [1, 2, 1] / 4 smoothing to suppress sensor grain before adaptive thresholding.
        val smoothed = smooth3x3(gray, targetW, targetH)

        // 4. Integral-image local adaptive thresholding (eliminates bezel shadow gradients).
        val binary = adaptiveThresholdIntegral(
            luma = smoothed,
            width = targetW,
            height = targetH,
            radius = ADAPTIVE_WINDOW_RADIUS,
            relativePercent = profile.relativePercent,
            minDelta = profile.minDelta,
        )

        // 5. Despeckle isolated 1-2 px background dots before bezel & CC cleanup.
        val despeckled = despeckleIsolatedDark(binary, targetW, targetH)

        // 6. Pre-dilation bezel severing & Connected-Components cleanup:
        //    - First sever long horizontal bezel bars that can physically touch top digit edges.
        //    - Then strip wide frame bars, wide border-touching blobs, and tiny dust speckles
        //      while preserving individual disconnected 7-segment horizontal bars (a, g, d).
        val bezelSevered = stripHorizontalBezelBars(despeckled, targetW, targetH)
        val preCleaned = removeNonDigitComponents(
            mask = bezelSevered,
            width = targetW,
            height = targetH,
            isPostDilation = false,
        )

        // 7. Separable dark dilation (closes 7-segment gaps) + gentle 3×3 cross closing erosion
        //    (keeps bridged segment corners solid while preserving crisp separation between digits).
        val dilated = dilateBoxSeparable(
            mask = preCleaned,
            width = targetW,
            height = targetH,
            radiusX = profile.dilationRadius,
            radiusY = profile.dilationRadius,
        )
        val closed = erodeCross3x3(dilated, targetW, targetH)

        // 8. Post-dilation Connected-Components cleanup:
        //    - Strip wide frame bars, wide border-touching artifacts, and speckles while keeping
        //      full-height fused "<digit>kWh" blobs intact for SevenSegmentDecoder's right-split.
        val cleaned = removeNonDigitComponents(
            mask = closed,
            width = targetW,
            height = targetH,
            isPostDilation = true,
        )

        // 8b. Anisotropic closing for SevenSegmentDecoder segmentation: caps horizontal dilation
        //     at radiusX <= 2 while preserving full vertical radiusY, preventing STRONG's 3 px
        //     horizontal growth from bridging the gap between the rightmost digit ('6') and 'kWh'
        //     while still bridging internal 3–4 px 7-segment corner gaps cleanly.
        val segRadiusX = min(profile.dilationRadius, 2)
        val segCleaned = if (segRadiusX == profile.dilationRadius) {
            cleaned
        } else {
            val segDilated = dilateBoxSeparable(
                mask = preCleaned,
                width = targetW,
                height = targetH,
                radiusX = segRadiusX,
                radiusY = profile.dilationRadius,
            )
            val segClosed = erodeCross3x3(segDilated, targetW, targetH)
            removeNonDigitComponents(
                mask = segClosed,
                width = targetW,
                height = targetH,
                isPostDilation = true,
            )
        }

        // 9. Render cleaned binary mask into pure black-on-white ARGB buffer with quiet-zone padding
        //    and expose both binaryPixels (full closing) and segmentationBinaryPixels (low-horiz).
        val outW = targetW + QUIET_ZONE_PX * 2
        val outH = targetH + QUIET_ZONE_PX * 2
        val outPixels = IntArray(outW * outH) { WHITE_ARGB }
        val binaryPixels = IntArray(targetW * targetH)
        val segmentationBinaryPixels = IntArray(targetW * targetH)

        for (y in 0 until targetH) {
            val srcRowOffset = y * targetW
            val dstRowOffset = (y + QUIET_ZONE_PX) * outW + QUIET_ZONE_PX
            for (x in 0 until targetW) {
                val srcIdx = srcRowOffset + x
                if (cleaned[srcIdx].toInt() != 0) {
                    outPixels[dstRowOffset + x] = BLACK_ARGB
                    binaryPixels[srcIdx] = 1
                }
                if (segCleaned[srcIdx].toInt() != 0) {
                    segmentationBinaryPixels[srcIdx] = 1
                }
            }
        }

        return ProcessedLcdPixelBuffer(
            pixels = outPixels,
            width = outW,
            height = outH,
            contentLeft = QUIET_ZONE_PX,
            contentTop = QUIET_ZONE_PX,
            contentWidth = targetW,
            contentHeight = targetH,
            binaryPixels = binaryPixels,
            segmentationBinaryPixels = segmentationBinaryPixels,
        )
    }

    /**
     * Flattens the outer 5 % top/bottom edge strips strictly when an actual dark bezel band
     * (uniformly darker than the interior LCD across the strip width) sits along the outer ROI
     * boundary. Clean bezel-free LCDs (even at 4× zoom where digits approach the ROI edge) remain
     * untouched so top segments (`a`) are never clipped.
     */
    private fun clampVerticalBezelMargins(luma: IntArray, width: Int, height: Int) {
        val marginY = (height * BORDER_MARGIN_RATIO).roundToInt().coerceAtLeast(2)
        if (height <= marginY * 4) return

        val innerMean = averageBandLuma(luma, width, marginY * 3, height - marginY * 3)
        val topHasBezel = isBezelEdgeBand(luma, width, 0, marginY, innerMean)
        val bottomHasBezel = isBezelEdgeBand(luma, width, height - marginY, height, innerMean)

        if (topHasBezel) {
            val refRowOffset = marginY * width
            for (y in 0 until marginY) {
                val dstRow = y * width
                for (x in 0 until width) {
                    luma[dstRow + x] = luma[refRowOffset + x]
                }
            }
        }
        if (bottomHasBezel) {
            val refRowOffset = (height - 1 - marginY) * width
            for (y in (height - marginY) until height) {
                val dstRow = y * width
                for (x in 0 until width) {
                    luma[dstRow + x] = luma[refRowOffset + x]
                }
            }
        }
    }

    private fun isBezelEdgeBand(
        luma: IntArray,
        width: Int,
        yStart: Int,
        yEnd: Int,
        innerMean: Int,
    ): Boolean {
        if (yEnd <= yStart || width <= 0) return false
        var sum = 0L
        var darkPixels = 0
        var total = 0
        val darkCutoff = innerMean - 15
        for (y in yStart until yEnd) {
            val row = y * width
            for (x in 0 until width) {
                val v = luma[row + x]
                sum += v
                if (v < darkCutoff) darkPixels++
                total++
            }
        }
        if (total == 0) return false
        val bandMean = (sum / total).toInt()
        // Only treat the outer 5 % strip as a housing/bezel edge when it is broadly dark across
        // most of the strip width (never triggered by isolated digit tops on a clean LCD).
        return bandMean < innerMean - 18 || darkPixels * 100 >= total * 55
    }

    private fun averageBandLuma(luma: IntArray, width: Int, yStart: Int, yEnd: Int): Int {
        if (yEnd <= yStart || width <= 0) return 128
        var sum = 0L
        var count = 0L
        for (y in yStart until yEnd) {
            val row = y * width
            for (x in 0 until width) {
                sum += luma[row + x]
                count++
            }
        }
        return if (count > 0L) (sum / count).toInt() else 128
    }

    /**
     * Severs continuous horizontal bezel/frame bars before morphological dilation so an upper or
     * lower LCD bezel line sitting 0–3 px above the digits cannot fuse all digits into one blob.
     *
     * Guardrails:
     * - Strictly proportional thresholds (zero hardcoded `y` pixel coordinates).
     * - Requires wide continuous horizontal runs (`>= max(42 % of height, 18 % of width)`), which
     *   exceeds any single 7-segment horizontal bar (`a`, `g`, `d`) even at 4× camera zoom.
     * - Clean bezel-free LCDs (where no wide bezel bar is confirmed) are returned 100 % unmodified.
     */
    private fun stripHorizontalBezelBars(
        mask: ByteArray,
        width: Int,
        height: Int,
    ): ByteArray {
        val minBarRunLen = max(
            (height * BEZEL_BAR_MIN_HEIGHT_RATIO).roundToInt(),
            (width * BEZEL_BAR_MIN_WIDTH_RATIO).roundToInt(),
        ).coerceAtLeast(24)
        if (minBarRunLen >= width) return mask.copyOf()

        val upperZoneLimit = (height * 0.34f).roundToInt()
        val lowerZoneStart = (height * 0.72f).roundToInt()
        val topBezelBottom = IntArray(width) { -1 }
        val bottomBezelTop = IntArray(width) { height }
        val bridgedRow = ByteArray(width)
        val detectedBarMask = ByteArray(width * height)
        var anyWideBarDetected = false

        // Pass A (detection only): identify genuine wide horizontal bar runs without modifying mask.
        for (y in 0 until height) {
            val rowOffset = y * width
            val inBezelZone = y < upperZoneLimit || y >= lowerZoneStart

            for (x in 0 until width) {
                var dark = mask[rowOffset + x].toInt() != 0
                if (!dark && inBezelZone) {
                    if (y > 0 && mask[(y - 1) * width + x].toInt() != 0 &&
                        y + 1 < height && mask[(y + 1) * width + x].toInt() != 0
                    ) {
                        dark = true
                    }
                }
                if (!dark) {
                    var hasLeft = false
                    var hasRight = false
                    var d = 1
                    while (d <= HORIZONTAL_BAR_GAP_BRIDGE_PX) {
                        val lx = x - d
                        val rx = x + d
                        if (lx >= 0 && (mask[rowOffset + lx].toInt() != 0 ||
                                (inBezelZone && y > 0 && mask[(y - 1) * width + lx].toInt() != 0 &&
                                    y + 1 < height && mask[(y + 1) * width + lx].toInt() != 0))
                        ) {
                            hasLeft = true
                        }
                        if (rx < width && (mask[rowOffset + rx].toInt() != 0 ||
                                (inBezelZone && y > 0 && mask[(y - 1) * width + rx].toInt() != 0 &&
                                    y + 1 < height && mask[(y + 1) * width + rx].toInt() != 0))
                        ) {
                            hasRight = true
                        }
                        d++
                    }
                    dark = hasLeft && hasRight
                }
                bridgedRow[x] = if (dark) 1 else 0
            }

            var x = 0
            while (x < width) {
                if (bridgedRow[x].toInt() == 0) {
                    x++
                    continue
                }
                val startX = x
                while (x < width && bridgedRow[x].toInt() != 0) {
                    x++
                }
                val runLen = x - startX
                if (runLen >= minBarRunLen) {
                    anyWideBarDetected = true
                    for (rx in startX until x) {
                        detectedBarMask[rowOffset + rx] = 1
                        if (y < upperZoneLimit && y > topBezelBottom[rx]) {
                            topBezelBottom[rx] = y
                        } else if (y >= lowerZoneStart && y < bottomBezelTop[rx]) {
                            bottomBezelTop[rx] = y
                        }
                    }
                }
            }
        }

        // Clean LCD fast-path: if no wide bezel/frame bar was found, return mask 100 % intact.
        if (!anyWideBarDetected) return mask.copyOf()

        val out = mask.copyOf()
        for (i in out.indices) {
            if (detectedBarMask[i].toInt() != 0) {
                out[i] = 0
            }
        }

        // Fit robust straight bezel ceiling/floor lines so tilted bezel lips and glare-interrupted
        // bezel stubs are stripped uniformly without cutting into digit segments below.
        val minBezelCoverageCols = (width * 0.25f).roundToInt()
        val whiskerDepth = (height * BEZEL_WHISKER_DEPTH_RATIO).roundToInt().coerceAtLeast(2)
        val supportSpan = whiskerDepth

        val upperLine = fitBezelBoundaryLine(
            perColumnY = topBezelBottom,
            width = width,
            isValid = { it >= 0 },
            minCols = minBezelCoverageCols,
        )
        if (upperLine != null) {
            val (slope, intercept) = upperLine
            for (x in 0 until width) {
                val fittedY = (slope * x + intercept).roundToInt().coerceIn(0, upperZoneLimit)
                val clearLimit = max(fittedY, topBezelBottom[x]).coerceIn(0, upperZoneLimit)
                for (y in 0..clearLimit) {
                    out[y * width + x] = 0
                }
                // Trim thin (<= 2.5 % of height) unsupported horizontal bezel whiskers right along
                // the bezel edge (pure white directly beneath them), while keeping solid digit bars
                // (`a`, `b`, `f`) that continue downward into the LCD area intact.
                val supportStart = (clearLimit + whiskerDepth + 1).coerceAtMost(height - 1)
                val supportEnd = (supportStart + supportSpan).coerceAtMost(height - 1)
                var hasInkBelow = false
                for (sy in supportStart..supportEnd) {
                    if (out[sy * width + x].toInt() != 0) {
                        hasInkBelow = true
                        break
                    }
                }
                if (!hasInkBelow) {
                    val whiskerEnd = (clearLimit + whiskerDepth).coerceAtMost(height - 1)
                    for (wy in (clearLimit + 1)..whiskerEnd) {
                        out[wy * width + x] = 0
                    }
                }
            }
        }

        val lowerLine = fitBezelBoundaryLine(
            perColumnY = bottomBezelTop,
            width = width,
            isValid = { it < height },
            minCols = minBezelCoverageCols,
        )
        if (lowerLine != null) {
            val (slope, intercept) = lowerLine
            for (x in 0 until width) {
                val fittedY = (slope * x + intercept).roundToInt().coerceIn(lowerZoneStart, height - 1)
                val clearStart = min(fittedY, bottomBezelTop[x]).coerceIn(lowerZoneStart, height - 1)
                for (y in clearStart until height) {
                    out[y * width + x] = 0
                }
                val supportEnd = (clearStart - whiskerDepth - 1).coerceAtLeast(0)
                val supportStart = (supportEnd - supportSpan).coerceAtLeast(0)
                var hasInkAbove = false
                for (sy in supportStart..supportEnd) {
                    if (out[sy * width + x].toInt() != 0) {
                        hasInkAbove = true
                        break
                    }
                }
                if (!hasInkAbove) {
                    val whiskerStart = (clearStart - whiskerDepth).coerceAtLeast(0)
                    for (wy in whiskerStart until clearStart) {
                        out[wy * width + x] = 0
                    }
                }
            }
        }

        return out
    }

    /**
     * Robust two-half median line fit (`y = slope * x + intercept`) for a slightly tilted bezel bar.
     * Clamps slope to `|slope| <= 0.12` (~7°) so noise cannot skew the fitted boundary.
     */
    private fun fitBezelBoundaryLine(
        perColumnY: IntArray,
        width: Int,
        isValid: (Int) -> Boolean,
        minCols: Int,
    ): Pair<Float, Float>? {
        val midX = width / 2
        val leftXs = IntArray(midX)
        val leftYs = IntArray(midX)
        var leftCount = 0
        val rightXs = IntArray(width - midX)
        val rightYs = IntArray(width - midX)
        var rightCount = 0

        for (x in 0 until width) {
            val y = perColumnY[x]
            if (!isValid(y)) continue
            if (x < midX) {
                leftXs[leftCount] = x
                leftYs[leftCount] = y
                leftCount++
            } else {
                rightXs[rightCount] = x
                rightYs[rightCount] = y
                rightCount++
            }
        }

        val totalCount = leftCount + rightCount
        if (totalCount < minCols) return null

        val minHalfSamples = (width * 0.02f).roundToInt().coerceAtLeast(4)
        if (leftCount < minHalfSamples || rightCount < minHalfSamples) {
            val allYs = IntArray(totalCount)
            var k = 0
            for (i in 0 until leftCount) allYs[k++] = leftYs[i]
            for (i in 0 until rightCount) allYs[k++] = rightYs[i]
            allYs.sort()
            return 0f to allYs[totalCount / 2].toFloat()
        }

        leftYs.sort(0, leftCount)
        rightYs.sort(0, rightCount)
        val yLeft = leftYs[leftCount / 2].toFloat()
        val yRight = rightYs[rightCount / 2].toFloat()
        val xLeft = leftXs[leftCount / 2].toFloat()
        val xRight = rightXs[rightCount / 2].toFloat()
        val dx = (xRight - xLeft).coerceAtLeast(1f)
        val slope = ((yRight - yLeft) / dx).coerceIn(-0.12f, 0.12f)
        val intercept = yLeft - slope * xLeft
        return slope to intercept
    }

    /**
     * Pure-`IntArray` 8-connected components filter that removes bezel bars, border-touching
     * artifacts, and tiny speckles while preserving genuine 7-segment digits.
     */
    private fun removeNonDigitComponents(
        mask: ByteArray,
        width: Int,
        height: Int,
        isPostDilation: Boolean,
    ): ByteArray {
        val total = width * height
        if (total <= 0) return mask.copyOf()

        val labels = IntArray(total)
        val queue = IntArray(total)
        val out = mask.copyOf()

        // Guard against narrow single-digit synthetic crops while strictly enforcing 25 % ROI width
        // on all standard horizontal meter windows (aspect ratio >= ~2.6).
        val maxAllowedWidth = max(
            (width * MAX_COMPONENT_WIDTH_RATIO).roundToInt(),
            (height * 0.65f).roundToInt(),
        )
        val minPostHeight = (height * POST_MIN_HEIGHT_RATIO).roundToInt().coerceAtLeast(6)
        val minPreArea = (height * height * MIN_PRE_DILATION_AREA_RATIO).roundToInt().coerceAtLeast(8)
        val minPostArea = (height * height * MIN_POST_DILATION_AREA_RATIO).roundToInt().coerceAtLeast(24)
        val borderWidePreThreshold = (width * 0.12f).roundToInt().coerceAtLeast(16)
        val borderWidePostThreshold = (width * 0.10f).roundToInt().coerceAtLeast(14)
        val preFlatWidthThreshold = (height * 0.45f).roundToInt().coerceAtLeast(24)

        var nextLabel = 0
        for (startIdx in 0 until total) {
            if (mask[startIdx].toInt() == 0 || labels[startIdx] != 0) continue

            nextLabel++
            val label = nextLabel
            var head = 0
            var tail = 0
            queue[tail++] = startIdx
            labels[startIdx] = label

            val startX = startIdx % width
            val startY = startIdx / width
            var minX = startX
            var maxX = startX
            var minY = startY
            var maxY = startY
            var area = 0

            while (head < tail) {
                val idx = queue[head++]
                area++
                val cx = idx % width
                val cy = idx / width
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy

                val yMinN = if (cy > 0) cy - 1 else 0
                val yMaxN = if (cy < height - 1) cy + 1 else height - 1
                val xMinN = if (cx > 0) cx - 1 else 0
                val xMaxN = if (cx < width - 1) cx + 1 else width - 1

                for (ny in yMinN..yMaxN) {
                    val rowOff = ny * width
                    for (nx in xMinN..xMaxN) {
                        val nIdx = rowOff + nx
                        if (mask[nIdx].toInt() != 0 && labels[nIdx] == 0) {
                            labels[nIdx] = label
                            queue[tail++] = nIdx
                        }
                    }
                }
            }

            val compW = maxX - minX + 1
            val compH = maxY - minY + 1
            val aspect = compW.toFloat() / compH.coerceAtLeast(1).toFloat()
            val touchesVerticalBorder = minY <= 1 || maxY >= height - 2

            val shouldRemove = if (isPostDilation) {
                val inOuterHorizontalMargin = minX <= (width * 0.15f).roundToInt() ||
                    maxX >= (width * 0.85f).roundToInt()
                // Preserve non-border full-height fused "<digit>kWh" blobs up to 38 % width and
                // aspect <= 2.0 so SevenSegmentDecoder's geometric right-split safety net can cleanly
                // separate the rightmost digit from the unit while bezel bars are still stripped.
                val isFusedDigitUnitCandidate = !touchesVerticalBorder &&
                    compH >= (height * 0.34f).roundToInt() &&
                    aspect <= MAX_COMPONENT_ASPECT_RATIO &&
                    compW <= (width * 0.38f).roundToInt()
                val isWideBar = (compW > maxAllowedWidth && !isFusedDigitUnitCandidate) ||
                    aspect > MAX_COMPONENT_ASPECT_RATIO
                val isBorderWideArtifact = touchesVerticalBorder &&
                    (compW > borderWidePostThreshold || aspect > 1.35f)
                val isThinVerticalBezelLine = compH >= (height * 0.72f).roundToInt() &&
                    compW <= (width * 0.04f).roundToInt().coerceAtLeast(6) &&
                    (aspect < 0.12f || touchesVerticalBorder || inOuterHorizontalMargin)
                val isEdgeVerticalBezelBar = compH >= (height * 0.64f).roundToInt() &&
                    aspect < 0.20f &&
                    (touchesVerticalBorder || minX <= (width * 0.12f).roundToInt() || maxX >= (width * 0.88f).roundToInt())
                val isTinyNoise = compH < minPostHeight || area < minPostArea
                isWideBar || isBorderWideArtifact || isThinVerticalBezelLine || isEdgeVerticalBezelBar || isTinyNoise
            } else {
                // Before dilation, individual 7-segment horizontal bars (a, g, d) have small height
                // (~7–10 %) and aspect ~2.2..3.2, so only strip unmistakable wide bars, border-edge
                // bezel shards, and tiny pixel dust.
                val isWideBar = compW > maxAllowedWidth
                val isWideFlatBezel = compW > preFlatWidthThreshold && aspect > MAX_COMPONENT_ASPECT_RATIO
                val isBorderWideArtifact = touchesVerticalBorder &&
                    (compW > borderWidePreThreshold || aspect > 1.8f)
                val isTinyDust = area < minPreArea
                isWideBar || isWideFlatBezel || isBorderWideArtifact || isTinyDust
            }

            if (shouldRemove) {
                for (i in 0 until tail) {
                    out[queue[i]] = 0
                }
            }
        }

        return out
    }

    private fun resizeToGrayscale(
        srcPixels: IntArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
    ): IntArray {
        val out = IntArray(dstW * dstH)
        if (srcW == dstW && srcH == dstH) {
            for (i in out.indices) {
                out[i] = argbToLuma(srcPixels[i])
            }
            return out
        }

        // Precompute source luma once for fast bilinear lookups.
        val srcLuma = IntArray(srcW * srcH)
        for (i in srcLuma.indices) {
            srcLuma[i] = argbToLuma(srcPixels[i])
        }

        val scaleX = srcW.toFloat() / dstW.toFloat()
        val scaleY = srcH.toFloat() / dstH.toFloat()
        val maxSrcX = srcW - 1
        val maxSrcY = srcH - 1

        for (y in 0 until dstH) {
            val fy = ((y + 0.5f) * scaleY - 0.5f).coerceIn(0f, maxSrcY.toFloat())
            val y0 = fy.toInt()
            val y1 = min(y0 + 1, maxSrcY)
            val wy = fy - y0
            val invWy = 1f - wy
            val row0 = y0 * srcW
            val row1 = y1 * srcW
            val dstRow = y * dstW

            for (x in 0 until dstW) {
                val fx = ((x + 0.5f) * scaleX - 0.5f).coerceIn(0f, maxSrcX.toFloat())
                val x0 = fx.toInt()
                val x1 = min(x0 + 1, maxSrcX)
                val wx = fx - x0
                val invWx = 1f - wx

                val top = srcLuma[row0 + x0] * invWx + srcLuma[row0 + x1] * wx
                val bottom = srcLuma[row1 + x0] * invWx + srcLuma[row1 + x1] * wx
                out[dstRow + x] = (top * invWy + bottom * wy).roundToInt().coerceIn(0, 255)
            }
        }
        return out
    }

    private fun argbToLuma(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (77 * r + 150 * g + 29 * b) ushr 8
    }

    private fun smooth3x3(src: IntArray, width: Int, height: Int): IntArray {
        val temp = IntArray(width * height)
        val out = IntArray(width * height)
        val lastX = width - 1
        val lastY = height - 1

        // Horizontal pass: [1, 2, 1] / 4
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val xm1 = if (x > 0) x - 1 else 0
                val xp1 = if (x < lastX) x + 1 else lastX
                temp[row + x] = (src[row + xm1] + (src[row + x] shl 1) + src[row + xp1] + 2) ushr 2
            }
        }

        // Vertical pass: [1, 2, 1] / 4
        for (y in 0 until height) {
            val ym1 = (if (y > 0) y - 1 else 0) * width
            val y0 = y * width
            val yp1 = (if (y < lastY) y + 1 else lastY) * width
            for (x in 0 until width) {
                out[y0 + x] = (temp[ym1 + x] + (temp[y0 + x] shl 1) + temp[yp1 + x] + 2) ushr 2
            }
        }
        return out
    }

    private fun adaptiveThresholdIntegral(
        luma: IntArray,
        width: Int,
        height: Int,
        radius: Int,
        relativePercent: Int,
        minDelta: Int,
    ): ByteArray {
        // Replicate edge pixels across a `radius` border so one-sided window skew at the top bezel
        // shadow gradient cannot manufacture false dark border bars.
        val padW = width + radius * 2
        val padH = height + radius * 2
        val stride = padW + 1
        val integral = IntArray(stride * (padH + 1))
        val lastX = width - 1
        val lastY = height - 1

        for (py in 0 until padH) {
            val srcY = (py - radius).coerceIn(0, lastY)
            val srcRow = srcY * width
            val intRow = (py + 1) * stride
            val prevIntRow = py * stride
            var rowSum = 0
            for (px in 0 until padW) {
                val srcX = (px - radius).coerceIn(0, lastX)
                rowSum += luma[srcRow + srcX]
                integral[intRow + px + 1] = integral[prevIntRow + px + 1] + rowSum
            }
        }

        val mask = ByteArray(width * height)
        val windowSize = radius * 2 + 1
        val area = windowSize * windowSize

        for (y in 0 until height) {
            val rowTop = y * stride
            val rowBottom = (y + windowSize) * stride
            val dstRow = y * width

            for (x in 0 until width) {
                val sum = integral[rowBottom + x + windowSize] -
                    integral[rowTop + x + windowSize] -
                    integral[rowBottom + x] +
                    integral[rowTop + x]
                val localMean = sum / area
                val delta = max(minDelta, (localMean * relativePercent) / 100)
                if (luma[dstRow + x] <= localMean - delta) {
                    mask[dstRow + x] = 1
                }
            }
        }
        return mask
    }

    private fun despeckleIsolatedDark(mask: ByteArray, width: Int, height: Int): ByteArray {
        if (width < 3 || height < 3) return mask.copyOf()
        val out = mask.copyOf()
        for (y in 1 until height - 1) {
            val rowPrev = (y - 1) * width
            val row = y * width
            val rowNext = (y + 1) * width
            for (x in 1 until width - 1) {
                val idx = row + x
                if (mask[idx].toInt() == 0) continue
                val neighbors =
                    mask[rowPrev + x - 1].toInt() + mask[rowPrev + x].toInt() + mask[rowPrev + x + 1].toInt() +
                        mask[row + x - 1].toInt() + mask[row + x + 1].toInt() +
                        mask[rowNext + x - 1].toInt() + mask[rowNext + x].toInt() + mask[rowNext + x + 1].toInt()
                if (neighbors < 3) {
                    out[idx] = 0
                }
            }
        }
        return out
    }

    /**
     * Exact O(W·H) separable box dark dilation with independent horizontal/vertical radii.
     */
    private fun dilateBoxSeparable(
        mask: ByteArray,
        width: Int,
        height: Int,
        radiusX: Int,
        radiusY: Int,
    ): ByteArray {
        if (radiusX <= 0 && radiusY <= 0) return mask.copyOf()
        val horiz = if (radiusX <= 0) mask.copyOf() else ByteArray(width * height)
        val out = if (radiusY <= 0) horiz else ByteArray(width * height)

        // Horizontal 1D dilation
        if (radiusX > 0) {
            for (y in 0 until height) {
                val row = y * width
                var count = 0
                val initEnd = min(width - 1, radiusX)
                for (i in 0..initEnd) {
                    count += mask[row + i].toInt()
                }
                for (x in 0 until width) {
                    if (count > 0) horiz[row + x] = 1
                    val leaving = x - radiusX
                    if (leaving >= 0) count -= mask[row + leaving].toInt()
                    val entering = x + radiusX + 1
                    if (entering < width) count += mask[row + entering].toInt()
                }
            }
        }

        // Vertical 1D dilation
        if (radiusY > 0) {
            for (x in 0 until width) {
                var count = 0
                val initEnd = min(height - 1, radiusY)
                for (i in 0..initEnd) {
                    count += horiz[i * width + x].toInt()
                }
                for (y in 0 until height) {
                    if (count > 0) out[y * width + x] = 1
                    val leaving = y - radiusY
                    if (leaving >= 0) count -= horiz[leaving * width + x].toInt()
                    val entering = y + radiusY + 1
                    if (entering < height) count += horiz[entering * width + x].toInt()
                }
            }
        }
        return out
    }

    /**
     * Gentle 3×3 cross erosion (`center` + 4 cardinal neighbors) to preserve bridged segment corners
     * while trimming 1 px from outer digit contours so adjacent digits stay cleanly separated.
     */
    private fun erodeCross3x3(mask: ByteArray, width: Int, height: Int): ByteArray {
        if (width < 3 || height < 3) return mask.copyOf()
        val out = ByteArray(width * height)
        for (y in 1 until height - 1) {
            val rowPrev = (y - 1) * width
            val row = y * width
            val rowNext = (y + 1) * width
            for (x in 1 until width - 1) {
                val idx = row + x
                if (mask[idx].toInt() != 0 &&
                    mask[row + x - 1].toInt() != 0 &&
                    mask[row + x + 1].toInt() != 0 &&
                    mask[rowPrev + x].toInt() != 0 &&
                    mask[rowNext + x].toInt() != 0
                ) {
                    out[idx] = 1
                }
            }
        }
        return out
    }
}
