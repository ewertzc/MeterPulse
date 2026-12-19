package com.meterpulse.app.domain.ocr

import com.meterpulse.app.domain.math.PlausibilityFinding
import com.meterpulse.app.domain.math.PlausibilityReport
import com.meterpulse.app.domain.math.ReadingPlausibilityChecker
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Defensive, 100% pure-Kotlin parser for untrusted ML Kit OCR output.
 *
 * Security & correctness guarantees:
 * - Enforces hard input bounds (max chars, max lines, max tokens, max token length) before parsing.
 * - Uses only linear-time, non-backtracking regex patterns (zero nested quantifiers / ReDoS risk).
 * - Filters dotted & dotless OBIS codes (`1.8.0`, `180`, `18.0`, `1.80`, `2.8.0`, `280`, etc.),
 *   meter serial numbers, metrology/electrical specs, dates, and units.
 * - Merges horizontally adjacent same-baseline 7-segment digit fragments (`00` + `74` + `12` -> `007412`)
 *   when structured [OcrTextElement] bounding boxes are provided.
 * - Ranks candidates using plausibility against history, OBIS alignment, normalized ROI height &
 *   center placement, and mechanical roller-dial decimal inference.
 */
object MeterOcrParser {

    const val MAX_INPUT_CHARS: Int = 2_048
    const val MAX_LINES: Int = 64
    const val MAX_TOKENS_PER_LINE: Int = 24
    const val MAX_TOTAL_TOKENS: Int = 128
    const val MAX_TOKEN_LENGTH: Int = 64
    const val MAX_OUTPUT_CANDIDATES: Int = 5
    const val DEFAULT_ROI_ASPECT_RATIO: Float = 2.7f

    // Strictly linear-time, non-backtracking regexes (bounded character classes & quantifiers).
    private val anyObisPattern = Regex("""\b[0-2]\.[0-9]\.[0-9](?:\*[0-9]{2})?\b""")
    private val energyObisPattern = Regex("""\b([12]\.8\.[012])(?:\*[0-9]{2})?\b""")
    private val dmyDatePattern = Regex("""\b[0-3]?[0-9]\.[0-1]?[0-9]\.[0-9]{2,4}\b""")
    private val isoDatePattern = Regex("""\b[0-9]{4}-[0-1][0-9]-[0-3][0-9]\b""")
    private val slashDatePattern = Regex("""\b[0-3]?[0-9]/[0-9]{2,4}\b""")
    private val timePattern = Regex("""\b[0-2]?[0-9]:[0-5][0-9](?::[0-5][0-9])?\b""")
    private val electricalSpecPattern = Regex(
        """(?i)\b[0-9]{1,5}(?:[.,][0-9]{1,3})?(?:\([0-9]{1,4}\))?(?:v|hz|a|va|var|imp/kwh|u/kwh|bar|pa|mbar|°c|dm3|dm³)\b""",
    )
    private val meterFlowSpecPattern = Regex("""(?i)\b(?:q3|qmax|qmin|qn|pn|dn|r|g|t|m)[=:\s-]?[0-9]{1,4}(?:[.,][0-9]{1,3})?\b""")
    private val phaseIndicatorPattern = Regex("""(?i)\bL[123]\b""")
    private val serialLabelPattern = Regex("""(?i)^(?:nr\.?|no\.?|sn|s/n|id|fabr\.?|seriennr\.?|zähler-?nr\.?|bj\.?|baujahr|eich\.?|ce|typ|type|art\.?)$""")
    private val dinSerialPrefixPattern = Regex("""(?i)^[0-9][a-z]{2,4}[0-9a-z]{4,}$""")
    private val trailingUnitPattern = Regex("""(?i)(?:kwh|mwh|wh|m³|m3|bar)$""")
    private val clippedTrailingEnergyUnitPattern = Regex("""(?i)(?:kw|k)$""")
    private val decimalNumberPattern = Regex("""^[0-9]{1,10}(?:[.,][0-9]{1,3})?$""")
    private val pureDigitsPattern = Regex("""^[0-9]{1,10}$""")

    /**
     * Dotless and half-dotted representations of German electricity OBIS codes that ML Kit
     * frequently produces when small LCD dots in `1.8.0` / `2.8.0` are blurred or thresholded out.
     */
    private val dotlessObisToCanonical: Map<String, String> = mapOf(
        "180" to "1.8.0",
        "18.0" to "1.8.0",
        "1.80" to "1.8.0",
        "181" to "1.8.1",
        "18.1" to "1.8.1",
        "1.81" to "1.8.1",
        "182" to "1.8.2",
        "18.2" to "1.8.2",
        "1.82" to "1.8.2",
        "280" to "2.8.0",
        "28.0" to "2.8.0",
        "2.80" to "2.8.0",
        "281" to "2.8.1",
        "28.1" to "2.8.1",
        "2.81" to "2.8.1",
        "282" to "2.8.2",
        "28.2" to "2.8.2",
        "2.82" to "2.8.2",
    )

    private val truncatedObisToCanonical: Map<String, String> = mapOf(
        "1.8" to "1.8.0",
        "2.8" to "2.8.0",
    )

    /**
     * Left-clipped OBIS suffixes produced when the left border of the ROI cuts off the leading
     * `"1."` or `"2."` of `"1.8.0"` / `"2.8.0"` / `"1.8.1"` / `"1.8.2"`.
     * Discarded as non-readings only under strict left-edge / small-annotation / leading-token
     * guards so genuine low decimal meter readings (e.g. `8,0 m³`) are never filtered.
     */
    private val clippedLeftObisSuffixes: Set<String> = setOf("8.0", "8.1", "8.2")

    private data class BoundedToken(
        val rawText: String,
        val bounds: NormalizedRect,
    )

    private data class ParsedLineItem(
        val rawToken: String,
        val normalizedToken: String?,
        val bounds: NormalizedRect,
        val isDecimalPunctuation: Boolean = false,
    )

    private data class RawCandidate(
        val value: BigDecimal,
        val canonicalKey: String,
        val rawMatchedText: String,
        val rawDigitString: String,
        val inferredDecimal: Boolean,
        val spaceSeparatedRoller: Boolean = false,
        val matchedObisCode: String?,
        val normalizedBounds: NormalizedRect? = null,
    )

