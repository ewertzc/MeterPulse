package com.meterpulse.app.domain.ocr

import com.meterpulse.app.domain.model.MeterType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class ExtractedBillField {
    PERIOD,
    CONSUMPTION_KWH,
    CONSUMPTION_M3,
    CONSUMPTION_HT,
    CONSUMPTION_NT,
    GROSS_COST,
    PREPAYMENTS,
}

/**
 * Structured, optional prefill suggestions extracted deterministically from on-device OCR text
 * of an annual or final utility bill (DE & EN).
 *
 * All values are reviewable suggestions only and are never auto-saved.
 */
data class UtilityBillScanResult(
    val periodStart: LocalDate? = null,
    val periodEnd: LocalDate? = null,
    val consumptionKwh: BigDecimal? = null,
    val consumptionM3: BigDecimal? = null,
    val consumptionHtKwh: BigDecimal? = null,
    val consumptionNtKwh: BigDecimal? = null,
    val grossCostEur: BigDecimal? = null,
    val prepaymentsEur: BigDecimal? = null,
) {
    val hasPeriod: Boolean
        get() = periodStart != null && periodEnd != null

    /**
     * Returns which extracted fields are applicable for the given [MeterType] and gas thermal capability.
     */
    fun detectedFieldsFor(
        meterType: MeterType,
        gasSupportsThermalKwh: Boolean = true,
    ): List<ExtractedBillField> = buildList {
        if (hasPeriod) add(ExtractedBillField.PERIOD)
        when (meterType) {
            MeterType.ELECTRICITY_SINGLE,
            MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            MeterType.PV_FEED_IN_ONLY,
            MeterType.HEAT_KWH,
            -> {
                if (consumptionKwh != null) add(ExtractedBillField.CONSUMPTION_KWH)
            }

            MeterType.ELECTRICITY_DUAL_HT_NT -> {
                if (consumptionHtKwh != null) add(ExtractedBillField.CONSUMPTION_HT)
                if (consumptionNtKwh != null) add(ExtractedBillField.CONSUMPTION_NT)
                if (consumptionHtKwh == null && consumptionNtKwh == null && consumptionKwh != null) {
                    add(ExtractedBillField.CONSUMPTION_KWH)
                }
            }

            MeterType.GAS -> {
                val preferKwh = gasSupportsThermalKwh && consumptionKwh != null
                when {
                    preferKwh -> add(ExtractedBillField.CONSUMPTION_KWH)
                    consumptionM3 != null -> add(ExtractedBillField.CONSUMPTION_M3)
                    consumptionKwh != null -> add(ExtractedBillField.CONSUMPTION_KWH)
                }
            }

            MeterType.WATER_COLD,
            MeterType.WATER_HOT,
            MeterType.WATER_GARDEN,
            -> {
                if (consumptionM3 != null) add(ExtractedBillField.CONSUMPTION_M3)
            }

            MeterType.BALCONY_SOLAR -> Unit
        }
        if (grossCostEur != null) add(ExtractedBillField.GROSS_COST)
        if (prepaymentsEur != null) add(ExtractedBillField.PREPAYMENTS)
    }
}

/**
 * Deterministic, pure-Kotlin rule parser for annual and final utility bills (DE & EN, `BigDecimal`,
 * zero `android.*` imports).
 *
 * Security & robustness guarantees:
 * - Treats OCR text strictly as untrusted input (`MAX_INPUT_CHARS = 80_000`, `MAX_LINE_LENGTH = 512`).
 * - Uses only linear, bounded, non-backtracking regex patterns (ReDoS-safe).
 * - Distinguishes gross delivery cost (`Brutto-Gesamtkosten der Lieferung`) from Net/VAT lines,
 *   monthly prepayments, and final settlement balances (`Nachzahlung` / `Guthaben` / `Zahlbetrag`).
 */
object UtilityBillParser {

    const val MAX_INPUT_CHARS = 80_000
    const val MAX_LINE_LENGTH = 512

    private val MIN_COST_EUR = BigDecimal("0.01")
    private val MAX_COST_EUR = BigDecimal("100000.00")
    private val MIN_PREPAYMENT_TOTAL_EUR = BigDecimal("0.00")
    private val MAX_PREPAYMENT_TOTAL_EUR = BigDecimal("100000.00")
    private val MAX_CONSUMPTION_KWH = BigDecimal("500000")
    private val MAX_CONSUMPTION_M3 = BigDecimal("100000")
    private const val MAX_BILL_SPAN_DAYS = 1100L

