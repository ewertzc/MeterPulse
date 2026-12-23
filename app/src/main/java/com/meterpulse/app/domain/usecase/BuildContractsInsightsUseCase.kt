package com.meterpulse.app.domain.usecase

import com.meterpulse.app.domain.math.BillingCycleResolver
import com.meterpulse.app.domain.math.DateRange
import com.meterpulse.app.domain.math.DomainMathConfig
import com.meterpulse.app.domain.math.PrepaymentProjectionResult
import com.meterpulse.app.domain.math.PrepaymentRecommendation
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.math.RecommendationAction
import com.meterpulse.app.domain.math.RecommendationScope
import com.meterpulse.app.domain.math.roundCurrency
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.TariffPeriod
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class ActiveContractMixInput(
    val medium: UtilityMedium,
    val meterType: MeterType,
    val contractWithPeriods: ContractWithPeriods,
)

data class PrepaymentMixSegment(
    val medium: UtilityMedium,
    val monthlyPrepaymentEur: BigDecimal,
    val shareFraction: Float,
    val sharePercent: Int,
)

data class ContractsPrepaymentHeroSummary(
    val totalMonthlyPrepaymentEur: BigDecimal,
    val totalAnnualPrepaymentEur: BigDecimal,
    val activeContractCount: Int,
    val contractsWithPrepaymentCount: Int,
    val hasMixedInstallmentSchedules: Boolean,
    val segments: List<PrepaymentMixSegment>,
) {
    val hasPositivePrepayments: Boolean
        get() = totalMonthlyPrepaymentEur > BigDecimal.ZERO && segments.isNotEmpty()
}

data class ContractCycleProgress(
    val cycleRange: DateRange,
    val totalDays: Long,
    val elapsedDays: Long,
    val remainingDays: Long,
    val progressFraction: Float,
    val progressPercent: Int,
)

enum class PrepaymentScaleTone {
    CREDIT_OR_ON_TRACK,
    MILD_INCREASE,
    DEFICIT_INCREASE,
}

data class PrepaymentScaleModel(
    val currentMonthlyEur: BigDecimal,
    val recommendedMonthlyEur: BigDecimal,
    val deltaEur: BigDecimal,
    val currentFraction: Float,
    val recommendedFraction: Float,
    val tone: PrepaymentScaleTone,
    val action: RecommendationAction,
    val scope: RecommendationScope,
    val remainingInstallments: Int,
    val isAlreadyCovered: Boolean,
) {
    val hasVisualComparison: Boolean
        get() = currentMonthlyEur > BigDecimal.ZERO || recommendedMonthlyEur > BigDecimal.ZERO
}

data class ContractCardInsights(
    val activePeriod: TariffPeriod? = null,
    val upcomingPeriodStartDate: LocalDate? = null,
    val cycleProgress: ContractCycleProgress? = null,
    val prepaymentScale: PrepaymentScaleModel? = null,
)

object BuildContractsInsightsUseCase {

