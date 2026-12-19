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
)

data class AnnualReportMediumShare(
    val medium: UtilityMedium,
    val netCostEur: BigDecimal,
    val sharePercent: Int,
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
) {
    val hasDistinctMeterPeriods: Boolean
        get() = meterSections.map { it.effectivePeriodRange }.distinct().size > 1
}
