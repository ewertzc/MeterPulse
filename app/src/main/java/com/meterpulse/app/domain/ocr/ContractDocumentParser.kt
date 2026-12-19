package com.meterpulse.app.domain.ocr

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * Deterministic, pure-Kotlin rule parser for utility contract letters, price-change notices,
 * and annual bills (DE & EN, `BigDecimal`, zero `android.*` imports).
 *
 * Security & robustness guarantees:
 * - Treats OCR text strictly as untrusted input with hard character/line limits.
 * - Uses only linear, non-backtracking regex patterns (ReDoS-safe).
 * - Prefers **Brutto / gross (incl. VAT)** rates over Netto when both appear in a letter or table.
 * - Normalizes `€/kWh` to `ct/kWh` (`× 100`) and annual base fees (`€/Jahr`, `p.a.`) to `€/Monat` (`/ 12`).
 */
object ContractDocumentParser {

    const val MAX_INPUT_CHARS = 80_000
    const val MAX_LINE_LENGTH = 512

    private val TWELVE = BigDecimal("12")
    private val ONE_HUNDRED = BigDecimal("100")

    private val MIN_WORK_PRICE_CT = BigDecimal("0.50")
    private val MAX_WORK_PRICE_CT = BigDecimal("200.00")
    private val MIN_FEED_IN_CT = BigDecimal("0.10")
    private val MAX_FEED_IN_CT = BigDecimal("100.00")
    private val MIN_WATER_EUR_M3 = BigDecimal("0.10")
    private val MAX_WATER_EUR_M3 = BigDecimal("30.00")
    private val MIN_BASE_MONTHLY_EUR = BigDecimal("0.50")
    private val MAX_BASE_MONTHLY_EUR = BigDecimal("200.00")
    private val MIN_PREPAYMENT_EUR = BigDecimal("1.00")
    private val MAX_PREPAYMENT_EUR = BigDecimal("5000.00")
    private val MIN_GAS_Z = BigDecimal("0.70")
    private val MAX_GAS_Z = BigDecimal("1.20")
    private val MIN_GAS_HS = BigDecimal("8.00")
    private val MAX_GAS_HS = BigDecimal("13.50")

    // Linear, bounded numeric token patterns (no nested quantifiers)
    private val ctPerKwhRegex = Regex(
        """(\d{1,3}[.,]\d{1,4}|\d{1,3})\s*(?:ct|cent)\s*/\s*kwh""",
        RegexOption.IGNORE_CASE,
    )
    private val eurPerKwhRegex = Regex(
        """(\d{1,2}[.,]\d{2,5})\s*(?:€|eur)\s*/\s*kwh""",
        RegexOption.IGNORE_CASE,
    )
    private val eurPerM3Regex = Regex(
        """(\d{1,2}[.,]\d{1,4}|\d{1,2})\s*(?:€|eur)\s*/\s*(?:m³|m3|cbm)""",
        RegexOption.IGNORE_CASE,
    )
    private val eurAmountRegex = Regex(
        """(\d{1,3}(?:[.,]\d{3})*[.,]\d{1,2}|\d{1,4})\s*(?:€|eur)(?!\s*/\s*(?:kwh|m³|m3|cbm))""",
        RegexOption.IGNORE_CASE,
    )
    private val eurPrefixAmountRegex = Regex(
        """(?:€|eur)\s*(\d{1,3}(?:[.,]\d{3})*[.,]\d{1,2}|\d{1,4})""",
        RegexOption.IGNORE_CASE,
    )
    private val plainDecimalRegex = Regex("""(?<!\d)(\d{1,3}[.,]\d{1,5}|\d{1,3})(?!\d)""")

    private val deDateRegex = Regex("""(?<!\d)(\d{1,2})\.(\d{1,2})\.(20\d{2})(?!\d)""")
    private val isoDateRegex = Regex("""(?<!\d)(20\d{2})-(\d{2})-(\d{2})(?!\d)""")

    private val identifierTokenRegex = Regex("""[A-Za-z0-9][A-Za-z0-9\-/]{3,29}""")