    fun parse(
        rawText: String,
        context: OcrParseContext,
        elements: List<OcrTextElement> = emptyList(),
        roiAspectRatio: Float = DEFAULT_ROI_ASPECT_RATIO,
    ): OcrParseResult {
        if (rawText.isBlank() && elements.isEmpty()) {
            return OcrParseResult(
                candidates = emptyList(),
                detectedObisCodes = emptyList(),
                wasTruncated = false,
            )
        }

        val latestReading = context.existingReadings
            .sortedWith(compareBy({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }))
            .lastOrNull()
        val latestValue = latestReading?.value

        val detectedObisSet = LinkedHashSet<String>()
        val extracted = mutableListOf<RawCandidate>()
        var truncated = rawText.length > MAX_INPUT_CHARS
        var maxNumericHeight = 0f

        if (elements.isNotEmpty()) {
            val elementOutcome = parseStructuredElements(
                elements = elements,
                context = context,
                latestValue = latestValue,
                roiAspectRatio = roiAspectRatio.coerceIn(0.5f, 10f),
                detectedObisSet = detectedObisSet,
                extracted = extracted,
            )
            truncated = truncated || elementOutcome.wasTruncated
            maxNumericHeight = elementOutcome.maxNumericHeight
        } else {
            val textTruncated = parsePlainText(
                rawText = rawText,
                context = context,
                latestValue = latestValue,
                detectedObisSet = detectedObisSet,
                extracted = extracted,
            )
            truncated = truncated || textTruncated
        }

        // Deduplicate candidates by canonical numerical value, keeping the best representation per value.
        val dedupedByKey = LinkedHashMap<String, RawCandidate>()
        for (raw in extracted) {
            val existing = dedupedByKey[raw.canonicalKey]
            if (existing == null || isBetterRawRepresentation(candidate = raw, existing = existing, expectedObis = context.obisCode)) {
                dedupedByKey[raw.canonicalKey] = raw
            }
        }

        val ranked = dedupedByKey.values
            .map { raw ->
                scoreCandidate(
                    raw = raw,
                    context = context,
                    latestValue = latestValue,
                    maxNumericHeight = maxNumericHeight,
                )
            }
            .sortedWith(
                compareByDescending<OcrReadingCandidate> { it.score }
                    .thenBy { it.inferredDecimal }
                    .thenBy { it.value },
            )
            .take(MAX_OUTPUT_CANDIDATES)

        return OcrParseResult(
            candidates = ranked,
            detectedObisCodes = detectedObisSet.toList(),
            wasTruncated = truncated,
        )
    }

    /**
     * Deterministically merges real OCR candidates from a winning pass ([primary]) and a runner-up
     * pass ([secondary]) without ever inventing digits.
     *
     * Deduplicates by canonical value (`007573` == `7573`). Preserves [primary]'s top candidate
     * (already arbitrated by [OcrPassArbiter]) unless [secondary] contains a strictly more plausible
     * real reading (e.g., `PLAUSIBLE` beating `WARNING` / `IMPLAUSIBLE`).
     */
    fun mergePassResults(
        primary: OcrParseResult,
        secondary: OcrParseResult?,
    ): OcrParseResult {
        if (secondary == null || secondary.candidates.isEmpty()) return primary
        if (primary.candidates.isEmpty()) return secondary

        val mergedByKey = LinkedHashMap<String, OcrReadingCandidate>()
        for (cand in primary.candidates) {
            mergedByKey[cand.canonicalKey] = cand
        }
        for (cand in secondary.candidates) {
            val existing = mergedByKey[cand.canonicalKey]
            if (existing == null || isBetterMergedCandidate(cand, existing)) {
                mergedByKey[cand.canonicalKey] = cand
            }
        }

        val primaryTopKey = primary.topCandidate?.canonicalKey
        val primaryTop = primaryTopKey?.let { mergedByKey[it] }
        val primaryTopRank = primaryTop?.let { plausibilityRank(it.plausibilityStatus) } ?: -1

        val sorted = mergedByKey.values
            .sortedWith(
                compareByDescending<OcrReadingCandidate> { plausibilityRank(it.plausibilityStatus) }
                    .thenByDescending { cand ->
                        primaryTop != null &&
                            cand.canonicalKey == primaryTop.canonicalKey &&
                            plausibilityRank(cand.plausibilityStatus) == primaryTopRank
                    }
                    .thenByDescending { it.score }
                    .thenBy { it.inferredDecimal }
                    .thenBy { it.value },
            )
            .take(MAX_OUTPUT_CANDIDATES)

        val mergedObis = LinkedHashSet<String>().apply {
            addAll(primary.detectedObisCodes)
            addAll(secondary.detectedObisCodes)
        }.toList()

        return OcrParseResult(
            candidates = sorted,
            detectedObisCodes = mergedObis,
            wasTruncated = primary.wasTruncated || secondary.wasTruncated,
        )
    }

    private fun plausibilityRank(status: OcrPlausibilityStatus): Int = when (status) {
        OcrPlausibilityStatus.PLAUSIBLE -> 3
        OcrPlausibilityStatus.NO_HISTORY -> 2
        OcrPlausibilityStatus.WARNING -> 1
        OcrPlausibilityStatus.IMPLAUSIBLE -> 0
    }

    private fun isBetterMergedCandidate(
        candidate: OcrReadingCandidate,
        existing: OcrReadingCandidate,
    ): Boolean {
        val candRank = plausibilityRank(candidate.plausibilityStatus)
        val existRank = plausibilityRank(existing.plausibilityStatus)
        if (candRank != existRank) return candRank > existRank
        if (candidate.score != existing.score) return candidate.score > existing.score
        if (candidate.inferredDecimal != existing.inferredDecimal) return !candidate.inferredDecimal
        return candidate.rawMatchedText.length > existing.rawMatchedText.length
    }

    private data class StructuredParseOutcome(
        val wasTruncated: Boolean,
        val maxNumericHeight: Float,
    )

