package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * Historical or extrapolated annual consumption baseline per register role for tariff simulation.
 */
data class AnnualConsumptionBaseline(
    val meterType: MeterType,
    val nativeUnit: MeasurementUnit,
    val annualConsumptionByRole: Map<RegisterRole, BigDecimal>,
    val coveredDays: Long,
    val isExtrapolated: Boolean,
    val hasHistoricalData: Boolean,
)

/**
 * User-editable candidate tariff parameters for a read-only "What-If" tariff switch simulation.
 */
data class AlternativeTariffInput(
    val basePriceEurPerMonth: BigDecimal,
    val workPriceCtPerKwh: BigDecimal? = null,
    val workPriceHtCtPerKwh: BigDecimal? = null,
    val workPriceNtCtPerKwh: BigDecimal? = null,
    val feedInTariffCtPerKwh: BigDecimal? = null,
    val gasZFactor: BigDecimal? = null,
    val gasCalorificValueHs: BigDecimal? = null,
    val waterPriceEurPerM3: BigDecimal? = null,
    val wastewaterPriceEurPerM3: BigDecimal? = null,
    val excludeWastewater: Boolean = false,
    val switchingBonusEur: BigDecimal = BigDecimal.ZERO,
)

/**
 * Complete side-by-side comparison between the current contract's ongoing annual cost (excluding
 * expired one-time bonuses) and an alternative tariff (both Year 1 incl. switching bonus and
 * Year 2+ ongoing without bonus).
 */
data class TariffSimulationResult(
    val meterType: MeterType,
    val nativeUnit: MeasurementUnit,
    val annualConsumptionByRole: Map<RegisterRole, BigDecimal>,
    val gasThermalKwh: BigDecimal?,
    val currentAnnualNetCostEur: BigDecimal,
    val currentEffectiveMonthlyEur: BigDecimal,
    val alternativeYear1AnnualNetCostEur: BigDecimal,
    val alternativeYear1MonthlyEur: BigDecimal,
    val alternativeYear2PlusAnnualNetCostEur: BigDecimal,
    val alternativeYear2PlusMonthlyEur: BigDecimal,
    val switchingBonusEur: BigDecimal,
    /** Positive = savings with alternative tariff; Negative = extra cost. */
    val year1SavingsEur: BigDecimal,
    val year1SavingsPercent: BigDecimal?,
    /** Positive = ongoing savings from year 2 onward (without one-time bonus). */
    val year2PlusSavingsEur: BigDecimal,
    val year2PlusSavingsPercent: BigDecimal?,
) {
    val hasSwitchingBonus: Boolean
        get() = switchingBonusEur > BigDecimal.ZERO
}

/**
 * Pure-Kotlin, read-only "What-If" tariff switch simulator (`BigDecimal`, zero Android imports).
 *
 * Guarantees:
 * - Derives annual consumption from real 12-month history (or extrapolates linearly when `< 330`
 *   days are covered, and falls back cleanly to `0` + `hasHistoricalData = false` when `< 2`
 *   readings exist).
 * - Fair bonus comparison: compares the current contract's ongoing annual cost (without expired
 *   one-time bonus) against the alternative's Year 1 (incl. bonus) AND Year 2+ (ongoing without bonus).
 * - Full support for single-tariff electricity, dual HT/NT, PV bidirectional/feed-in, gas (`m³ * z * H_s`),
 *   heat (`kWh`), and water (including optional wastewater exclusion for garden water).
 */
object TariffSwitchSimulator {

    private const val FULL_YEAR_MIN_COVERED_DAYS = 330L
    private val DAYS_PER_YEAR = BigDecimal("365")
    private val TWELVE = BigDecimal("12")
    private val ONE_HUNDRED = BigDecimal("100")

