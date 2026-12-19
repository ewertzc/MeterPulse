package com.meterpulse.app.domain.ocr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Single recognized 7-segment digit with its pixel bounds in inner-ROI binary space and
 * normalized bounds (`0f..1f`) for downstream parser & debug overlay rendering.
 */
data class DecodedSevenSegmentDigit(
    val digit: Char,
    val confidence: Float,
    val pixelBounds: IntCropRect,
    val normalizedBounds: NormalizedRect,
)

/**
 * Structured output from [SevenSegmentDecoder.decode].
 */
data class SevenSegmentDecodeResult(
    val text: String,
    val digits: List<DecodedSevenSegmentDigit>,
    val overallBounds: NormalizedRect,
    val averageConfidence: Float,
    val appliedSlant: Float,
)

/**
 * 100 % pure-Kotlin 7-segment LCD digit decoder (zero `android.*` / `androidx.*` imports).
 *
 * Operates directly on the cleaned binary foreground buffer produced by `LcdOcrPreprocessor`:
 * 1. Extracts 8-connected components (`IntArray`-only BFS) and merges vertically aligned,
 *    slant-consistent X-overlapping fragments (e.g., split `b` + `c` halves of a slanted `1`).
 * 2. Isolates the dominant height- and baseline-consistent horizontal digit row (`28 %..92 %` of
 *    ROI height), separating the main register digits (`007412`, `000000`) from smaller OBIS
 *    annotations (`1.8.0`), trailing units (`kWh`), and status markers (`L1 L2`).
 * 3. Evaluates row-shared italic slant compensation (`0°..10°`): narrow vertically filled boxes
 *    (`width / height < 0.34`) decode directly as `'1'`; normal boxes sample the 7 canonical
 *    segment zones (`a..g`) plus both interior holes on a deskewed `28×48` raster, matching
 *    standard and European/German templates (including hooked `'7'` = `a,f,b,c`, `'6'` without
 *    `a`, `'9'` without `d`) with a strict-margin soft-scoring fallback.
 */
object SevenSegmentDecoder {

    private const val SEG_A: Int = 1 shl 0 // top
    private const val SEG_B: Int = 1 shl 1 // upper-right
    private const val SEG_C: Int = 1 shl 2 // lower-right
    private const val SEG_D: Int = 1 shl 3 // bottom
    private const val SEG_E: Int = 1 shl 4 // lower-left
    private const val SEG_F: Int = 1 shl 5 // upper-left
    private const val SEG_G: Int = 1 shl 6 // middle

    private data class DigitTemplate(
        val digit: Char,
        val mask: Int,
    )

    private val templates: List<DigitTemplate> = listOf(
        DigitTemplate('0', SEG_A or SEG_B or SEG_C or SEG_D or SEG_E or SEG_F),
        DigitTemplate('1', SEG_B or SEG_C),
        DigitTemplate('2', SEG_A or SEG_B or SEG_G or SEG_E or SEG_D),
        DigitTemplate('3', SEG_A or SEG_B or SEG_G or SEG_C or SEG_D),
        DigitTemplate('4', SEG_F or SEG_G or SEG_B or SEG_C),
        DigitTemplate('5', SEG_A or SEG_F or SEG_G or SEG_C or SEG_D),
        DigitTemplate('6', SEG_A or SEG_F or SEG_G or SEG_E or SEG_C or SEG_D),
        DigitTemplate('6', SEG_F or SEG_G or SEG_E or SEG_C or SEG_D),
        DigitTemplate('7', SEG_A or SEG_B or SEG_C),
        DigitTemplate('7', SEG_A or SEG_F or SEG_B or SEG_C), // European / German hooked 7 (Iskra / EMH)
        DigitTemplate('8', SEG_A or SEG_B or SEG_C or SEG_D or SEG_E or SEG_F or SEG_G),
        DigitTemplate('9', SEG_A or SEG_F or SEG_B or SEG_G or SEG_C or SEG_D),
        DigitTemplate('9', SEG_A or SEG_F or SEG_B or SEG_G or SEG_C),
    )

    private val exactMaskToDigit: Map<Int, Char> = templates.associate { it.mask to it.digit }

    // Row-shared italic slant tangents: ~0°, ~2.9°, ~5.7°, ~8.5°.
    private val candidateSlants: FloatArray = floatArrayOf(0.00f, 0.05f, 0.10f, 0.15f)
    private const val LOCAL_SLANT_TOLERANCE: Float = 0.03f

    private const val GRID_W: Int = 28
    private const val GRID_H: Int = 48

    private const val MIN_RAW_COMP_HEIGHT_RATIO: Float = 0.14f
    private const val MIN_DIGIT_HEIGHT_RATIO: Float = 0.28f
    private const val MAX_DIGIT_HEIGHT_RATIO: Float = 0.92f
    private const val MAX_VERTICAL_MERGE_GAP_RATIO: Float = 0.12f
    private const val MAX_STANDARD_MERGE_GAP_OF_COMBINED_H: Float = 0.17f
    private const val MAX_NARROW_ONE_MERGE_GAP_OF_COMBINED_H: Float = 0.21f
    private const val NARROW_ONE_RAW_ASPECT: Float = 0.34f
    private const val NARROW_ONE_DESKEWED_ASPECT: Float = 0.29f
    private const val MAX_DIGIT_ASPECT: Float = 0.92f
    private const val MIN_DIGIT_ASPECT: Float = 0.10f
    private const val MAX_HOLE_DENSITY: Float = 0.45f
    private const val SEGMENT_ON_THRESHOLD: Float = 0.46f
    private const val EXACT_MIN_SCORE: Float = 0.72f
    private const val EXACT_MIN_MARGIN: Float = 0.06f
    private const val SOFT_MIN_SCORE: Float = 0.78f
    private const val SOFT_MIN_MARGIN: Float = 0.10f

    private class ComponentGroup(
        var minX: Int,
        var minY: Int,
        var maxX: Int,
        var maxY: Int,
        var area: Int,
        var labelIds: IntArray,
    ) {
        val width: Int get() = maxX - minX + 1
        val height: Int get() = maxY - minY + 1
        val centerX: Float get() = (minX + maxX) * 0.5f
        val centerY: Float get() = (minY + maxY) * 0.5f
    }