    private fun parseStructuredElements(
        elements: List<OcrTextElement>,
        context: OcrParseContext,
        latestValue: BigDecimal?,
        roiAspectRatio: Float,
        detectedObisSet: LinkedHashSet<String>,
        extracted: MutableList<RawCandidate>,
    ): StructuredParseOutcome {
        var truncated = elements.size > MAX_TOTAL_TOKENS
        val boundedTokens = mutableListOf<BoundedToken>()

        for (element in elements.take(MAX_TOTAL_TOKENS)) {
            val sanitized = sanitizeControlChars(element.text).trim()
            if (sanitized.isEmpty()) continue
            if (sanitized.length > MAX_TOKEN_LENGTH) {
                truncated = true
                continue
            }
            expandElementIntoBoundedTokens(
                text = sanitized,
                bounds = element.normalizedBounds,
                out = boundedTokens,
            )
            if (boundedTokens.size >= MAX_TOTAL_TOKENS) {
                truncated = true
                break
            }
        }

        if (boundedTokens.isEmpty()) {
            return StructuredParseOutcome(wasTruncated = truncated, maxNumericHeight = 0f)
        }

        // Group elements into visual rows based on vertical overlap / centerY proximity.
        val visualLines = groupIntoVisualLines(boundedTokens)
        if (visualLines.size > MAX_LINES) {
            truncated = true
        }
        val cappedLines = visualLines.take(MAX_LINES)

        // Pre-pass: determine tallest non-noise numeric box height in the ROI so small annotations
        // and left-margin OBIS labels can be compared reliably against the main meter display.
        var maxNumericHeight = 0f
        for (line in cappedLines) {
            for (bt in line.take(MAX_TOKENS_PER_LINE)) {
                val trimmed = trimTokenDelimiters(bt.rawText)
                if (trimmed.isEmpty()) continue
                if (anyObisPattern.matches(trimmed) || dinSerialPrefixPattern.matches(trimmed)) continue
                if (scrubKnownNoise(trimmed).isBlank()) continue
                if (normalizeNumericToken(trimmed) != null) {
                    maxNumericHeight = max(maxNumericHeight, bt.bounds.height)
                }
            }
        }

        for (line in cappedLines) {
            if (line.size > MAX_TOKENS_PER_LINE) {
                truncated = true
            }
            val lineTokens = line.take(MAX_TOKENS_PER_LINE)

            // Reconstruct plain line text to detect dotted OBIS codes cleanly.
            val joinedLineText = lineTokens.joinToString(" ") { it.rawText }
            val lineObisCodes = energyObisPattern.findAll(joinedLineText)
                .map { it.groupValues[1] }
                .toMutableList()
            detectedObisSet.addAll(lineObisCodes)
            var lineObisHint = lineObisCodes.firstOrNull()

            // Determine whether this visual line contains a >= 4-digit numeric token (main candidate).
            val hasLargerNumericOnLine = lineTokens.any { bt ->
                val cleaned = trimTokenDelimiters(bt.rawText)
                val norm = if (cleaned.isNotEmpty() && scrubKnownNoise(cleaned).isNotBlank()) {
                    normalizeNumericToken(cleaned)
                } else {
                    null
                }
                norm != null && norm.replace(".", "").length >= 4
            }

            val parsedItems = mutableListOf<ParsedLineItem>()
            var skipNextNumeric = false

            for ((tokenIndex, bt) in lineTokens.withIndex()) {
                val raw = bt.rawText.trim()
                if (raw == "." || raw == ",") {
                    parsedItems.add(
                        ParsedLineItem(
                            rawToken = raw,
                            normalizedToken = null,
                            bounds = bt.bounds,
                            isDecimalPunctuation = true,
                        ),
                    )
                    continue
                }

                // Skip any element that is purely an OBIS code, date, time, electrical or flow spec.
                if (anyObisPattern.matches(raw)) {
                    energyObisPattern.find(raw)?.groupValues?.getOrNull(1)?.let { code ->
                        detectedObisSet.add(code)
                        if (lineObisHint == null) lineObisHint = code
                    }
                    skipNextNumeric = false
                    parsedItems.add(ParsedLineItem(raw, null, bt.bounds))
                    continue
                }

                val scrubbed = scrubKnownNoise(raw).trim()
                if (scrubbed.isEmpty()) {
                    skipNextNumeric = false
                    parsedItems.add(ParsedLineItem(raw, null, bt.bounds))
                    continue
                }

                val token = trimTokenDelimiters(scrubbed)
                if (token.isEmpty()) {
                    parsedItems.add(ParsedLineItem(raw, null, bt.bounds))
                    continue
                }

                if (isSerialOrYearLabel(token)) {
                    skipNextNumeric = true
                    parsedItems.add(ParsedLineItem(token, null, bt.bounds))
                    continue
                }

                if (dinSerialPrefixPattern.matches(token)) {
                    skipNextNumeric = false
                    parsedItems.add(ParsedLineItem(token, null, bt.bounds))
                    continue
                }

                val normalized = normalizeNumericToken(token)
                if (normalized == null) {
                    if (token != "-" && token != "=") {
                        skipNextNumeric = false
                    }
                    parsedItems.add(ParsedLineItem(token, null, bt.bounds))
                    continue
                }

                if (skipNextNumeric) {
                    skipNextNumeric = false
                    parsedItems.add(ParsedLineItem(token, null, bt.bounds))
                    continue
                }

                // Reject dotless / half-dotted / truncated left-margin OBIS labels (e.g. "180", "18.0", "1.80", "280").
                val matchedDotlessObis = classifyDotlessObisArtifact(
                    normalizedToken = normalized,
                    bounds = bt.bounds,
                    maxNumericHeight = maxNumericHeight,
                    hasLargerNumericOnLine = hasLargerNumericOnLine,
                    isFirstTokenOnLine = tokenIndex == 0,
                    latestValue = latestValue,
                    context = context,
                )
                if (matchedDotlessObis != null) {
                    detectedObisSet.add(matchedDotlessObis)
                    if (lineObisHint == null) lineObisHint = matchedDotlessObis
                    parsedItems.add(ParsedLineItem(token, null, bt.bounds))
                    continue
                }

                // Reject left-clipped OBIS suffixes ("8.0", "8.1", "8.2") without fabricating 1.8.0 vs 2.8.0.
                if (isClippedLeftObisFragment(
                        normalizedToken = normalized,
                        bounds = bt.bounds,
                        maxNumericHeight = maxNumericHeight,
                        hasLargerNumericOnLine = hasLargerNumericOnLine,
                        isFirstTokenOnLine = tokenIndex == 0,
                    )
                ) {
                    parsedItems.add(ParsedLineItem(token, null, bt.bounds))
                    continue
                }

                parsedItems.add(ParsedLineItem(token, normalized, bt.bounds))
            }

            // Merge horizontally adjacent same-baseline digit fragments (e.g. "00" + "74" + "12" -> "007412")
            // while preserving mechanical roller-dial decimal inference.
            emitBaselineRuns(
                items = parsedItems,
                lineObisHint = lineObisHint,
                maxNumericHeight = maxNumericHeight,
                roiAspectRatio = roiAspectRatio,
                context = context,
                latestValue = latestValue,
                detectedObisSet = detectedObisSet,
                target = extracted,
            )
        }

        return StructuredParseOutcome(
            wasTruncated = truncated,
            maxNumericHeight = maxNumericHeight,
        )
    }

    private fun expandElementIntoBoundedTokens(
        text: String,
        bounds: NormalizedRect,
        out: MutableList<BoundedToken>,
    ) {
        val totalLen = text.length
        if (totalLen == 0) return

        var start = -1
        var tokenCount = 0
        for (i in 0 until totalLen) {
            val isWs = text[i].isWhitespace()
            if (!isWs && start < 0) {
                start = i
            } else if (isWs && start >= 0) {
                tokenCount++
                val sub = text.substring(start, i)
                out.add(BoundedToken(sub, sliceHorizontalBounds(bounds, start, i, totalLen)))
                start = -1
                if (out.size >= MAX_TOTAL_TOKENS) return
            }
        }
        if (start >= 0) {
            if (tokenCount == 0) {
                out.add(BoundedToken(text, bounds))
            } else {
                val sub = text.substring(start, totalLen)
                out.add(BoundedToken(sub, sliceHorizontalBounds(bounds, start, totalLen, totalLen)))
            }
        }
    }

    private fun sliceHorizontalBounds(
        parent: NormalizedRect,
        startIdx: Int,
        endIdx: Int,
        totalLen: Int,
    ): NormalizedRect {
        if (totalLen <= 0 || (startIdx == 0 && endIdx == totalLen)) return parent
        val l = (parent.left + parent.width * (startIdx.toFloat() / totalLen)).coerceIn(0f, 0.999f)
        val r = (parent.left + parent.width * (endIdx.toFloat() / totalLen)).coerceIn(l + 0.001f, 1f)
        return NormalizedRect(left = l, top = parent.top, right = r, bottom = parent.bottom)
    }

    private fun groupIntoVisualLines(tokens: List<BoundedToken>): List<List<BoundedToken>> {
        val sortedByY = tokens.sortedWith(compareBy<BoundedToken> { it.bounds.centerY }.thenBy { it.bounds.left })
        val lines = mutableListOf<MutableList<BoundedToken>>()

        for (token in sortedByY) {
            var bestLineIndex = -1
            var bestDistance = Float.MAX_VALUE

            for (idx in lines.indices) {
                val line = lines[idx]
                val avgCenterY = line.map { it.bounds.centerY }.average().toFloat()
                val maxHeight = line.maxOf { it.bounds.height }
                val tolerance = max(maxHeight, token.bounds.height) * 0.55f
                val dist = abs(token.bounds.centerY - avgCenterY)
                if (dist <= tolerance && dist < bestDistance) {
                    bestDistance = dist
                    bestLineIndex = idx
                }
            }

            if (bestLineIndex >= 0) {
                lines[bestLineIndex].add(token)
            } else {
                lines.add(mutableListOf(token))
            }
        }

        return lines.map { line -> line.sortedBy { it.bounds.left } }
    }