    fun deriveAnnualConsumptionBaseline(
        meterType: MeterType,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        asOfDate: LocalDate,
    ): AnnualConsumptionBaseline {
        val roles = meterType.defaultRegisterRoles
        val nativeUnit = roles.first().unit

        var maxCoveredDays = 0L
        val rawByRole = mutableMapOf<RegisterRole, BigDecimal>()
        val coveredDaysByRole = mutableMapOf<RegisterRole, Long>()

        for (role in roles) {
            val timeline = timelinesByRole[role]
            val lastCovered = timeline?.lastCoveredDate
            if (timeline == null || lastCovered == null) {
                rawByRole[role] = BigDecimal.ZERO.roundReading()
                coveredDaysByRole[role] = 0L
                continue
            }
            val windowEnd = if (lastCovered.isAfter(asOfDate)) asOfDate else lastCovered
            val windowStart = windowEnd.minusYears(1).plusDays(1)
            val stats = ConsumptionInterpolator.consumptionForRange(timeline, DateRange(windowStart, windowEnd))
            if (stats.coveredDays > 0L) {
                coveredDaysByRole[role] = stats.coveredDays
                maxCoveredDays = maxOf(maxCoveredDays, stats.coveredDays)
                val annualized = if (stats.coveredDays >= FULL_YEAR_MIN_COVERED_DAYS) {
                    stats.totalConsumption
                } else {
                    stats.totalConsumption
                        .multiply(DAYS_PER_YEAR)
                        .divide(
                            BigDecimal.valueOf(stats.coveredDays),
                            DomainMathConfig.INTERMEDIATE_SCALE,
                            DomainMathConfig.ROUNDING_MODE,
                        )
                }
                rawByRole[role] = annualized.coerceAtLeastZero().roundReading()
            } else {
                rawByRole[role] = BigDecimal.ZERO.roundReading()
                coveredDaysByRole[role] = 0L
            }
        }

        val hasData = maxCoveredDays > 0L
        val isExtrapolated = hasData && maxCoveredDays < FULL_YEAR_MIN_COVERED_DAYS

        return AnnualConsumptionBaseline(
            meterType = meterType,
            nativeUnit = nativeUnit,
            annualConsumptionByRole = rawByRole,
            coveredDays = maxCoveredDays,
            isExtrapolated = isExtrapolated,
            hasHistoricalData = hasData,
        )
    }

    /**
     * Simulates annual costs of [currentPeriod] (ongoing, without expired one-time bonus) against
     * [alternative] on the exact same [annualConsumptionByRole]. Returns `null` if required rates
     * or gas conversion factors are missing or negative.
     */
    fun simulate(
        meterType: MeterType,
        annualConsumptionByRole: Map<RegisterRole, BigDecimal>,
        currentPeriod: TariffPeriod,
        alternative: AlternativeTariffInput,
        prepaymentMonthsPerYear: Int = 12,
    ): TariffSimulationResult? {
        val safeMonths = BigDecimal.valueOf(prepaymentMonthsPerYear.coerceIn(1, 12).toLong())
        val bonus = alternative.switchingBonusEur.coerceAtLeastZero().roundCurrency()

        val currentOngoing = computeOngoingAnnualCost(
            meterType = meterType,
            annualConsumptionByRole = annualConsumptionByRole,
            basePriceEurPerMonth = currentPeriod.basePriceEurPerMonth,
            workPriceCtPerKwh = currentPeriod.workPriceCtPerKwh,
            workPriceHtCtPerKwh = currentPeriod.workPriceHtCtPerKwh,
            workPriceNtCtPerKwh = currentPeriod.workPriceNtCtPerKwh,
            feedInTariffCtPerKwh = currentPeriod.feedInTariffCtPerKwh,
            gasZFactor = currentPeriod.gasZFactor,
            gasCalorificValueHs = currentPeriod.gasCalorificValueHs,
            waterPriceEurPerM3 = currentPeriod.waterPriceEurPerM3,
            wastewaterPriceEurPerM3 = currentPeriod.wastewaterPriceEurPerM3,
            excludeWastewater = currentPeriod.excludeWastewater,
        ) ?: return null

        // For gas, fall back cleanly to the current contract's z / H_s if alternative leaves them null.
        val altZ = alternative.gasZFactor ?: currentPeriod.gasZFactor
        val altHs = alternative.gasCalorificValueHs ?: currentPeriod.gasCalorificValueHs

        val altOngoing = computeOngoingAnnualCost(
            meterType = meterType,
            annualConsumptionByRole = annualConsumptionByRole,
            basePriceEurPerMonth = alternative.basePriceEurPerMonth,
            workPriceCtPerKwh = alternative.workPriceCtPerKwh,
            workPriceHtCtPerKwh = alternative.workPriceHtCtPerKwh,
            workPriceNtCtPerKwh = alternative.workPriceNtCtPerKwh,
            feedInTariffCtPerKwh = alternative.feedInTariffCtPerKwh,
            gasZFactor = altZ,
            gasCalorificValueHs = altHs,
            waterPriceEurPerM3 = alternative.waterPriceEurPerM3,
            wastewaterPriceEurPerM3 = alternative.wastewaterPriceEurPerM3,
            excludeWastewater = alternative.excludeWastewater,
        ) ?: return null

        val currentNet = currentOngoing.netCostEur.roundCurrency()
        val altYear2Net = altOngoing.netCostEur.roundCurrency()
        val altYear1Net = altYear2Net.subtract(bonus).roundCurrency()

        val year1Savings = currentNet.subtract(altYear1Net).roundCurrency()
        val year2Savings = currentNet.subtract(altYear2Net).roundCurrency()

        val year1Pct = computeSavingsPercent(savings = year1Savings, baselineCost = currentNet)
        val year2Pct = computeSavingsPercent(savings = year2Savings, baselineCost = currentNet)

        return TariffSimulationResult(
            meterType = meterType,
            nativeUnit = meterType.defaultRegisterRoles.first().unit,
            annualConsumptionByRole = annualConsumptionByRole,
            gasThermalKwh = currentOngoing.gasThermalKwh,
            currentAnnualNetCostEur = currentNet,
            currentEffectiveMonthlyEur = divideMonthly(currentNet, safeMonths),
            alternativeYear1AnnualNetCostEur = altYear1Net,
            alternativeYear1MonthlyEur = divideMonthly(altYear1Net, safeMonths),
            alternativeYear2PlusAnnualNetCostEur = altYear2Net,
            alternativeYear2PlusMonthlyEur = divideMonthly(altYear2Net, safeMonths),
            switchingBonusEur = bonus,
            year1SavingsEur = year1Savings,
            year1SavingsPercent = year1Pct,
            year2PlusSavingsEur = year2Savings,
            year2PlusSavingsPercent = year2Pct,
        )
    }

