package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate

enum class PrepaymentTrafficLight {
    /** Projected net cost <= 95% of projected prepayments (or net surplus). */
    CREDIT,

    /** Projected net cost within (95%, 105%] of projected prepayments. */
    ON_TRACK,

    /** Projected net cost > 105% of projected prepayments. */
    DEFICIT,

    /** Fewer than 2 readings / zero measured days in the active billing cycle. */
    INSUFFICIENT_DATA,

    /** No contract/tariff periods configured for the supply point. */
    NO_CONTRACT_DATA,

    /** Contract exists, but tariff rates, gas conversion factors, or period dates are incomplete/invalid. */
    INCOMPLETE_TARIFF_DATA,
}

data class PrepaymentThresholds(
    val creditMaxRatio: BigDecimal = BigDecimal("0.95"),
    val onTrackMaxRatio: BigDecimal = BigDecimal("1.05"),
) {
    init {
        require(creditMaxRatio > BigDecimal.ZERO && onTrackMaxRatio >= creditMaxRatio) {
            "Thresholds must satisfy 0 < creditMaxRatio <= onTrackMaxRatio."
        }
    }
}

/**
 * Annual prepayment projection ("Abschlags-Ampel") for one supply point up to the end of its
 * active billing cycle.
 *
 * Sign convention for [projectedBalanceEur]:
 * - Positive (`> 0`): **Guthaben** (prepayments exceed projected net utility cost).
 * - Negative (`< 0`): **Nachzahlung** (projected net utility cost exceeds prepayments).
 */
data class PrepaymentProjectionResult(
    val status: PrepaymentTrafficLight,
    val costStatus: CostCalculationStatus?,
    val billingCycle: DateRange?,
    val asOfDate: LocalDate,
    val meterType: MeterType,
    val nativeUnit: MeasurementUnit,
    val observedDays: Long,
    val observedConsumptionByRole: Map<RegisterRole, BigDecimal>,
    val observedDailyAverageByRole: Map<RegisterRole, BigDecimal>,
    val projectedConsumptionByRole: Map<RegisterRole, BigDecimal>,
    val projectedGasThermalKwh: BigDecimal?,
    val projectedGrossCostEur: BigDecimal?,
    val projectedFeedInCreditEur: BigDecimal?,
    val projectedBonusCreditEur: BigDecimal?,
    val projectedNetCostEur: BigDecimal?,
    val projectedPrepaymentTotalEur: BigDecimal?,
    val projectedBalanceEur: BigDecimal?,
    val projectedCoverageRatio: BigDecimal?,
    val recommendedMonthlyPrepaymentEur: BigDecimal?,
    val prepaymentRecommendation: PrepaymentRecommendation? = null,
) {
    val isExpectedCredit: Boolean
        get() = (projectedBalanceEur ?: BigDecimal.ZERO) > BigDecimal.ZERO

    val isExpectedDeficit: Boolean
        get() = (projectedBalanceEur ?: BigDecimal.ZERO) < BigDecimal.ZERO
}

object PrepaymentProjectionEngine {