    private fun emitBaselineRuns(
        items: List<ParsedLineItem>,
        lineObisHint: String?,
        maxNumericHeight: Float,
        roiAspectRatio: Float,
        context: OcrParseContext,
        latestValue: BigDecimal?,
        detectedObisSet: LinkedHashSet<String>,
        target: MutableList<RawCandidate>,
    ) {
        var effectiveLineObisHint = lineObisHint
        var i = 0
        while (i < items.size) {
            val first = items[i]
            val firstNorm = first.normalizedToken
            if (firstNorm == null) {
                i++
                continue
            }

            // Collect a contiguous same-baseline run of numeric fragments (optionally bridged by a standalone '.' or ',').
            val runTokens = mutableListOf(first)
            var explicitDecimalSeparatorUsed = firstNorm.contains('.')
            val mergedDigitsBuilder = StringBuilder(firstNorm)
            var unionLeft = first.bounds.left
            var unionTop = first.bounds.top
            var unionRight = first.bounds.right
            var unionBottom = first.bounds.bottom
            var lastNumeric = first
            var cursor = i + 1

            while (cursor < items.size) {
                val candidate = items[cursor]

                // Handle standalone decimal punctuation between two digit fragments: "007412" + "," + "5"
                if (candidate.isDecimalPunctuation && !explicitDecimalSeparatorUsed && cursor + 1 < items.size) {
                    val after = items[cursor + 1]
                    val afterNorm = after.normalizedToken
                    if (afterNorm != null &&
                        pureDigitsPattern.matches(afterNorm) &&
                        afterNorm.length in 1..3 &&
                        canMergeHorizontally(lastNumeric, after, roiAspectRatio, allowPunctuationGap = true)
                    ) {
                        mergedDigitsBuilder.append('.').append(afterNorm)
                        explicitDecimalSeparatorUsed = true
                        runTokens.add(after)
                        unionLeft = min(unionLeft, after.bounds.left)
                        unionTop = min(unionTop, after.bounds.top)
                        unionRight = max(unionRight, after.bounds.right)
                        unionBottom = max(unionBottom, after.bounds.bottom)
                        lastNumeric = after
                        cursor += 2
                        break
                    }
                    break
                }

                val nextNorm = candidate.normalizedToken ?: break
                if (explicitDecimalSeparatorUsed) break

                val currentDigitCount = mergedDigitsBuilder.count { it in '0'..'9' }
                val nextDigitCount = nextNorm.count { it in '0'..'9' }
                if (currentDigitCount + nextDigitCount > 10) break

                if (!canMergeHorizontally(lastNumeric, candidate, roiAspectRatio, allowPunctuationGap = false)) {
                    break
                }

                mergedDigitsBuilder.append(nextNorm)
                if (nextNorm.contains('.')) {
                    explicitDecimalSeparatorUsed = true
                }
                runTokens.add(candidate)
                unionLeft = min(unionLeft, candidate.bounds.left)
                unionTop = min(unionTop, candidate.bounds.top)
                unionRight = max(unionRight, candidate.bounds.right)
                unionBottom = max(unionBottom, candidate.bounds.bottom)
                lastNumeric = candidate
                cursor++
            }

            val unionBounds = NormalizedRect(
                left = unionLeft.coerceIn(0f, 0.999f),
                top = unionTop.coerceIn(0f, 0.999f),
                right = unionRight.coerceIn(unionLeft + 0.001f, 1f),
                bottom = unionBottom.coerceIn(unionTop + 0.001f, 1f),
            )
            val mergedToken = mergedDigitsBuilder.toString()
            val mergedRawText = runTokens.joinToString(" ") { it.rawToken }

            // Re-check merged result against dotless/clipped OBIS filter (catches split "18" + "." + "0",
            // "1" + "8" + "0", or "8" + "." + "0" on the left edge).
            val hasOtherLargerNumericOnLine = items.any { item ->
                val n = item.normalizedToken
                n != null && n.replace(".", "").length >= 4 && item !in runTokens
            }
            val mergedDotlessObis = classifyDotlessObisArtifact(
                normalizedToken = mergedToken,
                bounds = unionBounds,
                maxNumericHeight = maxNumericHeight,
                hasLargerNumericOnLine = hasOtherLargerNumericOnLine,
                isFirstTokenOnLine = i == 0,
                latestValue = latestValue,
                context = context,
            )

            if (mergedDotlessObis != null) {
                detectedObisSet.add(mergedDotlessObis)
                if (effectiveLineObisHint == null) effectiveLineObisHint = mergedDotlessObis
                i = cursor
                continue
            }

            if (isClippedLeftObisFragment(
                    normalizedToken = mergedToken,
                    bounds = unionBounds,
                    maxNumericHeight = maxNumericHeight,
                    hasLargerNumericOnLine = hasOtherLargerNumericOnLine,
                    isFirstTokenOnLine = i == 0,
                )
            ) {
                i = cursor
                continue
            }

            if (runTokens.size == 1) {
                emitTokenCandidates(
                    rawToken = first.rawToken,
                    normalizedToken = firstNorm,
                    lineObisHint = effectiveLineObisHint,
                    bounds = first.bounds,
                    context = context,
                    latestValue = latestValue,
                    target = target,
                )
            } else {
                // Emit the full merged baseline sequence (e.g. "00" + "74" + "12" -> "007412").
                emitTokenCandidates(
                    rawToken = mergedRawText,
                    normalizedToken = mergedToken,
                    lineObisHint = effectiveLineObisHint,
                    bounds = unionBounds,
                    context = context,
                    latestValue = latestValue,
                    target = target,
                )

                // Preserve mechanical roller-dial decimal interpretation when a 2-part run looks like
                // black integer rollers + red fractional rollers (e.g. "01234" + "567" -> 1234.567).
                if (runTokens.size == 2 && !explicitDecimalSeparatorUsed) {
                    val leftNorm = runTokens[0].normalizedToken
                    val rightNorm = runTokens[1].normalizedToken
                    if (leftNorm != null &&
                        rightNorm != null &&
                        pureDigitsPattern.matches(leftNorm) &&
                        pureDigitsPattern.matches(rightNorm) &&
                        leftNorm.length in 3..7 &&
                        rightNorm.length in 1..3
                    ) {
                        val decimalVal = parsePositiveBigDecimal("$leftNorm.$rightNorm")
                        if (decimalVal != null) {
                            target.add(
                                RawCandidate(
                                    value = decimalVal,
                                    canonicalKey = canonicalKey(decimalVal),
                                    rawMatchedText = mergedRawText,
                                    rawDigitString = leftNorm + rightNorm,
                                    inferredDecimal = true,
                                    spaceSeparatedRoller = true,
                                    matchedObisCode = effectiveLineObisHint,
                                    normalizedBounds = unionBounds,
                                ),
                            )
                        }
                    }
                }

                // Keep long (>= 4 digit) individual parts as secondary fallbacks, while suppressing
                // tiny 1-3 digit fragments ("00", "74", "12") that were cleanly absorbed into the full number.
                for (part in runTokens) {
                    val partNorm = part.normalizedToken ?: continue
                    if (partNorm.replace(".", "").length >= 4) {
                        emitTokenCandidates(
                            rawToken = part.rawToken,
                            normalizedToken = partNorm,
                            lineObisHint = effectiveLineObisHint,
                            bounds = part.bounds,
                            context = context,
                            latestValue = latestValue,
                            target = target,
                        )
                    }
                }
            }

            i = cursor
        }
    }