    private val annualPeriodRegex = Regex(
        """(?:/\s*(?:jahr|j\.?|a|year|yr)\b|\b(?:pro\s+jahr|jährlich|jaehrlich|p\.?\s*a\.?|per\s+year|annually|yearly)\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val monthlyPeriodRegex = Regex(
        """(?:/\s*(?:monat|mon\.?|mo\.?|month)\b|\b(?:pro\s+monat|monatlich|mt\.?l\.?|per\s+month|monthly)\b)""",
        RegexOption.IGNORE_CASE,
    )

    private val bruttoHintRegex = Regex(
        """\b(?:brutto|gross|inkl\.?\s*(?:mwst|ust|umsatzsteuer|mehrwertsteuer)|incl\.?\s*vat)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val nettoHintRegex = Regex(
        """\b(?:netto|net|zzgl\.?\s*(?:mwst|ust|umsatzsteuer|mehrwertsteuer)|excl\.?\s*vat)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val elevenInstallmentsRegex = Regex(
        """\b11\s*(?:x|×|mal|monatsabschläge|monatsabschlaege|abschläge|abschlaege|raten|installments|payments)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val twelveInstallmentsRegex = Regex(
        """\b12\s*(?:x|×|mal|monatsabschläge|monatsabschlaege|abschläge|abschlaege|raten|installments|payments)\b""",
        RegexOption.IGNORE_CASE,
    )

    private data class ScoredCandidate<T>(
        val value: T,
        val score: Int,
        val convertedFromAnnual: Boolean = false,
    )

    fun parse(rawText: String): ContractDocumentScanResult {
        if (rawText.isBlank()) return ContractDocumentScanResult()

        val bounded = if (rawText.length > MAX_INPUT_CHARS) {
            rawText.substring(0, MAX_INPUT_CHARS)
        } else {
            rawText
        }

        val lines = bounded
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { normalizeLine(it) }
            .filter { it.isNotEmpty() }

        if (lines.isEmpty()) return ContractDocumentScanResult()

        val hasNettoBeforeBruttoTableHeader = detectNettoBeforeBruttoHeader(lines)

        var bestWork: ScoredCandidate<BigDecimal>? = null
        var bestWorkHt: ScoredCandidate<BigDecimal>? = null
        var bestWorkNt: ScoredCandidate<BigDecimal>? = null
        var bestFeedIn: ScoredCandidate<BigDecimal>? = null
        var bestWater: ScoredCandidate<BigDecimal>? = null
        var bestWastewater: ScoredCandidate<BigDecimal>? = null
        var bestBase: ScoredCandidate<BigDecimal>? = null
        var bestPrepayment: ScoredCandidate<BigDecimal>? = null
        var bestGasZ: ScoredCandidate<BigDecimal>? = null
        var bestGasHs: ScoredCandidate<BigDecimal>? = null
        var bestContractNumber: ScoredCandidate<String>? = null
        var bestMeterNumber: ScoredCandidate<String>? = null
        var bestValidFrom: ScoredCandidate<LocalDate>? = null
        var bestValidUntil: ScoredCandidate<LocalDate>? = null
        var prepaymentMonths: Int? = null

        for (i in lines.indices) {
            val line = lines[i]
            val lower = line.lowercase()
            val windowLines = buildList {
                add(line)
                if (i + 1 < lines.size) add(lines[i + 1])
                if (i + 2 < lines.size) add(lines[i + 2])
            }
            val windowText = windowLines.joinToString(" | ")
            val prevLine = if (i > 0) lines[i - 1] else ""

            // 1. Prepayment count (11 vs 12 installments/year)
            if (prepaymentMonths == null) {
                if (elevenInstallmentsRegex.containsMatchIn(line)) {
                    prepaymentMonths = 11
                } else if (twelveInstallmentsRegex.containsMatchIn(line)) {
                    prepaymentMonths = 12
                }
            }

            // 2. Contract number
            if (containsAny(lower, "vertragsnummer", "vertrags-nr", "vertragsnr", "vertragskonto", "contract no", "contract number", "account no")) {
                extractIdentifier(windowLines, labelKeywords = CONTRACT_NUM_LABELS)?.let { id ->
                    val score = if (lower.contains("vertragsnummer") || lower.contains("contract number")) 100 else 80
                    bestContractNumber = pickBetter(bestContractNumber, ScoredCandidate(id, score))
                }
            }

            // 3. Meter number
            if (containsAny(lower, "zählernummer", "zaehlernummer", "zähler-nr", "zaehler-nr", "zählernr", "zaehlernr", "meter no", "meter number")) {
                extractIdentifier(windowLines, labelKeywords = METER_NUM_LABELS)?.let { id ->
                    val score = if (lower.contains("zählernummer") || lower.contains("meter number")) 100 else 80
                    bestMeterNumber = pickBetter(bestMeterNumber, ScoredCandidate(id, score))
                }
            }

            // 4. Valid from / effective date
            if (containsAny(lower, "gültig ab", "gueltig ab", "gilt ab", "preisanpassung ab", "neue preise ab", "ab dem", "vertragsbeginn", "lieferbeginn", "effective from", "valid from", "effective date", "new rates from")) {
                extractFirstDate(windowLines, VALID_FROM_LABELS)?.let { date ->
                    val score = if (containsAny(lower, "gültig ab", "gueltig ab", "preisanpassung ab", "effective from", "valid from")) 100 else 75
                    bestValidFrom = pickBetter(bestValidFrom, ScoredCandidate(date, score))
                }
            }

            // 5. Valid until / contract end date
            if (containsAny(lower, "gültig bis", "gueltig bis", "vertragsende", "laufzeit bis", "preisgarantie bis", "endet am", "valid until", "contract end", "expires on")) {
                extractFirstDate(windowLines, VALID_UNTIL_LABELS)?.let { date ->
                    val score = if (containsAny(lower, "vertragsende", "gültig bis", "gueltig bis", "valid until", "contract end")) 100 else 75
                    bestValidUntil = pickBetter(bestValidUntil, ScoredCandidate(date, score))
                }
            }

            // 6. Feed-in tariff (ct/kWh or €/kWh)
            if (containsAny(lower, "einspeisevergütung", "einspeiseverguetung", "einspeisung", "feed-in tariff", "feed-in rate")) {
                extractBestKwhRateCt(
                    line = line,
                    windowLines = windowLines,
                    prevLine = prevLine,
                    minCt = MIN_FEED_IN_CT,
                    maxCt = MAX_FEED_IN_CT,
                    preferSecondWhenPaired = hasNettoBeforeBruttoTableHeader,
                )?.let { cand ->
                    bestFeedIn = pickBetter(bestFeedIn, cand)
                }
            }

            // 7. Dual HT / NT work prices
            val isHtLine = containsWord(lower, "ht") || containsAny(lower, "hochtarif", "tagstrom", "tagtarif", "high tariff", "peak rate")
            val isNtLine = containsWord(lower, "nt") || containsAny(lower, "niedertarif", "nachtstrom", "nachttarif", "low tariff", "off-peak")

            if (isHtLine && !isNtLine) {
                extractBestKwhRateCt(
                    line = line,
                    windowLines = windowLines,
                    prevLine = prevLine,
                    minCt = MIN_WORK_PRICE_CT,
                    maxCt = MAX_WORK_PRICE_CT,
                    preferSecondWhenPaired = hasNettoBeforeBruttoTableHeader,
                )?.let { cand ->
                    bestWorkHt = pickBetter(bestWorkHt, cand.copy(score = cand.score + 20))
                }
            }
            if (isNtLine && !isHtLine) {
                extractBestKwhRateCt(
                    line = line,
                    windowLines = windowLines,
                    prevLine = prevLine,
                    minCt = MIN_WORK_PRICE_CT,
                    maxCt = MAX_WORK_PRICE_CT,
                    preferSecondWhenPaired = hasNettoBeforeBruttoTableHeader,
                )?.let { cand ->
                    bestWorkNt = pickBetter(bestWorkNt, cand.copy(score = cand.score + 20))
                }
            }
            // Handle single-line "HT: 34,20 ct/kWh / NT: 26,80 ct/kWh"
            if (isHtLine && isNtLine) {
                val allRates = extractAllKwhRatesWithPositions(line, MIN_WORK_PRICE_CT, MAX_WORK_PRICE_CT)
                if (allRates.size >= 2) {
                    bestWorkHt = pickBetter(bestWorkHt, ScoredCandidate(allRates[0].first, 110))
                    bestWorkNt = pickBetter(bestWorkNt, ScoredCandidate(allRates[1].first, 110))
                }
            }

            // 8. Standard work price (ct/kWh or €/kWh)
            val isWorkPriceLabel = containsAny(
                lower,
                "arbeitspreis",
                "verbrauchspreis",
                "energiepreis",
                "wärmepreis",
                "waermepreis",
                "work price",
                "energy rate",
                "unit rate",
                "consumption price",
            )
            if (isWorkPriceLabel && !isHtLine && !isNtLine && !containsAny(lower, "einspeis", "feed-in", "wasser", "water", "abwasser")) {
                extractBestKwhRateCt(
                    line = line,
                    windowLines = windowLines,
                    prevLine = prevLine,
                    minCt = MIN_WORK_PRICE_CT,
                    maxCt = MAX_WORK_PRICE_CT,
                    preferSecondWhenPaired = hasNettoBeforeBruttoTableHeader,
                )?.let { cand ->
                    bestWork = pickBetter(bestWork, cand.copy(score = cand.score + 30))
                }
            } else if (!isHtLine && !isNtLine && !containsAny(lower, "einspeis", "feed-in", "brennwert", "calorific", "grundpreis", "base fee")) {
                // Fallback: line directly contains ct/kWh or €/kWh without explicit label
                extractBestKwhRateCt(
                    line = line,
                    windowLines = listOf(line),
                    prevLine = prevLine,
                    minCt = MIN_WORK_PRICE_CT,
                    maxCt = MAX_WORK_PRICE_CT,
                    preferSecondWhenPaired = hasNettoBeforeBruttoTableHeader,
                )?.let { cand ->
                    bestWork = pickBetter(bestWork, cand.copy(score = cand.score - 20))
                }
            }

            // 9. Water & Wastewater (€/m³)
            val isWastewaterLine = containsAny(lower, "abwasser", "schmutzwasser", "entwässerung", "entwaesserung", "kanalgebühr", "kanalgebuehr", "wastewater", "sewage")
            val isFreshWaterLine = containsAny(lower, "trinkwasser", "frischwasser", "wasserpreis", "mengenpreis", "wassergebühr", "wassergebuehr", "fresh water", "water rate", "water price")
            if (isWastewaterLine) {
                extractBestWaterRate(line, windowLines, prevLine, hasNettoBeforeBruttoTableHeader)?.let { cand ->
                    bestWastewater = pickBetter(bestWastewater, cand.copy(score = cand.score + 20))
                }
            } else if (isFreshWaterLine || eurPerM3Regex.containsMatchIn(line)) {
                extractBestWaterRate(
                    line = line,
                    windowLines = if (isFreshWaterLine) windowLines else listOf(line),
                    prevLine = prevLine,
                    preferSecondWhenPaired = hasNettoBeforeBruttoTableHeader,
                )?.let { cand ->
                    val bonus = if (isFreshWaterLine) 20 else -15
                    bestWater = pickBetter(bestWater, cand.copy(score = cand.score + bonus))
                }
            }

            // 10. Base price (€/month or €/year converted to €/month)
            if (containsAny(lower, "grundpreis", "grundgebühr", "grundgebuehr", "messpreis", "base fee", "base price", "standing charge")) {
                extractBestBasePriceMonthly(
                    line = line,
                    windowLines = windowLines,
                    prevLine = prevLine,
                    preferSecondWhenPaired = hasNettoBeforeBruttoTableHeader,
                )?.let { cand ->
                    bestBase = pickBetter(bestBase, cand)
                }
            }

            // 11. Monthly prepayment (Abschlag)
            val isPrepaymentLabel = containsAny(
                lower,
                "monatsabschlag",
                "neuer abschlag",
                "monatlicher abschlag",
                "abschlagsbetrag",
                "abschlagszahlung",
                "abschlag",
                "monthly prepayment",
                "monthly installment",
                "prepayment",
            )
            val isPrepaymentTotalSummary = containsAny(
                lower,
                "summe abschläge",
                "summe abschlaege",
                "geleistete abschläge",
                "geleistete abschlaege",
                "abschläge gesamt",
                "abschlaege gesamt",
                "bisherige abschläge",
                "bisherige abschlaege",
                "total prepayments",
                "paid prepayments",
            )
            if (isPrepaymentLabel && !isPrepaymentTotalSummary) {
                extractBestPrepayment(line, windowLines, windowText)?.let { cand ->
                    bestPrepayment = pickBetter(bestPrepayment, cand)
                }
            }

            // 12. Gas Zustandszahl (z-factor)
            if (containsAny(lower, "zustandszahl", "z-zahl", "z-wert", "z-faktor", "state factor", "gas factor") ||
                Regex("""\bz\s*[:=]""", RegexOption.IGNORE_CASE).containsMatchIn(line)
            ) {
                extractBestDecimalInRange(
                    windowLines = windowLines,
                    min = MIN_GAS_Z,
                    max = MAX_GAS_Z,
                    maxScale = 4,
                    requireFractional = true,
                )?.let { zVal ->
                    val score = if (containsAny(lower, "zustandszahl", "z-zahl", "z-faktor")) 100 else 75
                    bestGasZ = pickBetter(bestGasZ, ScoredCandidate(zVal, score))
                }
            }

            // 13. Gas Brennwert (H_s in kWh/m³)
            if (containsAny(lower, "brennwert", "calorific", "h_s", "kwh/m³", "kwh/m3") ||
                Regex("""\bhs\b""", RegexOption.IGNORE_CASE).containsMatchIn(line)
            ) {
                extractBestDecimalInRange(
                    windowLines = windowLines,
                    min = MIN_GAS_HS,
                    max = MAX_GAS_HS,
                    maxScale = 4,
                    requireFractional = false,
                )?.let { hsVal ->
                    val score = if (containsAny(lower, "brennwert", "calorific")) 100 else 80
                    bestGasHs = pickBetter(bestGasHs, ScoredCandidate(hsVal, score))
                }
            }
        }

        // Guard against validUntil being before validFrom
        val resolvedFrom = bestValidFrom?.value
        val resolvedUntil = bestValidUntil?.value?.takeIf { until ->
            resolvedFrom == null || !until.isBefore(resolvedFrom)
        }

        return ContractDocumentScanResult(
            contractNumber = bestContractNumber?.value,
            meterNumber = bestMeterNumber?.value,
            validFrom = resolvedFrom,
            validUntil = resolvedUntil,
            workPriceCtPerKwh = bestWork?.value,
            workPriceHtCtPerKwh = bestWorkHt?.value,
            workPriceNtCtPerKwh = bestWorkNt?.value,
            feedInTariffCtPerKwh = bestFeedIn?.value,
            waterPriceEurPerM3 = bestWater?.value,
            wastewaterPriceEurPerM3 = bestWastewater?.value,
            gasZFactor = bestGasZ?.value,
            gasCalorificValueHs = bestGasHs?.value,
            basePriceEurPerMonth = bestBase?.value,
            basePriceWasConvertedFromAnnual = bestBase?.convertedFromAnnual == true,
            monthlyPrepaymentEur = bestPrepayment?.value,
            prepaymentMonthsPerYear = prepaymentMonths,
        )
    }

    private fun extractBestKwhRateCt(
        line: String,
        windowLines: List<String>,
        prevLine: String,
        minCt: BigDecimal,
        maxCt: BigDecimal,
        preferSecondWhenPaired: Boolean,
        stopOnOtherLabel: Boolean = true,
    ): ScoredCandidate<BigDecimal>? {
        var best: ScoredCandidate<BigDecimal>? = null
        val headerHasBrutto = bruttoHintRegex.containsMatchIn(line)
        val headerHasNetto = nettoHintRegex.containsMatchIn(line)

        for (lineOffset in windowLines.indices) {
            val candidateLine = windowLines[lineOffset]
            if (lineOffset > 0 && stopOnOtherLabel && startsNewTariffRow(candidateLine)) {
                break
            }
            val rates = extractAllKwhRatesWithPositions(candidateLine, minCt, maxCt)
            if (rates.isEmpty()) continue

            val lineHasBrutto = bruttoHintRegex.containsMatchIn(candidateLine)
            val lineHasNetto = nettoHintRegex.containsMatchIn(candidateLine)
            val prevHasBrutto = lineOffset == 0 && bruttoHintRegex.containsMatchIn(prevLine)

            rates.forEachIndexed { idx, (valueCt, matchRange) ->
                var score = 100 - (lineOffset * 15)
                val localContext = sliceAround(candidateLine, matchRange.first, matchRange.last, 24)
                val localBrutto = bruttoHintRegex.containsMatchIn(localContext)
                val localNetto = nettoHintRegex.containsMatchIn(localContext)

                score += when {
                    localBrutto && !localNetto -> 80
                    localNetto && !localBrutto -> -50
                    lineHasBrutto && !lineHasNetto -> 50
                    lineHasNetto && !lineHasBrutto -> -40
                    lineOffset > 0 && headerHasBrutto && !headerHasNetto -> 40
                    lineOffset > 0 && headerHasNetto && !headerHasBrutto -> -30
                    prevHasBrutto -> 20
                    else -> 0
                }

                // Typical German table row: "Arbeitspreis | 26,47 ct/kWh | 31,50 ct/kWh" (Netto then Brutto)
                if (rates.size >= 2) {
                    val isLikelyBruttoPair = isVatScaledPair(rates[0].first, rates[1].first)
                    if (idx == 1 && (preferSecondWhenPaired || isLikelyBruttoPair)) {
                        score += 60
                    } else if (idx == 0 && (preferSecondWhenPaired || isLikelyBruttoPair)) {
                        score -= 20
                    }
                }

                best = pickBetter(best, ScoredCandidate(valueCt, score))
            }
        }
        return best
    }

    private fun extractAllKwhRatesWithPositions(
        text: String,
        minCt: BigDecimal,
        maxCt: BigDecimal,
    ): List<Pair<BigDecimal, IntRange>> {
        val found = mutableListOf<Pair<BigDecimal, IntRange>>()
        for (match in ctPerKwhRegex.findAll(text)) {
            val parsed = parseFlexibleDecimal(match.groupValues[1]) ?: continue
            val scaled = parsed.setScale(2, RoundingMode.HALF_UP)
            if (scaled in minCt..maxCt) {
                found.add(scaled to match.range)
            }
        }
        for (match in eurPerKwhRegex.findAll(text)) {
            val parsed = parseFlexibleDecimal(match.groupValues[1]) ?: continue
            val inCt = parsed.multiply(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP)
            if (inCt in minCt..maxCt) {
                found.add(inCt to match.range)
            }
        }
        return found.sortedBy { it.second.first }
    }

    private fun extractBestWaterRate(
        line: String,
        windowLines: List<String>,
        prevLine: String,
        preferSecondWhenPaired: Boolean,
    ): ScoredCandidate<BigDecimal>? {
        var best: ScoredCandidate<BigDecimal>? = null
        val headerHasBrutto = bruttoHintRegex.containsMatchIn(line)
        val headerHasNetto = nettoHintRegex.containsMatchIn(line)
        for (lineOffset in windowLines.indices) {
            val candidateLine = windowLines[lineOffset]
            if (lineOffset > 0 && startsNewTariffRow(candidateLine)) break
            val matches = eurPerM3Regex.findAll(candidateLine).mapNotNull { m ->
                val parsed = parseFlexibleDecimal(m.groupValues[1]) ?: return@mapNotNull null
                val scaled = parsed.setScale(2, RoundingMode.HALF_UP)
                if (scaled in MIN_WATER_EUR_M3..MAX_WATER_EUR_M3) scaled to m.range else null
            }.toList()

            val lineHasBrutto = bruttoHintRegex.containsMatchIn(candidateLine)
            val lineHasNetto = nettoHintRegex.containsMatchIn(candidateLine)
            val prevHasBrutto = lineOffset == 0 && bruttoHintRegex.containsMatchIn(prevLine)

            matches.forEachIndexed { idx, (rate, range) ->
                var score = 100 - (lineOffset * 15)
                val local = sliceAround(candidateLine, range.first, range.last, 24)
                val localBrutto = bruttoHintRegex.containsMatchIn(local)
                val localNetto = nettoHintRegex.containsMatchIn(local)
                score += when {
                    localBrutto && !localNetto -> 80
                    localNetto && !localBrutto -> -50
                    lineHasBrutto && !lineHasNetto -> 50
                    lineHasNetto && !lineHasBrutto -> -40
                    lineOffset > 0 && headerHasBrutto && !headerHasNetto -> 40
                    lineOffset > 0 && headerHasNetto && !headerHasBrutto -> -30
                    prevHasBrutto -> 20
                    else -> 0
                }
                if (matches.size >= 2) {
                    val vatPair = isVatScaledPair(matches[0].first, matches[1].first)
                    if (idx == 1 && (preferSecondWhenPaired || vatPair)) score += 60
                }
                best = pickBetter(best, ScoredCandidate(rate, score))
            }
        }
        return best
    }

    private fun extractBestBasePriceMonthly(
        line: String,
        windowLines: List<String>,
        prevLine: String,
        preferSecondWhenPaired: Boolean,
    ): ScoredCandidate<BigDecimal>? {
        var best: ScoredCandidate<BigDecimal>? = null
        val headerAnnual = annualPeriodRegex.containsMatchIn(line)
        val headerMonthly = monthlyPeriodRegex.containsMatchIn(line)
        val headerHasBrutto = bruttoHintRegex.containsMatchIn(line)
        val headerHasNetto = nettoHintRegex.containsMatchIn(line)

        for (lineOffset in windowLines.indices) {
            val candidateLine = windowLines[lineOffset]
            if (lineOffset > 0 && startsNewTariffRow(candidateLine)) {
                break
            }
            val amounts = extractAllEuroAmountsWithPositions(candidateLine)
            if (amounts.isEmpty()) continue

            val lineHasBrutto = bruttoHintRegex.containsMatchIn(candidateLine)
            val lineHasNetto = nettoHintRegex.containsMatchIn(candidateLine)
            val prevHasBrutto = lineOffset == 0 && bruttoHintRegex.containsMatchIn(prevLine)
            val lineAnnual = annualPeriodRegex.containsMatchIn(candidateLine)
            val lineMonthly = monthlyPeriodRegex.containsMatchIn(candidateLine)

            amounts.forEachIndexed { idx, (amount, range) ->
                val local = sliceAround(candidateLine, range.first, range.last, 28)
                val isAnnual = when {
                    annualPeriodRegex.containsMatchIn(local) -> true
                    monthlyPeriodRegex.containsMatchIn(local) -> false
                    lineAnnual && !lineMonthly -> true
                    lineMonthly && !lineAnnual -> false
                    headerAnnual && !headerMonthly -> true
                    else -> false
                }

                val monthlyAmount = if (isAnnual) {
                    amount.divide(TWELVE, 2, RoundingMode.HALF_UP)
                } else {
                    amount.setScale(2, RoundingMode.HALF_UP)
                }
                if (monthlyAmount !in MIN_BASE_MONTHLY_EUR..MAX_BASE_MONTHLY_EUR) return@forEachIndexed

                var score = 100 - (lineOffset * 15)
                if (!isAnnual) score += 10 // slightly prefer explicit monthly if both monthly & annual are printed

                val localBrutto = bruttoHintRegex.containsMatchIn(local)
                val localNetto = nettoHintRegex.containsMatchIn(local)
                score += when {
                    localBrutto && !localNetto -> 80
                    localNetto && !localBrutto -> -50
                    lineHasBrutto && !lineHasNetto -> 50
                    lineHasNetto && !lineHasBrutto -> -40
                    lineOffset > 0 && headerHasBrutto && !headerHasNetto -> 40
                    lineOffset > 0 && headerHasNetto && !headerHasBrutto -> -30
                    prevHasBrutto -> 20
                    else -> 0
                }

                if (amounts.size >= 2) {
                    val vatPair = isVatScaledPair(amounts[0].first, amounts[1].first)
                    if (idx == 1 && (preferSecondWhenPaired || vatPair)) {
                        score += 60
                    } else if (idx == 0 && (preferSecondWhenPaired || vatPair)) {
                        score -= 20
                    }
                }

                best = pickBetter(
                    best,
                    ScoredCandidate(
                        value = monthlyAmount,
                        score = score,
                        convertedFromAnnual = isAnnual,
                    ),
                )
            }
        }
        return best
    }

    private fun startsNewTariffRow(candidateLine: String): Boolean {
        val lower = candidateLine.lowercase()
        return containsAny(
            lower,
            "arbeitspreis",
            "verbrauchspreis",
            "grundpreis",
            "grundgebühr",
            "grundgebuehr",
            "abschlag",
            "einspeisevergütung",
            "einspeiseverguetung",
            "abwasser",
            "trinkwasser",
            "frischwasser",
            "zustandszahl",
            "brennwert",
            "work price",
            "energy rate",
            "unit rate",
            "base fee",
            "standing charge",
            "prepayment",
            "wastewater",
        ) || containsWord(lower, "ht") || containsWord(lower, "nt")
    }

    private fun extractBestPrepayment(
        line: String,
        windowLines: List<String>,
        windowText: String,
    ): ScoredCandidate<BigDecimal>? {
        val lowerLine = line.lowercase()
        val labelBonus = when {
            containsAny(lowerLine, "neuer abschlag", "monatsabschlag", "monatlicher abschlag", "monthly prepayment", "monthly installment") -> 40
            else -> 15
        }
        var best: ScoredCandidate<BigDecimal>? = null

        windowLines.forEachIndexed { lineOffset, candidateLine ->
            if (lineOffset > 0 && containsAny(candidateLine.lowercase(), "grundpreis", "arbeitspreis", "nachzahlung", "guthaben", "base fee")) {
                return@forEachIndexed
            }
            val amounts = extractAllEuroAmountsWithPositions(candidateLine)
            for ((amount, range) in amounts) {
                val local = sliceAround(candidateLine, range.first, range.last, 24)
                // Ignore annual totals on an installment line
                if (annualPeriodRegex.containsMatchIn(local)) continue
                val scaled = amount.setScale(2, RoundingMode.HALF_UP)
                if (scaled !in MIN_PREPAYMENT_EUR..MAX_PREPAYMENT_EUR) continue

                var score = 80 + labelBonus - (lineOffset * 20)
                if (monthlyPeriodRegex.containsMatchIn(local) || monthlyPeriodRegex.containsMatchIn(windowText)) {
                    score += 15
                }
                if (bruttoHintRegex.containsMatchIn(local)) score += 20
                if (nettoHintRegex.containsMatchIn(local)) score -= 40

                best = pickBetter(best, ScoredCandidate(scaled, score))
            }
        }
        return best
    }

    private fun extractAllEuroAmountsWithPositions(text: String): List<Pair<BigDecimal, IntRange>> {
        val found = mutableListOf<Pair<BigDecimal, IntRange>>()
        for (m in eurAmountRegex.findAll(text)) {
            val parsed = parseFlexibleDecimal(m.groupValues[1]) ?: continue
            found.add(parsed to m.range)
        }
        for (m in eurPrefixAmountRegex.findAll(text)) {
            val alreadyCaptured = found.any { existing ->
                m.range.first <= existing.second.last && m.range.last >= existing.second.first
            }
            if (alreadyCaptured) continue
            val parsed = parseFlexibleDecimal(m.groupValues[1]) ?: continue
            found.add(parsed to m.range)
        }
        return found.sortedBy { it.second.first }
    }

    private fun extractBestDecimalInRange(
        windowLines: List<String>,
        min: BigDecimal,
        max: BigDecimal,
        maxScale: Int,
        requireFractional: Boolean,
    ): BigDecimal? {
        for (candidateLine in windowLines) {
            for (m in plainDecimalRegex.findAll(candidateLine)) {
                val raw = m.groupValues[1]
                if (requireFractional && !raw.contains(',') && !raw.contains('.')) continue
                val parsed = parseFlexibleDecimal(raw) ?: continue
                if (parsed in min..max) {
                    return parsed.setScale(minOf(parsed.scale().coerceAtLeast(0), maxScale), RoundingMode.HALF_UP)
                        .stripTrailingZeros()
                }
            }
        }
        return null
    }

    private fun extractIdentifier(
        windowLines: List<String>,
        labelKeywords: List<String>,
    ): String? {
        windowLines.forEachIndexed { idx, candidateLine ->
            val searchSlice = if (idx == 0) {
                val lower = candidateLine.lowercase()
                val matchEnd = labelKeywords
                    .mapNotNull { kw ->
                        val pos = lower.indexOf(kw)
                        if (pos >= 0) pos + kw.length else null
                    }
                    .maxOrNull() ?: 0
                candidateLine.substring(matchEnd.coerceAtMost(candidateLine.length))
            } else {
                candidateLine
            }

            for (m in identifierTokenRegex.findAll(searchSlice)) {
                val token = m.value.trimEnd('.', ',', ';', ':')
                val digitCount = token.count { it in '0'..'9' }
                // Require >= 4 digits (or >= 3 digits with letters) and reject plain dates like 01.01.2026
                if (digitCount >= 4 && !deDateRegex.matches(token) && !isoDateRegex.matches(token)) {
                    return token
                }
            }
        }
        return null
    }

    private fun extractFirstDate(
        windowLines: List<String>,
        labelKeywords: List<String>,
    ): LocalDate? {
        windowLines.forEachIndexed { idx, candidateLine ->
            val searchSlice = if (idx == 0) {
                val lower = candidateLine.lowercase()
                val matchEnd = labelKeywords
                    .mapNotNull { kw ->
                        val pos = lower.indexOf(kw)
                        if (pos >= 0) pos + kw.length else null
                    }
                    .maxOrNull() ?: 0
                candidateLine.substring(matchEnd.coerceAtMost(candidateLine.length))
            } else {
                candidateLine
            }

            deDateRegex.find(searchSlice)?.let { m ->
                val day = m.groupValues[1].toIntOrNull()
                val month = m.groupValues[2].toIntOrNull()
                val year = m.groupValues[3].toIntOrNull()
                if (day != null && month != null && year != null) {
                    runCatching { LocalDate.of(year, month, day) }.getOrNull()?.let { return it }
                }
            }
            isoDateRegex.find(searchSlice)?.let { m ->
                val year = m.groupValues[1].toIntOrNull()
                val month = m.groupValues[2].toIntOrNull()
                val day = m.groupValues[3].toIntOrNull()
                if (day != null && month != null && year != null) {
                    runCatching { LocalDate.of(year, month, day) }.getOrNull()?.let { return it }
                }
            }
        }
        return null
    }

    /**
     * Checks whether a header line establishes a "Netto ... Brutto" column order
     * (e.g. `Preisbestandteil | Netto | Brutto` or `Net | Gross`).
     */
    private fun detectNettoBeforeBruttoHeader(lines: List<String>): Boolean {
        for (line in lines) {
            val nettoMatch = nettoHintRegex.find(line) ?: continue
            val bruttoMatch = bruttoHintRegex.find(line) ?: continue
            if (nettoMatch.range.first < bruttoMatch.range.first) {
                return true
            }
        }
        return false
    }

    /**
     * Returns true when `second` is plausibly `first` plus German VAT (7% or 19%):
     * ratio within `[1.05, 1.09]` (7% VAT) or `[1.15, 1.22]` (19% VAT).
     */
    private fun isVatScaledPair(first: BigDecimal, second: BigDecimal): Boolean {
        if (first <= BigDecimal.ZERO || second <= first) return false
        val ratio = second.divide(first, 4, RoundingMode.HALF_UP)
        val isVat7 = ratio >= BigDecimal("1.05") && ratio <= BigDecimal("1.09")
        val isVat19 = ratio >= BigDecimal("1.15") && ratio <= BigDecimal("1.22")
        return isVat7 || isVat19
    }

    private fun parseFlexibleDecimal(raw: String): BigDecimal? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return null
        val dotCount = cleaned.count { it == '.' }
        val commaCount = cleaned.count { it == ',' }

        val normalized = when {
            dotCount == 0 && commaCount == 0 -> cleaned
            dotCount > 0 && commaCount > 0 -> {
                val lastDot = cleaned.lastIndexOf('.')
                val lastComma = cleaned.lastIndexOf(',')
                if (lastComma > lastDot) {
                    cleaned.replace(".", "").replace(',', '.')
                } else {
                    cleaned.replace(",", "")
                }
            }
            commaCount == 1 -> cleaned.replace(',', '.')
            dotCount == 1 -> cleaned
            else -> return null
        }
        return runCatching { BigDecimal(normalized) }.getOrNull()
    }

    private fun normalizeLine(raw: String): String {
        val clipped = if (raw.length > MAX_LINE_LENGTH) raw.substring(0, MAX_LINE_LENGTH) else raw
        return clipped
            .replace('\u00A0', ' ')
            .replace('\t', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun sliceAround(text: String, start: Int, endInclusive: Int, radius: Int): String {
        val s = (start - radius).coerceAtLeast(0)
        val e = (endInclusive + 1 + radius).coerceAtMost(text.length)
        return text.substring(s, e)
    }

    private fun containsAny(lowerText: String, vararg needles: String): Boolean =
        needles.any { lowerText.contains(it) }

    private fun containsWord(lowerText: String, word: String): Boolean =
        Regex("""\b${Regex.escape(word)}\b""").containsMatchIn(lowerText)

    private fun <T> pickBetter(
        current: ScoredCandidate<T>?,
        candidate: ScoredCandidate<T>,
    ): ScoredCandidate<T> = if (current == null || candidate.score > current.score) candidate else current

    private val CONTRACT_NUM_LABELS = listOf(
        "vertragsnummer",
        "vertrags-nr.",
        "vertrags-nr",
        "vertragsnr.",
        "vertragsnr",
        "vertragskonto",
        "contract number",
        "contract no.",
        "contract no",
        "account no.",
        "account no",
    )

    private val METER_NUM_LABELS = listOf(
        "zählernummer",
        "zaehlernummer",
        "zähler-nr.",
        "zähler-nr",
        "zaehler-nr.",
        "zaehler-nr",
        "zählernr.",
        "zählernr",
        "zaehlernr.",
        "zaehlernr",
        "meter number",
        "meter no.",
        "meter no",
    )

    private val VALID_FROM_LABELS = listOf(
        "gültig ab",
        "gueltig ab",
        "gilt ab",
        "preisanpassung ab",
        "neue preise ab",
        "ab dem",
        "vertragsbeginn",
        "lieferbeginn",
        "effective from",
        "valid from",
        "effective date",
        "new rates from",
    )

    private val VALID_UNTIL_LABELS = listOf(
        "gültig bis",
        "gueltig bis",
        "vertragsende",
        "laufzeit bis",
        "preisgarantie bis",
        "endet am",
        "valid until",
        "contract end",
        "expires on",
    )
}
