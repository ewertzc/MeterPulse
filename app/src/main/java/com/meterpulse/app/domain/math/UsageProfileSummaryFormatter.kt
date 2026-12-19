package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class UsageSummaryLanguage {
    DE,
    EN,
}

sealed interface UsageConsumptionBasis {
    data object Real12Months : UsageConsumptionBasis
    data class Extrapolated(val coveredDays: Long) : UsageConsumptionBasis
    data object Manual : UsageConsumptionBasis
}

enum class ContractDateKind {
    CONTRACT_END,
    NEXT_CYCLE_END,
}

/**
 * Privacy-by-construction input for the 1-tap tariff comparison usage summary ("Verbrauchs-Steckbrief").
 *
 * Intentionally excludes all personally identifiable or contract-identifying fields
 * (no name, address, meter number, contract number, contract ID, provider name, or free-text notes).
 */
data class UsageProfileSummaryInput(
    val meterType: MeterType,
    val annualConsumptionByRole: Map<RegisterRole, BigDecimal>,
    val consumptionBasis: UsageConsumptionBasis,
    val gasThermalKwh: BigDecimal? = null,
    val basePriceEurPerMonth: BigDecimal,
    val workPriceCtPerKwh: BigDecimal? = null,
    val workPriceHtCtPerKwh: BigDecimal? = null,
    val workPriceNtCtPerKwh: BigDecimal? = null,
    val feedInTariffCtPerKwh: BigDecimal? = null,
    val waterPriceEurPerM3: BigDecimal? = null,
    val wastewaterPriceEurPerM3: BigDecimal? = null,
    val excludeWastewater: Boolean = false,
    val monthlyPrepaymentEur: BigDecimal? = null,
    val prepaymentMonthsPerYear: Int = 12,
    val relevantEndDate: LocalDate? = null,
    val relevantEndDateKind: ContractDateKind? = null,
    val postalCode: String? = null,
    val language: UsageSummaryLanguage = UsageSummaryLanguage.DE,
)

/**
 * Pure-Kotlin formatter for a data-minimal tariff comparison usage summary (zero Android imports).
 */
object UsageProfileSummaryFormatter {

    const val MAX_POSTAL_CODE_LENGTH = 5

