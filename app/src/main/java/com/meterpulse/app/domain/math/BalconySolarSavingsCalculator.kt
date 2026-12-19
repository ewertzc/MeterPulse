package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.TariffPeriod
import java.math.BigDecimal
import java.time.LocalDate
import java.time.Year

enum class SavingsRateSource {
    /** Custom effective savings rate configured directly on the balcony solar supply point. */
    CUSTOM_RATE,

    /** Automatically derived day-accurately from the active household electricity contract. */
    AUTO_ELECTRICITY_RATE,

    /** Neither a custom rate nor an active household electricity tariff is available. */
    NONE,
}

data class ResolvedSavingsRateContext(
    val source: SavingsRateSource,
    val meterType: MeterType?,
    val periods: List<ResolvedTariffPeriod>,
    val effectiveRateAtAsOfDateCtPerKwh: BigDecimal?,
) {
    val hasRate: Boolean
        get() = source != SavingsRateSource.NONE && periods.isNotEmpty()
}

data class BalconySolarPeriodSavings(
    val range: DateRange,
    val generationKwh: BigDecimal,
    val coveredDays: Long,
    val dailyAverageKwh: BigDecimal?,
    val savingsEur: BigDecimal?,
    val rateSource: SavingsRateSource,
    val effectiveRateCtPerKwh: BigDecimal?,
    val coveredRateDays: Long,
) {
    val hasSavings: Boolean
        get() = savingsEur != null
}

data class BalconySolarSummary(
    val periodRange: DateRange?,
    val isCurrentCalendarYear: Boolean,
    val periodGenerationKwh: BigDecimal,
    val coveredDays: Long,
    val dailyAverageKwh: BigDecimal?,
    val projectedAnnualGenerationKwh: BigDecimal?,
    val periodSavingsEur: BigDecimal?,
    val projectedAnnualSavingsEur: BigDecimal?,
    val rateSource: SavingsRateSource,
    val effectiveRateCtPerKwh: BigDecimal?,
) {
    val hasSavings: Boolean
        get() = periodSavingsEur != null

    val isEstimatedViaElectricityTariff: Boolean
        get() = rateSource == SavingsRateSource.AUTO_ELECTRICITY_RATE
}

/**
 * Pure-Kotlin, deterministic savings engine for [MeterType.BALCONY_SOLAR].
 *
 * Guarantees:
 * - Zero `android.*` imports; strict [BigDecimal] currency & reading precision.
 * - Never counts base fees, monthly prepayments, or annual bonuses.
 * - Priority 1: Day-accurate custom `workPriceCtPerKwh` on the balcony solar supply point.
 * - Priority 2 (Zero-Setup): Day-accurate `workPriceCtPerKwh` (or `(HT + NT) / 2` average) from the
 *   deterministically selected active household electricity supply point (including its historical
 *   tariff periods for accurate past-period calculations).
 * - Priority 3: Graceful `savingsEur = null` when no rate exists.
 */
object BalconySolarSavingsCalculator {

    private val TWO = BigDecimal("2")

    /**
     * Resolves the deterministic rate context for a balcony solar supply point.
     */
    fun resolveRateContext(
        balconySolarContracts: List<ContractWithPeriods>,
        allMeters: List<MeterWithRegisters>,
        allContracts: List<ContractWithPeriods>,
        asOfDate: LocalDate,
    ): ResolvedSavingsRateContext {
        // Priority 1: Custom rate configured directly on the balcony solar supply point.
        if (balconySolarContracts.isNotEmpty()) {
            val (resolvedCustom, overlaps) = TariffCostCalculator.resolveAndValidatePeriods(balconySolarContracts)
            if (overlaps.isEmpty() && resolvedCustom.any { extractRateCtPerKwh(it.period, MeterType.BALCONY_SOLAR) != null }) {
                val effectiveRate = resolveRateAtDate(resolvedCustom, MeterType.BALCONY_SOLAR, asOfDate)
                return ResolvedSavingsRateContext(
                    source = SavingsRateSource.CUSTOM_RATE,
                    meterType = MeterType.BALCONY_SOLAR,
                    periods = resolvedCustom,
                    effectiveRateAtAsOfDateCtPerKwh = effectiveRate,
                )
            }
        }

        // Priority 2: Automatic fallback to active household electricity supply point.
        return resolveAutoElectricityRateContext(
            allMeters = allMeters,
            allContracts = allContracts,
            asOfDate = asOfDate,
        )
    }