    // Linear, bounded regexes (no nested unbounded quantifiers -> O(n) ReDoS-safe)
    private val deDateRegex = Regex("""(?<!\d)(\d{1,2})\.(\d{1,2})\.(20\d{2})(?!\d)""")
    private val isoDateRegex = Regex("""(?<!\d)(20\d{2})-(\d{2})-(\d{2})(?!\d)""")

    private val deDateRangeRegex = Regex(
        """(?<!\d)(\d{1,2})\.(\d{1,2})\.(20\d{2})\s*(?:-|–|—|\bbis\b|\bto\b)\s*(\d{1,2})\.(\d{1,2})\.(20\d{2})(?!\d)""",
        RegexOption.IGNORE_CASE,
    )
    private val isoDateRangeRegex = Regex(
        """(?<!\d)(20\d{2})-(\d{2})-(\d{2})\s*(?:-|–|—|\bbis\b|\bto\b)\s*(20\d{2})-(\d{2})-(\d{2})(?!\d)""",
        RegexOption.IGNORE_CASE,
    )

    private val kwhQuantityRegex = Regex(
        """(?<!\d)(\d{1,3}(?:\.\d{3}){1,2}(?:,\d{1,3})?|\d{1,3}(?:,\d{3}){1,2}(?:\.\d{1,3})?|\d{1,6}(?:[.,]\d{1,3})?)\s*kwh\b(?!/)""",
        RegexOption.IGNORE_CASE,
    )
    private val m3QuantityRegex = Regex(
        """(?<!\d)(\d{1,3}(?:\.\d{3}){1,2}(?:,\d{1,3})?|\d{1,3}(?:,\d{3}){1,2}(?:\.\d{1,3})?|\d{1,6}(?:[.,]\d{1,3})?)\s*(?:m³|m3|cbm)(?![A-Za-z0-9/])""",
        RegexOption.IGNORE_CASE,
    )

