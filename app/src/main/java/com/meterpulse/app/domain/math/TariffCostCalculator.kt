package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

enum class CostCalculationStatus {
    COMPLETE,
    NO_TARIFF_DATA,
    PARTIAL_TARIFF_COVERAGE,
    MISSING_GAS_CONVERSION_FACTORS,
    MISSING_TARIFF_RATE,
    OVERLAPPING_TARIFF_PERIODS,
}

/**
 * Controls how [TariffPeriod.annualBonusEur] is applied in a cost calculation.
 *
 * - [NONE]: Do not subtract annual bonuses (recommended for short monthly/quarterly breakdowns).
 * - [ONCE_PER_BILLING_YEAR]: Credits `annualBonusEur` at most ONCE per billing year, even if
 *   multiple [TariffPeriod]s exist inside the same billing year (prevents double-counting on
 *   mid-year price adjustments or provider switches).
 */
enum class BonusAllocationMode {
    NONE,
    ONCE_PER_BILLING_YEAR,
}

data class ResolvedTariffPeriod(
    val contract: Contract,
    val period: TariffPeriod,
)

data class TariffOverlapIssue(
    val firstPeriodId: Long,
    val secondPeriodId: Long,
    val overlapStart: LocalDate,
)

data class TariffSliceBreakdown(
    val range: DateRange,
    val contractId: Long,
    val tariffPeriodId: Long,
    val rawConsumptionByRole: Map<RegisterRole, BigDecimal>,
    val gasThermalKwh: BigDecimal?,
    val energyCostEur: BigDecimal?,
    val htCostEur: BigDecimal?,
    val ntCostEur: BigDecimal?,
    val freshWaterCostEur: BigDecimal?,
    val wastewaterCostEur: BigDecimal?,
    val baseCostEur: BigDecimal,
    val feedInCreditEur: BigDecimal,
)

/**
 * Typed result of a tariff cost calculation over a [DateRange].
 *
 * Raw consumption fields ([rawConsumptionByRole], [totalRawConsumption], [dailyAverageRaw]) are
 * always populated in the meter's native unit (`kWh` or `m³`) — even when no contract/tariff is
 * configured or Gas `z`/`H_s` factors are missing. Monetary totals are `null` whenever complete
 * pricing cannot be computed.
 */
data class PeriodCostResult(
    val range: DateRange,
    val meterType: MeterType,
    val nativeUnit: MeasurementUnit,
    val status: CostCalculationStatus,
    val rawConsumptionByRole: Map<RegisterRole, BigDecimal>,
    val totalRawConsumption: BigDecimal,
    val coveredConsumptionDays: Long,
    val dailyAverageRaw: BigDecimal?,
    val gasThermalKwh: BigDecimal?,
    val energyCostEur: BigDecimal?,
    val htCostEur: BigDecimal?,
    val ntCostEur: BigDecimal?,
    val freshWaterCostEur: BigDecimal?,
    val wastewaterCostEur: BigDecimal?,
    val baseCostEur: BigDecimal?,
    val bonusCreditEur: BigDecimal?,
    val feedInCreditEur: BigDecimal?,
    val grossCostEur: BigDecimal?,
    val netCostEur: BigDecimal?,
    val coveredTariffDays: Long,
    val uncoveredTariffDays: Long,
    val slices: List<TariffSliceBreakdown> = emptyList(),
    val overlapIssues: List<TariffOverlapIssue> = emptyList(),
) {
    val hasCosts: Boolean
        get() = netCostEur != null
}

object BillingCycleResolver {
    /**
     * Resolves the inclusive annual billing cycle `[cycleStart, cycleEnd]` containing [asOfDate]
     * from a contract's recurring `(anchorMonth, anchorDay)` billing date (Abrechnungsstichtag).
     * Clamps day-of-month safely (e.g., Feb 29 -> Feb 28 in non-leap years).
     */
    fun resolveBillingCycle(
        anchorMonth: Int,
        anchorDay: Int,
        asOfDate: LocalDate,
    ): DateRange {
        val candidateThisYear = safeDate(asOfDate.year, anchorMonth, anchorDay)
        val cycleStart = if (!asOfDate.isBefore(candidateThisYear)) {
            candidateThisYear
        } else {
            safeDate(asOfDate.year - 1, anchorMonth, anchorDay)
        }
        val nextCycleStart = safeDate(cycleStart.year + 1, anchorMonth, anchorDay)
        return DateRange(cycleStart, nextCycleStart.minusDays(1))
    }