    private fun canMergeHorizontally(
        prev: ParsedLineItem,
        next: ParsedLineItem,
        roiAspectRatio: Float,
        allowPunctuationGap: Boolean,
    ): Boolean {
        val prevH = prev.bounds.height
        val nextH = next.bounds.height
        val maxH = max(prevH, nextH)
        val minH = min(prevH, nextH)
        if (maxH <= 0f) return false

        // Digits belonging to the same meter register share nearly identical character height.
        val minHeightRatio = if (allowPunctuationGap) 0.62f else 0.68f
        if (minH / maxH < minHeightRatio) return false

        // Must lie on the same horizontal baseline and vertical center band.
        val baselineDiff = abs(prev.bounds.bottom - next.bounds.bottom)
        val centerDiff = abs(prev.bounds.centerY - next.bounds.centerY)
        if (baselineDiff > maxH * 0.35f || centerDiff > maxH * 0.35f) return false

        val gap = next.bounds.left - prev.bounds.right
        if (gap < -0.05f) return false

        val prevDigits = prev.normalizedToken?.count { it in '0'..'9' }?.coerceAtLeast(1) ?: 1
        val nextDigits = next.normalizedToken?.count { it in '0'..'9' }?.coerceAtLeast(1) ?: 1
        val avgH = (prevH + nextH) * 0.5f

        val prevCharW = prev.bounds.width / prevDigits
        val nextCharW = next.bounds.width / nextDigits
        val heightBasedCharW = (avgH / roiAspectRatio) * 0.60f
        val estimatedCharW = max(max(prevCharW, nextCharW), heightBasedCharW).coerceAtLeast(0.03f)

        val maxAllowedGap = if (allowPunctuationGap) estimatedCharW * 2.1f else estimatedCharW * 1.55f
        return gap <= maxAllowedGap
    }

    private fun parsePlainText(
        rawText: String,
        context: OcrParseContext,
        latestValue: BigDecimal?,
        detectedObisSet: LinkedHashSet<String>,
        extracted: MutableList<RawCandidate>,
    ): Boolean {
        var truncated = false
        val boundedText = sanitizeControlChars(
            if (rawText.length > MAX_INPUT_CHARS) rawText.substring(0, MAX_INPUT_CHARS) else rawText,
        )

        val allLines = boundedText.split('\n')
        if (allLines.size > MAX_LINES) {
            truncated = true
        }
        val lines = allLines.take(MAX_LINES)
        var totalTokenBudget = 0

        for (rawLine in lines) {
            if (totalTokenBudget >= MAX_TOTAL_TOKENS) {
                truncated = true
                break
            }
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            // Capture energy OBIS codes present on this line (e.g. 1.8.0, 2.8.0, 1.8.1, 1.8.2).
            val lineObisCodes = energyObisPattern.findAll(line)
                .map { it.groupValues[1] }
                .toList()
            detectedObisSet.addAll(lineObisCodes)
            var lineObisHint = lineObisCodes.firstOrNull()

            // Remove known non-reading patterns before tokenizing (strictly linear-time replacements).
            val scrubbedLine = scrubKnownNoise(line)
            if (scrubbedLine.isBlank()) continue

            val rawTokens = splitLineTokens(scrubbedLine)
            if (rawTokens.size > MAX_TOKENS_PER_LINE) {
                truncated = true
            }
            val tokens = rawTokens.take(MAX_TOKENS_PER_LINE)

            val hasLargerNumericOnLine = tokens.any { tok ->
                val norm = normalizeNumericToken(trimTokenDelimiters(tok))
                norm != null && norm.replace(".", "").length >= 4
            }

            val normalizedTokens = mutableListOf<String?>()
            var skipNextNumeric = false

            for ((tokenIndex, rawToken) in tokens.withIndex()) {
                if (totalTokenBudget >= MAX_TOTAL_TOKENS) {
                    truncated = true
                    break
                }
                totalTokenBudget++

                val token = trimTokenDelimiters(rawToken)
                if (token.isEmpty()) {
                    normalizedTokens.add(null)
                    continue
                }
                if (token.length > MAX_TOKEN_LENGTH) {
                    truncated = true
                    normalizedTokens.add(null)
                    continue
                }

                if (isSerialOrYearLabel(token)) {
                    skipNextNumeric = true
                    normalizedTokens.add(null)
                    continue
                }

                // Skip DIN alphanumeric meter IDs (e.g. 1EMH0012345678, 1ISK00987654).
                if (dinSerialPrefixPattern.matches(token)) {
                    skipNextNumeric = false
                    normalizedTokens.add(null)
                    continue
                }

                val normalized = normalizeNumericToken(token)
                if (normalized == null) {
                    if (token != "-" && token != "=") {
                        skipNextNumeric = false
                    }
                    normalizedTokens.add(null)
                    continue
                }

                if (skipNextNumeric) {
                    skipNextNumeric = false
                    normalizedTokens.add(null)
                    continue
                }

                val matchedDotlessObis = classifyDotlessObisArtifact(
                    normalizedToken = normalized,
                    bounds = null,
                    maxNumericHeight = 0f,
                    hasLargerNumericOnLine = hasLargerNumericOnLine,
                    isFirstTokenOnLine = tokenIndex == 0,
                    latestValue = latestValue,
                    context = context,
                )
                if (matchedDotlessObis != null) {
                    detectedObisSet.add(matchedDotlessObis)
                    if (lineObisHint == null) lineObisHint = matchedDotlessObis
                    normalizedTokens.add(null)
                    continue
                }

                if (isClippedLeftObisFragment(
                        normalizedToken = normalized,
                        bounds = null,
                        maxNumericHeight = 0f,
                        hasLargerNumericOnLine = hasLargerNumericOnLine,
                        isFirstTokenOnLine = tokenIndex == 0,
                    )
                ) {
                    normalizedTokens.add(null)
                    continue
                }

                normalizedTokens.add(normalized)
                emitTokenCandidates(
                    rawToken = token,
                    normalizedToken = normalized,
                    lineObisHint = lineObisHint,
                    bounds = null,
                    context = context,
                    latestValue = latestValue,
                    target = extracted,
                )
            }

            // Detect space-separated roller dials on the same line (e.g., "01234 567" or "04521 8").
            emitSpaceSeparatedRollerCandidates(
                rawTokens = tokens,
                normalizedTokens = normalizedTokens,
                lineObisHint = lineObisHint,
                target = extracted,
            )
        }

        return truncated
    }

