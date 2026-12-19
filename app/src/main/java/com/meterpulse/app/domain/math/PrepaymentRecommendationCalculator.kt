package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.Contract
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

enum class RecommendationScope {
    /** Recommendation spreads remaining cycle cost across remaining installments in the active cycle. */
    REMAINING_CYCLE,

    /** All installments in the active cycle have already fallen due; recommendation targets the next cycle. */
    NEXT_CYCLE,
}

enum class RecommendationAction {
    INCREASE,
    DECREASE,
    ON_TRACK,
    SET_INITIAL,
}

/**
 * Deterministic, whole-Euro (`RoundingMode.CEILING`) monthly prepayment recommendation for an
 * active contract with a valid billing-cycle projection.
 */
data class PrepaymentRecommendation(
    val scope: RecommendationScope,
    val action: RecommendationAction,
    val recommendedMonthlyEur: BigDecimal,
    val currentMonthlyPrepaymentEur: BigDecimal,
    val deltaEur: BigDecimal,
    val paidInstallments: Int,
    val remainingInstallments: Int,
    val totalInstallments: Int,
    val paidPrepaymentsSoFarEur: BigDecimal,
    val remainingNeededEur: BigDecimal,
    val isAlreadyCovered: Boolean,
) {
    /** True when the user should consider adjusting their monthly prepayment (used for Overview). */
    val requiresAttention: Boolean
        get() = isAlreadyCovered ||
            action == RecommendationAction.INCREASE ||
            action == RecommendationAction.DECREASE
}

object PrepaymentRecommendationCalculator {

    val DEFAULT_SIGNIFICANCE_THRESHOLD_EUR: BigDecimal = BigDecimal("5.00")

    fun calculate(
        status: PrepaymentTrafficLight,
        billingCycle: DateRange?,
        asOfDate: LocalDate,
        anchorContract: Contract?,
        sortedPeriods: List<ResolvedTariffPeriod>,
        projectedNetCostEur: BigDecimal?,
        significanceThresholdEur: BigDecimal = DEFAULT_SIGNIFICANCE_THRESHOLD_EUR,
    ): PrepaymentRecommendation? {
        if (
            billingCycle == null ||
            anchorContract == null ||
            projectedNetCostEur == null ||
            sortedPeriods.isEmpty()
        ) {
            return null
        }
        if (
            status == PrepaymentTrafficLight.INSUFFICIENT_DATA ||
            status == PrepaymentTrafficLight.NO_CONTRACT_DATA ||
            status == PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA
        ) {
            return null
        }

        val totalInstallments = anchorContract.prepaymentMonthsPerYear.coerceIn(1, 12)
        val installmentDates = List(totalInstallments) { index ->
            billingCycle.startInclusive.plusMonths(index.toLong())
        }

        val paidDates = installmentDates.filter { !it.isAfter(asOfDate) }
        val paidInstallments = paidDates.size
        val remainingInstallments = totalInstallments - paidInstallments

        val paidSoFarExact = paidDates.fold(BigDecimal.ZERO) { acc, date ->
            val period = resolvePeriodForDate(date, sortedPeriods)
            acc.add(period?.period?.monthlyPrepaymentEur ?: BigDecimal.ZERO)
        }
        val paidPrepaymentsSoFarEur = paidSoFarExact.roundCurrency()

        val currentPeriod = resolvePeriodForDate(asOfDate, sortedPeriods)
        val currentMonthlyPrepaymentEur =
            (currentPeriod?.period?.monthlyPrepaymentEur ?: BigDecimal.ZERO).roundCurrency()

        val rawRemainingNeeded = projectedNetCostEur.subtract(paidPrepaymentsSoFarEur)
        val remainingNeededEur = if (rawRemainingNeeded <= BigDecimal.ZERO) {
            BigDecimal.ZERO.roundCurrency()
        } else {
            rawRemainingNeeded.roundCurrency()
        }

        val scope: RecommendationScope
        val recommendedMonthlyEur: BigDecimal
        val isAlreadyCovered: Boolean

        if (remainingInstallments > 0) {
            scope = RecommendationScope.REMAINING_CYCLE
            isAlreadyCovered = remainingNeededEur.compareTo(BigDecimal.ZERO) == 0 &&
                (paidPrepaymentsSoFarEur > BigDecimal.ZERO || currentMonthlyPrepaymentEur > BigDecimal.ZERO)
            recommendedMonthlyEur = if (remainingNeededEur <= BigDecimal.ZERO) {
                BigDecimal.ZERO
            } else {
                remainingNeededEur.divide(
                    BigDecimal.valueOf(remainingInstallments.toLong()),
                    0,
                    RoundingMode.CEILING,
                )
            }
        } else {
            scope = RecommendationScope.NEXT_CYCLE
            isAlreadyCovered = false
            recommendedMonthlyEur = if (projectedNetCostEur <= BigDecimal.ZERO) {
                BigDecimal.ZERO
            } else {
                projectedNetCostEur.divide(
                    BigDecimal.valueOf(totalInstallments.toLong()),
                    0,
                    RoundingMode.CEILING,
                )
            }
        }

        val deltaEur = recommendedMonthlyEur
            .subtract(currentMonthlyPrepaymentEur)
            .roundCurrency()

        val threshold = significanceThresholdEur.abs()
        val action = when {
            currentMonthlyPrepaymentEur <= BigDecimal.ZERO -> {
                if (recommendedMonthlyEur > BigDecimal.ZERO) {
                    RecommendationAction.SET_INITIAL
                } else {
                    RecommendationAction.ON_TRACK
                }
            }
            isAlreadyCovered -> RecommendationAction.DECREASE
            deltaEur >= threshold || (status == PrepaymentTrafficLight.DEFICIT && deltaEur > BigDecimal.ZERO) ->
                RecommendationAction.INCREASE
            deltaEur <= threshold.negate() ->
                RecommendationAction.DECREASE
            else -> RecommendationAction.ON_TRACK
        }

        return PrepaymentRecommendation(
            scope = scope,
            action = action,
            recommendedMonthlyEur = recommendedMonthlyEur,
            currentMonthlyPrepaymentEur = currentMonthlyPrepaymentEur,
            deltaEur = deltaEur,
            paidInstallments = paidInstallments,
            remainingInstallments = remainingInstallments,
            totalInstallments = totalInstallments,
            paidPrepaymentsSoFarEur = paidPrepaymentsSoFarEur,
            remainingNeededEur = remainingNeededEur,
            isAlreadyCovered = isAlreadyCovered,
        )
    }

    private fun resolvePeriodForDate(
        date: LocalDate,
        sortedPeriods: List<ResolvedTariffPeriod>,
    ): ResolvedTariffPeriod? =
        sortedPeriods.firstOrNull { it.period.covers(date) }
            ?: sortedPeriods.lastOrNull { !it.period.validFrom.isAfter(date) }
            ?: sortedPeriods.firstOrNull()
}
