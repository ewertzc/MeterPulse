package com.meterpulse.app.domain.billing

import com.meterpulse.app.domain.math.CostCalculationStatus
import com.meterpulse.app.domain.math.UsageSummaryLanguage
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Privacy-by-construction, pure-Kotlin formatter for the 1-tap "Copy check report"
 * ("Prüfbericht kopieren") action (DE + EN, zero `android.*` imports).
 *
 * Intentionally accepts only [BillCheckResult] + [UsageSummaryLanguage] — never receives
 * meter numbers, contract numbers, addresses, names, provider names, or free-text notes.
 */
object BillCheckSummaryFormatter {

    private val deDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY)
    private val enDateFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun format(
        result: BillCheckResult,
        language: UsageSummaryLanguage = UsageSummaryLanguage.DE,
    ): String {
        val isDe = language == UsageSummaryLanguage.DE
        val symbols = DecimalFormatSymbols(if (isDe) Locale.GERMANY else Locale.US)
        val dateFmt = if (isDe) deDateFormatter else enDateFormatter

        val lines = mutableListOf<String>()
        lines.add(if (isDe) "Abrechnungs-Prüfbericht (MeterPulse)" else "Utility Bill Check Report (MeterPulse)")
        lines.add(
            if (isDe) {
                "Sparte: ${utilityLabelDe(result.meterType)}"
            } else {
                "Utility: ${utilityLabelEn(result.meterType)}"
            },
        )
        val startStr = result.range.startInclusive.format(dateFmt)
        val endStr = result.range.endInclusive.format(dateFmt)
        lines.add(
            if (isDe) {
                "Zeitraum: $startStr – $endStr (${result.totalDays} Tage)"
            } else {
                "Period: $startStr – $endStr (${result.totalDays} days)"
            },
        )
        lines.add(
            if (isDe) {
                "Ergebnis: ${verdictLabelDe(result.verdict)}"
            } else {
                "Verdict: ${verdictLabelEn(result.verdict)}"
            },
        )

        // Consumption lines
        formatConsumptionRow(
            label = if (isDe) "Verbrauch" else "Consumption",
            comparison = result.consumption,
            unit = result.consumptionUnit,
            isDe = isDe,
            symbols = symbols,
        )?.let(lines::add)

        if (result.meterType == MeterType.ELECTRICITY_DUAL_HT_NT) {
            result.htConsumption?.takeIf { it.billed != null }?.let { ht ->
                formatConsumptionRow(
                    label = "  HT",
                    comparison = ht,
                    unit = MeasurementUnit.KWH,
                    isDe = isDe,
                    symbols = symbols,
                )?.let(lines::add)
            }
            result.ntConsumption?.takeIf { it.billed != null }?.let { nt ->
                formatConsumptionRow(
                    label = "  NT",
                    comparison = nt,
                    unit = MeasurementUnit.KWH,
                    isDe = isDe,
                    symbols = symbols,
                )?.let(lines::add)
            }
        }

        if (result.meterType == MeterType.GAS && result.expectedGasRawM3 != null && result.expectedGasThermalKwh != null) {
            val rawStr = formatQuantity(result.expectedGasRawM3, MeasurementUnit.CUBIC_METER, symbols)
            val kwhStr = formatQuantity(result.expectedGasThermalKwh, MeasurementUnit.KWH, symbols)
            lines.add(
                if (isDe) {
                    "Gas-Soll-Umrechnung: $rawStr ≈ $kwhStr"
                } else {
                    "Gas expected conversion: $rawStr ≈ $kwhStr"
                },
            )
        }

        // Gross delivery cost
        val costLabel = when {
            result.meterType == MeterType.PV_FEED_IN_ONLY && isDe -> "Einspeisevergütung"
            result.meterType == MeterType.PV_FEED_IN_ONLY -> "Feed-in payout"
            isDe -> "Gesamtkosten (Brutto)"
            else -> "Total gross cost"
        }
        formatCurrencyRow(costLabel, result.grossCost, isDe, symbols)?.let(lines::add)

        // Prepayments
        formatCurrencyRow(
            label = if (isDe) "Abschläge" else "Prepayments",
            comparison = result.prepayments,
            isDe = isDe,
            symbols = symbols,
        )?.let(lines::add)

        // Balance (Saldo)
        if (result.balance.expected != null || result.balance.billed != null) {
            val expBal = result.balance.expected?.let { formatSignedCurrencyWithType(it, isDe, symbols) } ?: "–"
            val billBal = result.balance.billed?.let { formatSignedCurrencyWithType(it, isDe, symbols) } ?: "–"
            val diffPart = result.balance.delta?.let { " | Δ ${formatSignedCurrency(it, symbols)}" }.orEmpty()
            val lbl = if (isDe) "Saldo" else "Balance"
            val sollLbl = if (isDe) "Soll" else "Expected"
            val billLbl = if (isDe) "Rechnung" else "Bill"
            lines.add("$lbl: $sollLbl $expBal | $billLbl $billBal$diffPart")
        }

        // Coverage line
        val interpNote = if (result.isInterpolated) {
            if (isDe) " (Randtage interpoliert)" else " (boundary interpolated)"
        } else {
            ""
        }
        lines.add(
            if (isDe) {
                "Messdaten-Abdeckung: ${result.coveredDays}/${result.totalDays} Tage$interpNote"
            } else {
                "Reading coverage: ${result.coveredDays}/${result.totalDays} days$interpNote"
            },
        )

        // Structured findings
        if (result.findings.isNotEmpty()) {
            lines.add(if (isDe) "Hinweise:" else "Notes:")
            for (finding in result.findings) {
                lines.add("- ${formatFinding(finding, isDe, symbols)}")
            }
        }

        return lines.joinToString("\n")
    }

    private fun formatConsumptionRow(
        label: String,
        comparison: BillMetricComparison,
        unit: MeasurementUnit,
        isDe: Boolean,
        symbols: DecimalFormatSymbols,
    ): String? {
        if (comparison.expected == null && comparison.billed == null) return null
        val expStr = comparison.expected?.let { formatQuantity(it, unit, symbols) } ?: "–"
        val billStr = comparison.billed?.let { formatQuantity(it, unit, symbols) } ?: "–"
        val diffPart = formatDeltaSuffix(
            delta = comparison.delta,
            deltaPercent = comparison.deltaPercent,
            formatDelta = { formatSignedQuantity(it, unit, symbols) },
            symbols = symbols,
        )
        val sollLbl = if (isDe) "Soll" else "Expected"
        val billLbl = if (isDe) "Rechnung" else "Bill"
        return "$label: $sollLbl $expStr | $billLbl $billStr$diffPart"
    }

    private fun formatCurrencyRow(
        label: String,
        comparison: BillMetricComparison,
        isDe: Boolean,
        symbols: DecimalFormatSymbols,
    ): String? {
        if (comparison.expected == null && comparison.billed == null) return null
        val expStr = comparison.expected?.let { formatCurrency(it, symbols) } ?: "–"
        val billStr = comparison.billed?.let { formatCurrency(it, symbols) } ?: "–"
        val diffPart = formatDeltaSuffix(
            delta = comparison.delta,
            deltaPercent = comparison.deltaPercent,
            formatDelta = { formatSignedCurrency(it, symbols) },
            symbols = symbols,
        )
        val sollLbl = if (isDe) "Soll" else "Expected"
        val billLbl = if (isDe) "Rechnung" else "Bill"
        return "$label: $sollLbl $expStr | $billLbl $billStr$diffPart"
    }

    private fun formatDeltaSuffix(
        delta: BigDecimal?,
        deltaPercent: BigDecimal?,
        formatDelta: (BigDecimal) -> String,
        symbols: DecimalFormatSymbols,
    ): String {
        if (delta == null) return ""
        val pctPart = deltaPercent?.let { " (${formatSignedPercent(it, symbols)})" }.orEmpty()
        return " | Δ ${formatDelta(delta)}$pctPart"
    }

    private fun formatFinding(
        finding: BillCheckFinding,
        isDe: Boolean,
        symbols: DecimalFormatSymbols,
    ): String = when (finding) {
        is BillCheckFinding.ConsumptionDeviation -> {
            val deltaStr = formatSignedQuantity(finding.delta, finding.unit, symbols)
            val pctStr = finding.deltaPercent?.let { " (${formatSignedPercent(it, symbols)})" }.orEmpty()
            if (isDe) {
                "Verbrauchsabweichung: $deltaStr$pctStr gegenüber Messdaten."
            } else {
                "Consumption deviation: $deltaStr$pctStr vs. recorded readings."
            }
        }

        is BillCheckFinding.HtNtRegisterDeviation -> {
            if (finding.totalMatchedDespiteSplit) {
                if (isDe) {
                    "HT/NT-Aufteilung weicht deutlich ab, obwohl der Gesamtverbrauch passt (mögliche Verwechslung von HT/NT)."
                } else {
                    "HT/NT register split deviates significantly even though total usage matches (possible HT/NT swap)."
                }
            } else {
                if (isDe) {
                    "Abweichung bei einzelnen HT/NT-Registern festgestellt."
                } else {
                    "Deviation detected on individual HT/NT registers."
                }
            }
        }

        is BillCheckFinding.TariffOrPriceDeviation -> {
            val deltaStr = formatSignedCurrency(finding.costDeltaEur, symbols)
            if (finding.consumptionMatched) {
                if (isDe) {
                    "Verbrauch passt, Kosten weichen jedoch um $deltaStr ab (Arbeitspreis, Grundpreis, Bonus oder MwSt prüfen)."
                } else {
                    "Consumption matches, but costs differ by $deltaStr (check unit rate, base fee, bonus, or VAT)."
                }
            } else {
                if (isDe) {
                    "Kostenabweichung von $deltaStr (Tarifkonditionen, Grundpreis oder Bonus prüfen)."
                } else {
                    "Cost deviation of $deltaStr (check tariff rates, base fee, or bonus)."
                }
            }
        }

        is BillCheckFinding.PrepaymentDeviation -> {
            val deltaStr = formatSignedCurrency(finding.deltaEur, symbols)
            if (isDe) {
                "Abschlagsabweichung von $deltaStr (Anzahl Monatsabschläge oder Zahlungseingänge prüfen)."
            } else {
                "Prepayment deviation of $deltaStr (check installment count or credited transfers)."
            }
        }

        is BillCheckFinding.NoReadingsInPeriod -> {
            if (isDe) {
                "Keine Zählerstände im gewählten Zeitraum (${finding.totalDays} Tage) vorhanden."
            } else {
                "No meter readings recorded in the selected period (${finding.totalDays} days)."
            }
        }

        is BillCheckFinding.PartialReadingCoverage -> {
            if (isDe) {
                "Messdaten decken nur ${finding.coveredDays} von ${finding.totalDays} Tagen ab."
            } else {
                "Recorded readings cover only ${finding.coveredDays} of ${finding.totalDays} days."
            }
        }

        is BillCheckFinding.BoundaryInterpolated -> {
            if (isDe) {
                "Randtage des Zeitraums wurden aus benachbarten Ablesungen linear interpoliert."
            } else {
                "Boundary days were linearly interpolated from neighboring readings."
            }
        }

        is BillCheckFinding.IncompleteTariffCoverage -> when (finding.costStatus) {
            CostCalculationStatus.MISSING_GAS_CONVERSION_FACTORS -> if (isDe) {
                "Gas-Zustandszahl (z) oder Brennwert (H_s) fehlt im Tarif."
            } else {
                "Gas z-factor or calorific value (H_s) is missing in the tariff."
            }

            CostCalculationStatus.OVERLAPPING_TARIFF_PERIODS -> if (isDe) {
                "Tarifzeiträume überschneiden sich im gewählten Zeitraum."
            } else {
                "Tariff periods overlap in the selected period."
            }

            CostCalculationStatus.PARTIAL_TARIFF_COVERAGE -> if (isDe) {
                "Tarifabdeckung unvollständig (${finding.uncoveredTariffDays} von ${finding.totalDays} Tagen ohne Tarif)."
            } else {
                "Tariff coverage incomplete (${finding.uncoveredTariffDays} of ${finding.totalDays} days uncovered)."
            }

            else -> if (isDe) {
                "Tarifdaten für diesen Zeitraum sind unvollständig."
            } else {
                "Tariff data for this period is incomplete."
            }
        }
    }

    private fun verdictLabelDe(verdict: BillCheckVerdict): String = when (verdict) {
        BillCheckVerdict.MATCH -> "Stimmt überein"
        BillCheckVerdict.MINOR_DEVIATION -> "Geringe Abweichung"
        BillCheckVerdict.CHECK_REQUIRED -> "Prüfung empfohlen"
        BillCheckVerdict.INSUFFICIENT_DATA -> "Unzureichende Datenbasis"
    }

    private fun verdictLabelEn(verdict: BillCheckVerdict): String = when (verdict) {
        BillCheckVerdict.MATCH -> "Matches"
        BillCheckVerdict.MINOR_DEVIATION -> "Minor deviation"
        BillCheckVerdict.CHECK_REQUIRED -> "Check recommended"
        BillCheckVerdict.INSUFFICIENT_DATA -> "Insufficient data"
    }

    private fun utilityLabelDe(meterType: MeterType): String = when (meterType) {
        MeterType.ELECTRICITY_SINGLE -> "Strom (Eintarif)"
        MeterType.ELECTRICITY_DUAL_HT_NT -> "Strom (HT/NT)"
        MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> "Strom (PV-Zweirichtung)"
        MeterType.PV_FEED_IN_ONLY -> "PV-Einspeisung"
        MeterType.BALCONY_SOLAR -> "Balkonkraftwerk"
        MeterType.GAS -> "Gas"
        MeterType.HEAT_KWH -> "Fernwärme / Heizung"
        MeterType.WATER_COLD -> "Kaltwasser"
        MeterType.WATER_HOT -> "Warmwasser"
        MeterType.WATER_GARDEN -> "Gartenwasser"
    }

    private fun utilityLabelEn(meterType: MeterType): String = when (meterType) {
        MeterType.ELECTRICITY_SINGLE -> "Electricity (Single-tariff)"
        MeterType.ELECTRICITY_DUAL_HT_NT -> "Electricity (Dual HT/NT)"
        MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> "Electricity (PV Bidirectional)"
        MeterType.PV_FEED_IN_ONLY -> "PV Feed-in"
        MeterType.BALCONY_SOLAR -> "Balcony Solar"
        MeterType.GAS -> "Gas"
        MeterType.HEAT_KWH -> "District Heating"
        MeterType.WATER_COLD -> "Cold Water"
        MeterType.WATER_HOT -> "Hot Water"
        MeterType.WATER_GARDEN -> "Garden Water"
    }

    private fun formatQuantity(
        value: BigDecimal,
        unit: MeasurementUnit,
        symbols: DecimalFormatSymbols,
    ): String {
        val df = DecimalFormat("#,##0.##", symbols).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = if (unit == MeasurementUnit.CUBIC_METER) 2 else 1
            roundingMode = RoundingMode.HALF_UP
        }
        return "${df.format(value)} ${unit.symbol}"
    }

    private fun formatSignedQuantity(
        value: BigDecimal,
        unit: MeasurementUnit,
        symbols: DecimalFormatSymbols,
    ): String {
        val prefix = when {
            value > BigDecimal.ZERO -> "+"
            value < BigDecimal.ZERO -> "−"
            else -> "±"
        }
        return "$prefix${formatQuantity(value.abs(), unit, symbols)}"
    }

    private fun formatCurrency(
        value: BigDecimal,
        symbols: DecimalFormatSymbols,
    ): String {
        val df = DecimalFormat("#,##0.00", symbols).apply {
            roundingMode = RoundingMode.HALF_UP
        }
        val rounded = value.setScale(2, RoundingMode.HALF_UP)
        val prefix = if (rounded < BigDecimal.ZERO) "−" else ""
        return "$prefix${df.format(rounded.abs())} €"
    }

    private fun formatSignedCurrency(
        value: BigDecimal,
        symbols: DecimalFormatSymbols,
    ): String {
        val rounded = value.setScale(2, RoundingMode.HALF_UP)
        val prefix = when {
            rounded > BigDecimal.ZERO -> "+"
            rounded < BigDecimal.ZERO -> "−"
            else -> "±"
        }
        val df = DecimalFormat("#,##0.00", symbols).apply {
            roundingMode = RoundingMode.HALF_UP
        }
        return "$prefix${df.format(rounded.abs())} €"
    }

    private fun formatSignedCurrencyWithType(
        balanceEur: BigDecimal,
        isDe: Boolean,
        symbols: DecimalFormatSymbols,
    ): String {
        val amount = formatSignedCurrency(balanceEur, symbols)
        val kind = when {
            balanceEur > BigDecimal.ZERO -> if (isDe) "Guthaben" else "Credit"
            balanceEur < BigDecimal.ZERO -> if (isDe) "Nachzahlung" else "Due"
            else -> if (isDe) "Ausgeglichen" else "Balanced"
        }
        return "$amount ($kind)"
    }

    private fun formatSignedPercent(
        value: BigDecimal,
        symbols: DecimalFormatSymbols,
    ): String {
        val rounded = value.setScale(1, RoundingMode.HALF_UP)
        val prefix = when {
            rounded > BigDecimal.ZERO -> "+"
            rounded < BigDecimal.ZERO -> "−"
            else -> ""
        }
        val df = DecimalFormat("#,##0.0", symbols).apply {
            roundingMode = RoundingMode.HALF_UP
        }
        return "$prefix${df.format(rounded.abs())} %"
    }
}