    private data class DigitClassification(
        val digit: Char,
        val confidence: Float,
    )

    /**
     * Decodes the dominant 7-segment digit sequence from [binaryPixels] (`width × height`).
     *
     * Accepts either binary values (`1` = dark ink, `0` = white background) or standard ARGB
     * black-on-white buffers. Returns `null` if no consistent digit row of at least [minDigits]
     * confident digits is found.
     */
    fun decode(
        binaryPixels: IntArray,
        width: Int,
        height: Int,
        minDigits: Int = 1,
    ): SevenSegmentDecodeResult? {
        if (width < 12 || height < 20 || binaryPixels.size < width * height) return null

        val total = width * height
        val labels = IntArray(total)
        val queue = IntArray(total)
        val wideRightCandidates = mutableListOf<ComponentGroup>()
        val rawComponents = extractComponents(binaryPixels, width, height, labels, queue, wideRightCandidates)
        if (rawComponents.isEmpty()) return null

        // Merge vertically stacked, slant-aligned X-overlapping fragments (e.g. split '1' or '0').
        val mergedGroups = mergeVerticalFragments(rawComponents, width, height)

        // Filter to digit-plausible height (28 %..92 % of ROI height) and aspect ratio.
        val minDigitH = (height * MIN_DIGIT_HEIGHT_RATIO).roundToInt().coerceAtLeast(6)
        val maxDigitH = (height * MAX_DIGIT_HEIGHT_RATIO).roundToInt()
        val digitCandidates = mutableListOf<ComponentGroup>()
        for (g in mergedGroups) {
            val h = g.height
            val w = g.width
            val aspect = w.toFloat() / h.coerceAtLeast(1).toFloat()
            val fill = g.area.toFloat() / (w * h).coerceAtLeast(1).toFloat()
            if (h in minDigitH..maxDigitH && fill >= 0.14f) {
                if (aspect in MIN_DIGIT_ASPECT..MAX_DIGIT_ASPECT) {
                    digitCandidates.add(g)
                } else if (aspect > MAX_DIGIT_ASPECT && aspect <= 2.4f) {
                    wideRightCandidates.add(g)
                }
            }
        }
        if (digitCandidates.size < minDigits) return null

        // Isolate candidate horizontal rows with consistent height & baseline, sorted best-first.
        val candidateRows = buildCandidateRows(digitCandidates, width, height, minDigits)
        if (candidateRows.isEmpty()) return null

        for (row in candidateRows) {
            // Geometric right-side split safety net: if a wide fused "<digit>kWh" blob sits right
            // next to >= 3 regular digits with upper-40 % ink concentrated in the left digit zone,
            // cleanly split the rightmost digit along the local vertical-projection valley.
            val splitRightDigit = if (row.size >= 3 && wideRightCandidates.isNotEmpty()) {
                tryExtractRightFusedDigit(
                    row = row,
                    wideCandidates = wideRightCandidates,
                    labels = labels,
                    width = width,
                )
            } else {
                null
            }
            if (splitRightDigit != null) {
                val extendedDecoded = decodeRowWithBestSlant(
                    row = row + splitRightDigit,
                    labels = labels,
                    width = width,
                    height = height,
                )
                if (extendedDecoded != null && extendedDecoded.digits.size == row.size + 1) {
                    return extendedDecoded
                }
            }

            val decoded = decodeRowWithBestSlant(
                row = row,
                labels = labels,
                width = width,
                height = height,
            )
            if (decoded != null && decoded.digits.size >= minDigits) {
                return decoded
            }
        }
        return null
    }

    private fun isForeground(pixel: Int): Boolean {
        if (pixel == 0) return false
        if (pixel == 1) return true
        val rgb = pixel and 0x00FFFFFF
        val r = (rgb ushr 16) and 0xFF
        val g = (rgb ushr 8) and 0xFF
        val b = rgb and 0xFF
        return (77 * r + 150 * g + 29 * b) < (128 shl 8)
    }