    private fun safeDate(year: Int, month: Int, day: Int): LocalDate {
        val ym = YearMonth.of(year, month)
        return ym.atDay(day.coerceAtMost(ym.lengthOfMonth()))
    }
}

object TariffCostCalculator {

    /**
     * Flattens and sorts all [TariffPeriod]s across all [contracts] of a supply point,
     * detecting any overlapping validity windows (including across provider switches).
     */
    fun resolveAndValidatePeriods(
        contracts: List<ContractWithPeriods>,
    ): Pair<List<ResolvedTariffPeriod>, List<TariffOverlapIssue>> {
        val sorted = contracts
            .flatMap { cwp -> cwp.tariffPeriods.map { ResolvedTariffPeriod(cwp.contract, it) } }
            .sortedWith(compareBy<ResolvedTariffPeriod>({ it.period.validFrom }, { it.period.id }))

        val overlaps = mutableListOf<TariffOverlapIssue>()
        for (index in 1 until sorted.size) {
            val prev = sorted[index - 1].period
            val curr = sorted[index].period
            val overlapsWithPrev = prev.validUntil == null || !curr.validFrom.isAfter(prev.validUntil)
            if (overlapsWithPrev) {
                overlaps.add(
                    TariffOverlapIssue(
                        firstPeriodId = prev.id,
                        secondPeriodId = curr.id,
                        overlapStart = curr.validFrom,
                    ),
                )
            }
        }
        return sorted to overlaps
    }