    fun buildHeroSummary(
        activeUtilityContracts: List<ActiveContractMixInput>,
        asOfDate: LocalDate,
    ): ContractsPrepaymentHeroSummary? {
        val eligible = activeUtilityContracts.filter { input ->
            !input.meterType.isBalconySolar &&
                input.contractWithPeriods.contract.isActive &&
                !input.contractWithPeriods.isExpired(asOfDate)
        }
        if (eligible.isEmpty()) return null

        val monthlyByMedium = HashMap<UtilityMedium, BigDecimal>()
        var totalMonthlyExact = BigDecimal.ZERO
        var totalAnnualExact = BigDecimal.ZERO
        var contractsWithPrepayment = 0
        var hasNonStandardSchedule = false

        for (item in eligible) {
            val contract = item.contractWithPeriods.contract
            if (contract.prepaymentMonthsPerYear != 12) {
                hasNonStandardSchedule = true
            }
            val currentPeriod = resolveCurrentEffectivePeriod(item.contractWithPeriods.tariffPeriods, asOfDate)
            val monthly = (currentPeriod?.monthlyPrepaymentEur ?: BigDecimal.ZERO)
                .max(BigDecimal.ZERO)
                .roundCurrency()
            if (monthly > BigDecimal.ZERO) {
                contractsWithPrepayment++
                totalMonthlyExact = totalMonthlyExact.add(monthly)
                val annual = monthly.multiply(BigDecimal.valueOf(contract.prepaymentMonthsPerYear.toLong()))
                totalAnnualExact = totalAnnualExact.add(annual)
                monthlyByMedium[item.medium] = (monthlyByMedium[item.medium] ?: BigDecimal.ZERO).add(monthly)
            }
        }

        val totalMonthly = totalMonthlyExact.roundCurrency()
        val totalAnnual = totalAnnualExact.roundCurrency()

        val segments = if (totalMonthly > BigDecimal.ZERO) {
            monthlyByMedium.entries
                .filter { (_, amount) -> amount > BigDecimal.ZERO }
                .sortedWith(
                    compareByDescending<Map.Entry<UtilityMedium, BigDecimal>> { it.value }
                        .thenBy { it.key.ordinal },
                )
                .map { (medium, amount) ->
                    val exactShare = amount.divide(
                        totalMonthlyExact,
                        DomainMathConfig.INTERMEDIATE_SCALE,
                        DomainMathConfig.ROUNDING_MODE,
                    )
                    val fraction = exactShare.toFloat()
                        .takeIf { it.isFinite() }
                        ?.coerceIn(0f, 1f)
                        ?: 0f
                    val percent = exactShare
                        .multiply(BigDecimal(100))
                        .setScale(0, RoundingMode.HALF_UP)
                        .toInt()
                        .coerceIn(0, 100)
                    PrepaymentMixSegment(
                        medium = medium,
                        monthlyPrepaymentEur = amount.roundCurrency(),
                        shareFraction = fraction,
                        sharePercent = percent,
                    )
                }
        } else {
            emptyList()
        }

        return ContractsPrepaymentHeroSummary(
            totalMonthlyPrepaymentEur = totalMonthly,
            totalAnnualPrepaymentEur = totalAnnual,
            activeContractCount = eligible.size,
            contractsWithPrepaymentCount = contractsWithPrepayment,
            hasMixedInstallmentSchedules = hasNonStandardSchedule,
            segments = segments,
        )
    }

    fun computeCycleProgress(
        contract: Contract,
        asOfDate: LocalDate,
    ): ContractCycleProgress {
        val cycle = BillingCycleResolver.resolveBillingCycle(
            anchorMonth = contract.billingCycleStartMonth,
            anchorDay = contract.billingCycleStartDay,
            asOfDate = asOfDate,
        )
        val totalDays = cycle.dayCount.coerceAtLeast(1L)
        val remainingDays = ChronoUnit.DAYS.between(asOfDate, cycle.endInclusive).coerceIn(0L, totalDays)
        val elapsedDays = (totalDays - remainingDays).coerceIn(0L, totalDays)
        val fraction = (elapsedDays.toFloat() / totalDays.toFloat())
            .takeIf { it.isFinite() }
            ?.coerceIn(0f, 1f)
            ?: 0f
        val percent = BigDecimal.valueOf(elapsedDays * 100L)
            .divide(BigDecimal.valueOf(totalDays), 0, RoundingMode.HALF_UP)
            .toInt()
            .coerceIn(0, 100)

        return ContractCycleProgress(
            cycleRange = cycle,
            totalDays = totalDays,
            elapsedDays = elapsedDays,
            remainingDays = remainingDays,
            progressFraction = fraction,
            progressPercent = percent,
        )
    }