    private data class OngoingCostOutcome(
        val netCostEur: BigDecimal,
        val gasThermalKwh: BigDecimal?,
    )

    private fun computeOngoingAnnualCost(
        meterType: MeterType,
        annualConsumptionByRole: Map<RegisterRole, BigDecimal>,
        basePriceEurPerMonth: BigDecimal,
        workPriceCtPerKwh: BigDecimal?,
        workPriceHtCtPerKwh: BigDecimal?,
        workPriceNtCtPerKwh: BigDecimal?,
        feedInTariffCtPerKwh: BigDecimal?,
        gasZFactor: BigDecimal?,
        gasCalorificValueHs: BigDecimal?,
        waterPriceEurPerM3: BigDecimal?,
        wastewaterPriceEurPerM3: BigDecimal?,
        excludeWastewater: Boolean,
    ): OngoingCostOutcome? {
        if (basePriceEurPerMonth < BigDecimal.ZERO) return null
        val annualBase = basePriceEurPerMonth.multiply(TWELVE)

        return when (meterType) {
            MeterType.ELECTRICITY_SINGLE,
            MeterType.HEAT_KWH -> {
                val rateCt = workPriceCtPerKwh ?: return null
                if (rateCt < BigDecimal.ZERO) return null
                val role = if (meterType == MeterType.HEAT_KWH) RegisterRole.HEAT_ENERGY else RegisterRole.SINGLE_TARIFF
                val kwh = (annualConsumptionByRole[role] ?: BigDecimal.ZERO).coerceAtLeastZero()
                val energyEur = kwh.multiply(rateCt).divide(ONE_HUNDRED, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                OngoingCostOutcome(netCostEur = annualBase.add(energyEur), gasThermalKwh = null)
            }

            MeterType.ELECTRICITY_DUAL_HT_NT -> {
                val htCt = workPriceHtCtPerKwh ?: return null
                val ntCt = workPriceNtCtPerKwh ?: return null
                if (htCt < BigDecimal.ZERO || ntCt < BigDecimal.ZERO) return null
                val htKwh = (annualConsumptionByRole[RegisterRole.HIGH_TARIFF_HT] ?: BigDecimal.ZERO).coerceAtLeastZero()
                val ntKwh = (annualConsumptionByRole[RegisterRole.LOW_TARIFF_NT] ?: BigDecimal.ZERO).coerceAtLeastZero()
                val htEur = htKwh.multiply(htCt).divide(ONE_HUNDRED, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                val ntEur = ntKwh.multiply(ntCt).divide(ONE_HUNDRED, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                OngoingCostOutcome(netCostEur = annualBase.add(htEur).add(ntEur), gasThermalKwh = null)
            }

            MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> {
                val importCt = workPriceCtPerKwh ?: return null
                if (importCt < BigDecimal.ZERO) return null
                val feedInCt = (feedInTariffCtPerKwh ?: BigDecimal.ZERO).coerceAtLeastZero()
                val importKwh = (annualConsumptionByRole[RegisterRole.GRID_IMPORT] ?: BigDecimal.ZERO).coerceAtLeastZero()
                val feedInKwh = (annualConsumptionByRole[RegisterRole.PV_FEED_IN] ?: BigDecimal.ZERO).coerceAtLeastZero()
                val importEur = importKwh.multiply(importCt).divide(ONE_HUNDRED, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                val creditEur = feedInKwh.multiply(feedInCt).divide(ONE_HUNDRED, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                OngoingCostOutcome(netCostEur = annualBase.add(importEur).subtract(creditEur), gasThermalKwh = null)
            }

            MeterType.PV_FEED_IN_ONLY -> {
                val feedInCt = feedInTariffCtPerKwh ?: return null
                if (feedInCt < BigDecimal.ZERO) return null
                val feedInKwh = (annualConsumptionByRole[RegisterRole.PV_FEED_IN] ?: BigDecimal.ZERO).coerceAtLeastZero()
                val creditEur = feedInKwh.multiply(feedInCt).divide(ONE_HUNDRED, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                OngoingCostOutcome(netCostEur = annualBase.subtract(creditEur), gasThermalKwh = null)
            }

            MeterType.BALCONY_SOLAR -> null

            MeterType.GAS -> {
                val rateCt = workPriceCtPerKwh ?: return null
                val z = gasZFactor ?: return null
                val hs = gasCalorificValueHs ?: return null
                if (rateCt < BigDecimal.ZERO || z <= BigDecimal.ZERO || hs <= BigDecimal.ZERO) return null
                val volumeM3 = (annualConsumptionByRole[RegisterRole.GAS_VOLUME] ?: BigDecimal.ZERO).coerceAtLeastZero()
                val thermalKwh = GasConversionCalculator.convertM3ToKwhExact(
                    volumeM3 = volumeM3,
                    zFactor = z,
                    calorificValueHs = hs,
                )
                val energyEur = thermalKwh.multiply(rateCt).divide(ONE_HUNDRED, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                OngoingCostOutcome(netCostEur = annualBase.add(energyEur), gasThermalKwh = thermalKwh.roundReading())
            }

            MeterType.WATER_COLD,
            MeterType.WATER_HOT,
            MeterType.WATER_GARDEN -> {
                val freshRate = waterPriceEurPerM3 ?: return null
                if (freshRate < BigDecimal.ZERO) return null
                val wasteRate = if (excludeWastewater) {
                    BigDecimal.ZERO
                } else {
                    (wastewaterPriceEurPerM3 ?: BigDecimal.ZERO).coerceAtLeastZero()
                }
                val volumeM3 = (annualConsumptionByRole[RegisterRole.WATER_VOLUME] ?: BigDecimal.ZERO).coerceAtLeastZero()
                val waterEur = volumeM3.multiply(freshRate.add(wasteRate))
                OngoingCostOutcome(netCostEur = annualBase.add(waterEur), gasThermalKwh = null)
            }
        }
    }

    private fun computeSavingsPercent(
        savings: BigDecimal,
        baselineCost: BigDecimal,
    ): BigDecimal? {
        if (baselineCost <= BigDecimal.ZERO) return null
        return savings
            .multiply(ONE_HUNDRED)
            .divide(baselineCost, 1, RoundingMode.HALF_UP)
    }

    private fun divideMonthly(annual: BigDecimal, months: BigDecimal): BigDecimal =
        annual.divide(months, DomainMathConfig.CURRENCY_SCALE, DomainMathConfig.ROUNDING_MODE)

    private fun BigDecimal.coerceAtLeastZero(): BigDecimal =
        if (this < BigDecimal.ZERO) BigDecimal.ZERO else this
}
