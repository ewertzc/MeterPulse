package com.meterpulse.app.domain.analytics

import com.meterpulse.app.domain.math.CostCalculationStatus
import com.meterpulse.app.domain.math.DateRange
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.math.YearQuarter
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

enum class AnalyticsGranularity(val labelDe: String) {
    MONTHLY("Monat"),
    QUARTERLY("Quartal"),
    YEARLY("Jahr"),
}

enum class AnalyticsMetric(val labelDe: String) {
    CONSUMPTION("Verbrauch"),
    COST("Kosten"),
}

sealed interface AnalyticsScope {
    data class SupplyPoint(val supplyPointId: Long) : AnalyticsScope
    data object AllTotalCosts : AnalyticsScope
}

sealed interface AnalyticsBucketKey {
    data class Month(val yearMonth: YearMonth) : AnalyticsBucketKey
    data class Quarter(val yearQuarter: YearQuarter) : AnalyticsBucketKey
    data class Year(val year: Int) : AnalyticsBucketKey
}

data class AnalyticsFilterOption(
    val scope: AnalyticsScope,
    val label: String,
    val medium: UtilityMedium?,
    val meterType: MeterType?,
    val primaryMeterId: Long?,
)

data class BucketCostBreakdown(
    val energyCostEur: BigDecimal,
    val baseCostEur: BigDecimal,
    val bonusCreditEur: BigDecimal,
    val feedInCreditEur: BigDecimal,
    val grossCostEur: BigDecimal,
    val netCostEur: BigDecimal,
    val htCostEur: BigDecimal? = null,
    val ntCostEur: BigDecimal? = null,
    val freshWaterCostEur: BigDecimal? = null,
    val wastewaterCostEur: BigDecimal? = null,
)

data class AnalyticsBucketPoint(
    val index: Int,
    val key: AnalyticsBucketKey,
    val dateRange: DateRange,
    val primaryValue: BigDecimal?,
    val secondaryValue: BigDecimal? = null,
    val priorYearValue: BigDecimal? = null,
    val dailyAverage: BigDecimal? = null,
    val htValue: BigDecimal? = null,
    val ntValue: BigDecimal? = null,
    val coveredDays: Long,
    val totalPeriodDays: Long,
    val costBreakdown: BucketCostBreakdown? = null,
    val costStatus: CostCalculationStatus? = null,
) {
    val hasMeasuredData: Boolean
        get() = coveredDays > 0L && primaryValue != null

    val isPartialPeriod: Boolean
        get() = coveredDays in 1L until totalPeriodDays
}

data class AnalyticsKpiSummary(
    val totalValue: BigDecimal,
    val secondaryTotalValue: BigDecimal? = null,
    val averagePerBucket: BigDecimal?,
    val measuredBucketCount: Int,
    val dailyAverage: BigDecimal?,
    val totalCoveredDays: Long,
    val minBucket: AnalyticsBucketPoint?,
    val maxBucket: AnalyticsBucketPoint?,
    val htTotalValue: BigDecimal? = null,
    val ntTotalValue: BigDecimal? = null,
    val priorYearComparableTotal: BigDecimal? = null,
    val currentComparableTotal: BigDecimal? = null,
    val priorYearDeltaPercent: BigDecimal? = null,
    val priorYearComparableBuckets: Int = 0,
    val projectedAnnualValue: BigDecimal? = null,
    val projectedAnnualSecondaryValue: BigDecimal? = null,
    val prepaymentStatus: PrepaymentTrafficLight? = null,
    val projectedBalanceEur: BigDecimal? = null,
)

data class PvBalanceBucket(
    val index: Int,
    val key: AnalyticsBucketKey,
    val dateRange: DateRange,
    val gridImportKwh: BigDecimal,
    val pvFeedInKwh: BigDecimal,
    val netGridKwh: BigDecimal,
    val importCostEur: BigDecimal?,
    val baseCostEur: BigDecimal?,
    val feedInCreditEur: BigDecimal?,
    val netCostEur: BigDecimal?,
    val coveredDays: Long,
) {
    val hasMeasuredData: Boolean
        get() = coveredDays > 0L
}

data class PvBalanceSummary(
    val isBidirectional: Boolean,
    val buckets: List<PvBalanceBucket>,
    val totalGridImportKwh: BigDecimal,
    val totalPvFeedInKwh: BigDecimal,
    val netGridBalanceKwh: BigDecimal,
    val totalImportCostEur: BigDecimal?,
    val totalBaseCostEur: BigDecimal?,
    val totalFeedInCreditEur: BigDecimal?,
    val totalNetCostEur: BigDecimal?,
    val hasCostData: Boolean,
)

sealed interface AnalyticsTimelineEvent {
    val date: LocalDate
    val title: String
    val detail: String

    data class ReadingNote(
        override val date: LocalDate,
        val meterName: String,
        val registerLabel: String,
        val readingValue: BigDecimal,
        val unit: MeasurementUnit,
        val note: String,
    ) : AnalyticsTimelineEvent {
        override val title: String = "Notiz · $meterName"
        override val detail: String = note
    }

    data class MeterReplacementEvent(
        override val date: LocalDate,
        val oldMeterName: String,
        val newMeterName: String,
        val note: String?,
    ) : AnalyticsTimelineEvent {
        override val title: String = "Zählerwechsel"
        override val detail: String = buildString {
            append("$oldMeterName → $newMeterName")
            if (!note.isNullOrBlank()) {
                append(" · ")
                append(note)
            }
        }
    }

    data class TariffChangeEvent(
        override val date: LocalDate,
        val supplyPointName: String,
        val providerName: String,
        val tariffName: String,
    ) : AnalyticsTimelineEvent {
        override val title: String = "Tarifstart · $providerName"
        override val detail: String = "$supplyPointName ($tariffName)"
    }
}

enum class AnalyticsEmptyState {
    NO_METERS,
    INSUFFICIENT_READINGS,
    NO_CONTRACTS_FOR_COSTS,
    INCOMPLETE_TARIFF,
}

data class AnalyticsSnapshot(
    val filterOptions: List<AnalyticsFilterOption>,
    val selectedScope: AnalyticsScope,
    val selectedMeterId: Long?,
    val selectedSupplyPointName: String?,
    val selectedMedium: UtilityMedium?,
    val selectedMeterType: MeterType?,
    val granularity: AnalyticsGranularity,
    val requestedMetric: AnalyticsMetric,
    val effectiveMetric: AnalyticsMetric,
    val isCostOnlyScope: Boolean,
    val primaryUnit: MeasurementUnit?,
    val secondaryUnit: MeasurementUnit?,
    val usesCurrencyPrimary: Boolean,
    val isDualTariffSplit: Boolean,
    val windowRange: DateRange?,
    val buckets: List<AnalyticsBucketPoint>,
    val kpis: AnalyticsKpiSummary?,
    val pvBalance: PvBalanceSummary?,
    val events: List<AnalyticsTimelineEvent>,
    val hasPriorYearData: Boolean,
    val includedSupplyPointsInTotalCosts: Int,
    val missingContractSupplyPointNames: List<String>,
    val emptyState: AnalyticsEmptyState?,
    val asOfDate: LocalDate,
) {
    val hasChartData: Boolean
        get() = emptyState == null && buckets.any { it.hasMeasuredData }
}