    fun projectBillingCycle(
        meterType: MeterType,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        contracts: List<ContractWithPeriods>,
        asOfDate: LocalDate,
        thresholds: PrepaymentThresholds = PrepaymentThresholds(),
    ): PrepaymentProjectionResult {
        val nativeUnit = meterType.defaultRegisterRoles.first().unit
        if (meterType == MeterType.BALCONY_SOLAR) {
            return buildNonProjectedResult(
                status = PrepaymentTrafficLight.NO_CONTRACT_DATA,
                costStatus = CostCalculationStatus.NO_TARIFF_DATA,
                billingCycle = null,
                asOfDate = asOfDate,
                meterType = meterType,
                nativeUnit = nativeUnit,
                timelinesByRole = timelinesByRole,
                observationWindow = null,
            )
        }
        val (resolvedPeriods, overlaps) = TariffCostCalculator.resolveAndValidatePeriods(contracts)

        if (overlaps.isNotEmpty()) {
            return buildNonProjectedResult(
                status = PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA,
                costStatus = CostCalculationStatus.OVERLAPPING_TARIFF_PERIODS,
                billingCycle = null,
                asOfDate = asOfDate,
                meterType = meterType,
                nativeUnit = nativeUnit,
                timelinesByRole = timelinesByRole,
                observationWindow = null,
            )
        }

        val anchorContract = resolvedPeriods
            .firstOrNull { it.period.covers(asOfDate) }
            ?.contract
            ?: resolvedPeriods.lastOrNull()?.contract
            ?: contracts.firstOrNull { it.contract.isActive }?.contract
            ?: contracts.firstOrNull()?.contract

        if (anchorContract == null || resolvedPeriods.isEmpty()) {
            return buildNonProjectedResult(
                status = PrepaymentTrafficLight.NO_CONTRACT_DATA,
                costStatus = CostCalculationStatus.NO_TARIFF_DATA,
                billingCycle = null,
                asOfDate = asOfDate,
                meterType = meterType,
                nativeUnit = nativeUnit,
                timelinesByRole = timelinesByRole,
                observationWindow = null,
            )
        }

        val billingCycle = BillingCycleResolver.resolveBillingCycle(
            anchorMonth = anchorContract.billingCycleStartMonth,
            anchorDay = anchorContract.billingCycleStartDay,
            asOfDate = asOfDate,
        )

        val observationEnd = if (asOfDate.isBefore(billingCycle.endInclusive)) asOfDate else billingCycle.endInclusive
        val observationWindow = if (observationEnd.isBefore(billingCycle.startInclusive)) {
            DateRange(billingCycle.startInclusive, billingCycle.startInclusive)
        } else {
            DateRange(billingCycle.startInclusive, observationEnd)
        }

        val observedStatsByRole = timelinesByRole.mapValues { (_, timeline) ->
            ConsumptionInterpolator.consumptionForRange(timeline, observationWindow)
        }

        val observedDays = mergeDateRanges(
            observedStatsByRole.values.flatMap { it.coveredRanges },
        ).sumOf { it.dayCount }

        val observedConsumptionByRole = observedStatsByRole.mapValues { (_, stats) -> stats.totalConsumption }
        val observedDailyAverageByRole = observedStatsByRole
            .mapNotNull { (role, stats) -> stats.dailyAverage?.let { role to it } }
            .toMap()

        if (observedDays == 0L) {
            return PrepaymentProjectionResult(
                status = PrepaymentTrafficLight.INSUFFICIENT_DATA,
                costStatus = null,
                billingCycle = billingCycle,
                asOfDate = asOfDate,
                meterType = meterType,
                nativeUnit = nativeUnit,
                observedDays = 0L,
                observedConsumptionByRole = observedConsumptionByRole,
                observedDailyAverageByRole = emptyMap(),
                projectedConsumptionByRole = emptyMap(),
                projectedGasThermalKwh = null,
                projectedGrossCostEur = null,
                projectedFeedInCreditEur = null,
                projectedBonusCreditEur = null,
                projectedNetCostEur = null,
                projectedPrepaymentTotalEur = null,
                projectedBalanceEur = null,
                projectedCoverageRatio = null,
                recommendedMonthlyPrepaymentEur = null,
            )
        }

        // Build projected timelines over the full billing cycle: observed days keep exact
        // interpolated readings; uncovered days (remaining days to cycle end and any leading gap)
        // are projected linearly at each register's observed daily average so future tariff changes
        // inside the billing cycle are priced at the exact scheduled rate.
        val projectedTimelinesByRole = timelinesByRole.mapValues { (role, timeline) ->
            val stats = observedStatsByRole.getValue(role)
            buildProjectedTimeline(
                timeline = timeline,
                observationWindow = observationWindow,
                billingCycle = billingCycle,
                observedStats = stats,
            )
        }

        val projectedConsumptionByRole = projectedTimelinesByRole.mapValues { (_, timeline) ->
            ConsumptionInterpolator.consumptionForRange(timeline, billingCycle).totalConsumption
        }

        val costResult = TariffCostCalculator.calculatePeriodCost(
            range = billingCycle,
            meterType = meterType,
            timelinesByRole = projectedTimelinesByRole,
            contracts = contracts,
            bonusAllocationMode = BonusAllocationMode.ONCE_PER_BILLING_YEAR,
            billingCycleOverride = billingCycle,
        )

        if (costResult.status == CostCalculationStatus.NO_TARIFF_DATA) {
            return PrepaymentProjectionResult(
                status = PrepaymentTrafficLight.NO_CONTRACT_DATA,
                costStatus = costResult.status,
                billingCycle = billingCycle,
                asOfDate = asOfDate,
                meterType = meterType,
                nativeUnit = nativeUnit,
                observedDays = observedDays,
                observedConsumptionByRole = observedConsumptionByRole,
                observedDailyAverageByRole = observedDailyAverageByRole,
                projectedConsumptionByRole = projectedConsumptionByRole,
                projectedGasThermalKwh = null,
                projectedGrossCostEur = null,
                projectedFeedInCreditEur = null,
                projectedBonusCreditEur = null,
                projectedNetCostEur = null,
                projectedPrepaymentTotalEur = null,
                projectedBalanceEur = null,
                projectedCoverageRatio = null,
                recommendedMonthlyPrepaymentEur = null,
            )
        }

        val projectedNetCost = costResult.netCostEur
        if (
            projectedNetCost == null ||
            costResult.status == CostCalculationStatus.MISSING_GAS_CONVERSION_FACTORS ||
            costResult.status == CostCalculationStatus.MISSING_TARIFF_RATE ||
            costResult.status == CostCalculationStatus.OVERLAPPING_TARIFF_PERIODS
        ) {
            return PrepaymentProjectionResult(
                status = PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA,
                costStatus = costResult.status,
                billingCycle = billingCycle,
                asOfDate = asOfDate,
                meterType = meterType,
                nativeUnit = nativeUnit,
                observedDays = observedDays,
                observedConsumptionByRole = observedConsumptionByRole,
                observedDailyAverageByRole = observedDailyAverageByRole,
                projectedConsumptionByRole = projectedConsumptionByRole,
                projectedGasThermalKwh = costResult.gasThermalKwh,
                projectedGrossCostEur = null,
                projectedFeedInCreditEur = null,
                projectedBonusCreditEur = null,
                projectedNetCostEur = null,
                projectedPrepaymentTotalEur = null,
                projectedBalanceEur = null,
                projectedCoverageRatio = null,
                recommendedMonthlyPrepaymentEur = null,
            )
        }

        val prepaymentTotalExact = computeProjectedPrepaymentsExact(
            billingCycle = billingCycle,
            sortedPeriods = resolvedPeriods,
        )
        val prepaymentTotalEur = prepaymentTotalExact.roundCurrency()
        val projectedBalanceEur = prepaymentTotalEur.subtract(projectedNetCost).roundCurrency()

        val coverageRatio = if (prepaymentTotalExact > BigDecimal.ZERO) {
            projectedNetCost
                .divide(
                    prepaymentTotalExact,
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
                .roundRatio()
        } else {
            null
        }

        val trafficLight = classifyTrafficLight(
            projectedNetCostEur = projectedNetCost,
            projectedPrepaymentExact = prepaymentTotalExact,
            coverageRatio = coverageRatio,
            thresholds = thresholds,
        )

        val recommendedMonthly = if (projectedNetCost <= BigDecimal.ZERO) {
            BigDecimal.ZERO.roundCurrency()
        } else {
            projectedNetCost
                .divide(
                    BigDecimal.valueOf(anchorContract.prepaymentMonthsPerYear.toLong()),
                    DomainMathConfig.CURRENCY_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
        }

        val prepaymentRecommendation = PrepaymentRecommendationCalculator.calculate(
            status = trafficLight,
            billingCycle = billingCycle,
            asOfDate = asOfDate,
            anchorContract = anchorContract,
            sortedPeriods = resolvedPeriods,
            projectedNetCostEur = projectedNetCost,
        )

        return PrepaymentProjectionResult(
            status = trafficLight,
            costStatus = costResult.status,
            billingCycle = billingCycle,
            asOfDate = asOfDate,
            meterType = meterType,
            nativeUnit = nativeUnit,
            observedDays = observedDays,
            observedConsumptionByRole = observedConsumptionByRole,
            observedDailyAverageByRole = observedDailyAverageByRole,
            projectedConsumptionByRole = projectedConsumptionByRole,
            projectedGasThermalKwh = costResult.gasThermalKwh,
            projectedGrossCostEur = costResult.grossCostEur,
            projectedFeedInCreditEur = costResult.feedInCreditEur,
            projectedBonusCreditEur = costResult.bonusCreditEur,
            projectedNetCostEur = projectedNetCost,
            projectedPrepaymentTotalEur = prepaymentTotalEur,
            projectedBalanceEur = projectedBalanceEur,
            projectedCoverageRatio = coverageRatio,
            recommendedMonthlyPrepaymentEur = recommendedMonthly,
            prepaymentRecommendation = prepaymentRecommendation,
        )
    }

    private fun buildProjectedTimeline(
        timeline: ConsumptionTimeline,
        observationWindow: DateRange,
        billingCycle: DateRange,
        observedStats: RangeConsumption,
    ): ConsumptionTimeline {
        val clippedObservedIntervals = mutableListOf<ConsumptionInterval>()

        for (interval in timeline.intervals) {
            if (interval.isSameDayDelta) {
                if (observationWindow.contains(interval.startDate)) {
                    clippedObservedIntervals.add(interval)
                }
            } else {
                val overlap = interval.coveredDateRange.intersect(observationWindow) ?: continue
                val overlapDelta = if (overlap.dayCount == interval.totalDays) {
                    interval.exactDelta
                } else {
                    interval.exactDelta
                        .multiply(BigDecimal.valueOf(overlap.dayCount))
                        .divide(
                            BigDecimal.valueOf(interval.totalDays),
                            DomainMathConfig.INTERMEDIATE_SCALE,
                            DomainMathConfig.ROUNDING_MODE,
                        )
                }
                clippedObservedIntervals.add(
                    ConsumptionInterval(
                        registerId = interval.registerId,
                        startDate = overlap.startInclusive,
                        endDateExclusive = overlap.endInclusive.plusDays(1),
                        totalDays = overlap.dayCount,
                        exactDelta = overlapDelta,
                        wasRollover = interval.wasRollover,
                        isSameDayDelta = false,
                    ),
                )
            }
        }

        val dailyRate = observedStats.exactDailyAverage
        if (dailyRate != null) {
            val uncoveredGaps = subtractDateRanges(billingCycle, observedStats.coveredRanges)
            for (gap in uncoveredGaps) {
                val projectedDelta = dailyRate.multiply(BigDecimal.valueOf(gap.dayCount))
                clippedObservedIntervals.add(
                    ConsumptionInterval(
                        registerId = 0L,
                        startDate = gap.startInclusive,
                        endDateExclusive = gap.endInclusive.plusDays(1),
                        totalDays = gap.dayCount,
                        exactDelta = projectedDelta,
                        wasRollover = false,
                        isSameDayDelta = false,
                    ),
                )
            }
        }

        return ConsumptionTimeline(
            unit = timeline.unit,
            intervals = clippedObservedIntervals.sortedBy { it.startDate },
        )
    }

    private fun computeProjectedPrepaymentsExact(
        billingCycle: DateRange,
        sortedPeriods: List<ResolvedTariffPeriod>,
    ): BigDecimal {
        val slices = TariffCostCalculator.partitionRangeByPeriods(billingCycle, sortedPeriods)
        var total = BigDecimal.ZERO
        for ((sliceRange, resolved) in slices) {
            val monthFraction = calendarMonthFraction(sliceRange)
            val annualScheduleScale = BigDecimal
                .valueOf(resolved.contract.prepaymentMonthsPerYear.toLong())
                .divide(
                    DomainMathConfig.TWELVE,
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
            val slicePrepayment = resolved.period.monthlyPrepaymentEur
                .multiply(monthFraction)
                .multiply(annualScheduleScale)
            total = total.add(slicePrepayment)
        }
        return total
    }

    private fun classifyTrafficLight(
        projectedNetCostEur: BigDecimal,
        projectedPrepaymentExact: BigDecimal,
        coverageRatio: BigDecimal?,
        thresholds: PrepaymentThresholds,
    ): PrepaymentTrafficLight {
        if (projectedNetCostEur <= BigDecimal.ZERO) {
            return PrepaymentTrafficLight.CREDIT
        }
        if (projectedPrepaymentExact <= BigDecimal.ZERO || coverageRatio == null) {
            return PrepaymentTrafficLight.DEFICIT
        }
        return when {
            coverageRatio <= thresholds.creditMaxRatio -> PrepaymentTrafficLight.CREDIT
            coverageRatio <= thresholds.onTrackMaxRatio -> PrepaymentTrafficLight.ON_TRACK
            else -> PrepaymentTrafficLight.DEFICIT
        }
    }

    private fun buildNonProjectedResult(
        status: PrepaymentTrafficLight,
        costStatus: CostCalculationStatus?,
        billingCycle: DateRange?,
        asOfDate: LocalDate,
        meterType: MeterType,
        nativeUnit: MeasurementUnit,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        observationWindow: DateRange?,
    ): PrepaymentProjectionResult {
        val observedConsumption = mutableMapOf<RegisterRole, BigDecimal>()
        val observedDailyAvg = mutableMapOf<RegisterRole, BigDecimal>()
        var observedDays = 0L

        for ((role, timeline) in timelinesByRole) {
            val first = timeline.firstCoveredDate ?: continue
            val last = timeline.lastCoveredDate ?: continue
            val range = observationWindow ?: DateRange(first, last)
            val stats = ConsumptionInterpolator.consumptionForRange(timeline, range)
            observedConsumption[role] = stats.totalConsumption
            stats.dailyAverage?.let { observedDailyAvg[role] = it }
            observedDays = maxOf(observedDays, stats.coveredDays)
        }

        return PrepaymentProjectionResult(
            status = status,
            costStatus = costStatus,
            billingCycle = billingCycle,
            asOfDate = asOfDate,
            meterType = meterType,
            nativeUnit = nativeUnit,
            observedDays = observedDays,
            observedConsumptionByRole = observedConsumption,
            observedDailyAverageByRole = observedDailyAvg,
            projectedConsumptionByRole = emptyMap(),
            projectedGasThermalKwh = null,
            projectedGrossCostEur = null,
            projectedFeedInCreditEur = null,
            projectedBonusCreditEur = null,
            projectedNetCostEur = null,
            projectedPrepaymentTotalEur = null,
            projectedBalanceEur = null,
            projectedCoverageRatio = null,
            recommendedMonthlyPrepaymentEur = null,
        )
    }
}