    private val deDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY)
    private val enDateFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun sanitizePostalCode(raw: String): String =
        raw.filter { it in '0'..'9' }.take(MAX_POSTAL_CODE_LENGTH)

    fun format(input: UsageProfileSummaryInput): String {
        val isDe = input.language == UsageSummaryLanguage.DE
        val symbols = DecimalFormatSymbols(if (isDe) Locale.GERMANY else Locale.US)

        val lines = mutableListOf<String>()
        lines.add(if (isDe) "Verbrauchs-Steckbrief (MeterPulse)" else "Usage Summary (MeterPulse)")
        lines.add(
            if (isDe) {
                "Sparte: ${utilityLabelDe(input.meterType)}"
            } else {
                "Utility: ${utilityLabelEn(input.meterType)}"
            },
        )

        lines.add(formatConsumptionLine(input, isDe, symbols))

        val baseStr = formatCurrency(input.basePriceEurPerMonth, symbols)
        lines.add(
            if (isDe) {
                "Aktueller Grundpreis: $baseStr/Mon."
            } else {
                "Current base fee: $baseStr/mo"
            },
        )

        formatRateLine(input, isDe, symbols)?.let(lines::add)

        val prepayment = input.monthlyPrepaymentEur
        if (prepayment != null && prepayment > BigDecimal.ZERO) {
            val prepayStr = formatCurrency(prepayment, symbols)
            val months = input.prepaymentMonthsPerYear.coerceIn(1, 12)
            lines.add(
                if (isDe) {
                    "Aktueller Abschlag: $prepayStr/Mon. (${months}x/Jahr)"
                } else {
                    "Current prepayment: $prepayStr/mo (${months}x/year)"
                },
            )
        }

        val endDate = input.relevantEndDate
        val endKind = input.relevantEndDateKind
        if (endDate != null && endKind != null) {
            val formattedDate = endDate.format(if (isDe) deDateFormatter else enDateFormatter)
            val label = when (endKind) {
                ContractDateKind.CONTRACT_END -> if (isDe) "Vertragsende" else "Contract end"
                ContractDateKind.NEXT_CYCLE_END -> if (isDe) "Nächstes Zyklusende" else "Next cycle end"
            }
            lines.add("$label: $formattedDate")
        }

        val cleanPlz = input.postalCode?.let(::sanitizePostalCode).orEmpty()
        if (cleanPlz.isNotEmpty()) {
            lines.add(if (isDe) "PLZ: $cleanPlz" else "Postal code: $cleanPlz")
        }

        return lines.joinToString("\n")
    }

    private fun formatConsumptionLine(
        input: UsageProfileSummaryInput,
        isDe: Boolean,
        symbols: DecimalFormatSymbols,
    ): String {
        val label = if (isDe) "Jahresverbrauch" else "Annual usage"
        val basisText = when (val basis = input.consumptionBasis) {
            UsageConsumptionBasis.Real12Months ->
                if (isDe) "12-Monats-Verbrauch" else "12-month usage"
            is UsageConsumptionBasis.Extrapolated ->
                if (isDe) "hochgerechnet aus ${basis.coveredDays} Tagen" else "extrapolated from ${basis.coveredDays} days"
            UsageConsumptionBasis.Manual ->
                if (isDe) "manuell angepasst" else "manually entered"
        }

        val valuePart = when (input.meterType) {
            MeterType.ELECTRICITY_SINGLE -> {
                val kwh = amountFor(input, RegisterRole.SINGLE_TARIFF)
                "${formatQuantity(kwh, symbols)} kWh ($basisText)"
            }

            MeterType.HEAT_KWH -> {
                val kwh = amountFor(input, RegisterRole.HEAT_ENERGY)
                "${formatQuantity(kwh, symbols)} kWh ($basisText)"
            }

            MeterType.ELECTRICITY_DUAL_HT_NT -> {
                val ht = amountFor(input, RegisterRole.HIGH_TARIFF_HT)
                val nt = amountFor(input, RegisterRole.LOW_TARIFF_NT)
                val total = ht.add(nt)
                val totalWord = if (isDe) "Gesamt" else "Total"
                "HT ${formatQuantity(ht, symbols)} kWh / NT ${formatQuantity(nt, symbols)} kWh ($totalWord ${formatQuantity(total, symbols)} kWh · $basisText)"
            }

            MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> {
                val imp = amountFor(input, RegisterRole.GRID_IMPORT)
                val exp = amountFor(input, RegisterRole.PV_FEED_IN)
                if (isDe) {
                    "Bezug ${formatQuantity(imp, symbols)} kWh / Einspeisung ${formatQuantity(exp, symbols)} kWh ($basisText)"
                } else {
                    "Import ${formatQuantity(imp, symbols)} kWh / Feed-in ${formatQuantity(exp, symbols)} kWh ($basisText)"
                }
            }

            MeterType.PV_FEED_IN_ONLY -> {
                val exp = amountFor(input, RegisterRole.PV_FEED_IN)
                if (isDe) {
                    "Einspeisung ${formatQuantity(exp, symbols)} kWh ($basisText)"
                } else {
                    "Feed-in ${formatQuantity(exp, symbols)} kWh ($basisText)"
                }
            }

            MeterType.BALCONY_SOLAR -> {
                val gen = amountFor(input, RegisterRole.SOLAR_GENERATION)
                if (isDe) {
                    "Erzeugung ${formatQuantity(gen, symbols)} kWh ($basisText)"
                } else {
                    "Generation ${formatQuantity(gen, symbols)} kWh ($basisText)"
                }
            }

            MeterType.GAS -> {
                val m3 = amountFor(input, RegisterRole.GAS_VOLUME)
                val thermal = input.gasThermalKwh
                if (thermal != null && thermal > BigDecimal.ZERO) {
                    val approx = if (isDe) "ca." else "approx."
                    "${formatQuantity(m3, symbols)} m³ ($approx ${formatQuantity(thermal, symbols)} kWh · $basisText)"
                } else {
                    "${formatQuantity(m3, symbols)} m³ ($basisText)"
                }
            }

            MeterType.WATER_COLD,
            MeterType.WATER_HOT,
            MeterType.WATER_GARDEN,
            -> {
                val m3 = amountFor(input, RegisterRole.WATER_VOLUME)
                "${formatQuantity(m3, symbols)} m³ ($basisText)"
            }
        }

        return "$label: $valuePart"
    }

    private fun formatRateLine(
        input: UsageProfileSummaryInput,
        isDe: Boolean,
        symbols: DecimalFormatSymbols,
    ): String? = when (input.meterType) {
        MeterType.ELECTRICITY_SINGLE,
        MeterType.GAS,
        MeterType.HEAT_KWH,
        -> input.workPriceCtPerKwh?.let { rate ->
            val label = if (isDe) "Aktueller Arbeitspreis" else "Current unit rate"
            "$label: ${formatCtPerKwh(rate, symbols)}"
        }

        MeterType.ELECTRICITY_DUAL_HT_NT -> {
            val ht = input.workPriceHtCtPerKwh
            val nt = input.workPriceNtCtPerKwh
            if (ht != null && nt != null) {
                val label = if (isDe) "Aktueller Arbeitspreis" else "Current unit rates"
                "$label: HT ${formatCtPerKwh(ht, symbols)} / NT ${formatCtPerKwh(nt, symbols)}"
            } else {
                null
            }
        }

        MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> {
            val parts = mutableListOf<String>()
            input.workPriceCtPerKwh?.let { rate ->
                val p = if (isDe) "Bezug" else "Import"
                parts.add("$p ${formatCtPerKwh(rate, symbols)}")
            }
            input.feedInTariffCtPerKwh?.takeIf { it > BigDecimal.ZERO }?.let { rate ->
                val p = if (isDe) "Einspeisung" else "Feed-in"
                parts.add("$p ${formatCtPerKwh(rate, symbols)}")
            }
            if (parts.isEmpty()) {
                null
            } else {
                val label = if (isDe) "Aktueller Arbeitspreis" else "Current rates"
                "$label: ${parts.joinToString(" / ")}"
            }
        }

        MeterType.PV_FEED_IN_ONLY -> input.feedInTariffCtPerKwh?.let { rate ->
            val label = if (isDe) "Einspeisevergütung" else "Feed-in tariff"
            "$label: ${formatCtPerKwh(rate, symbols)}"
        }

        MeterType.BALCONY_SOLAR -> input.workPriceCtPerKwh?.let { rate ->
            val label = if (isDe) "Spar-Satz" else "Savings rate"
            "$label: ${formatCtPerKwh(rate, symbols)}"
        }

        MeterType.WATER_COLD,
        MeterType.WATER_HOT,
        MeterType.WATER_GARDEN,
        -> input.waterPriceEurPerM3?.let { fresh ->
            val label = if (isDe) "Aktueller Arbeitspreis" else "Current water rate"
            val freshPart = "${if (isDe) "Frischwasser" else "Fresh"} ${formatEurPerM3(fresh, symbols)}"
            val waste = if (input.excludeWastewater) null else input.wastewaterPriceEurPerM3?.takeIf { it > BigDecimal.ZERO }
            if (waste != null) {
                val wastePart = "${if (isDe) "Abwasser" else "Wastewater"} ${formatEurPerM3(waste, symbols)}"
                "$label: $freshPart / $wastePart"
            } else if (input.excludeWastewater) {
                val noWaste = if (isDe) "ohne Abwasser" else "no wastewater"
                "$label: $freshPart ($noWaste)"
            } else {
                "$label: $freshPart"
            }
        }
    }

    private fun amountFor(input: UsageProfileSummaryInput, role: RegisterRole): BigDecimal {
        val raw = input.annualConsumptionByRole[role] ?: BigDecimal.ZERO
        return if (raw < BigDecimal.ZERO) BigDecimal.ZERO else raw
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

    private fun formatQuantity(value: BigDecimal, symbols: DecimalFormatSymbols): String {
        val rounded = value.setScale(0, RoundingMode.HALF_UP)
        val df = DecimalFormat("#,##0", symbols).apply {
            roundingMode = RoundingMode.HALF_UP
        }
        return df.format(rounded)
    }

    private fun formatCurrency(value: BigDecimal, symbols: DecimalFormatSymbols): String {
        val df = DecimalFormat("#,##0.00", symbols).apply {
            roundingMode = RoundingMode.HALF_UP
        }
        return "${df.format(value.setScale(2, RoundingMode.HALF_UP))} €"
    }

    private fun formatCtPerKwh(value: BigDecimal, symbols: DecimalFormatSymbols): String {
        val df = DecimalFormat("#,##0.##", symbols).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 3
            roundingMode = RoundingMode.HALF_UP
        }
        return "${df.format(value)} ct/kWh"
    }

    private fun formatEurPerM3(value: BigDecimal, symbols: DecimalFormatSymbols): String {
        val df = DecimalFormat("#,##0.##", symbols).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 3
            roundingMode = RoundingMode.HALF_UP
        }
        return "${df.format(value)} €/m³"
    }
}