    /**
     * Resolves ONLY the automatic active household electricity rate (useful in Contracts UI to show
     * the automatically detected fallback rate even before any custom override is created).
     */
    fun resolveAutoElectricityRateContext(
        allMeters: List<MeterWithRegisters>,
        allContracts: List<ContractWithPeriods>,
        asOfDate: LocalDate,
    ): ResolvedSavingsRateContext {
        val contractsBySupplyPoint = allContracts.groupBy { it.contract.supplyPointId }

        data class Candidate(
            val supplyPointId: Long,
            val meterId: Long,
            val meterType: MeterType,
            val typePriority: Int,
            val coversAsOfDate: Boolean,
            val hasActiveContract: Boolean,
            val periods: List<ResolvedTariffPeriod>,
            val effectiveRate: BigDecimal?,
        )

        val candidates = allMeters
            .asSequence()
            .filter { it.meter.isActive }
            .mapNotNull { mwr ->
                val priority = electricityFallbackPriority(mwr.meter.meterType) ?: return@mapNotNull null
                val spId = mwr.meter.supplyPointId
                val spContracts = contractsBySupplyPoint[spId].orEmpty()
                if (spContracts.isEmpty()) return@mapNotNull null
                val (resolved, overlaps) = TariffCostCalculator.resolveAndValidatePeriods(spContracts)
                if (overlaps.isNotEmpty() || resolved.isEmpty()) return@mapNotNull null
                val hasAnyValidRate = resolved.any { extractRateCtPerKwh(it.period, mwr.meter.meterType) != null }
                if (!hasAnyValidRate) return@mapNotNull null

                val coversAsOf = resolved.any {
                    it.period.covers(asOfDate) && extractRateCtPerKwh(it.period, mwr.meter.meterType) != null
                }
                val hasActive = spContracts.any { it.contract.isActive }
                val effectiveRate = resolveRateAtDate(resolved, mwr.meter.meterType, asOfDate)

                Candidate(
                    supplyPointId = spId,
                    meterId = mwr.meter.id,
                    meterType = mwr.meter.meterType,
                    typePriority = priority,
                    coversAsOfDate = coversAsOf,
                    hasActiveContract = hasActive,
                    periods = resolved,
                    effectiveRate = effectiveRate,
                )
            }
            .distinctBy { it.supplyPointId }
            .sortedWith(
                compareByDescending<Candidate> { it.coversAsOfDate }
                    .thenByDescending { it.hasActiveContract }
                    .thenBy { it.typePriority }
                    .thenBy { it.supplyPointId }
                    .thenBy { it.meterId },
            )
            .toList()

        val chosen = candidates.firstOrNull()
            ?: return ResolvedSavingsRateContext(
                source = SavingsRateSource.NONE,
                meterType = null,
                periods = emptyList(),
                effectiveRateAtAsOfDateCtPerKwh = null,
            )

        return ResolvedSavingsRateContext(
            source = SavingsRateSource.AUTO_ELECTRICITY_RATE,
            meterType = chosen.meterType,
            periods = chosen.periods,
            effectiveRateAtAsOfDateCtPerKwh = chosen.effectiveRate,
        )
    }

    /**
     * Computes day-accurate solar generation (`kWh`) and euro savings over [range].
     */
    fun calculatePeriodSavings(
        range: DateRange,
        timeline: ConsumptionTimeline?,
        rateContext: ResolvedSavingsRateContext,
    ): BalconySolarPeriodSavings {
        val stats = if (timeline != null) {
            ConsumptionInterpolator.consumptionForRange(timeline, range)
        } else {
            RangeConsumption(
                range = range,
                unit = com.meterpulse.app.domain.model.MeasurementUnit.KWH,
                exactTotalConsumption = BigDecimal.ZERO,
                totalConsumption = BigDecimal.ZERO.roundReading(),
                coveredDays = 0L,
                totalRangeDays = range.dayCount,
                exactDailyAverage = null,
                dailyAverage = null,
                coveredRanges = emptyList(),
            )
        }

        if (!rateContext.hasRate || rateContext.meterType == null || timeline == null) {
            return BalconySolarPeriodSavings(
                range = range,
                generationKwh = stats.totalConsumption,
                coveredDays = stats.coveredDays,
                dailyAverageKwh = stats.dailyAverage,
                savingsEur = null,
                rateSource = rateContext.source,
                effectiveRateCtPerKwh = rateContext.effectiveRateAtAsOfDateCtPerKwh,
                coveredRateDays = 0L,
            )
        }

        val slices = TariffCostCalculator.partitionRangeByPeriods(range, rateContext.periods)
        if (slices.isEmpty()) {
            return BalconySolarPeriodSavings(
                range = range,
                generationKwh = stats.totalConsumption,
                coveredDays = stats.coveredDays,
                dailyAverageKwh = stats.dailyAverage,
                savingsEur = null,
                rateSource = rateContext.source,
                effectiveRateCtPerKwh = rateContext.effectiveRateAtAsOfDateCtPerKwh,
                coveredRateDays = 0L,
            )
        }

        var savingsExact = BigDecimal.ZERO
        var coveredRateDays = 0L
        var lastRateCt: BigDecimal? = null

        for ((sliceRange, resolved) in slices) {
            val rateCt = extractRateCtPerKwh(resolved.period, rateContext.meterType) ?: continue
            val sliceKwhExact = ConsumptionInterpolator.consumptionForRange(timeline, sliceRange).exactTotalConsumption
            val sliceSavings = sliceKwhExact.multiply(rateCt.ctToEurExact())
            savingsExact = savingsExact.add(sliceSavings)
            coveredRateDays += sliceRange.dayCount
            lastRateCt = rateCt
        }

        val savingsEur = if (coveredRateDays > 0L) savingsExact.roundCurrency() else null

        return BalconySolarPeriodSavings(
            range = range,
            generationKwh = stats.totalConsumption,
            coveredDays = stats.coveredDays,
            dailyAverageKwh = stats.dailyAverage,
            savingsEur = savingsEur,
            rateSource = rateContext.source,
            effectiveRateCtPerKwh = rateContext.effectiveRateAtAsOfDateCtPerKwh ?: lastRateCt,
            coveredRateDays = coveredRateDays,
        )
    }