    fun buildPrepaymentScale(
        recommendation: PrepaymentRecommendation?,
        trafficLight: PrepaymentTrafficLight?,
    ): PrepaymentScaleModel? {
        if (recommendation == null) return null

        val current = recommendation.currentMonthlyPrepaymentEur.max(BigDecimal.ZERO).roundCurrency()
        val recommended = recommendation.recommendedMonthlyEur.max(BigDecimal.ZERO).roundCurrency()
        val maxVal = maxOf(current, recommended)

        val currentFraction = if (maxVal > BigDecimal.ZERO) {
            current.divide(maxVal, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                .toFloat()
                .takeIf { it.isFinite() }
                ?.coerceIn(0f, 1f)
                ?: 0f
        } else {
            0f
        }
        val recommendedFraction = if (maxVal > BigDecimal.ZERO) {
            recommended.divide(maxVal, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                .toFloat()
                .takeIf { it.isFinite() }
                ?.coerceIn(0f, 1f)
                ?: 0f
        } else {
            0f
        }

        val tone = when {
            recommendation.isAlreadyCovered -> PrepaymentScaleTone.CREDIT_OR_ON_TRACK
            recommendation.action == RecommendationAction.DECREASE -> PrepaymentScaleTone.CREDIT_OR_ON_TRACK
            recommendation.action == RecommendationAction.ON_TRACK -> PrepaymentScaleTone.CREDIT_OR_ON_TRACK
            recommendation.action == RecommendationAction.SET_INITIAL -> PrepaymentScaleTone.MILD_INCREASE
            trafficLight == PrepaymentTrafficLight.DEFICIT -> PrepaymentScaleTone.DEFICIT_INCREASE
            else -> PrepaymentScaleTone.MILD_INCREASE
        }

        return PrepaymentScaleModel(
            currentMonthlyEur = current,
            recommendedMonthlyEur = recommended,
            deltaEur = recommendation.deltaEur,
            currentFraction = currentFraction,
            recommendedFraction = recommendedFraction,
            tone = tone,
            action = recommendation.action,
            scope = recommendation.scope,
            remainingInstallments = recommendation.remainingInstallments,
            isAlreadyCovered = recommendation.isAlreadyCovered,
        )
    }

    fun resolveActiveTariffPeriod(
        periods: List<TariffPeriod>,
        asOfDate: LocalDate,
    ): TariffPeriod? {
        if (periods.isEmpty()) return null
        return resolveCurrentEffectivePeriod(periods, asOfDate)
            ?: periods.minByOrNull { it.validFrom }
    }

    fun findUpcomingPeriodStart(
        periods: List<TariffPeriod>,
        asOfDate: LocalDate,
    ): LocalDate? = periods
        .asSequence()
        .map { it.validFrom }
        .filter { it.isAfter(asOfDate) }
        .minOrNull()

    fun buildCardInsights(
        contractWithPeriods: ContractWithPeriods,
        meterType: MeterType,
        isExpiredOrArchived: Boolean,
        projection: PrepaymentProjectionResult?,
        asOfDate: LocalDate,
    ): ContractCardInsights {
        val periods = contractWithPeriods.tariffPeriods
        val activePeriod = resolveActiveTariffPeriod(periods, asOfDate)
        val upcomingStart = if (isExpiredOrArchived) {
            null
        } else {
            findUpcomingPeriodStart(periods, asOfDate)
        }
        val showRunningMetrics = !isExpiredOrArchived &&
            !meterType.isBalconySolar &&
            contractWithPeriods.contract.isActive

        val cycleProgress = if (showRunningMetrics) {
            computeCycleProgress(contractWithPeriods.contract, asOfDate)
        } else {
            null
        }
        val prepaymentScale = if (showRunningMetrics) {
            buildPrepaymentScale(
                recommendation = projection?.prepaymentRecommendation,
                trafficLight = projection?.status,
            )
        } else {
            null
        }

        return ContractCardInsights(
            activePeriod = activePeriod,
            upcomingPeriodStartDate = upcomingStart,
            cycleProgress = cycleProgress,
            prepaymentScale = prepaymentScale,
        )
    }

    private fun resolveCurrentEffectivePeriod(
        periods: List<TariffPeriod>,
        asOfDate: LocalDate,
    ): TariffPeriod? {
        if (periods.isEmpty()) return null
        return periods
            .filter { it.covers(asOfDate) }
            .maxByOrNull { it.validFrom }
            ?: periods
                .filter { !it.validFrom.isAfter(asOfDate) }
                .maxByOrNull { it.validFrom }
    }
}