    private val eurAmountSuffixRegex = Regex(
        """(?<!\d)([+\-−]?\s*(?:\d{1,3}(?:\.\d{3}){1,2},\d{2}|\d{1,3}(?:,\d{3}){1,2}\.\d{2}|\d{1,6}[.,]\d{1,2}|\d{1,5}))\s*(?:€|eur\b)(?!\s*/)""",
        RegexOption.IGNORE_CASE,
    )
    private val eurAmountPrefixRegex = Regex(
        """(?<![0-9.,])\s*(?:€|eur)\s*([+\-−]?\s*(?:\d{1,3}(?:\.\d{3}){1,2},\d{2}|\d{1,3}(?:,\d{3}){1,2}\.\d{2}|\d{1,6}[.,]\d{1,2}|\d{1,5}))(?!\d)""",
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
    private val monthlyPeriodRegex = Regex(
        """(?:/\s*(?:monat|mon\.?|mo\.?|month)\b|\b(?:pro\s+monat|monatlich|mt\.?l\.?|per\s+month|monthly)\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val germanDecimalEvidenceRegex = Regex("""\d,\d{2}\s*(?:€|eur\b)""", RegexOption.IGNORE_CASE)
    private val englishDecimalEvidenceRegex = Regex("""(?:\d\.\d{2}\s*(?:€|eur\b)|(?:€|eur)\s*\d[\d,]*\.\d{2})""", RegexOption.IGNORE_CASE)

    private data class ScoredCandidate<T>(
        val value: T,
        val score: Int,
    )

    fun parse(rawText: String): UtilityBillScanResult {
        if (rawText.isBlank()) return UtilityBillScanResult()

        val bounded = if (rawText.length > MAX_INPUT_CHARS) {
            rawText.substring(0, MAX_INPUT_CHARS)
        } else {
            rawText
        }

        val lines = bounded
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map(::normalizeLine)
            .filter { it.isNotEmpty() }

        if (lines.isEmpty()) return UtilityBillScanResult()

        val isEnglishDecimalDoc = detectEnglishDecimalConvention(lines)
        val hasNettoBeforeBruttoHeader = detectNettoBeforeBruttoHeader(lines)

        var bestPeriod: ScoredCandidate<Pair<LocalDate, LocalDate>>? = null
        var bestKwh: ScoredCandidate<BigDecimal>? = null
        var bestM3: ScoredCandidate<BigDecimal>? = null
        var bestHtKwh: ScoredCandidate<BigDecimal>? = null
        var bestNtKwh: ScoredCandidate<BigDecimal>? = null
        var bestGrossCost: ScoredCandidate<BigDecimal>? = null
        var bestPrepayments: ScoredCandidate<BigDecimal>? = null

        for (i in lines.indices) {
            val line = lines[i]
            val lower = line.lowercase()
            val windowLines = buildList {
                add(line)
                if (i + 1 < lines.size) add(lines[i + 1])
                if (i + 2 < lines.size) add(lines[i + 2])
            }
            val prevLine = if (i > 0) lines[i - 1] else ""

            // 1. Billing period (Abrechnungszeitraum / Billing period)
            val isPeriodLabel = containsAny(
                lower,
                "abrechnungszeitraum",
                "lieferzeitraum",
                "leistungszeitraum",
                "verbrauchszeitraum",
                "rechnungszeitraum",
                "abrechnungsperiode",
                "billing period",
                "supply period",
                "service period",
                "invoice period",
            )
            val isExcludedPeriodLine = containsAny(
                lower,
                "preisgarantie",
                "vertragslaufzeit",
                "mindestlaufzeit",
                "abschlagsplan",
                "kündigungsfrist",
                "kuendigungsfrist",
                "price guarantee",
            )
            if (isPeriodLabel) {
                extractDateRange(windowLines)?.let { pair ->
                    val score = if (containsAny(lower, "abrechnungszeitraum", "billing period", "lieferzeitraum")) 140 else 120
                    bestPeriod = pickBetter(bestPeriod, ScoredCandidate(pair, score))
                }
            } else if (!isExcludedPeriodLine) {
                extractDateRangeFromSingleLine(line)?.let { pair ->
                    val span = ChronoUnit.DAYS.between(pair.first, pair.second) + 1L
                    val score = if (span in 28L..400L) 70 else 45
                    bestPeriod = pickBetter(bestPeriod, ScoredCandidate(pair, score))
                }
            }

            // 2. Consumption (kWh, m³, HT/NT)
            val isExcludedConsumptionContext = containsAny(
                lower,
                "vorjahr",
                "vorjahresverbrauch",
                "durchschnitt",
                "vergleich",
                "referenz",
                "prognose",
                "brennwert",
                "zustandszahl",
                "arbeitspreis",
                "verbrauchspreis",
                "unit rate",
                "prior year",
                "previous year",
                "average",
                "comparison",
                "calorific",
            )
            val isMeterReadingOnlyLine = containsAny(
                lower,
                "zählerstand",
                "zaehlerstand",
                "anfangsstand",
                "endstand",
                "altstand",
                "neustand",
                "meter reading",
                "opening reading",
                "closing reading",
            ) && !containsAny(lower, "verbrauch", "differenz", "consumption", "usage")

            if (!isExcludedConsumptionContext && !isMeterReadingOnlyLine) {
                val isHtLine = containsWord(lower, "ht") ||
                    containsAny(lower, "hochtarif", "tagstrom", "tagtarif", "1.8.1", "high tariff", "peak usage", "peak consumption")
                val isNtLine = containsWord(lower, "nt") ||
                    containsAny(lower, "niedertarif", "nachtstrom", "nachttarif", "1.8.2", "low tariff", "off-peak")

                if (isHtLine && isNtLine) {
                    val allKwh = extractQuantities(line, kwhQuantityRegex, isKwh = true, isEnglishDecimalDoc = isEnglishDecimalDoc)
                    if (allKwh.size >= 2) {
                        bestHtKwh = pickBetter(bestHtKwh, ScoredCandidate(allKwh[0].first, 125))
                        bestNtKwh = pickBetter(bestNtKwh, ScoredCandidate(allKwh[1].first, 125))
                    }
                } else if (isHtLine) {
                    extractBestQuantity(
                        windowLines = windowLines,
                        regex = kwhQuantityRegex,
                        isKwh = true,
                        isEnglishDecimalDoc = isEnglishDecimalDoc,
                        baseBonus = 115,
                    )?.let { cand ->
                        bestHtKwh = pickBetter(bestHtKwh, cand)
                    }
                } else if (isNtLine) {
                    extractBestQuantity(
                        windowLines = windowLines,
                        regex = kwhQuantityRegex,
                        isKwh = true,
                        isEnglishDecimalDoc = isEnglishDecimalDoc,
                        baseBonus = 115,
                    )?.let { cand ->
                        bestNtKwh = pickBetter(bestNtKwh, cand)
                    }
                }

                val isStrongConsumptionLabel = containsAny(
                    lower,
                    "gesamtverbrauch",
                    "ihr verbrauch",
                    "abgerechneter verbrauch",
                    "stromverbrauch",
                    "gasverbrauch",
                    "wasserverbrauch",
                    "wärmeverbrauch",
                    "waermeverbrauch",
                    "energiemenge",
                    "wärmemenge",
                    "waermemenge",
                    "total consumption",
                    "total usage",
                    "billed consumption",
                    "billed usage",
                    "energy used",
                )
                val isGeneralConsumptionLabel = isStrongConsumptionLabel ||
                    containsAny(lower, "verbrauch", "consumption", "usage", "abnahme", "menge")

                if (!isHtLine && !isNtLine) {
                    if (isGeneralConsumptionLabel) {
                        val bonus = if (isStrongConsumptionLabel) 130 else 100
                        extractBestQuantity(
                            windowLines = windowLines,
                            regex = kwhQuantityRegex,
                            isKwh = true,
                            isEnglishDecimalDoc = isEnglishDecimalDoc,
                            baseBonus = bonus,
                        )?.let { cand ->
                            bestKwh = pickBetter(bestKwh, cand)
                        }
                        extractBestQuantity(
                            windowLines = windowLines,
                            regex = m3QuantityRegex,
                            isKwh = false,
                            isEnglishDecimalDoc = isEnglishDecimalDoc,
                            baseBonus = bonus,
                        )?.let { cand ->
                            bestM3 = pickBetter(bestM3, cand)
                        }
                    } else {
                        // Direct inline fallback if a line carries a clean standalone quantity (no rate/reading context)
                        extractQuantities(line, kwhQuantityRegex, isKwh = true, isEnglishDecimalDoc = isEnglishDecimalDoc)
                            .lastOrNull()
                            ?.let { (qty, _) ->
                                bestKwh = pickBetter(bestKwh, ScoredCandidate(qty, 55))
                            }
                        extractQuantities(line, m3QuantityRegex, isKwh = false, isEnglishDecimalDoc = isEnglishDecimalDoc)
                            .lastOrNull()
                            ?.let { (qty, _) ->
                                bestM3 = pickBetter(bestM3, ScoredCandidate(qty, 55))
                            }
                    }
                }
            }

            // 3. Gross delivery cost (Brutto-Gesamtkosten der Lieferung)
            val isSettlementBalanceLine = containsAny(
                lower,
                "nachzahlung",
                "guthaben",
                "erstattung",
                "rückzahlung",
                "rueckzahlung",
                "zu zahlen",
                "zu zahlender",
                "zahlbetrag",
                "restbetrag",
                "forderung",
                "offener betrag",
                "saldo",
                "auszahlung",
                "überweisen",
                "ueberweisen",
                "balance due",
                "amount due",
                "refund",
                "credit balance",
                "to pay",
                "remaining balance",
            )
            val isTaxOrNetOnlyLine = containsAny(
                lower,
                "umsatzsteuer",
                "mehrwertsteuer",
                "mwst",
                "nettobetrag",
                "summe netto",
                "zwischensumme",
                "net total",
                "subtotal",
                "vat ",
            ) && !containsAny(lower, "brutto", "gross", "inkl", "incl")

            val isPrepaymentWord = containsAny(lower, "abschlag", "abschläge", "abschlaege", "prepayment", "installment")
            val isStrongGrossCostLabel = containsAny(
                lower,
                "gesamtkosten der lieferung",
                "kosten der energielieferung",
                "kosten der stromlieferung",
                "kosten der gaslieferung",
                "brutto-gesamtkosten",
                "gesamtbetrag brutto",
                "rechnungsbetrag brutto",
                "gesamtrechnungsbetrag",
                "summe brutto",
                "energiekosten gesamt",
                "stromkosten gesamt",
                "gaskosten gesamt",
                "wasserkosten gesamt",
                "wärmekosten gesamt",
                "waermekosten gesamt",
                "total gross",
                "invoice total",
                "total charges",
                "total delivery cost",
            )
            val isGeneralGrossCostLabel = isStrongGrossCostLabel || containsAny(
                lower,
                "rechnungsbetrag",
                "gesamtbetrag",
                "gesamtkosten",
                "bruttobetrag",
                "summe rechnung",
                "total amount",
                "total cost",
                "total bill",
                "gross total",
            )

            if (isGeneralGrossCostLabel && !isSettlementBalanceLine && !isTaxOrNetOnlyLine && !isPrepaymentWord) {
                extractBestGrossCost(
                    line = line,
                    windowLines = windowLines,
                    prevLine = prevLine,
                    baseBonus = if (isStrongGrossCostLabel) 140 else 110,
                    preferSecondWhenPaired = hasNettoBeforeBruttoHeader,
                    isEnglishDecimalDoc = isEnglishDecimalDoc,
                )?.let { cand ->
                    bestGrossCost = pickBetter(bestGrossCost, cand)
                }
            }

            // 4. Paid prepayments (Geleistete Abschläge)
            val isPaidPrepaymentsLabel = containsAny(
                lower,
                "geleistete abschläge",
                "geleistete abschlaege",
                "geleisteter abschläge",
                "geleisteter abschlaege",
                "bisherige abschläge",
                "bisherige abschlaege",
                "bisheriger abschläge",
                "bisheriger abschlaege",
                "summe abschläge",
                "summe abschlaege",
                "summe ihrer abschläge",
                "summe ihrer abschlaege",
                "abschläge gesamt",
                "abschlaege gesamt",
                "abzüglich abschläge",
                "abzueglich abschlaege",
                "abzgl. abschläge",
                "abzgl. abschlaege",
                "gezahlte abschläge",
                "gezahlte abschlaege",
                "gezahlten abschläge",
                "gezahlten abschlaege",
                "bereits gezahlte abschläge",
                "bereits gezahlte abschlaege",
                "verrechnete abschläge",
                "verrechnete abschlaege",
                "abschlagszahlungen",
                "ihre abschläge",
                "ihre abschlaege",
                "paid prepayments",
                "total prepayments",
                "prepayments paid",
                "less prepayments",
                "payments received",
                "prepayments credited",
            ) || (containsAny(lower, "abzüglich", "abzueglich", "abzgl.") && containsAny(lower, "abschlag", "abschläg", "abschlaeg"))
            val isMonthlyNewPrepaymentLine = containsAny(
                lower,
                "neuer abschlag",
                "neue abschläge",
                "neue abschlaege",
                "künftiger abschlag",
                "kuenftiger abschlag",
                "zukünftiger abschlag",
                "monatsabschlag",
                "monatlicher abschlag",
                "abschlagsplan",
                "new prepayment",
                "monthly prepayment",
                "new monthly",
            )
            if (isPaidPrepaymentsLabel && !isMonthlyNewPrepaymentLine) {
                extractBestPrepaymentTotal(
                    line = line,
                    windowLines = windowLines,
                    isEnglishDecimalDoc = isEnglishDecimalDoc,
                )?.let { cand ->
                    bestPrepayments = pickBetter(bestPrepayments, cand)
                }
            }
        }

        // If HT and NT were both extracted and no separate total kWh was extracted, derive total cleanly
        val resolvedHt = bestHtKwh?.value
        val resolvedNt = bestNtKwh?.value
        val resolvedKwh = bestKwh?.value ?: if (resolvedHt != null && resolvedNt != null) {
            resolvedHt.add(resolvedNt)
        } else {
            null
        }

        return UtilityBillScanResult(
            periodStart = bestPeriod?.value?.first,
            periodEnd = bestPeriod?.value?.second,
            consumptionKwh = resolvedKwh,
            consumptionM3 = bestM3?.value,
            consumptionHtKwh = resolvedHt,
            consumptionNtKwh = resolvedNt,
            grossCostEur = bestGrossCost?.value,
            prepaymentsEur = bestPrepayments?.value,
        )
    }

    private fun extractDateRange(windowLines: List<String>): Pair<LocalDate, LocalDate>? {
        for (line in windowLines) {
            extractDateRangeFromSingleLine(line)?.let { return it }
        }
        // Multi-line fallback: two separate dates within the 3-line window
        val dates = mutableListOf<LocalDate>()
        for (line in windowLines) {
            for (d in extractAllDatesInLine(line)) {
                dates.add(d)
                if (dates.size >= 2) break
            }
            if (dates.size >= 2) break
        }
        if (dates.size >= 2) {
            val start = dates[0]
            val end = dates[1]
            if (isValidBillRange(start, end)) return start to end
        }
        return null
    }

    private fun extractDateRangeFromSingleLine(line: String): Pair<LocalDate, LocalDate>? {
        deDateRangeRegex.find(line)?.let { m ->
            val start = safeDate(m.groupValues[3], m.groupValues[2], m.groupValues[1])
            val end = safeDate(m.groupValues[6], m.groupValues[5], m.groupValues[4])
            if (start != null && end != null && isValidBillRange(start, end)) {
                return start to end
            }
        }
        isoDateRangeRegex.find(line)?.let { m ->
            val start = safeDate(m.groupValues[1], m.groupValues[2], m.groupValues[3])
            val end = safeDate(m.groupValues[4], m.groupValues[5], m.groupValues[6])
            if (start != null && end != null && isValidBillRange(start, end)) {
                return start to end
            }
        }
        return null
    }

    private fun extractAllDatesInLine(line: String): List<LocalDate> {
        val found = mutableListOf<Pair<Int, LocalDate>>()
        for (m in deDateRegex.findAll(line)) {
            val d = safeDate(m.groupValues[3], m.groupValues[2], m.groupValues[1]) ?: continue
            found.add(m.range.first to d)
        }
        for (m in isoDateRegex.findAll(line)) {
            val d = safeDate(m.groupValues[1], m.groupValues[2], m.groupValues[3]) ?: continue
            found.add(m.range.first to d)
        }
        return found.sortedBy { it.first }.map { it.second }
    }

    private fun isValidBillRange(start: LocalDate, end: LocalDate): Boolean {
        if (end.isBefore(start)) return false
        val days = ChronoUnit.DAYS.between(start, end) + 1L
        return days in 1L..MAX_BILL_SPAN_DAYS
    }

    private fun safeDate(yearStr: String, monthStr: String, dayStr: String): LocalDate? {
        val year = yearStr.toIntOrNull() ?: return null
        val month = monthStr.toIntOrNull() ?: return null
        val day = dayStr.toIntOrNull() ?: return null
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }

    private fun extractBestQuantity(
        windowLines: List<String>,
        regex: Regex,
        isKwh: Boolean,
        isEnglishDecimalDoc: Boolean,
        baseBonus: Int,
    ): ScoredCandidate<BigDecimal>? {
        var best: ScoredCandidate<BigDecimal>? = null
        for (offset in windowLines.indices) {
            val candidateLine = windowLines[offset]
            if (offset > 0 && startsNewBillRow(candidateLine)) break
            val quantities = extractQuantities(candidateLine, regex, isKwh, isEnglishDecimalDoc)
            if (quantities.isEmpty()) continue
            // On table rows with "Alt | Neu | Verbrauch 3.450 kWh", prefer the last unit-tagged quantity.
            val (qty, _) = quantities.last()
            val score = baseBonus - (offset * 20)
            best = pickBetter(best, ScoredCandidate(qty, score))
        }
        return best
    }

    private fun extractQuantities(
        line: String,
        regex: Regex,
        isKwh: Boolean,
        isEnglishDecimalDoc: Boolean,
    ): List<Pair<BigDecimal, IntRange>> {
        val maxBound = if (isKwh) MAX_CONSUMPTION_KWH else MAX_CONSUMPTION_M3
        val found = mutableListOf<Pair<BigDecimal, IntRange>>()
        for (m in regex.findAll(line)) {
            val start = m.range.first
            // Skip immediate unit-rate/ratio prefixes directly attached to the number (e.g. "/100 kWh" or "€100 kWh")
            val immediatePrefix = line.substring((start - 2).coerceAtLeast(0), start).trim()
            if (immediatePrefix.endsWith("/") || immediatePrefix.endsWith("€")) {
                continue
            }
            val parsed = parseQuantityDecimal(
                raw = m.groupValues[1],
                isKwh = isKwh,
                isEnglishDecimalDoc = isEnglishDecimalDoc,
            ) ?: continue
            if (parsed >= BigDecimal.ZERO && parsed <= maxBound) {
                found.add(parsed to m.range)
            }
        }
        return found
    }

    private fun extractBestGrossCost(
        line: String,
        windowLines: List<String>,
        prevLine: String,
        baseBonus: Int,
        preferSecondWhenPaired: Boolean,
        isEnglishDecimalDoc: Boolean,
    ): ScoredCandidate<BigDecimal>? {
        var best: ScoredCandidate<BigDecimal>? = null
        val headerBrutto = bruttoHintRegex.containsMatchIn(line)
        val headerNetto = nettoHintRegex.containsMatchIn(line)

        for (offset in windowLines.indices) {
            val candidateLine = windowLines[offset]
            if (offset > 0 && startsNewBillRow(candidateLine)) break
            if (offset > 0 && containsAny(candidateLine.lowercase(), "abschlag", "abschläge", "nachzahlung", "guthaben", "prepayment", "balance due")) {
                break
            }
            val amounts = extractEuroAmounts(candidateLine, isEnglishDecimalDoc)
            if (amounts.isEmpty()) continue

            val lineBrutto = bruttoHintRegex.containsMatchIn(candidateLine)
            val lineNetto = nettoHintRegex.containsMatchIn(candidateLine)
            val prevBrutto = offset == 0 && bruttoHintRegex.containsMatchIn(prevLine)

            amounts.forEachIndexed { idx, (rawAmount, range) ->
                if (rawAmount < BigDecimal.ZERO) return@forEachIndexed
                val scaled = rawAmount.setScale(2, RoundingMode.HALF_UP)
                if (scaled !in MIN_COST_EUR..MAX_COST_EUR) return@forEachIndexed

                val local = sliceAround(candidateLine, range.first, range.last, 24)
                if (monthlyPeriodRegex.containsMatchIn(local)) return@forEachIndexed

                var score = baseBonus - (offset * 20)
                val localBrutto = bruttoHintRegex.containsMatchIn(local)
                val localNetto = nettoHintRegex.containsMatchIn(local)

                score += when {
                    localBrutto && !localNetto -> 80
                    localNetto && !localBrutto -> -60
                    lineBrutto && !lineNetto -> 50
                    lineNetto && !lineBrutto -> -45
                    offset > 0 && headerBrutto && !headerNetto -> 40
                    offset > 0 && headerNetto && !headerBrutto -> -35
                    prevBrutto -> 20
                    else -> 0
                }

                if (amounts.size >= 2) {
                    val isVatPair = isVatScaledPair(amounts[0].first.abs(), amounts[1].first.abs())
                    if (idx == 1 && (preferSecondWhenPaired || isVatPair)) {
                        score += 65
                    } else if (idx == 0 && (preferSecondWhenPaired || isVatPair)) {
                        score -= 25
                    }
                }

                best = pickBetter(best, ScoredCandidate(scaled, score))
            }
        }
        return best
    }

    private fun extractBestPrepaymentTotal(
        line: String,
        windowLines: List<String>,
        isEnglishDecimalDoc: Boolean,
    ): ScoredCandidate<BigDecimal>? {
        var best: ScoredCandidate<BigDecimal>? = null
        val lowerLine = line.lowercase()
        val labelBonus = if (containsAny(lowerLine, "geleistete abschläge", "geleistete abschlaege", "summe abschläge", "paid prepayments", "total prepayments")) {
            135
        } else {
            115
        }

        for (offset in windowLines.indices) {
            val candidateLine = windowLines[offset]
            if (offset > 0 && containsAny(candidateLine.lowercase(), "nachzahlung", "guthaben", "zu zahlen", "neuer abschlag", "balance due", "refund")) {
                break
            }
            val amounts = extractEuroAmounts(candidateLine, isEnglishDecimalDoc)
            for ((rawAmount, range) in amounts) {
                val local = sliceAround(candidateLine, range.first, range.last, 24)
                if (monthlyPeriodRegex.containsMatchIn(local)) continue
                val absAmount = rawAmount.abs().setScale(2, RoundingMode.HALF_UP)
                if (absAmount !in MIN_PREPAYMENT_TOTAL_EUR..MAX_PREPAYMENT_TOTAL_EUR) continue

                var score = labelBonus - (offset * 20)
                if (rawAmount < BigDecimal.ZERO) score += 15 // Deductions ("- 1.100,00 €") are strong total prepayment signals
                best = pickBetter(best, ScoredCandidate(absAmount, score))
            }
        }
        return best
    }

    private fun extractEuroAmounts(
        text: String,
        isEnglishDecimalDoc: Boolean,
    ): List<Pair<BigDecimal, IntRange>> {
        val found = mutableListOf<Pair<BigDecimal, IntRange>>()
        for (m in eurAmountSuffixRegex.findAll(text)) {
            val parsed = parseSignedEuroDecimal(m.groupValues[1], isEnglishDecimalDoc) ?: continue
            found.add(parsed to m.range)
        }
        for (m in eurAmountPrefixRegex.findAll(text)) {
            val overlaps = found.any { existing ->
                m.range.first <= existing.second.last && m.range.last >= existing.second.first
            }
            if (overlaps) continue
            val parsed = parseSignedEuroDecimal(m.groupValues[1], isEnglishDecimalDoc) ?: continue
            found.add(parsed to m.range)
        }
        return found.sortedBy { it.second.first }
    }

    private fun parseQuantityDecimal(
        raw: String,
        isKwh: Boolean,
        isEnglishDecimalDoc: Boolean,
    ): BigDecimal? {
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

            dotCount > 1 && commaCount == 0 -> cleaned.replace(".", "")
            commaCount > 1 && dotCount == 0 -> cleaned.replace(",", "")

            dotCount == 1 && commaCount == 0 -> {
                val fracLen = cleaned.length - cleaned.indexOf('.') - 1
                // In German/kWh bills, "3.450 kWh" or "1.250 m³" (with German currency decimals) uses '.' as thousands sep.
                if (fracLen == 3 && (isKwh || !isEnglishDecimalDoc)) {
                    cleaned.replace(".", "")
                } else {
                    cleaned
                }
            }

            commaCount == 1 && dotCount == 0 -> {
                val fracLen = cleaned.length - cleaned.indexOf(',') - 1
                // In English-formatted bills, "3,450 kWh" / "1,250 m3" uses ',' as thousands sep.
                if (fracLen == 3 && isEnglishDecimalDoc) {
                    cleaned.replace(",", "")
                } else {
                    cleaned.replace(',', '.')
                }
            }

            else -> return null
        }

        return runCatching { BigDecimal(normalized) }.getOrNull()
    }

    private fun parseSignedEuroDecimal(
        raw: String,
        isEnglishDecimalDoc: Boolean,
    ): BigDecimal? {
        val compact = raw.replace(" ", "").replace('−', '-').trim()
        if (compact.isEmpty()) return null
        val sign = when {
            compact.startsWith('-') -> "-"
            else -> ""
        }
        val unsigned = compact.trimStart('-', '+')
        if (unsigned.isEmpty()) return null

        val dotCount = unsigned.count { it == '.' }
        val commaCount = unsigned.count { it == ',' }
        val normalized = when {
            dotCount == 0 && commaCount == 0 -> unsigned
            dotCount > 0 && commaCount > 0 -> {
                val lastDot = unsigned.lastIndexOf('.')
                val lastComma = unsigned.lastIndexOf(',')
                if (lastComma > lastDot) {
                    unsigned.replace(".", "").replace(',', '.')
                } else {
                    unsigned.replace(",", "")
                }
            }
            dotCount > 1 && commaCount == 0 -> unsigned.replace(".", "")
            commaCount > 1 && dotCount == 0 -> unsigned.replace(",", "")
            commaCount == 1 -> {
                val fracLen = unsigned.length - unsigned.indexOf(',') - 1
                if (fracLen == 3 && isEnglishDecimalDoc) unsigned.replace(",", "") else unsigned.replace(',', '.')
            }
            dotCount == 1 -> {
                val fracLen = unsigned.length - unsigned.indexOf('.') - 1
                if (fracLen == 3 && !isEnglishDecimalDoc) unsigned.replace(".", "") else unsigned
            }
            else -> return null
        }
        return runCatching { BigDecimal(sign + normalized) }.getOrNull()
    }

    private fun detectEnglishDecimalConvention(lines: List<String>): Boolean {
        var deHits = 0
        var enHits = 0
        for (line in lines) {
            if (germanDecimalEvidenceRegex.containsMatchIn(line)) deHits++
            if (englishDecimalEvidenceRegex.containsMatchIn(line)) enHits++
        }
        return enHits > deHits
    }

    private fun detectNettoBeforeBruttoHeader(lines: List<String>): Boolean {
        for (line in lines) {
            val nettoMatch = nettoHintRegex.find(line) ?: continue
            val bruttoMatch = bruttoHintRegex.find(line) ?: continue
            if (nettoMatch.range.first < bruttoMatch.range.first) return true
        }
        return false
    }

    private fun isVatScaledPair(first: BigDecimal, second: BigDecimal): Boolean {
        if (first <= BigDecimal.ZERO || second <= first) return false
        val ratio = second.divide(first, 4, RoundingMode.HALF_UP)
        val isVat7 = ratio >= BigDecimal("1.05") && ratio <= BigDecimal("1.09")
        val isVat19 = ratio >= BigDecimal("1.15") && ratio <= BigDecimal("1.22")
        return isVat7 || isVat19
    }

    private fun startsNewBillRow(candidateLine: String): Boolean {
        val lower = candidateLine.lowercase()
        return containsAny(
            lower,
            "gesamtbetrag",
            "rechnungsbetrag",
            "gesamtkosten",
            "abschläge",
            "abschlaege",
            "nachzahlung",
            "guthaben",
            "grundpreis",
            "arbeitspreis",
            "total amount",
            "prepayment",
            "balance due",
            "refund",
        )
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
}
