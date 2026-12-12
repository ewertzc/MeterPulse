package com.meterpulse.app.domain.ocr

/**
 * Sliding-window frame stabilizer for live OCR scanning.
 *
 * Requires [requiredMatches] consistent canonical readings within the most recent [windowSize]
 * frames before declaring [OcrStabilityState.LOCKED], eliminating transient single-frame OCR flicker.
 */
class OcrReadingStabilizer(
    private val windowSize: Int = DEFAULT_WINDOW_SIZE,
    private val requiredMatches: Int = DEFAULT_REQUIRED_MATCHES,
    private val maxConsecutiveMisses: Int = DEFAULT_MAX_CONSECUTIVE_MISSES,
) {
    init {
        require(windowSize >= 1) { "windowSize must be >= 1" }
        require(requiredMatches in 1..windowSize) { "requiredMatches must be in 1..windowSize" }
        require(maxConsecutiveMisses >= 1) { "maxConsecutiveMisses must be >= 1" }
    }

    private val recentFrames = ArrayDeque<OcrReadingCandidate>(windowSize)
    private var consecutiveMisses = 0
    private var lastObisCodes: List<String> = emptyList()

    fun reset() {
        recentFrames.clear()
        consecutiveMisses = 0
        lastObisCodes = emptyList()
    }

    fun pushFrame(parseResult: OcrParseResult): OcrStabilizerSnapshot {
        if (parseResult.detectedObisCodes.isNotEmpty()) {
            lastObisCodes = parseResult.detectedObisCodes
        }

        val top = parseResult.topCandidate
        if (top == null) {
            consecutiveMisses++
            if (consecutiveMisses >= maxConsecutiveMisses) {
                recentFrames.clear()
                return OcrStabilizerSnapshot(
                    state = OcrStabilityState.SCANNING,
                    bestCandidate = null,
                    alternativeCandidates = emptyList(),
                    detectedObisCodes = parseResult.detectedObisCodes,
                    consistentHitCount = 0,
                    requiredHitCount = requiredMatches,
                )
            }
            return buildCurrentSnapshot(
                latestAlternatives = emptyList(),
                detectedObis = lastObisCodes,
            )
        }

        consecutiveMisses = 0
        if (recentFrames.size >= windowSize) {
            recentFrames.removeFirst()
        }
        recentFrames.addLast(top)

        return buildCurrentSnapshot(
            latestAlternatives = parseResult.candidates,
            detectedObis = if (parseResult.detectedObisCodes.isNotEmpty()) {
                parseResult.detectedObisCodes
            } else {
                lastObisCodes
            },
        )
    }

    private fun buildCurrentSnapshot(
        latestAlternatives: List<OcrReadingCandidate>,
        detectedObis: List<String>,
    ): OcrStabilizerSnapshot {
        if (recentFrames.isEmpty()) {
            return OcrStabilizerSnapshot(
                state = OcrStabilityState.SCANNING,
                bestCandidate = null,
                alternativeCandidates = latestAlternatives,
                detectedObisCodes = detectedObis,
                consistentHitCount = 0,
                requiredHitCount = requiredMatches,
            )
        }

        // Pick the best canonical candidate in the sliding window:
        // 1. Prefer PLAUSIBLE candidates over WARNING/IMPLAUSIBLE (prevents cycling 000000 displays
        //    from overriding a plausible reading like 7.413 kWh when previousReading > 0).
        // 2. Avoid selecting a non-plausible zero reading over any non-zero candidate.
        // 3. Within the same plausibility tier, rank by vote count, then highest score, then recency.
        val grouped = recentFrames.groupBy { it.canonicalKey }
        val winnerEntry = grouped.entries.maxWith(
            compareBy<Map.Entry<String, List<OcrReadingCandidate>>> { entry ->
                entry.value.any { it.plausibilityStatus == OcrPlausibilityStatus.PLAUSIBLE }
            }
                .thenBy { entry ->
                    val rep = entry.value.last()
                    !(rep.value.compareTo(java.math.BigDecimal.ZERO) == 0 &&
                        (rep.plausibilityStatus == OcrPlausibilityStatus.WARNING ||
                            rep.plausibilityStatus == OcrPlausibilityStatus.IMPLAUSIBLE))
                }
                .thenBy { it.value.size }
                .thenBy { it.value.maxOf { c -> c.score } }
                .thenBy { recentFrames.indexOfLast { c -> c.canonicalKey == it.key } },
        )

        val hitCount = winnerEntry.value.size
        val bestCandidate = winnerEntry.value.last()

        val state = when {
            hitCount >= requiredMatches -> OcrStabilityState.LOCKED
            hitCount >= 1 -> OcrStabilityState.STABILIZING
            else -> OcrStabilityState.SCANNING
        }

        val alternatives = buildList {
            add(bestCandidate)
            for (alt in latestAlternatives) {
                if (none { it.canonicalKey == alt.canonicalKey }) {
                    add(alt)
                }
            }
        }

        return OcrStabilizerSnapshot(
            state = state,
            bestCandidate = bestCandidate,
            alternativeCandidates = alternatives,
            detectedObisCodes = detectedObis,
            consistentHitCount = hitCount.coerceAtMost(requiredMatches),
            requiredHitCount = requiredMatches,
        )
    }

    companion object {
        const val DEFAULT_WINDOW_SIZE: Int = 5
        const val DEFAULT_REQUIRED_MATCHES: Int = 3
        const val DEFAULT_MAX_CONSECUTIVE_MISSES: Int = 3
    }
}