    /**
     * Builds the high-level Overview / Meter Detail summary for a balcony solar meter:
     * - Uses current calendar year (`Jan 1..asOfDate`) when measured days exist in the current year;
     *   otherwise falls back to the meter's full measured span.
     * - Projects full-year generation (`kWh/yr`) and full-year savings (`€/yr`) linearly when
     *   at least 1 covered day exists.
     */
    fun buildSummary(
        timeline: ConsumptionTimeline?,
        balconySolarContracts: List<ContractWithPeriods>,
        allMeters: List<MeterWithRegisters>,
        allContracts: List<ContractWithPeriods>,
        asOfDate: LocalDate,
    ): BalconySolarSummary {
        val rateContext = resolveRateContext(
            balconySolarContracts = balconySolarContracts,
            allMeters = allMeters,
            allContracts = allContracts,
            asOfDate = asOfDate,
        )

        val firstCovered = timeline?.firstCoveredDate
        val lastCovered = timeline?.lastCoveredDate
        if (timeline == null || firstCovered == null || lastCovered == null) {
            return BalconySolarSummary(
                periodRange = null,
                isCurrentCalendarYear = true,
                periodGenerationKwh = BigDecimal.ZERO.roundReading(),
                coveredDays = 0L,
                dailyAverageKwh = null,
                projectedAnnualGenerationKwh = null,
                periodSavingsEur = null,
                projectedAnnualSavingsEur = null,
                rateSource = rateContext.source,
                effectiveRateCtPerKwh = rateContext.effectiveRateAtAsOfDateCtPerKwh,
            )
        }

        val currentYearStart = LocalDate.of(asOfDate.year, 1, 1)
        val ytdRange = DateRange(currentYearStart, asOfDate)
        val ytdStats = ConsumptionInterpolator.consumptionForRange(timeline, ytdRange)

        val (effectiveRange, effectiveStats, isCurrentYear) = if (ytdStats.coveredDays > 0L) {
            Triple(ytdRange, ytdStats, true)
        } else {
            val fullRange = DateRange(firstCovered, lastCovered)
            Triple(fullRange, ConsumptionInterpolator.consumptionForRange(timeline, fullRange), false)
        }

        val periodSavings = calculatePeriodSavings(
            range = effectiveRange,
            timeline = timeline,
            rateContext = rateContext,
        )

        val daysInYear = BigDecimal.valueOf(Year.of(asOfDate.year).length().toLong())
        val dailyAvgExact = effectiveStats.exactDailyAverage
        val projectedAnnualGenExact = dailyAvgExact?.multiply(daysInYear)
        val projectedAnnualGen = projectedAnnualGenExact?.roundReading()

        val projectedAnnualSavings = if (projectedAnnualGenExact != null && rateContext.hasRate && rateContext.meterType != null) {
            val fullYearRange = DateRange.ofYear(asOfDate.year)
            val projectedTimeline = buildProjectedAnnualTimeline(
                timeline = timeline,
                observedRange = effectiveRange,
                fullYearRange = fullYearRange,
                dailyRateExact = dailyAvgExact,
            )
            val fullYearResult = calculatePeriodSavings(
                range = fullYearRange,
                timeline = projectedTimeline,
                rateContext = rateContext,
            )
            // If the tariff covers the full calendar year, use exact sliced projection;
            // if a tariff started mid-year, price projected annual kWh at the active rate so the
            // annual estimate stays realistic rather than under-counting uncovered early months.
            if (fullYearResult.coveredRateDays >= fullYearRange.dayCount && fullYearResult.savingsEur != null) {
                fullYearResult.savingsEur
            } else {
                val activeRate = rateContext.effectiveRateAtAsOfDateCtPerKwh ?: periodSavings.effectiveRateCtPerKwh
                activeRate?.let { projectedAnnualGenExact.multiply(it.ctToEurExact()).roundCurrency() }
                    ?: fullYearResult.savingsEur
            }
        } else {
            null
        }

        return BalconySolarSummary(
            periodRange = effectiveRange,
            isCurrentCalendarYear = isCurrentYear,
            periodGenerationKwh = periodSavings.generationKwh,
            coveredDays = periodSavings.coveredDays,
            dailyAverageKwh = periodSavings.dailyAverageKwh,
            projectedAnnualGenerationKwh = projectedAnnualGen,
            periodSavingsEur = periodSavings.savingsEur,
            projectedAnnualSavingsEur = projectedAnnualSavings,
            rateSource = rateContext.source,
            effectiveRateCtPerKwh = periodSavings.effectiveRateCtPerKwh ?: rateContext.effectiveRateAtAsOfDateCtPerKwh,
        )
    }

