package com.meterpulse.app.domain.report

import com.meterpulse.app.domain.math.DateRange
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate

sealed interface ReportPeriodSpec {
    data class CalendarYear(val year: Int) : ReportPeriodSpec
    data object CurrentBillingCycle : ReportPeriodSpec
}

sealed interface ReportScope {
    data object AllActiveMeters : ReportScope
    data class SingleMeter(val meterId: Long) : ReportScope
}

sealed interface ReportComparisonSpec {
    data object None : ReportComparisonSpec
    data class CalendarYears(val comparisonYears: Set<Int>) : ReportComparisonSpec
    data object PreviousBillingCycle : ReportComparisonSpec
}

sealed interface ReportPeriodKey {
    data class CalendarYear(val year: Int) : ReportPeriodKey
    data class BillingCycle(
        val isCurrent: Boolean,
        val startYear: Int,
        val endYear: Int,
        val hasDistinctRanges: Boolean = false,
    ) : ReportPeriodKey
}

enum class EffectivePriceUnit {
    CT_PER_KWH,
    EUR_PER_M3,
}

data class EffectiveUnitPrice(
    val value: BigDecimal,
    val unit: EffectivePriceUnit,
)

data class PeriodComparisonDelta(
    val absoluteDelta: BigDecimal?,
    val percentDelta: BigDecimal?,
    val isDayNormalized: Boolean = false,
    val isPartialPeriodExcluded: Boolean = false,
    val dayCountDifference: Long = 0L,
) {
    /**
     * Keeps absolute delta visible alongside `%*` for equal day counts and 1-day leap-year
     * differences (`366` vs. `365`), while hiding raw unnormalized YTD absolute deltas for true
     * partial periods (`abs(currentDays - priorDays) > 1`).
     */
    val showAbsoluteAlongsidePercent: Boolean
        get() = !isDayNormalized || dayCountDifference <= 1L
}

data class AnnualReportHouseholdYearRow(
    val periodKey: ReportPeriodKey,
    val isPrimary: Boolean,
    val coveredDays: Long,
    val totalNetCostEur: BigDecimal?,
    val totalPrepaymentsEur: BigDecimal?,
    val totalBalanceEur: BigDecimal?,
    val costDelta: PeriodComparisonDelta? = null,
    val totalSolarSavingsEur: BigDecimal? = null,
    val solarSavingsDelta: PeriodComparisonDelta? = null,
)

data class AnnualReportHouseholdComparison(
    val rows: List<AnnualReportHouseholdYearRow>,
    val totalTrendCostDelta: PeriodComparisonDelta? = null,
    val totalTrendSolarSavingsDelta: PeriodComparisonDelta? = null,
) {
    val hasAnyCostOrPrepayment: Boolean
        get() = rows.any { it.totalNetCostEur != null || it.totalPrepaymentsEur != null }
}

data class AnnualReportMeterYearRow(
    val periodKey: ReportPeriodKey,
    val isPrimary: Boolean,
    val effectivePeriodRange: DateRange,
    val coveredDays: Long,
    val totalConsumptionRaw: BigDecimal,
    val nativeUnit: MeasurementUnit,
    val gasThermalKwh: BigDecimal?,
    val averagePerDay: BigDecimal?,
    val netCostEur: BigDecimal?,
    val effectiveUnitPrice: EffectiveUnitPrice?,
    val consumptionDelta: PeriodComparisonDelta? = null,
    val netCostDelta: PeriodComparisonDelta? = null,
    val solarSavingsEur: BigDecimal? = null,
    val solarSavingsEstimated: Boolean = false,
    val solarSavingsDelta: PeriodComparisonDelta? = null,
)

data class AnnualReportMeterComparison(
    val rows: List<AnnualReportMeterYearRow>,
    val totalTrendConsumptionDelta: PeriodComparisonDelta? = null,
    val totalTrendNetCostDelta: PeriodComparisonDelta? = null,
    val totalTrendSolarSavingsDelta: PeriodComparisonDelta? = null,
    val isPositivePolarity: Boolean = false,
)

data class AnnualReportRegisterSummary(
    val role: RegisterRole,
    val obisCode: String?,
    val unit: MeasurementUnit,
    val startReadingDate: LocalDate?,
    val startReadingValue: BigDecimal?,
    val endReadingDate: LocalDate?,
    val endReadingValue: BigDecimal?,
    val consumptionInPeriod: BigDecimal,
)

data class AnnualReportReadingRow(
    val date: LocalDate,
    val registerRole: RegisterRole,
    val obisCode: String?,
    val unit: MeasurementUnit,
    val value: BigDecimal,
    val deltaFromPrevious: BigDecimal?,
    val wasRollover: Boolean,
    val reportedToProvider: Boolean,
)

data class AnnualReportMeterSection(
    val meterId: Long,
    val meterName: String,
    val medium: UtilityMedium,
    val meterType: MeterType,
    val meterNumber: String,
    val providerName: String?,
    val tariffName: String?,
    val contractNumber: String?,
    val effectivePeriodRange: DateRange,
    val registerSummaries: List<AnnualReportRegisterSummary>,
    val totalConsumptionRaw: BigDecimal,
    val nativeUnit: MeasurementUnit,
    val gasThermalKwh: BigDecimal?,
    val averagePerMonth: BigDecimal?,
    val averagePerDay: BigDecimal?,
    val coveredDays: Long,
    val baseCostEur: BigDecimal?,
    val energyCostEur: BigDecimal?,
    val feedInCreditEur: BigDecimal?,
    val bonusCreditEur: BigDecimal?,
    val netCostEur: BigDecimal?,
    val prepaymentsEur: BigDecimal?,
    val balanceEur: BigDecimal?,
    val readingRows: List<AnnualReportReadingRow>,
    val solarSavingsEur: BigDecimal? = null,
    val solarSavingsEstimated: Boolean = false,
    val solarSavingsRateCtPerKwh: BigDecimal? = null,
    val effectiveUnitPrice: EffectiveUnitPrice? = null,
    val multiYearComparison: AnnualReportMeterComparison? = null,
)

data class AnnualReportMediumShare(
    val medium: UtilityMedium,
    val netCostEur: BigDecimal,
    val sharePercent: Int,
    val priorPeriodDelta: PeriodComparisonDelta? = null,
)

data class AnnualReportData(
    val periodSpec: ReportPeriodSpec,
    val overallRange: DateRange,
    val generatedOn: LocalDate,
    val scope: ReportScope,
    val totalNetCostEur: BigDecimal?,
    val totalPrepaymentsEur: BigDecimal?,
    val totalBalanceEur: BigDecimal?,
    val mediumShares: List<AnnualReportMediumShare>,
    val meterSections: List<AnnualReportMeterSection>,
    val availableYears: List<Int>,
    val suggestedFileName: String,
    val totalSolarSavingsEur: BigDecimal? = null,
    val comparisonSpec: ReportComparisonSpec = ReportComparisonSpec.None,
    val householdComparison: AnnualReportHouseholdComparison? = null,
) {
    val hasDistinctMeterPeriods: Boolean
        get() = meterSections.map { it.effectivePeriodRange }.distinct().size > 1

    val hasMultiYearComparison: Boolean
        get() = householdComparison != null && householdComparison.rows.size >= 2
}