    private fun extractComponents(
        pixels: IntArray,
        width: Int,
        height: Int,
        labels: IntArray,
        queue: IntArray,
        wideCandidatesOut: MutableList<ComponentGroup>,
    ): MutableList<ComponentGroup> {
        val total = width * height
        val minRawH = (height * MIN_RAW_COMP_HEIGHT_RATIO).roundToInt().coerceAtLeast(4)
        val maxRawH = (height * 0.94f).roundToInt()
        val maxRawW = max((width * 0.28f).roundToInt(), (height * 0.78f).roundToInt())
        val maxWideRightW = max((width * 0.45f).roundToInt(), (height * 2.2f).roundToInt())
        val minWideH = (height * MIN_DIGIT_HEIGHT_RATIO).roundToInt().coerceAtLeast(6)
        val minCompArea = (height * height * 0.0008f).roundToInt().coerceAtLeast(12)

        val components = mutableListOf<ComponentGroup>()
        var nextLabel = 0

        for (startIdx in 0 until total) {
            if (labels[startIdx] != 0 || !isForeground(pixels[startIdx])) continue

            nextLabel++
            val label = nextLabel
            var head = 0
            var tail = 0
            queue[tail++] = startIdx
            labels[startIdx] = label

            val sx = startIdx % width
            val sy = startIdx / width
            var minX = sx
            var maxX = sx
            var minY = sy
            var maxY = sy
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

                val y0 = if (cy > 0) cy - 1 else 0
                val y1 = if (cy < height - 1) cy + 1 else height - 1
                val x0 = if (cx > 0) cx - 1 else 0
                val x1 = if (cx < width - 1) cx + 1 else width - 1

                for (ny in y0..y1) {
                    val rowOff = ny * width
                    for (nx in x0..x1) {
                        val nIdx = rowOff + nx
                        if (labels[nIdx] == 0 && isForeground(pixels[nIdx])) {
                            labels[nIdx] = label
                            queue[tail++] = nIdx
                        }
                    }
                }
            }

            val compW = maxX - minX + 1
            val compH = maxY - minY + 1
            val touchesHorizontalEdge = minX <= 1 || maxX >= width - 2
            val isBorderClippedVerticalEdge = touchesHorizontalEdge && compW.toFloat() < compH * 0.36f
            if (compH in minRawH..maxRawH && area >= minCompArea && !isBorderClippedVerticalEdge) {
                if (compW <= maxRawW) {
                    components.add(
                        ComponentGroup(
                            minX = minX,
                            minY = minY,
                            maxX = maxX,
                            maxY = maxY,
                            area = area,
                            labelIds = intArrayOf(label),
                        ),
                    )
                } else if (compH >= minWideH && compW <= maxWideRightW) {
                    wideCandidatesOut.add(
                        ComponentGroup(
                            minX = minX,
                            minY = minY,
                            maxX = maxX,
                            maxY = maxY,
                            area = area,
                            labelIds = intArrayOf(label),
                        ),
                    )
                }
            }
        }
        return components
    }

    /**
     * Merges vertically split 2-part (or 3-part) digits whose X intervals strongly overlap under
     * upright or ~7° slanted alignment, while refusing to bridge separate vertical rows (such as
     * `L1` above `kWh`).
     */
    private fun mergeVerticalFragments(
        raw: MutableList<ComponentGroup>,
        width: Int,
        height: Int,
    ): List<ComponentGroup> {
        if (raw.size <= 1) return raw

        val maxGapY = (height * MAX_VERTICAL_MERGE_GAP_RATIO).roundToInt().coerceAtLeast(4)
        val maxCombH = (height * MAX_DIGIT_HEIGHT_RATIO).roundToInt()
        val maxCombWGlobal = max((width * 0.26f).roundToInt(), (height * 0.74f).roundToInt())
        val fullDigitHThreshold = (height * 0.44f).roundToInt()

        val groups = raw.toMutableList()
        var mergedAny = true
        var pass = 0
        while (mergedAny && pass < 3) {
            mergedAny = false
            pass++
            groups.sortWith(compareBy<ComponentGroup> { it.minY }.thenBy { it.minX })

            var i = 0
            while (i < groups.size) {
                val a = groups[i]
                var bestJ = -1
                var bestOverlap = 0f

                for (j in (i + 1) until groups.size) {
                    val b = groups[j]
                    val upper = if (a.centerY <= b.centerY) a else b
                    val lower = if (a.centerY <= b.centerY) b else a

                    // Avoid fusing two distinct full-height stacked digits.
                    if (upper.height >= fullDigitHThreshold && lower.height >= fullDigitHThreshold) continue

                    val gapY = lower.minY - upper.maxY
                    val minOverlapAllow = -(min(upper.height, lower.height) * 0.45f).roundToInt()
                    if (gapY > maxGapY || gapY < minOverlapAllow) continue

                    val combMinY = min(upper.minY, lower.minY)
                    val combMaxY = max(upper.maxY, lower.maxY)
                    val combH = combMaxY - combMinY + 1
                    if (combH > maxCombH) continue

                    // Never fuse a separate annotation block (e.g. QUNDIS "M" below "3804" or "L1"
                    // above "kWh") onto an already full-height digit across a large gap. Only allow
                    // a thin horizontal detached segment bar (a or d) close to a full-height body.
                    val hasFullHeightMember = upper.height >= fullDigitHThreshold || lower.height >= fullDigitHThreshold
                    if (hasFullHeightMember) {
                        val smaller = if (upper.height < lower.height) upper else lower
                        val isDetachedHorizontalBar = smaller.width >= smaller.height &&
                            smaller.height <= (height * 0.14f).roundToInt().coerceAtLeast(10) &&
                            gapY <= (height * 0.06f).roundToInt().coerceAtLeast(6)
                        if (!isDetachedHorizontalBar) continue
                    }

                    val combMinX = min(upper.minX, lower.minX)
                    val combMaxX = max(upper.maxX, lower.maxX)
                    val combW = combMaxX - combMinX + 1
                    if (combW > maxCombWGlobal || combW > (combH * 0.88f).roundToInt()) continue

                    // Symmetric narrow vertical '1' stroke pairs (b + c without middle bar g) have
                    // a slightly larger gap relative to their shorter combined height (~18–20 %);
                    // standard digit halves (0, 7, 8) cap at 17 % of combined height, which cleanly
                    // excludes separate stacked annotations like "L1" above "kWh" (~20 %+).
                    val isSymmetricNarrowOnePair = combW <= (combH * NARROW_ONE_RAW_ASPECT).roundToInt() &&
                        upper.width <= (combH * 0.28f).roundToInt() &&
                        lower.width <= (combH * 0.28f).roundToInt() &&
                        min(upper.width, lower.width).toFloat() / max(upper.width, lower.width).coerceAtLeast(1) >= 0.65f &&
                        min(upper.height, lower.height).toFloat() / max(upper.height, lower.height).coerceAtLeast(1) >= 0.70f

                    val maxGapFraction = if (isSymmetricNarrowOnePair) {
                        MAX_NARROW_ONE_MERGE_GAP_OF_COMBINED_H
                    } else {
                        MAX_STANDARD_MERGE_GAP_OF_COMBINED_H
                    }
                    val allowedGapY = min(maxGapY, (combH * maxGapFraction).roundToInt().coerceAtLeast(3))
                    if (gapY > allowedGapY) continue

                    val overlap = slantAwareHorizontalOverlap(upper, lower)
                    if (overlap >= 0.45f && overlap > bestOverlap) {
                        bestOverlap = overlap
                        bestJ = j
                    }
                }

                if (bestJ >= 0) {
                    val partner = groups.removeAt(bestJ)
                    a.minX = min(a.minX, partner.minX)
                    a.minY = min(a.minY, partner.minY)
                    a.maxX = max(a.maxX, partner.maxX)
                    a.maxY = max(a.maxY, partner.maxY)
                    a.area += partner.area
                    a.labelIds = a.labelIds + partner.labelIds
                    mergedAny = true
                } else {
                    i++
                }
            }
        }
        return groups
    }

    private fun slantAwareHorizontalOverlap(
        upper: ComponentGroup,
        lower: ComponentGroup,
    ): Float {
        val dy = (lower.centerY - upper.centerY).coerceAtLeast(0f)
        val minW = min(upper.width, lower.width).coerceAtLeast(1).toFloat()
        val maxW = max(upper.width, lower.width).coerceAtLeast(1).toFloat()

        var best = 0f
        for (slant in candidateSlants) {
            val shift = dy * slant
            val uMinX = upper.minX - shift
            val uMaxX = upper.maxX - shift
            val uCenterX = upper.centerX - shift

            val overlapPx = min(uMaxX, lower.maxX.toFloat()) - max(uMinX, lower.minX.toFloat()) + 1f
            val overlapRatio = overlapPx / minW
            val centerDiff = abs(uCenterX - lower.centerX)
            if (overlapRatio > best && centerDiff <= maxW * 0.58f) {
                best = overlapRatio
            }
        }
        return best
    }

    /**
     * Groups candidate digit boxes into height- and baseline-consistent horizontal rows, splits
     * widely separated clusters, and returns distinct candidate rows ordered by visual dominance
     * (digit count × height × horizontal centering).
     */
    private fun buildCandidateRows(
        candidates: List<ComponentGroup>,
        width: Int,
        height: Int,
        minDigits: Int,
    ): List<List<ComponentGroup>> {
        val sortedByHeight = candidates.indices.sortedByDescending { candidates[it].height }
        val seenClusterKeys = HashSet<String>()
        val scoredClusters = mutableListOf<Pair<Float, List<ComponentGroup>>>()

        for (seedIdx in sortedByHeight) {
            val seed = candidates[seedIdx]
            val seedH = seed.height.toFloat()

            // Collect height-consistent candidates that lie on the same horizontal band (tolerant of
            // slight phone roll up to ~5° via gentle linear baseline slope check). Narrow '1' digits
            // lack top/bottom bars (a, d) on rectangular LCD fonts (e.g. QUNDIS), so they can be
            // ~25–35 % shorter while remaining tightly centered on the main row's vertical centerline.
            val compatible = candidates.indices.filter { idx ->
                val c = candidates[idx]
                val cH = c.height.toFloat()
                val heightRatio = min(cH, seedH) / max(cH, seedH)
                val isNarrowCandidate = c.width.toFloat() / cH.coerceAtLeast(1f) < NARROW_ONE_RAW_ASPECT
                // Narrow '1' digits may be shorter than full digits (no a/d bars), NEVER much taller
                // (prevents tall vertical LCD housing edges from joining the main digit row).
                val isShorterNarrowOne = isNarrowCandidate && cH <= seedH * 1.08f
                val minHeightRatio = if (isShorterNarrowOne) 0.58f else 0.72f
                if (heightRatio < minHeightRatio) return@filter false

                val maxH = max(cH, seedH)
                val dx = abs(c.centerX - seed.centerX)
                val maxTiltShift = min(maxH * 0.30f, dx * 0.11f)
                val bottomDiff = abs(c.maxY - seed.maxY).toFloat()
                val centerDiff = abs(c.centerY - seed.centerY)
                if (isShorterNarrowOne) {
                    centerDiff <= maxH * 0.18f + maxTiltShift &&
                        bottomDiff <= maxH * 0.30f + maxTiltShift
                } else {
                    bottomDiff <= maxH * 0.22f + maxTiltShift &&
                        centerDiff <= maxH * 0.22f + maxTiltShift
                }
            }.sortedBy { candidates[it].centerX }

            if (compatible.size < minDigits) continue

            // Split into horizontally cohesive clusters (allows wider space before narrow '1' while
            // rejecting distant unrelated symbols).
            val clusters = mutableListOf<MutableList<Int>>()
            var current = mutableListOf(compatible.first())
            for (k in 1 until compatible.size) {
                val prev = candidates[compatible[k - 1]]
                val next = candidates[compatible[k]]
                val refPairH = ((prev.height + next.height) * 0.5f)
                val gapX = next.minX - prev.maxX
                val stepCenterDiff = abs(next.centerY - prev.centerY)
                if (gapX <= refPairH * 1.15f && stepCenterDiff <= refPairH * 0.22f) {
                    current.add(compatible[k])
                } else {
                    clusters.add(current)
                    current = mutableListOf(compatible[k])
                }
            }
            clusters.add(current)

            for (clusterIndices in clusters) {
                if (clusterIndices.size < minDigits) continue
                val key = clusterIndices.joinToString(",")
                if (!seenClusterKeys.add(key)) continue

                val members = clusterIndices.map { candidates[it] }
                val avgH = members.map { it.height }.average().toFloat()
                val avgCenterX = members.map { it.centerX }.average().toFloat() / width.toFloat()
                val avgCenterY = members.map { it.centerY }.average().toFloat() / height.toFloat()
                val centerBonus = (1.15f - abs(avgCenterX - 0.48f) * 0.4f - abs(avgCenterY - 0.52f) * 0.3f)
                    .coerceIn(0.7f, 1.2f)
                // Strongly favor taller, multi-digit main register rows over shorter units like "kWh".
                val score = members.size.toFloat() * avgH * avgH * centerBonus
                scoredClusters.add(score to members)
            }
        }

        return scoredClusters
            .sortedByDescending { it.first }
            .map { it.second }
    }

    /**
     * Geometric safety net for fused rightmost `<digit>kWh` blobs on Iskra/eHZ displays.
     *
     * Given a main row of >= 3 regular digits (known median width `W`, height `H`, and pitch `P`),
     * looks for a wide component (`width > 1.35 * W`) immediately to the right of the last digit
     * whose upper 40 % ink sits almost exclusively in the left digit width `~W` (because `kWh`
     * sits in the lower half of the row). Splits cleanly at the local vertical-projection minimum
     * near `minX + W` and returns the isolated left digit box for regular 7-segment classification.
     */
    private fun tryExtractRightFusedDigit(
        row: List<ComponentGroup>,
        wideCandidates: List<ComponentGroup>,
        labels: IntArray,
        width: Int,
    ): ComponentGroup? {
        if (row.size < 3 || wideCandidates.isEmpty()) return null

        val fullWidths = row
            .filter { it.width.toFloat() / it.height.coerceAtLeast(1).toFloat() >= NARROW_ONE_RAW_ASPECT }
            .map { it.width }
            .sorted()
            .ifEmpty { row.map { it.width }.sorted() }
        val medianW = fullWidths[fullWidths.size / 2].toFloat().coerceAtLeast(8f)

        val sortedHeights = row.map { it.height }.sorted()
        val medianH = sortedHeights[sortedHeights.size / 2].toFloat().coerceAtLeast(12f)
        val sortedTops = row.map { it.minY }.sorted()
        val rowTopY = sortedTops[sortedTops.size / 2]
        val sortedBottoms = row.map { it.maxY }.sorted()
        val rowBottomY = sortedBottoms[sortedBottoms.size / 2]

        val pitches = mutableListOf<Float>()
        for (k in 1 until row.size) {
            val step = row[k].centerX - row[k - 1].centerX
            if (step in (medianW * 0.65f)..(medianW * 2.2f)) {
                pitches.add(step)
            }
        }
        pitches.sort()
        val medianPitch = if (pitches.isNotEmpty()) pitches[pitches.size / 2] else medianW * 1.28f

        val lastDigit = row.last()
        val expectedGapMax = max((medianPitch - medianW * 0.45f), medianH * 0.78f).roundToInt()

        val candidate = wideCandidates
            .filter { wide ->
                val gapX = wide.minX - lastDigit.maxX
                val topDiff = abs(wide.minY - rowTopY)
                val bottomDiff = abs(wide.maxY - rowBottomY)
                wide.width > medianW * 1.35f &&
                    gapX >= -(medianW * 0.12f).roundToInt() &&
                    gapX <= expectedGapMax &&
                    topDiff <= (medianH * 0.26f).roundToInt() &&
                    bottomDiff <= (medianH * 0.26f).roundToInt()
            }
            .minByOrNull { abs((it.minX - lastDigit.maxX).toFloat()) }
            ?: return null

        // Verify upper ~40 % of the wide blob has ink concentrated in the left digit width (~W)
        // while the right side (above trailing "kWh") is predominantly empty.
        val upperEndY = (candidate.minY + (candidate.height * 0.40f).roundToInt().coerceAtLeast(4))
            .coerceAtMost(candidate.maxY)
        val leftZoneEndX = (candidate.minX + (medianW * 1.22f).roundToInt())
            .coerceAtMost(candidate.maxX - 1)
        var leftUpperInk = 0
        var rightUpperInk = 0
        for (y in candidate.minY..upperEndY) {
            val rowOff = y * width
            for (x in candidate.minX..candidate.maxX) {
                if (belongsToGroup(labels[rowOff + x], candidate.labelIds)) {
                    if (x <= leftZoneEndX) leftUpperInk++ else rightUpperInk++
                }
            }
        }
        val minExpectedUpperInk = (medianW * 0.6f).roundToInt().coerceAtLeast(8)
        if (leftUpperInk < minExpectedUpperInk) return null
        if (rightUpperInk > (leftUpperInk * 0.25f).roundToInt()) return null

        // Locate the cleanest vertical split column (projection minimum) near `candidate.minX + W`.
        val searchMinX = (candidate.minX + (medianW * 0.78f).roundToInt())
            .coerceIn(candidate.minX + 4, (candidate.maxX - 4).coerceAtLeast(candidate.minX + 4))
        val searchMaxX = (candidate.minX + (medianW * 1.24f).roundToInt())
            .coerceIn(searchMinX, (candidate.maxX - 4).coerceAtLeast(searchMinX))
        val targetX = candidate.minX + medianW.roundToInt()

        var bestSplitX = -1
        var bestColInk = Int.MAX_VALUE
        var bestDistToTarget = Int.MAX_VALUE
        for (x in searchMinX..searchMaxX) {
            var colInk = 0
            for (y in candidate.minY..candidate.maxY) {
                if (belongsToGroup(labels[y * width + x], candidate.labelIds)) {
                    colInk++
                }
            }
            val dist = abs(x - targetX)
            if (colInk < bestColInk || (colInk == bestColInk && dist < bestDistToTarget)) {
                bestColInk = colInk
                bestSplitX = x
                bestDistToTarget = dist
            }
        }
        if (bestSplitX < 0) return null
        if (bestColInk > (candidate.height * 0.38f).roundToInt()) return null

        // Compute tight bounding box for the split left digit region.
        var tMinX = Int.MAX_VALUE
        var tMaxX = Int.MIN_VALUE
        var tMinY = Int.MAX_VALUE
        var tMaxY = Int.MIN_VALUE
        var tArea = 0
        for (y in candidate.minY..candidate.maxY) {
            val rowOff = y * width
            for (x in candidate.minX..bestSplitX) {
                if (belongsToGroup(labels[rowOff + x], candidate.labelIds)) {
                    tArea++
                    if (x < tMinX) tMinX = x
                    if (x > tMaxX) tMaxX = x
                    if (y < tMinY) tMinY = y
                    if (y > tMaxY) tMaxY = y
                }
            }
        }
        if (tArea == 0 || tMaxX <= tMinX || tMaxY <= tMinY) return null

        val splitW = tMaxX - tMinX + 1
        val splitH = tMaxY - tMinY + 1
        val splitAspect = splitW.toFloat() / splitH.coerceAtLeast(1).toFloat()
        if (splitH < (medianH * 0.72f).roundToInt()) return null
        if (splitAspect !in MIN_DIGIT_ASPECT..MAX_DIGIT_ASPECT) return null

        return ComponentGroup(
            minX = tMinX,
            minY = tMinY,
            maxX = tMaxX,
            maxY = tMaxY,
            area = tArea,
            labelIds = candidate.labelIds,
        )
    }

    private fun decodeRowWithBestSlant(
        row: List<ComponentGroup>,
        labels: IntArray,
        width: Int,
        height: Int,
    ): SevenSegmentDecodeResult? {
        var bestResult: SevenSegmentDecodeResult? = null

        for (slant in candidateSlants) {
            val decodedDigits = ArrayList<DecodedSevenSegmentDigit>(row.size)
            var totalConf = 0f
            var allMatched = true

            for (group in row) {
                val classification = classifyGroupWithLocalSlantTolerance(
                    group = group,
                    rowSlant = slant,
                    labels = labels,
                    width = width,
                )
                if (classification == null) {
                    allMatched = false
                    break
                }
                val pixelBounds = IntCropRect(
                    left = group.minX,
                    top = group.minY,
                    right = group.maxX + 1,
                    bottom = group.maxY + 1,
                )
                val normBounds = toNormalizedRect(pixelBounds, width, height) ?: run {
                    allMatched = false
                    break
                }
                decodedDigits.add(
                    DecodedSevenSegmentDigit(
                        digit = classification.digit,
                        confidence = classification.confidence,
                        pixelBounds = pixelBounds,
                        normalizedBounds = normBounds,
                    ),
                )
                totalConf += classification.confidence
            }

            if (allMatched && decodedDigits.isNotEmpty()) {
                val avgConf = totalConf / decodedDigits.size.toFloat()
                val unionRect = IntCropRect(
                    left = decodedDigits.minOf { it.pixelBounds.left },
                    top = decodedDigits.minOf { it.pixelBounds.top },
                    right = decodedDigits.maxOf { it.pixelBounds.right },
                    bottom = decodedDigits.maxOf { it.pixelBounds.bottom },
                )
                val overallBounds = toNormalizedRect(unionRect, width, height) ?: continue
                val candidate = SevenSegmentDecodeResult(
                    text = buildString(decodedDigits.size) {
                        for (d in decodedDigits) append(d.digit)
                    },
                    digits = decodedDigits,
                    overallBounds = overallBounds,
                    averageConfidence = avgConf,
                    appliedSlant = slant,
                )
                if (bestResult == null || candidate.averageConfidence > bestResult.averageConfidence) {
                    bestResult = candidate
                }
            }
        }
        return bestResult
    }

    /**
     * Classifies [group] at the shared [rowSlant], falling back to `rowSlant ± 0.03` (~1.7°)
     * to absorb mild phone roll or lens perspective skew across wide 6-digit LCD displays.
     */
    private fun classifyGroupWithLocalSlantTolerance(
        group: ComponentGroup,
        rowSlant: Float,
        labels: IntArray,
        width: Int,
    ): DigitClassification? {
        classifyGroup(group, rowSlant, labels, width)?.let { return it }
        var bestFallback: DigitClassification? = null
        val offsets = floatArrayOf(LOCAL_SLANT_TOLERANCE, -LOCAL_SLANT_TOLERANCE)
        for (delta in offsets) {
            val candidateSlant = (rowSlant + delta).coerceIn(0f, 0.20f)
            if (abs(candidateSlant - rowSlant) < 0.005f) continue
            val res = classifyGroup(group, candidateSlant, labels, width)
            if (res != null && (bestFallback == null || res.confidence > bestFallback.confidence)) {
                bestFallback = res.copy(confidence = res.confidence * 0.98f)
            }
        }
        return bestFallback
    }

    private fun classifyGroup(
        group: ComponentGroup,
        slant: Float,
        labels: IntArray,
        width: Int,
    ): DigitClassification? {
        val bh = group.height
        val bw = group.width
        if (bh < 8 || bw < 2) return null

        val bhFloat = bh.toFloat()
        val rawAspect = bw.toFloat() / bhFloat

        // Compute tight deskewed horizontal bounds, upper/lower horizontal spans, and vertical fill
        // in a single pass so a narrow classic '7' (wide top bar 'a' over narrow stem 'c') never
        // triggers the narrow-'1' fast-path.
        var minDx = Float.POSITIVE_INFINITY
        var maxDx = Float.NEGATIVE_INFINITY
        var topMinDx = Float.POSITIVE_INFINITY
        var topMaxDx = Float.NEGATIVE_INFINITY
        var lowerMinDx = Float.POSITIVE_INFINITY
        var lowerMaxDx = Float.NEGATIVE_INFINITY
        var coveredRows = 0
        var upperCoveredRows = 0
        var upperTotalRows = 0
        var lowerCoveredRows = 0
        var lowerTotalRows = 0
        val denomY = (bh - 1).coerceAtLeast(1).toFloat()

        for (y in group.minY..group.maxY) {
            val ny = (y - group.minY) / denomY
            val isTopBand = ny <= 0.20f
            val isUpper = ny in 0.08f..0.46f
            val isLower = ny in 0.54f..0.92f
            if (isUpper) upperTotalRows++
            if (isLower) lowerTotalRows++

            val shear = (0.5f - ny) * slant * bhFloat
            val rowOffset = y * width
            var rowHasPixel = false
            for (x in group.minX..group.maxX) {
                if (belongsToGroup(labels[rowOffset + x], group.labelIds)) {
                    rowHasPixel = true
                    val dx = x.toFloat() - shear
                    if (dx < minDx) minDx = dx
                    if (dx > maxDx) maxDx = dx
                    if (isTopBand) {
                        if (dx < topMinDx) topMinDx = dx
                        if (dx > topMaxDx) topMaxDx = dx
                    }
                    if (isLower) {
                        if (dx < lowerMinDx) lowerMinDx = dx
                        if (dx > lowerMaxDx) lowerMaxDx = dx
                    }
                }
            }
            if (rowHasPixel) {
                coveredRows++
                if (isUpper) upperCoveredRows++
                if (isLower) lowerCoveredRows++
            }
        }

        if (!minDx.isFinite() || !maxDx.isFinite()) return null
        val deskewedW = (maxDx - minDx + 1f).coerceAtLeast(1f)
        val deskewedAspect = deskewedW / bhFloat
        val topSpanW = if (topMinDx.isFinite()) (topMaxDx - topMinDx + 1f) else 0f
        val lowerSpanW = if (lowerMinDx.isFinite()) (lowerMaxDx - lowerMinDx + 1f) else 0f
        val leftOverhang = if (topMinDx.isFinite() && lowerMinDx.isFinite()) (lowerMinDx - topMinDx) else 0f
        val hasTopBarOverhang = lowerSpanW > 0f &&
            (topSpanW > lowerSpanW * 1.30f || leftOverhang >= max(3f, lowerSpanW * 0.35f))

        // Narrow box with strong vertical fill and no top-bar overhang -> directly classify as '1'.
        // Classic narrow '7' (width/height ~0.32 with protruding top bar 'a') falls through to the
        // 7-segment zone classifier below where (a, b, c) matches '7' cleanly.
        if ((rawAspect < NARROW_ONE_RAW_ASPECT || deskewedAspect < NARROW_ONE_DESKEWED_ASPECT) &&
            !hasTopBarOverhang
        ) {
            val rowFill = coveredRows.toFloat() / bhFloat
            val upperFill = if (upperTotalRows > 0) upperCoveredRows.toFloat() / upperTotalRows else 0f
            val lowerFill = if (lowerTotalRows > 0) lowerCoveredRows.toFloat() / lowerTotalRows else 0f
            val strokeDensity = group.area.toFloat() / (deskewedW * bhFloat)
            if (rowFill >= 0.72f && upperFill >= 0.55f && lowerFill >= 0.55f && strokeDensity >= 0.52f) {
                return DigitClassification(
                    digit = '1',
                    confidence = (0.72f + 0.24f * rowFill).coerceIn(0f, 0.96f),
                )
            }
            if (deskewedAspect < 0.24f) {
                return null
            }
        }

        if (deskewedAspect > MAX_DIGIT_ASPECT) return null

        // Reverse-map into a canonical deskewed 28×48 grid for stroke-thickness-invariant segment probing.
        val grid = ByteArray(GRID_W * GRID_H)
        val dxSpan = (maxDx - minDx).coerceAtLeast(1f)
        for (gv in 0 until GRID_H) {
            val v = (gv + 0.5f) / GRID_H.toFloat()
            val srcY = (group.minY + v * denomY).roundToInt().coerceIn(group.minY, group.maxY)
            val shear = (0.5f - v) * slant * bhFloat
            val rowOffset = srcY * width
            val gridRow = gv * GRID_W
            for (gu in 0 until GRID_W) {
                val u = (gu + 0.5f) / GRID_W.toFloat()
                val dx = minDx + u * dxSpan
                val srcX = (dx + shear).roundToInt().coerceIn(group.minX, group.maxX)
                if (belongsToGroup(labels[rowOffset + srcX], group.labelIds)) {
                    grid[gridRow + gu] = 1
                }
            }
        }

        // Measure the 7 canonical segments (a..g) via combined span coverage + area density.
        // Slightly generous outer vertical sampling bands (0..8 left, 20..28 right) absorb mild
        // edge perspective skew on the leftmost/rightmost digits of wide 6-digit Iskra displays
        // while staying well clear of the interior hole windows (u=11..17).
        val act = FloatArray(7)
        act[1] = sampleVerticalSegment(grid, uStart = 20, uEnd = 28, vStart = 9, vEnd = 21)  // b (upper-right)
        act[2] = sampleVerticalSegment(grid, uStart = 20, uEnd = 28, vStart = 27, vEnd = 39) // c (lower-right)
        act[4] = sampleVerticalSegment(grid, uStart = 0, uEnd = 8, vStart = 27, vEnd = 39)   // e (lower-left)
        act[5] = sampleVerticalSegment(grid, uStart = 0, uEnd = 8, vStart = 9, vEnd = 21)    // f (upper-left)

        // Open-left digits ('1', '3', classic hookless '7') lack both left vertical strokes (e, f),
        // so their bounding box is narrower and the thick right stem (b, c) can spill into u=14..19.
        // Probing horizontal bars (a, g, d) across the left-center zone (u=2..14) eliminates right-stem
        // bleed on narrow '7' while still capturing full bars on '3' and '7'.
        val isOpenLeftDigit = act[4] < 0.35f && act[5] < 0.35f && act[1] >= 0.40f && act[2] >= 0.40f
        val isClosedVerticalRing = act[1] >= 0.40f && act[2] >= 0.40f && act[4] >= 0.40f && act[5] >= 0.40f
        val horizUStart = if (isOpenLeftDigit) 2 else 7
        val horizUEnd = if (isOpenLeftDigit) 14 else 19
        act[0] = sampleHorizontalSegment(grid, uStart = horizUStart, uEnd = horizUEnd, vStart = 0, vEnd = 8)   // a (top)
        act[3] = sampleHorizontalSegment(grid, uStart = horizUStart, uEnd = horizUEnd, vStart = 40, vEnd = 48) // d (bottom)
        // On closed vertical rings ('0' vs '8'), thick beveled vertical joints (f/e and b/c) can
        // protrude slightly into u=7..9 and u=17..19 at mid-height; probing g across the interior
        // core u=10..18 cleanly separates '0' (open center) from '8' (solid middle bar).
        val midUStart = if (isClosedVerticalRing) 10 else horizUStart
        val midUEnd = if (isClosedVerticalRing) 18 else horizUEnd
        act[6] = sampleHorizontalSegment(grid, uStart = midUStart, uEnd = midUEnd, vStart = 21, vEnd = 27) // g (middle)

        // Reject non-7-segment glyphs (e.g. 'k', 'W', 'h', solid blobs) whose enclosed loop windows
        // are filled. Only evaluate an interior window when both flanking vertical segments exist,
        // so narrow open-left digits like classic '7' (a, b, c) are never falsely rejected by their
        // thick right stem entering the center band.
        val upperHole = sampleAreaDensity(grid, uStart = 11, uEnd = 17, vStart = 11, vEnd = 18)
        val lowerHole = sampleAreaDensity(grid, uStart = 11, uEnd = 17, vStart = 30, vEnd = 37)
        if ((act[5] >= 0.35f && act[1] >= 0.35f && upperHole > MAX_HOLE_DENSITY) ||
            (act[4] >= 0.35f && act[2] >= 0.35f && lowerHole > MAX_HOLE_DENSITY)
        ) {
            return null
        }

        var bitmask = 0
        for (i in 0 until 7) {
            if (act[i] >= SEGMENT_ON_THRESHOLD) {
                bitmask = bitmask or (1 shl i)
            }
        }
        val exactDigit = exactMaskToDigit[bitmask]

        // Compute continuous template similarity for every distinct digit '0'..'9'.
        val bestScorePerDigit = FloatArray(10) { Float.NEGATIVE_INFINITY }
        for (template in templates) {
            var errorSum = 0f
            for (i in 0 until 7) {
                val expected = if ((template.mask and (1 shl i)) != 0) 1f else 0f
                errorSum += abs(act[i] - expected)
            }
            val score = 1f - (errorSum / 7f)
            val idx = template.digit - '0'
            if (score > bestScorePerDigit[idx]) {
                bestScorePerDigit[idx] = score
            }
        }

        var bestDigitIdx = -1
        var bestScore = Float.NEGATIVE_INFINITY
        var secondScore = Float.NEGATIVE_INFINITY
        for (d in 0 until 10) {
            val s = bestScorePerDigit[d]
            if (s > bestScore) {
                secondScore = bestScore
                bestScore = s
                bestDigitIdx = d
            } else if (s > secondScore) {
                secondScore = s
            }
        }
        if (bestDigitIdx < 0) return null

        val bestDigit = ('0'.code + bestDigitIdx).toChar()
        val margin = bestScore - secondScore

        // Guard against a slightly faint/skewed left-edge '0' being misclassified as a hooked '7':
        // a genuine '7' (hooked or plain) has dead-empty bottom ('d') and lower-left ('e') zones,
        // whereas a '0' with faint lower strokes still shows clear ink on both 'd' and 'e' (or one
        // strong + one partial) with an open middle ('g').
        val hasClosedZeroBottomLoop = act[0] >= 0.45f &&
            act[1] >= 0.45f &&
            act[2] >= 0.45f &&
            act[5] >= 0.40f &&
            act[6] < 0.35f &&
            ((act[3] >= 0.30f && act[4] >= 0.30f) ||
                (max(act[3], act[4]) >= 0.55f && min(act[3], act[4]) >= 0.22f))
        if (hasClosedZeroBottomLoop && (bestDigit == '7' || exactDigit == '7')) {
            val zeroScore = bestScorePerDigit[0]
            if (zeroScore >= EXACT_MIN_SCORE) {
                return DigitClassification(digit = '0', confidence = zeroScore.coerceIn(0f, 1f))
            }
            return null
        }

        if (exactDigit != null) {
            val exactScore = bestScorePerDigit[exactDigit - '0']
            if (exactDigit == bestDigit && bestScore >= EXACT_MIN_SCORE && margin >= EXACT_MIN_MARGIN) {
                return DigitClassification(digit = exactDigit, confidence = bestScore.coerceIn(0f, 1f))
            }
            if (exactScore >= EXACT_MIN_SCORE && exactScore >= bestScore - 0.03f && margin >= EXACT_MIN_MARGIN) {
                return DigitClassification(digit = exactDigit, confidence = exactScore.coerceIn(0f, 1f))
            }
        }

        // Soft-scoring fallback: only accept when best template is strongly confident with a clear
        // margin over the runner-up digit (prevents garbage values like "90.000").
        return if (bestScore >= SOFT_MIN_SCORE && margin >= SOFT_MIN_MARGIN) {
            DigitClassification(digit = bestDigit, confidence = (bestScore * 0.94f).coerceIn(0f, 1f))
        } else {
            null
        }
    }

    private fun sampleHorizontalSegment(
        grid: ByteArray,
        uStart: Int,
        uEnd: Int,
        vStart: Int,
        vEnd: Int,
    ): Float {
        val cols = (uEnd - uStart).coerceAtLeast(1)
        val rows = (vEnd - vStart).coerceAtLeast(1)
        var coveredCols = 0
        var darkCells = 0

        for (u in uStart until uEnd) {
            var colHit = false
            for (v in vStart until vEnd) {
                if (grid[v * GRID_W + u].toInt() != 0) {
                    darkCells++
                    colHit = true
                }
            }
            if (colHit) coveredCols++
        }

        val spanFill = coveredCols.toFloat() / cols.toFloat()
        val areaDensity = darkCells.toFloat() / (cols * rows).toFloat()
        return (0.65f * spanFill + 0.35f * min(1f, areaDensity / 0.45f)).coerceIn(0f, 1f)
    }

    private fun sampleVerticalSegment(
        grid: ByteArray,
        uStart: Int,
        uEnd: Int,
        vStart: Int,
        vEnd: Int,
    ): Float {
        val cols = (uEnd - uStart).coerceAtLeast(1)
        val rows = (vEnd - vStart).coerceAtLeast(1)
        var coveredRows = 0
        var darkCells = 0

        for (v in vStart until vEnd) {
            val rowOff = v * GRID_W
            var rowHit = false
            for (u in uStart until uEnd) {
                if (grid[rowOff + u].toInt() != 0) {
                    darkCells++
                    rowHit = true
                }
            }
            if (rowHit) coveredRows++
        }

        val spanFill = coveredRows.toFloat() / rows.toFloat()
        val areaDensity = darkCells.toFloat() / (cols * rows).toFloat()
        return (0.65f * spanFill + 0.35f * min(1f, areaDensity / 0.45f)).coerceIn(0f, 1f)
    }

    private fun sampleAreaDensity(
        grid: ByteArray,
        uStart: Int,
        uEnd: Int,
        vStart: Int,
        vEnd: Int,
    ): Float {
        val cols = (uEnd - uStart).coerceAtLeast(1)
        val rows = (vEnd - vStart).coerceAtLeast(1)
        var dark = 0
        for (v in vStart until vEnd) {
            val rowOff = v * GRID_W
            for (u in uStart until uEnd) {
                if (grid[rowOff + u].toInt() != 0) dark++
            }
        }
        return dark.toFloat() / (cols * rows).toFloat()
    }

    private fun belongsToGroup(label: Int, groupLabels: IntArray): Boolean {
        if (label == 0) return false
        for (id in groupLabels) {
            if (id == label) return true
        }
        return false
    }

    private fun toNormalizedRect(
        rect: IntCropRect,
        width: Int,
        height: Int,
    ): NormalizedRect? {
        if (width <= 0 || height <= 0 || rect.isEmpty) return null
        val l = (rect.left.toFloat() / width.toFloat()).coerceIn(0f, 0.999f)
        val t = (rect.top.toFloat() / height.toFloat()).coerceIn(0f, 0.999f)
        val r = (rect.right.toFloat() / width.toFloat()).coerceIn(l + 0.001f, 1f)
        val b = (rect.bottom.toFloat() / height.toFloat()).coerceIn(t + 0.001f, 1f)
        return NormalizedRect(left = l, top = t, right = r, bottom = b)
    }
}