    /**
     * Calculates consumption and tariff costs over [range] across all [contracts] of a supply point.
     *
     * Rules enforced:
     * 1. Provider-switch continuity: resolves all [contracts] / [TariffPeriod]s for the supply point.
     * 2. Bonus deduplication: in [BonusAllocationMode.ONCE_PER_BILLING_YEAR], `annualBonusEur` is
     *    credited at most once per billing year even if multiple [TariffPeriod]s fall inside that year.
     * 3. Graceful no-contract / missing-factor behavior: never throws on missing contracts, rates, or
     *    Gas `z`/`H_s`; always returns exact raw consumption in native unit plus typed [CostCalculationStatus].
     * 4. `WATER_GARDEN` always excludes wastewater (`excludeWastewater = true` by default/enforcement).
     */
    fun calculatePeriodCost(
        range: DateRange,
        meterType: MeterType,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        contracts: List<ContractWithPeriods>,
        bonusAllocationMode: BonusAllocationMode = BonusAllocationMode.NONE,
        billingCycleOverride: DateRange? = null,
    ): PeriodCostResult {
        val nativeUnit = nativeUnitFor(meterType)
        val rawStatsByRole = timelinesByRole.mapValues { (_, timeline) ->
            ConsumptionInterpolator.consumptionForRange(timeline, range)
        }
        val rawConsumptionByRole = rawStatsByRole.mapValues { (_, stats) -> stats.totalConsumption }
        val totalRawExact = computePrimaryRawTotalExact(meterType, rawStatsByRole)
        val totalRawConsumption = totalRawExact.roundReading()

        val mergedConsumptionRanges = mergeDateRanges(
            rawStatsByRole.values.flatMap { it.coveredRanges },
        )
        val coveredConsumptionDays = mergedConsumptionRanges.sumOf { it.dayCount }
        val dailyAverageRaw = if (coveredConsumptionDays > 0L) {
            totalRawExact
                .divide(
                    BigDecimal.valueOf(coveredConsumptionDays),
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
                .roundReading()
        } else {
            null
        }

        if (meterType == MeterType.BALCONY_SOLAR) {
            return buildNoCostResult(
                range = range,
                meterType = meterType,
                nativeUnit = nativeUnit,
                status = CostCalculationStatus.NO_TARIFF_DATA,
                rawConsumptionByRole = rawConsumptionByRole,
                totalRawConsumption = totalRawConsumption,
                coveredConsumptionDays = coveredConsumptionDays,
                dailyAverageRaw = dailyAverageRaw,
                coveredTariffDays = 0L,
                uncoveredTariffDays = range.dayCount,
            )
        }

        val (resolvedPeriods, overlaps) = resolveAndValidatePeriods(contracts)
        if (overlaps.isNotEmpty()) {
            return buildNoCostResult(
                range = range,
                meterType = meterType,
                nativeUnit = nativeUnit,
                status = CostCalculationStatus.OVERLAPPING_TARIFF_PERIODS,
                rawConsumptionByRole = rawConsumptionByRole,
                totalRawConsumption = totalRawConsumption,
                coveredConsumptionDays = coveredConsumptionDays,
                dailyAverageRaw = dailyAverageRaw,
                coveredTariffDays = 0L,
                uncoveredTariffDays = range.dayCount,
                overlapIssues = overlaps,
            )
        }

        val coveredSlices = partitionRangeByPeriods(range, resolvedPeriods)
        if (coveredSlices.isEmpty()) {
            return buildNoCostResult(
                range = range,
                meterType = meterType,
                nativeUnit = nativeUnit,
                status = CostCalculationStatus.NO_TARIFF_DATA,
                rawConsumptionByRole = rawConsumptionByRole,
                totalRawConsumption = totalRawConsumption,
                coveredConsumptionDays = coveredConsumptionDays,
                dailyAverageRaw = dailyAverageRaw,
                coveredTariffDays = 0L,
                uncoveredTariffDays = range.dayCount,
            )
        }

        val coveredTariffDays = coveredSlices.sumOf { it.first.dayCount }
        val uncoveredTariffDays = range.dayCount - coveredTariffDays

        var gasThermalKwhExact = BigDecimal.ZERO
        var energyCostExact = BigDecimal.ZERO
        var htCostExact = BigDecimal.ZERO
        var ntCostExact = BigDecimal.ZERO
        var freshWaterCostExact = BigDecimal.ZERO
        var wastewaterCostExact = BigDecimal.ZERO
        var baseCostExact = BigDecimal.ZERO
        var feedInCreditExact = BigDecimal.ZERO

        var hasGasConversion = false
        var missingGasFactors = false
        var missingTariffRate = false

        val sliceBreakdowns = mutableListOf<TariffSliceBreakdown>()

        for ((sliceRange, resolved) in coveredSlices) {
            val period = resolved.period
            val sliceStats = timelinesByRole.mapValues { (_, timeline) ->
                ConsumptionInterpolator.consumptionForRange(timeline, sliceRange)
            }
            val sliceRawRounded = sliceStats.mapValues { (_, s) -> s.totalConsumption }

            val monthFraction = calendarMonthFraction(sliceRange)
            val sliceBaseCost = period.basePriceEurPerMonth.multiply(monthFraction)
            baseCostExact = baseCostExact.add(sliceBaseCost)

            var sliceGasKwh: BigDecimal? = null
            var sliceEnergyCost: BigDecimal? = null
            var sliceHtCost: BigDecimal? = null
            var sliceNtCost: BigDecimal? = null
            var sliceFreshWaterCost: BigDecimal? = null
            var sliceWastewaterCost: BigDecimal? = null
            var sliceFeedInCredit = BigDecimal.ZERO

            when (meterType) {
                MeterType.ELECTRICITY_SINGLE,
                MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
                -> {
                    val importExact = exactForRoles(
                        sliceStats,
                        RegisterRole.SINGLE_TARIFF,
                        RegisterRole.GRID_IMPORT,
                    )
                    val workRateCt = period.workPriceCtPerKwh
                    if (workRateCt != null) {
                        val importCost = importExact.multiply(workRateCt.ctToEurExact())
                        sliceEnergyCost = importCost.roundCurrency()
                        energyCostExact = energyCostExact.add(importCost)
                    } else if (importExact > BigDecimal.ZERO || meterType == MeterType.ELECTRICITY_SINGLE) {
                        missingTariffRate = true
                    }

                    val feedInExact = exactForRoles(sliceStats, RegisterRole.PV_FEED_IN)
                    if (feedInExact > BigDecimal.ZERO) {
                        val feedInCt = period.feedInTariffCtPerKwh
                        if (feedInCt != null) {
                            sliceFeedInCredit = feedInExact.multiply(feedInCt.ctToEurExact())
                            feedInCreditExact = feedInCreditExact.add(sliceFeedInCredit)
                        } else {
                            missingTariffRate = true
                        }
                    }
                }

                MeterType.PV_FEED_IN_ONLY -> {
                    val feedInExact = exactForRoles(sliceStats, RegisterRole.PV_FEED_IN)
                    val feedInCt = period.feedInTariffCtPerKwh
                    if (feedInCt != null) {
                        sliceFeedInCredit = feedInExact.multiply(feedInCt.ctToEurExact())
                        feedInCreditExact = feedInCreditExact.add(sliceFeedInCredit)
                        sliceEnergyCost = BigDecimal.ZERO.roundCurrency()
                    } else if (feedInExact > BigDecimal.ZERO) {
                        missingTariffRate = true
                    }
                }

                MeterType.BALCONY_SOLAR -> Unit

                MeterType.ELECTRICITY_DUAL_HT_NT -> {
                    val htExact = exactForRoles(sliceStats, RegisterRole.HIGH_TARIFF_HT)
                    val ntExact = exactForRoles(sliceStats, RegisterRole.LOW_TARIFF_NT)
                    val htRateCt = period.workPriceHtCtPerKwh
                    val ntRateCt = period.workPriceNtCtPerKwh

                    if (htRateCt != null) {
                        val htCost = htExact.multiply(htRateCt.ctToEurExact())
                        sliceHtCost = htCost.roundCurrency()
                        htCostExact = htCostExact.add(htCost)
                    } else if (htExact > BigDecimal.ZERO) {
                        missingTariffRate = true
                    }

                    if (ntRateCt != null) {
                        val ntCost = ntExact.multiply(ntRateCt.ctToEurExact())
                        sliceNtCost = ntCost.roundCurrency()
                        ntCostExact = ntCostExact.add(ntCost)
                    } else if (ntExact > BigDecimal.ZERO) {
                        missingTariffRate = true
                    }

                    if (htRateCt == null && ntRateCt == null) {
                        missingTariffRate = true
                    }

                    val combinedSliceEnergy = (if (htRateCt != null) htExact.multiply(htRateCt.ctToEurExact()) else BigDecimal.ZERO)
                        .add(if (ntRateCt != null) ntExact.multiply(ntRateCt.ctToEurExact()) else BigDecimal.ZERO)
                    energyCostExact = energyCostExact.add(combinedSliceEnergy)
                    sliceEnergyCost = combinedSliceEnergy.roundCurrency()
                }

                MeterType.GAS -> {
                    val volumeM3 = exactForRoles(sliceStats, RegisterRole.GAS_VOLUME)
                    val thermalKwh = GasConversionCalculator.tryConvertM3ToKwhExact(
                        volumeM3 = volumeM3,
                        zFactor = period.gasZFactor,
                        calorificValueHs = period.gasCalorificValueHs,
                    )
                    if (thermalKwh == null) {
                        missingGasFactors = true
                    } else {
                        hasGasConversion = true
                        gasThermalKwhExact = gasThermalKwhExact.add(thermalKwh)
                        sliceGasKwh = thermalKwh.roundReading()
                        val workRateCt = period.workPriceCtPerKwh
                        if (workRateCt != null) {
                            val gasCost = thermalKwh.multiply(workRateCt.ctToEurExact())
                            energyCostExact = energyCostExact.add(gasCost)
                            sliceEnergyCost = gasCost.roundCurrency()
                        } else {
                            missingTariffRate = true
                        }
                    }
                }

                MeterType.HEAT_KWH -> {
                    val heatKwhExact = exactForRoles(sliceStats, RegisterRole.HEAT_ENERGY)
                    val workRateCt = period.workPriceCtPerKwh
                    if (workRateCt != null) {
                        val heatCost = heatKwhExact.multiply(workRateCt.ctToEurExact())
                        sliceEnergyCost = heatCost.roundCurrency()
                        energyCostExact = energyCostExact.add(heatCost)
                    } else {
                        missingTariffRate = true
                    }
                }

                MeterType.WATER_COLD,
                MeterType.WATER_HOT,
                MeterType.WATER_GARDEN,
                -> {
                    val volumeM3 = exactForRoles(sliceStats, RegisterRole.WATER_VOLUME)
                    val freshRate = period.waterPriceEurPerM3
                    if (freshRate == null) {
                        missingTariffRate = true
                    } else {
                        val freshCost = volumeM3.multiply(freshRate)
                        freshWaterCostExact = freshWaterCostExact.add(freshCost)
                        sliceFreshWaterCost = freshCost.roundCurrency()

                        val effectiveExcludeWastewater =
                            meterType.excludeWastewaterByDefault || period.excludeWastewater
                        val wasteCost = if (effectiveExcludeWastewater || period.wastewaterPriceEurPerM3 == null) {
                            BigDecimal.ZERO
                        } else {
                            volumeM3.multiply(period.wastewaterPriceEurPerM3)
                        }
                        wastewaterCostExact = wastewaterCostExact.add(wasteCost)
                        sliceWastewaterCost = wasteCost.roundCurrency()

                        val waterTotal = freshCost.add(wasteCost)
                        energyCostExact = energyCostExact.add(waterTotal)
                        sliceEnergyCost = waterTotal.roundCurrency()
                    }
                }
            }

            sliceBreakdowns.add(
                TariffSliceBreakdown(
                    range = sliceRange,
                    contractId = resolved.contract.id,
                    tariffPeriodId = period.id,
                    rawConsumptionByRole = sliceRawRounded,
                    gasThermalKwh = sliceGasKwh,
                    energyCostEur = sliceEnergyCost,
                    htCostEur = sliceHtCost,
                    ntCostEur = sliceNtCost,
                    freshWaterCostEur = sliceFreshWaterCost,
                    wastewaterCostEur = sliceWastewaterCost,
                    baseCostEur = sliceBaseCost.roundCurrency(),
                    feedInCreditEur = sliceFeedInCredit.roundCurrency(),
                ),
            )
        }

        if (missingGasFactors) {
            return buildNoCostResult(
                range = range,
                meterType = meterType,
                nativeUnit = nativeUnit,
                status = CostCalculationStatus.MISSING_GAS_CONVERSION_FACTORS,
                rawConsumptionByRole = rawConsumptionByRole,
                totalRawConsumption = totalRawConsumption,
                coveredConsumptionDays = coveredConsumptionDays,
                dailyAverageRaw = dailyAverageRaw,
                coveredTariffDays = coveredTariffDays,
                uncoveredTariffDays = uncoveredTariffDays,
                slices = sliceBreakdowns,
            )
        }

        if (missingTariffRate) {
            return buildNoCostResult(
                range = range,
                meterType = meterType,
                nativeUnit = nativeUnit,
                status = CostCalculationStatus.MISSING_TARIFF_RATE,
                rawConsumptionByRole = rawConsumptionByRole,
                totalRawConsumption = totalRawConsumption,
                coveredConsumptionDays = coveredConsumptionDays,
                dailyAverageRaw = dailyAverageRaw,
                coveredTariffDays = coveredTariffDays,
                uncoveredTariffDays = uncoveredTariffDays,
                gasThermalKwh = if (hasGasConversion) gasThermalKwhExact.roundReading() else null,
                slices = sliceBreakdowns,
            )
        }

        val bonusCreditExact = computeDeduplicatedAnnualBonus(
            coveredSlices = coveredSlices,
            mode = bonusAllocationMode,
            billingCycleOverride = billingCycleOverride,
        )

        val grossCostExact = energyCostExact.add(baseCostExact).subtract(bonusCreditExact)
        val netCostExact = grossCostExact.subtract(feedInCreditExact)

        val status = if (uncoveredTariffDays > 0L) {
            CostCalculationStatus.PARTIAL_TARIFF_COVERAGE
        } else {
            CostCalculationStatus.COMPLETE
        }

        return PeriodCostResult(
            range = range,
            meterType = meterType,
            nativeUnit = nativeUnit,
            status = status,
            rawConsumptionByRole = rawConsumptionByRole,
            totalRawConsumption = totalRawConsumption,
            coveredConsumptionDays = coveredConsumptionDays,
            dailyAverageRaw = dailyAverageRaw,
            gasThermalKwh = if (meterType == MeterType.GAS && hasGasConversion) {
                gasThermalKwhExact.roundReading()
            } else {
                null
            },
            energyCostEur = energyCostExact.roundCurrency(),
            htCostEur = if (meterType == MeterType.ELECTRICITY_DUAL_HT_NT) htCostExact.roundCurrency() else null,
            ntCostEur = if (meterType == MeterType.ELECTRICITY_DUAL_HT_NT) ntCostExact.roundCurrency() else null,
            freshWaterCostEur = if (meterType.isWater) freshWaterCostExact.roundCurrency() else null,
            wastewaterCostEur = if (meterType.isWater) wastewaterCostExact.roundCurrency() else null,
            baseCostEur = baseCostExact.roundCurrency(),
            bonusCreditEur = bonusCreditExact.roundCurrency(),
            feedInCreditEur = feedInCreditExact.roundCurrency(),
            grossCostEur = grossCostExact.roundCurrency(),
            netCostEur = netCostExact.roundCurrency(),
            coveredTariffDays = coveredTariffDays,
            uncoveredTariffDays = uncoveredTariffDays,
            slices = sliceBreakdowns,
        )
    }

    fun monthlyCosts(
        meterType: MeterType,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        contracts: List<ContractWithPeriods>,
        fromMonth: YearMonth,
        toMonth: YearMonth,
    ): List<PeriodCostResult> {
        if (toMonth.isBefore(fromMonth)) return emptyList()
        val results = mutableListOf<PeriodCostResult>()
        var cursor = fromMonth
        while (!cursor.isAfter(toMonth)) {
            results.add(
                calculatePeriodCost(
                    range = DateRange.ofMonth(cursor),
                    meterType = meterType,
                    timelinesByRole = timelinesByRole,
                    contracts = contracts,
                    bonusAllocationMode = BonusAllocationMode.NONE,
                ),
            )
            cursor = cursor.plusMonths(1)
        }
        return results
    }

    fun quarterlyCosts(
        meterType: MeterType,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        contracts: List<ContractWithPeriods>,
        fromQuarter: YearQuarter,
        toQuarter: YearQuarter,
    ): List<PeriodCostResult> {
        if (toQuarter < fromQuarter) return emptyList()
        val results = mutableListOf<PeriodCostResult>()
        var cursor = fromQuarter
        while (cursor <= toQuarter) {
            results.add(
                calculatePeriodCost(
                    range = DateRange.ofQuarter(cursor),
                    meterType = meterType,
                    timelinesByRole = timelinesByRole,
                    contracts = contracts,
                    bonusAllocationMode = BonusAllocationMode.NONE,
                ),
            )
            cursor = cursor.next()
        }
        return results
    }

    fun yearlyCosts(
        meterType: MeterType,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        contracts: List<ContractWithPeriods>,
        fromYear: Int,
        toYear: Int,
        bonusAllocationMode: BonusAllocationMode = BonusAllocationMode.ONCE_PER_BILLING_YEAR,
    ): List<PeriodCostResult> {
        if (toYear < fromYear) return emptyList()
        return (fromYear..toYear).map { year ->
            calculatePeriodCost(
                range = DateRange.ofYear(year),
                meterType = meterType,
                timelinesByRole = timelinesByRole,
                contracts = contracts,
                bonusAllocationMode = bonusAllocationMode,
            )
        }
    }

    /**
     * Computes deterministic expected prepayments (`Soll-Abschläge`) for [range] across [contracts]
     * using exact calendar-month fractions scaled by each contract's `prepaymentMonthsPerYear / 12`
     * schedule (consistent with [PrepaymentProjectionEngine] and annual PDF reports).
     *
     * Returns `null` when no non-overlapping tariff period covers any part of [range].
     */
    fun calculateExpectedPrepayments(
        range: DateRange,
        contracts: List<ContractWithPeriods>,
    ): BigDecimal? {
        if (contracts.isEmpty()) return null
        val (resolved, overlaps) = resolveAndValidatePeriods(contracts)
        if (resolved.isEmpty() || overlaps.isNotEmpty()) return null
        val slices = partitionRangeByPeriods(range, resolved)
        if (slices.isEmpty()) return null

        var total = BigDecimal.ZERO
        for ((sliceRange, item) in slices) {
            if (item.period.monthlyPrepaymentEur <= BigDecimal.ZERO) continue
            val monthFraction = calendarMonthFraction(sliceRange)
            val annualScale = BigDecimal
                .valueOf(item.contract.prepaymentMonthsPerYear.toLong())
                .divide(
                    DomainMathConfig.TWELVE,
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
            total = total.add(
                item.period.monthlyPrepaymentEur
                    .multiply(monthFraction)
                    .multiply(annualScale),
            )
        }
        return total.roundCurrency()
    }

    /**
     * Partitions [range] into sorted contiguous slices covered by a single [ResolvedTariffPeriod].
     */
    internal fun partitionRangeByPeriods(
        range: DateRange,
        sortedPeriods: List<ResolvedTariffPeriod>,
    ): List<Pair<DateRange, ResolvedTariffPeriod>> {
        val result = mutableListOf<Pair<DateRange, ResolvedTariffPeriod>>()
        for (resolved in sortedPeriods) {
            val periodEnd = resolved.period.validUntil ?: range.endInclusive
            if (periodEnd.isBefore(resolved.period.validFrom)) continue
            val periodRange = DateRange(resolved.period.validFrom, periodEnd)
            val overlap = range.intersect(periodRange) ?: continue
            result.add(overlap to resolved)
        }
        return result.sortedBy { it.first.startInclusive }
    }

    /**
     * Deduplicates [TariffPeriod.annualBonusEur] strictly to at most ONCE per billing year.
     *
     * When [billingCycleOverride] is supplied (e.g., from [PrepaymentProjectionEngine]), the entire
     * override window represents one billing year and receives at most the first positive bonus
     * encountered chronologically among active tariff periods in that billing year.
     *
     * Otherwise, each slice is mapped to its billing cycle year using the primary anchor
     * `(billingCycleStartMonth, billingCycleStartDay)`, and each billing cycle start year can credit
     * at most one positive `annualBonusEur`.
     */
    internal fun computeDeduplicatedAnnualBonus(
        coveredSlices: List<Pair<DateRange, ResolvedTariffPeriod>>,
        mode: BonusAllocationMode,
        billingCycleOverride: DateRange?,
    ): BigDecimal {
        if (mode == BonusAllocationMode.NONE || coveredSlices.isEmpty()) {
            return BigDecimal.ZERO
        }

        if (billingCycleOverride != null) {
            val firstPositive = coveredSlices
                .asSequence()
                .map { it.second.period.annualBonusEur }
                .firstOrNull { it > BigDecimal.ZERO }
            return firstPositive ?: BigDecimal.ZERO
        }

        // Use the earliest contract's billing cycle anchor consistently across the range so a
        // mid-year provider switch with a different billing day cannot credit two bonuses in
        // the same billing year.
        val anchorContract = coveredSlices.first().second.contract
        val creditedBillingYearKeys = mutableSetOf<LocalDate>()
        var totalBonus = BigDecimal.ZERO

        for ((sliceRange, resolved) in coveredSlices) {
            val bonus = resolved.period.annualBonusEur
            if (bonus <= BigDecimal.ZERO) continue

            var cursor = sliceRange.startInclusive
            while (!cursor.isAfter(sliceRange.endInclusive)) {
                val cycle = BillingCycleResolver.resolveBillingCycle(
                    anchorMonth = anchorContract.billingCycleStartMonth,
                    anchorDay = anchorContract.billingCycleStartDay,
                    asOfDate = cursor,
                )
                if (creditedBillingYearKeys.add(cycle.startInclusive)) {
                    totalBonus = totalBonus.add(bonus)
                }
                cursor = cycle.endInclusive.plusDays(1)
            }
        }
        return totalBonus
    }

    private fun nativeUnitFor(meterType: MeterType): MeasurementUnit =
        meterType.defaultRegisterRoles.first().unit

    private fun exactForRoles(
        statsByRole: Map<RegisterRole, RangeConsumption>,
        vararg roles: RegisterRole,
    ): BigDecimal = roles.fold(BigDecimal.ZERO) { acc, role ->
        acc.add(statsByRole[role]?.exactTotalConsumption ?: BigDecimal.ZERO)
    }

    private fun computePrimaryRawTotalExact(
        meterType: MeterType,
        statsByRole: Map<RegisterRole, RangeConsumption>,
    ): BigDecimal = when (meterType) {
        MeterType.ELECTRICITY_SINGLE,
        MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
        -> exactForRoles(statsByRole, RegisterRole.SINGLE_TARIFF, RegisterRole.GRID_IMPORT)

        MeterType.ELECTRICITY_DUAL_HT_NT ->
            exactForRoles(statsByRole, RegisterRole.HIGH_TARIFF_HT, RegisterRole.LOW_TARIFF_NT)

        MeterType.PV_FEED_IN_ONLY ->
            exactForRoles(statsByRole, RegisterRole.PV_FEED_IN)

        MeterType.BALCONY_SOLAR ->
            exactForRoles(statsByRole, RegisterRole.SOLAR_GENERATION)

        MeterType.GAS ->
            exactForRoles(statsByRole, RegisterRole.GAS_VOLUME)

        MeterType.HEAT_KWH ->
            exactForRoles(statsByRole, RegisterRole.HEAT_ENERGY)

        MeterType.WATER_COLD,
        MeterType.WATER_HOT,
        MeterType.WATER_GARDEN,
        -> exactForRoles(statsByRole, RegisterRole.WATER_VOLUME)
    }

    private fun buildNoCostResult(
        range: DateRange,
        meterType: MeterType,
        nativeUnit: MeasurementUnit,
        status: CostCalculationStatus,
        rawConsumptionByRole: Map<RegisterRole, BigDecimal>,
        totalRawConsumption: BigDecimal,
        coveredConsumptionDays: Long,
        dailyAverageRaw: BigDecimal?,
        coveredTariffDays: Long,
        uncoveredTariffDays: Long,
        gasThermalKwh: BigDecimal? = null,
        slices: List<TariffSliceBreakdown> = emptyList(),
        overlapIssues: List<TariffOverlapIssue> = emptyList(),
    ): PeriodCostResult = PeriodCostResult(
        range = range,
        meterType = meterType,
        nativeUnit = nativeUnit,
        status = status,
        rawConsumptionByRole = rawConsumptionByRole,
        totalRawConsumption = totalRawConsumption,
        coveredConsumptionDays = coveredConsumptionDays,
        dailyAverageRaw = dailyAverageRaw,
        gasThermalKwh = gasThermalKwh,
        energyCostEur = null,
        htCostEur = null,
        ntCostEur = null,
        freshWaterCostEur = null,
        wastewaterCostEur = null,
        baseCostEur = null,
        bonusCreditEur = null,
        feedInCreditEur = null,
        grossCostEur = null,
        netCostEur = null,
        coveredTariffDays = coveredTariffDays,
        uncoveredTariffDays = uncoveredTariffDays,
        slices = slices,
        overlapIssues = overlapIssues,
    )
}