    /**
     * Returns the canonical OBIS code (`1.8.0`, `1.8.1`, `1.8.2`, `2.8.0`, …) when [normalizedToken]
     * is almost certainly a dotless or partially dotted OBIS label rather than a real meter reading.
     */
    private fun classifyDotlessObisArtifact(
        normalizedToken: String,
        bounds: NormalizedRect?,
        maxNumericHeight: Float,
        hasLargerNumericOnLine: Boolean,
        isFirstTokenOnLine: Boolean,
        latestValue: BigDecimal?,
        context: OcrParseContext,
    ): String? {
        val truncatedCode = truncatedObisToCanonical[normalizedToken]
        if (truncatedCode != null) {
            if (bounds != null) {
                val isLeftMargin = bounds.left < 0.26f && bounds.centerX < 0.34f
                val isMuchSmaller = maxNumericHeight > 0f && bounds.height < maxNumericHeight * 0.72f
                if (isLeftMargin && bounds.height < 0.36f || isMuchSmaller) {
                    return truncatedCode
                }
            } else if (isFirstTokenOnLine && hasLargerNumericOnLine) {
                return truncatedCode
            }
            return null
        }

        val canonicalObis = dotlessObisToCanonical[normalizedToken] ?: return null

        // Bounding-box evidence: reject at left edge, small solitary hits, or smaller than main digits.
        if (bounds != null) {
            val isLeftMargin = bounds.left < 0.26f && bounds.centerX < 0.34f
            val isSmallSolitary = bounds.height < 0.36f
            val isMuchSmallerThanMain = maxNumericHeight > 0f && bounds.height < maxNumericHeight * 0.72f
            if (isLeftMargin || isSmallSolitary || isMuchSmallerThanMain) {
                return canonicalObis
            }
        }

        // Line-level context: leading "180" / "280" / "18.0" followed by a full meter reading on the same line.
        if (isFirstTokenOnLine && hasLargerNumericOnLine) {
            return canonicalObis
        }

        // Plain-text fallback (without boxes) on OBIS-bearing electricity registers: solitary "180"/"280"/"18.0"/"1.80".
        val isElectricityObisRegister = context.obisCode != null ||
            context.registerRole.defaultObisCode != null

        if (isElectricityObisRegister && bounds == null && !hasLargerNumericOnLine) {
            val parsedVal = parsePositiveBigDecimal(normalizedToken)
            if (latestValue == null || (parsedVal != null && latestValue > parsedVal.add(BigDecimal("50")))) {
                return canonicalObis
            }
        }

        return null
    }

    /**
     * Identifies left-edge clipped OBIS suffixes (`"8.0"`, `"8.1"`, `"8.2"` from `"1.8.0"`/`"2.8.0"`)
     * strictly when spatial/line context proves they are edge annotations rather than genuine readings.
     */
    private fun isClippedLeftObisFragment(
        normalizedToken: String,
        bounds: NormalizedRect?,
        maxNumericHeight: Float,
        hasLargerNumericOnLine: Boolean,
        isFirstTokenOnLine: Boolean,
    ): Boolean {
        if (normalizedToken !in clippedLeftObisSuffixes) return false
        if (bounds != null) {
            val isLeftMargin = bounds.left < 0.26f && bounds.centerX < 0.34f
            val isMuchSmaller = maxNumericHeight > 0f && bounds.height < maxNumericHeight * 0.72f
            if (isMuchSmaller) return true
            if (isLeftMargin && (bounds.height < 0.42f || hasLargerNumericOnLine)) return true
            return false
        }
        return isFirstTokenOnLine && hasLargerNumericOnLine
    }

    private fun trimTokenDelimiters(rawToken: String): String =
        rawToken.trim().trim('(', ')', '[', ']', '{', '}', ';', ':', '"', '\'', '*')

