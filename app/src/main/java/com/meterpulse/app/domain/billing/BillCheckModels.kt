package com.meterpulse.app.domain.billing

import com.meterpulse.app.domain.math.CostCalculationStatus
import com.meterpulse.app.domain.math.DateRange
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import java.math.BigDecimal

/**
 * Overall traffic-light verdict for a utility bill check ("Stimmt meine Jahresrechnung?").
 */
enum class BillCheckVerdict {
    MATCH,
    MINOR_DEVIATION,
    CHECK_REQUIRED,
    INSUFFICIENT_DATA,
}

/**
 * Per-metric comparison severity used to aggregate [BillCheckVerdict].
 */
enum class BillCheckDimensionVerdict {
    MATCH,
    MINOR_DEVIATION,
    CHECK_REQUIRED,
}

enum class DeviationDirection {
    HIGHER_ON_BILL,
    LOWER_ON_BILL,
}

enum class BillCheckFindingSeverity {
    INFO,
    WARNING,
    CRITICAL,
}

enum class BillCheckPeriodPresetKind {
    LAST_COMPLETED_CYCLE,
    CURRENT_CYCLE,
    CONTRACT_DURATION,
}

data class BillCheckPeriodPreset(
    val kind: BillCheckPeriodPresetKind,
    val range: DateRange,
)

data class BillCheckPeriodSelection(
    val defaultRange: DateRange,
    val defaultPresetKind: BillCheckPeriodPresetKind,
    val presets: List<BillCheckPeriodPreset>,
)

/**
 * User-supplied (or OCR-prefilled) billed values to verify against MeterPulse's recorded readings
 * and contract tariffs. At least one billed figure must be provided.
 */
data class BillCheckInput(
    val contractId: Long,
    val supplyPointId: Long,
    val range: DateRange,
    val billedConsumptionTotal: BigDecimal? = null,
    val billedConsumptionUnit: MeasurementUnit? = null,
    val billedConsumptionHtKwh: BigDecimal? = null,
    val billedConsumptionNtKwh: BigDecimal? = null,
    val billedGrossCostEur: BigDecimal? = null,
    val billedPrepaymentsEur: BigDecimal? = null,
) {
    val hasAnyBilledValue: Boolean
        get() = billedConsumptionTotal != null ||
            billedConsumptionHtKwh != null ||
            billedConsumptionNtKwh != null ||
            billedGrossCostEur != null ||
            billedPrepaymentsEur != null
}

/**
 * Deterministic comparison of a single metric (`delta = billed - expected`).
 */
data class BillMetricComparison(
    val expected: BigDecimal? = null,
    val billed: BigDecimal? = null,
    val delta: BigDecimal? = null,
    val deltaPercent: BigDecimal? = null,
    val verdict: BillCheckDimensionVerdict? = null,
)

/**
 * Detailed expected-cost breakdown computed from MeterPulse readings & contract tariff periods.
 */
data class BillCheckCostBreakdown(
    val energyCostEur: BigDecimal?,
    val htCostEur: BigDecimal?,
    val ntCostEur: BigDecimal?,
    val freshWaterCostEur: BigDecimal?,
    val wastewaterCostEur: BigDecimal?,
    val baseCostEur: BigDecimal?,
    val bonusCreditEur: BigDecimal?,
    val feedInCreditEur: BigDecimal?,
    val grossSupplyCostEur: BigDecimal?,
    val netCostEur: BigDecimal?,
    val gasRawM3: BigDecimal?,
    val gasThermalKwh: BigDecimal?,
    val gasZFactor: BigDecimal?,
    val gasCalorificValueHs: BigDecimal?,
    val costStatus: CostCalculationStatus,
    val coveredTariffDays: Long,
    val uncoveredTariffDays: Long,
)

/**
 * Structured, UI-string-free cause & diagnostic findings emitted by [EvaluateUtilityBillUseCase].
 */
sealed interface BillCheckFinding {
    val severity: BillCheckFindingSeverity

    data class ConsumptionDeviation(
        val delta: BigDecimal,
        val deltaPercent: BigDecimal?,
        val unit: MeasurementUnit,
        val direction: DeviationDirection,
        override val severity: BillCheckFindingSeverity,
    ) : BillCheckFinding

    data class HtNtRegisterDeviation(
        val htExpectedKwh: BigDecimal,
        val htBilledKwh: BigDecimal?,
        val htDeltaKwh: BigDecimal?,
        val ntExpectedKwh: BigDecimal,
        val ntBilledKwh: BigDecimal?,
        val ntDeltaKwh: BigDecimal?,
        val totalMatchedDespiteSplit: Boolean,
        override val severity: BillCheckFindingSeverity,
    ) : BillCheckFinding

    data class TariffOrPriceDeviation(
        val costDeltaEur: BigDecimal,
        val costDeltaPercent: BigDecimal?,
        val consumptionMatched: Boolean,
        val direction: DeviationDirection,
        override val severity: BillCheckFindingSeverity,
    ) : BillCheckFinding

    data class PrepaymentDeviation(
        val deltaEur: BigDecimal,
        val expectedPrepaymentsEur: BigDecimal,
        val billedPrepaymentsEur: BigDecimal,
        val direction: DeviationDirection,
        override val severity: BillCheckFindingSeverity,
    ) : BillCheckFinding

    data class NoReadingsInPeriod(
        val totalDays: Long,
        override val severity: BillCheckFindingSeverity = BillCheckFindingSeverity.WARNING,
    ) : BillCheckFinding

    data class PartialReadingCoverage(
        val coveredDays: Long,
        val totalDays: Long,
        override val severity: BillCheckFindingSeverity,
    ) : BillCheckFinding

    data class BoundaryInterpolated(
        val coveredDays: Long,
        val totalDays: Long,
        override val severity: BillCheckFindingSeverity = BillCheckFindingSeverity.INFO,
    ) : BillCheckFinding

    data class IncompleteTariffCoverage(
        val costStatus: CostCalculationStatus,
        val uncoveredTariffDays: Long,
        val totalDays: Long,
        override val severity: BillCheckFindingSeverity = BillCheckFindingSeverity.WARNING,
    ) : BillCheckFinding
}

/**
 * Complete deterministic result of evaluating a utility bill against MeterPulse's local ledger.
 */
data class BillCheckResult(
    val contractId: Long,
    val supplyPointId: Long,
    val meterType: MeterType,
    val range: DateRange,
    val totalDays: Long,
    val coveredDays: Long,
    val isInterpolated: Boolean,
    val verdict: BillCheckVerdict,
    val consumptionUnit: MeasurementUnit,
    val consumption: BillMetricComparison,
    val htConsumption: BillMetricComparison? = null,
    val ntConsumption: BillMetricComparison? = null,
    val expectedGasRawM3: BigDecimal? = null,
    val expectedGasThermalKwh: BigDecimal? = null,
    val grossCost: BillMetricComparison,
    val prepayments: BillMetricComparison,
    val balance: BillMetricComparison,
    val breakdown: BillCheckCostBreakdown,
    val findings: List<BillCheckFinding>,
    val isExcludedBalconySolar: Boolean = false,
)