    internal fun extractRateCtPerKwh(
        period: TariffPeriod,
        meterType: MeterType,
    ): BigDecimal? = when (meterType) {
        MeterType.BALCONY_SOLAR,
        MeterType.ELECTRICITY_SINGLE,
        MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
        -> period.workPriceCtPerKwh?.takeIf { it >= BigDecimal.ZERO }

        MeterType.ELECTRICITY_DUAL_HT_NT -> {
            val ht = period.workPriceHtCtPerKwh?.takeIf { it >= BigDecimal.ZERO }
            val nt = period.workPriceNtCtPerKwh?.takeIf { it >= BigDecimal.ZERO }
            when {
                ht != null && nt != null -> ht.add(nt).divide(
                    TWO,
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
                ht != null -> ht
                nt != null -> nt
                else -> null
            }
        }

        else -> null
    }

    private fun resolveRateAtDate(
        periods: List<ResolvedTariffPeriod>,
        meterType: MeterType,
        asOfDate: LocalDate,
    ): BigDecimal? {
        val covering = periods.lastOrNull {
            it.period.covers(asOfDate) && extractRateCtPerKwh(it.period, meterType) != null
        }
        val chosen = covering ?: periods.lastOrNull { extractRateCtPerKwh(it.period, meterType) != null }
        return chosen?.let { extractRateCtPerKwh(it.period, meterType) }
    }

    private fun electricityFallbackPriority(meterType: MeterType): Int? = when (meterType) {
        MeterType.ELECTRICITY_SINGLE -> 0
        MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> 1
        MeterType.ELECTRICITY_DUAL_HT_NT -> 2
        else -> null
    }

    private fun buildProjectedAnnualTimeline(
        timeline: ConsumptionTimeline,
        observedRange: DateRange,
        fullYearRange: DateRange,
        dailyRateExact: BigDecimal,
    ): ConsumptionTimeline {
        val observedStats = ConsumptionInterpolator.consumptionForRange(timeline, observedRange)
        val intervals = mutableListOf<ConsumptionInterval>()

        val overlapWithYear = observedRange.intersect(fullYearRange)
        if (overlapWithYear != null) {
            for (interval in timeline.intervals) {
                if (interval.isSameDayDelta) {
                    if (overlapWithYear.contains(interval.startDate)) {
                        intervals.add(interval)
                    }
                } else {
                    val overlap = interval.coveredDateRange.intersect(overlapWithYear) ?: continue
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
                    intervals.add(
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
        }

        val coveredInYear = if (overlapWithYear != null) {
            observedStats.coveredRanges.mapNotNull { it.intersect(fullYearRange) }
        } else {
            emptyList()
        }
        val gaps = subtractDateRanges(fullYearRange, coveredInYear)
        for (gap in gaps) {
            intervals.add(
                ConsumptionInterval(
                    registerId = 0L,
                    startDate = gap.startInclusive,
                    endDateExclusive = gap.endInclusive.plusDays(1),
                    totalDays = gap.dayCount,
                    exactDelta = dailyRateExact.multiply(BigDecimal.valueOf(gap.dayCount)),
                    wasRollover = false,
                    isSameDayDelta = false,
                ),
            )
        }

        return ConsumptionTimeline(
            unit = timeline.unit,
            intervals = intervals.sortedBy { it.startDate },
        )
    }
}