    private fun sanitizeControlChars(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when {
                ch == '\r' -> sb.append('\n')
                ch == '\n' || ch == '\t' -> sb.append(ch)
                ch.code >= 0x20 && ch.code != 0x7F -> sb.append(ch)
                else -> sb.append(' ')
            }
        }
        return sb.toString()
    }

    private fun scrubKnownNoise(line: String): String {
        var result = anyObisPattern.replace(line, " ")
        result = dmyDatePattern.replace(result, " ")
        result = isoDatePattern.replace(result, " ")
        result = slashDatePattern.replace(result, " ")
        result = timePattern.replace(result, " ")
        result = electricalSpecPattern.replace(result, " ")
        result = meterFlowSpecPattern.replace(result, " ")
        result = phaseIndicatorPattern.replace(result, " ")
        return result
    }

    private fun splitLineTokens(line: String): List<String> {
        val tokens = mutableListOf<String>()
        var start = -1
        for (i in line.indices) {
            val isWs = line[i].isWhitespace()
            if (!isWs && start < 0) {
                start = i
            } else if (isWs && start >= 0) {
                tokens.add(line.substring(start, i))
                start = -1
            }
        }
        if (start >= 0) {
            tokens.add(line.substring(start))
        }
        return tokens
    }

    private fun isSerialOrYearLabel(token: String): Boolean {
        val lowered = token.lowercase()
        if (serialLabelPattern.matches(lowered)) return true
        return lowered.startsWith("nr.") ||
            lowered.startsWith("no.") ||
            lowered.startsWith("s/n") ||
            lowered.startsWith("fabr.") ||
            lowered.startsWith("zähler-nr") ||
            lowered.startsWith("zaehler-nr") ||
            lowered.startsWith("baujahr")
    }

    /**
     * Conservatively normalizes a single token into a dot-decimal string (e.g. `"01234.5"` or `"01234567"`).
     * Returns `null` if the token is non-numeric prose, an alphanumeric serial ID, or out of length bounds.
     */
    internal fun normalizeNumericToken(rawToken: String): String? {
        if (rawToken.isEmpty() || rawToken.length > 20) return null

        // Strip trailing unit glued directly to digits (e.g., "12345,6kWh", "04521m3", or
        // right-edge clipped "007573k" / "007573kw" when preceded by >= 3 characters).
        var unitStripped = trailingUnitPattern.replace(rawToken, "")
        if (unitStripped == rawToken) {
            val clippedStripped = clippedTrailingEnergyUnitPattern.replace(rawToken, "")
            if (clippedStripped != rawToken && clippedStripped.length >= 3) {
                unitStripped = clippedStripped
            }
        }
        if (unitStripped.isEmpty() || unitStripped.length > 16) return null

        // Count real digits vs confusable chars; reject immediately on non-confusable letters.
        var realDigitCount = 0
        var totalAlphaNum = 0
        var separatorCount = 0
        val mapped = StringBuilder(unitStripped.length)

        for (ch in unitStripped) {
            when (ch) {
                in '0'..'9' -> {
                    realDigitCount++
                    totalAlphaNum++
                    mapped.append(ch)
                }

                '.', ',' -> {
                    separatorCount++
                    if (separatorCount > 2) return null
                    mapped.append(ch)
                }

                'O', 'o', 'Q' -> {
                    totalAlphaNum++
                    mapped.append('0')
                }

                'I', 'l', '|', '!' -> {
                    totalAlphaNum++
                    mapped.append('1')
                }

                'S', 's' -> {
                    totalAlphaNum++
                    mapped.append('5')
                }

                'B' -> {
                    totalAlphaNum++
                    mapped.append('8')
                }

                else -> return null
            }
        }

        if (totalAlphaNum == 0 || realDigitCount == 0) return null
        // Require at least 2 genuine ASCII digits and >= 1/3 real digits whenever OCR substitution was applied,
        // so words like "OBIS", "SOL", "BILL", "B1LL" never parse as numbers while "O4S2B,l" (2/6 digits) succeeds.
        if (realDigitCount < totalAlphaNum && (realDigitCount < 2 || realDigitCount * 3 < totalAlphaNum)) {
            return null
        }

        val candidateStr = mapped.toString()
        if (candidateStr.startsWith('.') || candidateStr.startsWith(',') || candidateStr.endsWith('.') || candidateStr.endsWith(',')) {
            return null
        }

        val normalizedSep = normalizeSeparators(candidateStr) ?: return null
        return if (decimalNumberPattern.matches(normalizedSep)) normalizedSep else null
    }

    private fun normalizeSeparators(input: String): String? {
        val dotCount = input.count { it == '.' }
        val commaCount = input.count { it == ',' }

        return when {
            dotCount == 0 && commaCount == 0 -> input

            dotCount == 1 && commaCount == 0 -> {
                val parts = input.split('.')
                if (parts[0].isEmpty() || parts[1].isEmpty()) return null
                "${parts[0]}.${parts[1]}"
            }

            commaCount == 1 && dotCount == 0 -> {
                val parts = input.split(',')
                if (parts[0].isEmpty() || parts[1].isEmpty()) return null
                "${parts[0]}.${parts[1]}"
            }

            dotCount == 1 && commaCount == 1 -> {
                val lastDot = input.lastIndexOf('.')
                val lastComma = input.lastIndexOf(',')
                if (lastComma > lastDot) {
                    val beforeComma = input.substring(0, lastComma)
                    val afterComma = input.substring(lastComma + 1)
                    val groups = beforeComma.split('.')
                    if (groups.size == 2 && groups[0].length in 1..3 && groups[1].length == 3) {
                        "${groups[0]}${groups[1]}.$afterComma"
                    } else {
                        null
                    }
                } else {
                    val beforeDot = input.substring(0, lastDot)
                    val afterDot = input.substring(lastDot + 1)
                    val groups = beforeDot.split(',')
                    if (groups.size == 2 && groups[0].length in 1..3 && groups[1].length == 3) {
                        "${groups[0]}${groups[1]}.$afterDot"
                    } else {
                        null
                    }
                }
            }

            dotCount == 2 && commaCount == 0 -> {
                val groups = input.split('.')
                if (groups[0].length in 1..3 && groups[1].length == 3 && groups[2].length == 3) {
                    "${groups[0]}${groups[1]}${groups[2]}"
                } else {
                    null
                }
            }

            else -> null
        }
    }

    private fun emitTokenCandidates(
        rawToken: String,
        normalizedToken: String,
        lineObisHint: String?,
        bounds: NormalizedRect?,
        context: OcrParseContext,
        latestValue: BigDecimal?,
        target: MutableList<RawCandidate>,
    ) {
        val hasExplicitDecimal = normalizedToken.contains('.')

        if (hasExplicitDecimal) {
            val parsed = parsePositiveBigDecimal(normalizedToken) ?: return
            target.add(
                RawCandidate(
                    value = parsed,
                    canonicalKey = canonicalKey(parsed),
                    rawMatchedText = rawToken,
                    rawDigitString = normalizedToken.replace(".", ""),
                    inferredDecimal = false,
                    matchedObisCode = lineObisHint,
                    normalizedBounds = bounds,
                ),
            )
            return
        }

        if (!pureDigitsPattern.matches(normalizedToken)) return
        val digitLen = normalizedToken.length

        // Pure 10-digit numbers without decimal separator are almost always serial numbers,
        // unless a roller-decimal split (e.g. 7 integer + 3 decimal) applies.
        val allowRawInteger = digitLen <= 9

        if (allowRawInteger) {
            val parsed = parsePositiveBigDecimal(normalizedToken)
            if (parsed != null) {
                target.add(
                    RawCandidate(
                        value = parsed,
                        canonicalKey = canonicalKey(parsed),
                        rawMatchedText = rawToken,
                        rawDigitString = normalizedToken,
                        inferredDecimal = false,
                        matchedObisCode = lineObisHint,
                        normalizedBounds = bounds,
                    ),
                )
            }
        }

        // Generate secondary roller-dial decimal candidate(s) when ML Kit missed the
        // separator between integer rollers and red fractional rollers (e.g. "01234567" -> "1234.567").
        emitInferredRollerDecimals(
            rawToken = rawToken,
            digits = normalizedToken,
            lineObisHint = lineObisHint,
            bounds = bounds,
            context = context,
            latestValue = latestValue,
            target = target,
        )
    }

    private fun emitInferredRollerDecimals(
        rawToken: String,
        digits: String,
        lineObisHint: String?,
        bounds: NormalizedRect?,
        context: OcrParseContext,
        latestValue: BigDecimal?,
        target: MutableList<RawCandidate>,
    ) {
        val len = digits.length
        if (len < 4 || len > 10) return

        val splitIndices = LinkedHashSet<Int>()

        val rollover = context.rolloverDigits
        if (rollover != null && len > rollover && (len - rollover) in 1..3) {
            splitIndices.add(rollover)
        }

        if (latestValue != null && latestValue >= BigDecimal.ZERO) {
            val prevIntDigits = latestValue.toBigInteger().toString().length
            val leadingZeros = digits.takeWhile { it == '0' }.length

            val candidateSplits = listOf(
                leadingZeros + prevIntDigits,
                leadingZeros + prevIntDigits + 1,
                prevIntDigits,
                prevIntDigits + 1,
            )
            for (split in candidateSplits) {
                val fracLen = len - split
                if (split >= 1 && fracLen in 1..3 && (rollover == null || split <= rollover)) {
                    splitIndices.add(split)
                }
            }
        } else if (rollover == null &&
            (context.registerRole == RegisterRole.GAS_VOLUME || context.registerRole == RegisterRole.WATER_VOLUME) &&
            len == 8 &&
            digits.startsWith('0')
        ) {
            splitIndices.add(5)
        }

        for (split in splitIndices) {
            val intPart = digits.substring(0, split)
            val fracPart = digits.substring(split)
            val parsed = parsePositiveBigDecimal("$intPart.$fracPart") ?: continue
            target.add(
                RawCandidate(
                    value = parsed,
                    canonicalKey = canonicalKey(parsed),
                    rawMatchedText = rawToken,
                    rawDigitString = digits,
                    inferredDecimal = true,
                    matchedObisCode = lineObisHint,
                    normalizedBounds = bounds,
                ),
            )
        }
    }

    private fun emitSpaceSeparatedRollerCandidates(
        rawTokens: List<String>,
        normalizedTokens: List<String?>,
        lineObisHint: String?,
        target: MutableList<RawCandidate>,
    ) {
        if (normalizedTokens.size < 2) return
        for (i in 0 until normalizedTokens.lastIndex) {
            val left = normalizedTokens[i] ?: continue
            val right = normalizedTokens[i + 1] ?: continue
            if (left.contains('.') || right.contains('.')) continue
            if (!pureDigitsPattern.matches(left) || !pureDigitsPattern.matches(right)) continue
            if (left.length !in 3..7 || right.length !in 1..3) continue

            val combinedRaw = "${rawTokens[i]} ${rawTokens[i + 1]}"

            val decimalVal = parsePositiveBigDecimal("$left.$right")
            if (decimalVal != null) {
                target.add(
                    RawCandidate(
                        value = decimalVal,
                        canonicalKey = canonicalKey(decimalVal),
                        rawMatchedText = combinedRaw,
                        rawDigitString = left + right,
                        inferredDecimal = true,
                        spaceSeparatedRoller = true,
                        matchedObisCode = lineObisHint,
                    ),
                )
            }

            if (left.length + right.length <= 8) {
                val joinedVal = parsePositiveBigDecimal(left + right)
                if (joinedVal != null) {
                    target.add(
                        RawCandidate(
                            value = joinedVal,
                            canonicalKey = canonicalKey(joinedVal),
                            rawMatchedText = combinedRaw,
                            rawDigitString = left + right,
                            inferredDecimal = true,
                            matchedObisCode = lineObisHint,
                        ),
                    )
                }
            }
        }
    }

    private fun scoreCandidate(
        raw: RawCandidate,
        context: OcrParseContext,
        latestValue: BigDecimal?,
        maxNumericHeight: Float,
    ): OcrReadingCandidate {
        val status: OcrPlausibilityStatus
        var score = 0

        val hasHistory = context.existingReadings.isNotEmpty()
        val report = ReadingPlausibilityChecker.check(
            candidateDate = context.candidateDate,
            candidateValue = raw.value,
            isRolloverMarked = false,
            existingReadings = context.existingReadings,
            registerRole = context.registerRole,
            rolloverDigits = context.rolloverDigits,
            asOfDate = context.asOfDate,
        )

        if (report.hasErrors) {
            status = OcrPlausibilityStatus.IMPLAUSIBLE
            score -= 80
        } else if (!hasHistory) {
            status = OcrPlausibilityStatus.NO_HISTORY
            score += 45
        } else {
            val hasRolloverHint = report.findings.any { it is PlausibilityFinding.LikelyRolloverDetected }
            val hasBackwards = report.findings.any {
                it is PlausibilityFinding.BackwardsReading || it is PlausibilityFinding.ExceedsNextReading
            }
            val hasJump = report.findings.any { it is PlausibilityFinding.ImplausibleJump }
            val hasZero = report.findings.any { it is PlausibilityFinding.ZeroConsumption }

            when {
                report.isClean -> {
                    status = OcrPlausibilityStatus.PLAUSIBLE
                    score += 100
                    if (report.estimatedDelta != null && report.estimatedDelta > BigDecimal.ZERO) {
                        score += 15
                    } else if (hasZero) {
                        score += 6
                    }
                }

                hasRolloverHint && !hasJump -> {
                    status = OcrPlausibilityStatus.WARNING
                    score += 75
                }

                !hasBackwards && !hasJump -> {
                    status = OcrPlausibilityStatus.PLAUSIBLE
                    score += 92
                }

                hasJump && !hasBackwards -> {
                    status = OcrPlausibilityStatus.WARNING
                    score += 25
                }

                else -> {
                    status = OcrPlausibilityStatus.WARNING
                    score += 15
                    if (latestValue != null &&
                        latestValue > BigDecimal.ZERO &&
                        raw.value.compareTo(BigDecimal.ZERO) == 0
                    ) {
                        // Strongly de-prioritize a cycling-display "000000" (e.g. empty 2.8.0 PV
                        // register) when scanning a register with positive reading history.
                        score -= 35
                    }
                }
            }
        }

        if (!raw.inferredDecimal) {
            score += 6
        } else if (raw.spaceSeparatedRoller) {
            score += 8
        }

        if (raw.matchedObisCode != null && context.obisCode != null) {
            if (raw.matchedObisCode == context.obisCode) {
                score += 16
            } else {
                score -= 22
            }
        }

        val intDigits = raw.value.toBigInteger().toString().length
        val rollover = context.rolloverDigits
        if (rollover != null) {
            if (intDigits <= rollover) {
                score += 8
            }
            if (raw.rawDigitString.length in rollover..(rollover + 3)) {
                score += 4
            }
        }

        if (raw.rawDigitString.length >= 4) {
            score += 6
        } else if (latestValue != null && latestValue >= BigDecimal("100") && raw.value < BigDecimal("100")) {
            score -= 10
        }

        if (latestValue != null && raw.value >= latestValue && status == OcrPlausibilityStatus.PLAUSIBLE) {
            val delta = raw.value.subtract(latestValue)
            score += when {
                delta <= BigDecimal("500") -> 6
                delta <= BigDecimal("5000") -> 3
                else -> 0
            }
        }

        // Layout-aware prioritization when ML Kit bounding boxes are available:
        // prioritize tall digit blocks in the main central zone and de-prioritize tiny left-edge annotations.
        val bounds = raw.normalizedBounds
        if (bounds != null) {
            score += when {
                bounds.height >= 0.45f -> 18
                bounds.height >= 0.32f -> 10
                bounds.height < 0.22f -> -14
                else -> 0
            }

            if (maxNumericHeight > 0f) {
                val relHeight = bounds.height / maxNumericHeight
                score += when {
                    relHeight >= 0.85f -> 10
                    relHeight < 0.60f -> -16
                    else -> 0
                }
            }

            score += when {
                bounds.centerX in 0.30f..0.82f -> 10
                bounds.centerX < 0.25f -> -18
                else -> 0
            }

            if (bounds.left < 0.18f && bounds.right < 0.34f && bounds.height < 0.38f) {
                score -= 12
            }

            score += if (bounds.centerY in 0.18f..0.84f) 4 else -6
        }

        return OcrReadingCandidate(
            value = raw.value,
            canonicalKey = raw.canonicalKey,
            rawMatchedText = raw.rawMatchedText,
            inferredDecimal = raw.inferredDecimal,
            matchedObisCode = raw.matchedObisCode,
            score = score,
            plausibilityStatus = status,
            plausibilityReport = report,
            normalizedBounds = bounds,
        )
    }

    private fun isBetterRawRepresentation(
        candidate: RawCandidate,
        existing: RawCandidate,
        expectedObis: String?,
    ): Boolean {
        val candidateObisMatch = expectedObis != null && candidate.matchedObisCode == expectedObis
        val existingObisMatch = expectedObis != null && existing.matchedObisCode == expectedObis
        if (candidateObisMatch != existingObisMatch) return candidateObisMatch
        if (candidate.inferredDecimal != existing.inferredDecimal) return !candidate.inferredDecimal
        if (candidate.spaceSeparatedRoller != existing.spaceSeparatedRoller) return candidate.spaceSeparatedRoller
        val candH = candidate.normalizedBounds?.height ?: 0f
        val existH = existing.normalizedBounds?.height ?: 0f
        if (abs(candH - existH) > 0.05f) return candH > existH
        return candidate.rawDigitString.length > existing.rawDigitString.length
    }

    private fun parsePositiveBigDecimal(normalizedDotDecimal: String): BigDecimal? =
        runCatching {
            val bd = BigDecimal(normalizedDotDecimal)
            if (bd < BigDecimal.ZERO) null else bd
        }.getOrNull()

    internal fun canonicalKey(value: BigDecimal): String {
        val stripped = value.stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) {
            "0"
        } else {
            stripped.toPlainString()
        }
    }
}
