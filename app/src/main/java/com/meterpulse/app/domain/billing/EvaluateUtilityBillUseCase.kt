package com.meterpulse.app.domain.billing

import com.meterpulse.app.domain.math.BillingCycleResolver
import com.meterpulse.app.domain.math.BonusAllocationMode
import com.meterpulse.app.domain.math.ConsumptionInterpolator
import com.meterpulse.app.domain.math.ConsumptionTimeline
import com.meterpulse.app.domain.math.CostCalculationStatus
import com.meterpulse.app.domain.math.DateRange
import com.meterpulse.app.domain.math.DomainMathConfig
import com.meterpulse.app.domain.math.RegisterReadingSegment
import com.meterpulse.app.domain.math.TariffCostCalculator
import com.meterpulse.app.domain.math.roundCurrency
import com.meterpulse.app.domain.math.roundReading
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * Pure-Kotlin deterministic utility bill verifier ("Stimmt meine Jahresrechnung?").
 *
 * Zero `android.*` imports; all currency and quantity math uses [BigDecimal] with
 * [RoundingMode.HALF_UP]. Reuses [ConsumptionInterpolator], [TariffCostCalculator]
 * (with [BonusAllocationMode.ONCE_PER_BILLING_YEAR]), and [BillingCycleResolver].
 */
object EvaluateUtilityBillUseCase {

    // Verdict thresholds (exact contract)
    val COST_MATCH_EUR: BigDecimal = BigDecimal("5.00")
    val COST_MATCH_PERCENT: BigDecimal = BigDecimal("1.0")
    val COST_MINOR_EUR: BigDecimal = BigDecimal("25.00")
    val COST_MINOR_PERCENT: BigDecimal = BigDecimal("5.0")

    val CONSUMPTION_MATCH_PERCENT: BigDecimal = BigDecimal("2.0")
    val CONSUMPTION_MINOR_PERCENT: BigDecimal = BigDecimal("5.0")

    val PREPAYMENT_MATCH_EUR: BigDecimal = BigDecimal("1.00")
    val PREPAYMENT_MINOR_EUR: BigDecimal = BigDecimal("5.00")

    private val ONE_HUNDRED = BigDecimal("100")
    private val SINGLE_BILLING_YEAR_MAX_DAYS = 366L
    private val DISPROPORTIONATE_RATE_GAP_PERCENT = BigDecimal("3.0")
    private val PARTIAL_COVERAGE_WARNING_RATIO = BigDecimal("0.95")

    /**
     * Resolves the smart default billing period and 1-tap quick presets for [contractWithPeriods]:
     * - Ended/past contracts (`isExpired(asOfDate)`): exact contract validity span (`min(validFrom)..max(validUntil)`).
     * - Active contracts: last completed billing cycle when measured readings (`coveredDays > 0`) AND
     *   tariff overlap with this contract exist; otherwise the current billing cycle.
     */
    fun resolveDefaultPeriod(
        contractWithPeriods: ContractWithPeriods,
        meterType: MeterType,
        supplyPointMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
        asOfDate: LocalDate,
    ): BillCheckPeriodSelection {
        val contract = contractWithPeriods.contract
        val timelinesByRole = buildTimelinesByRole(supplyPointMeters, allReadings)
        val primaryRoles = primaryRolesFor(meterType)

        val currentCycle = BillingCycleResolver.resolveBillingCycle(
            anchorMonth = contract.billingCycleStartMonth,
            anchorDay = contract.billingCycleStartDay,
            asOfDate = asOfDate,
        )
        val previousCycle = BillingCycleResolver.resolveBillingCycle(
            anchorMonth = contract.billingCycleStartMonth,
            anchorDay = contract.billingCycleStartDay,
            asOfDate = currentCycle.startInclusive.minusDays(1),
        )

        val isExpired = contractWithPeriods.isExpired(asOfDate)
        val contractSpan = resolveContractDurationSpan(contractWithPeriods, asOfDate)

        if (isExpired && contractSpan != null) {
            val presets = buildList {
                add(BillCheckPeriodPreset(BillCheckPeriodPresetKind.CONTRACT_DURATION, contractSpan))
                if (previousCycle != contractSpan && hasTariffOverlap(contractWithPeriods, previousCycle)) {
                    add(BillCheckPeriodPreset(BillCheckPeriodPresetKind.LAST_COMPLETED_CYCLE, previousCycle))
                }
            }
            return BillCheckPeriodSelection(
                defaultRange = contractSpan,
                defaultPresetKind = BillCheckPeriodPresetKind.CONTRACT_DURATION,
                presets = presets,
            )
        }

        val prevHasReadings = primaryRoles.any { role ->
            val timeline = timelinesByRole[role] ?: return@any false
            ConsumptionInterpolator.consumptionForRange(timeline, previousCycle).coveredDays > 0L
        }
        val prevHasTariffOverlap = hasTariffOverlap(contractWithPeriods, previousCycle)
        val usePreviousAsDefault = prevHasReadings && prevHasTariffOverlap

        val cappedToTodayEnd = if (asOfDate.isBefore(currentCycle.endInclusive)) asOfDate else currentCycle.endInclusive
        val currentCycleUpToToday = if (cappedToTodayEnd.isBefore(currentCycle.startInclusive)) {
            DateRange(currentCycle.startInclusive, currentCycle.startInclusive)
        } else {
            DateRange(currentCycle.startInclusive, cappedToTodayEnd)
        }
        val effectiveCurrentCycle = clampToContractEndIfFixedTerm(currentCycleUpToToday, contractWithPeriods)

        val presets = buildList {
            if (prevHasReadings || prevHasTariffOverlap) {
                add(BillCheckPeriodPreset(BillCheckPeriodPresetKind.LAST_COMPLETED_CYCLE, previousCycle))
            }
            add(BillCheckPeriodPreset(BillCheckPeriodPresetKind.CURRENT_CYCLE, effectiveCurrentCycle))
            if (contractSpan != null && contractSpan != previousCycle && contractSpan != effectiveCurrentCycle) {
                add(BillCheckPeriodPreset(BillCheckPeriodPresetKind.CONTRACT_DURATION, contractSpan))
            }
        }

        return if (usePreviousAsDefault) {
            BillCheckPeriodSelection(
                defaultRange = previousCycle,
                defaultPresetKind = BillCheckPeriodPresetKind.LAST_COMPLETED_CYCLE,
                presets = presets,
            )
        } else {
            BillCheckPeriodSelection(
                defaultRange = effectiveCurrentCycle,
                defaultPresetKind = BillCheckPeriodPresetKind.CURRENT_CYCLE,
                presets = presets,
            )
        }
    }

    /**
     * Resolves the recommended default consumption input unit for [meterType] and [contractWithPeriods].
     * For [MeterType.GAS], defaults to `kWh` whenever gas conversion factors (`z` and `H_s`) are
     * configured for [range] (or on the contract), falling back automatically to `m³` otherwise.
     */
    fun resolveDefaultConsumptionUnit(
        meterType: MeterType,
        contractWithPeriods: ContractWithPeriods,
        range: DateRange? = null,
    ): MeasurementUnit {
        if (meterType != MeterType.GAS) {
            return meterType.defaultRegisterRoles.first().unit
        }
        return if (hasGasConversionFactors(contractWithPeriods, range)) {
            MeasurementUnit.KWH
        } else {
            MeasurementUnit.CUBIC_METER
        }
    }

    fun hasGasConversionFactors(
        contractWithPeriods: ContractWithPeriods,
        range: DateRange? = null,
    ): Boolean {
        val periods = contractWithPeriods.tariffPeriods
        if (periods.isEmpty()) return false
        val relevant = if (range != null) {
            periods.filter { period ->
                val end = period.validUntil ?: range.endInclusive
                !end.isBefore(period.validFrom) &&
                    DateRange(period.validFrom, end).intersect(range) != null
            }
        } else {
            periods
        }
        val target = relevant.ifEmpty { periods }
        return target.all { p ->
            val z = p.gasZFactor
            val hs = p.gasCalorificValueHs
            z != null && z > BigDecimal.ZERO && hs != null && hs > BigDecimal.ZERO
        }
    }

    /**
     * Evaluates [input] deterministically against all meters of [input.supplyPointId] (preserving
     * meter replacement continuity) and [targetContract]'s tariff periods.
     */
    fun evaluate(
        input: BillCheckInput,
        meterType: MeterType,
        targetContract: ContractWithPeriods,
        supplyPointMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
    ): BillCheckResult {
        val range = input.range
        val totalDays = range.dayCount
        val nativeUnit = meterType.defaultRegisterRoles.first().unit

        if (meterType.isBalconySolar) {
            return BillCheckResult(
                contractId = input.contractId,
                supplyPointId = input.supplyPointId,
                meterType = meterType,
                range = range,
                totalDays = totalDays,
                coveredDays = 0L,
                isInterpolated = false,
                verdict = BillCheckVerdict.INSUFFICIENT_DATA,
                consumptionUnit = nativeUnit,
                consumption = BillMetricComparison(),
                grossCost = BillMetricComparison(),
                prepayments = BillMetricComparison(),
                balance = BillMetricComparison(),
                breakdown = BillCheckCostBreakdown(
                    energyCostEur = null,
                    htCostEur = null,
                    ntCostEur = null,
                    freshWaterCostEur = null,
                    wastewaterCostEur = null,
                    baseCostEur = null,
                    bonusCreditEur = null,
                    feedInCreditEur = null,
                    grossSupplyCostEur = null,
                    netCostEur = null,
                    gasRawM3 = null,
                    gasThermalKwh = null,
                    gasZFactor = null,
                    gasCalorificValueHs = null,
                    costStatus = CostCalculationStatus.NO_TARIFF_DATA,
                    coveredTariffDays = 0L,
                    uncoveredTariffDays = totalDays,
                ),
                findings = emptyList(),
                isExcludedBalconySolar = true,
            )
        }

        val timelinesByRole = buildTimelinesByRole(supplyPointMeters, allReadings)
        val contractList = listOf(targetContract)
        val billingCycleOverride = if (totalDays <= SINGLE_BILLING_YEAR_MAX_DAYS) range else null

        val costResult = TariffCostCalculator.calculatePeriodCost(
            range = range,
            meterType = meterType,
            timelinesByRole = timelinesByRole,
            contracts = contractList,
            bonusAllocationMode = BonusAllocationMode.ONCE_PER_BILLING_YEAR,
            billingCycleOverride = billingCycleOverride,
        )

        val expectedPrepaymentsEur = TariffCostCalculator.calculateExpectedPrepayments(
            range = range,
            contracts = contractList,
        )

        val coveredDays = computePrimaryCoveredDays(meterType, timelinesByRole, range)
        val isInterpolated = detectBoundaryInterpolation(meterType, timelinesByRole, range)
        val hasReadings = coveredDays > 0L

        val consumptionUnit = resolveComparisonUnit(
            meterType = meterType,
            requestedUnit = input.billedConsumptionUnit,
            hasGasThermalKwh = costResult.gasThermalKwh != null,
        )

        // Expected gas conversion metadata from covered slices (for transparent breakdown)
        val (gasZFactor, gasHs) = resolveRepresentativeGasFactors(targetContract, range)

        // 1. Consumption evaluation
        val expectedConsumptionForUnit: BigDecimal? = if (!hasReadings) {
            null
        } else if (meterType == MeterType.GAS && consumptionUnit == MeasurementUnit.KWH) {
            costResult.gasThermalKwh
        } else {
            costResult.totalRawConsumption
        }

        var htComparison: BillMetricComparison? = null
        var ntComparison: BillMetricComparison? = null
        val effectiveBilledTotalConsumption: BigDecimal?
        val consumptionVerdicts = mutableListOf<BillCheckDimensionVerdict>()
        var missingExpectedForEnteredField = false

        if (meterType == MeterType.ELECTRICITY_DUAL_HT_NT) {
            val expectedHt = if (hasReadings) {
                (costResult.rawConsumptionByRole[RegisterRole.HIGH_TARIFF_HT] ?: BigDecimal.ZERO).roundReading()
            } else {
                null
            }
            val expectedNt = if (hasReadings) {
                (costResult.rawConsumptionByRole[RegisterRole.LOW_TARIFF_NT] ?: BigDecimal.ZERO).roundReading()
            } else {
                null
            }
            val billedHt = input.billedConsumptionHtKwh?.roundReading()
            val billedNt = input.billedConsumptionNtKwh?.roundReading()

            htComparison = buildConsumptionComparison(expectedHt, billedHt)
            ntComparison = buildConsumptionComparison(expectedNt, billedNt)

            if (billedHt != null) {
                val v = htComparison.verdict
                if (v != null) consumptionVerdicts.add(v) else missingExpectedForEnteredField = true
            }
            if (billedNt != null) {
                val v = ntComparison.verdict
                if (v != null) consumptionVerdicts.add(v) else missingExpectedForEnteredField = true
            }

            effectiveBilledTotalConsumption = when {
                billedHt != null && billedNt != null -> billedHt.add(billedNt).roundReading()
                input.billedConsumptionTotal != null -> input.billedConsumptionTotal.roundReading()
                else -> null
            }
        } else {
            effectiveBilledTotalConsumption = input.billedConsumptionTotal?.roundReading()
        }

        val totalConsumptionComparison = buildConsumptionComparison(
            expected = expectedConsumptionForUnit,
            billed = effectiveBilledTotalConsumption,
        )
        if (effectiveBilledTotalConsumption != null) {
            val v = totalConsumptionComparison.verdict
            if (v != null) {
                consumptionVerdicts.add(v)
            } else {
                missingExpectedForEnteredField = true
            }
        }
        val combinedConsumptionVerdict = worstDimensionVerdict(consumptionVerdicts)

        // 2. Gross delivery cost evaluation
        // For consumption meters: compare against grossCostEur (delivery cost incl. base - bonus, excl. separate grid feed-in).
        // For PV_FEED_IN_ONLY: compare against expected credit payout (feedInCredit - base + bonus = -netCost).
        val rawExpectedSupplyCost = when (meterType) {
            MeterType.PV_FEED_IN_ONLY -> costResult.netCostEur?.negate()?.roundCurrency()
            else -> costResult.grossCostEur
        }
        val expectedCostForComparison = if (hasReadings) rawExpectedSupplyCost else null
        val billedCostRounded = input.billedGrossCostEur?.roundCurrency()
        val costComparison = buildCostComparison(
            expected = expectedCostForComparison,
            billed = billedCostRounded,
        )
        if (billedCostRounded != null && costComparison.verdict == null) {
            missingExpectedForEnteredField = true
        }

        // 3. Prepayments evaluation (can be evaluated from tariff periods even if readings are missing)
        val billedPrepaymentsRounded = input.billedPrepaymentsEur?.roundCurrency()
        val prepaymentComparison = buildPrepaymentComparison(
            expected = expectedPrepaymentsEur,
            billed = billedPrepaymentsRounded,
        )
        if (billedPrepaymentsRounded != null && prepaymentComparison.verdict == null) {
            missingExpectedForEnteredField = true
        }

        // 4. Balance ("Saldo"): positive = credit (Guthaben), negative = deficit (Nachzahlung)
        val expectedBalanceEur = if (expectedCostForComparison != null && expectedPrepaymentsEur != null) {
            if (meterType == MeterType.PV_FEED_IN_ONLY) {
                expectedCostForComparison.subtract(expectedPrepaymentsEur).roundCurrency()
            } else {
                expectedPrepaymentsEur.subtract(expectedCostForComparison).roundCurrency()
            }
        } else {
            null
        }
        val billedBalanceEur = if (billedCostRounded != null && billedPrepaymentsRounded != null) {
            if (meterType == MeterType.PV_FEED_IN_ONLY) {
                billedCostRounded.subtract(billedPrepaymentsRounded).roundCurrency()
            } else {
                billedPrepaymentsRounded.subtract(billedCostRounded).roundCurrency()
            }
        } else {
            null
        }
        val balanceDelta = if (expectedBalanceEur != null && billedBalanceEur != null) {
            billedBalanceEur.subtract(expectedBalanceEur).roundCurrency()
        } else {
            null
        }
        val balanceComparison = BillMetricComparison(
            expected = expectedBalanceEur,
            billed = billedBalanceEur,
            delta = balanceDelta,
            deltaPercent = null,
            verdict = null,
        )

        // 5. Aggregate overall verdict
        val allEvaluatedVerdicts = buildList {
            combinedConsumptionVerdict?.let(::add)
            costComparison.verdict?.let(::add)
            prepaymentComparison.verdict?.let(::add)
        }
        val worstEvaluated = worstDimensionVerdict(allEvaluatedVerdicts)

        val overallVerdict = when {
            !input.hasAnyBilledValue -> BillCheckVerdict.INSUFFICIENT_DATA
            worstEvaluated == BillCheckDimensionVerdict.CHECK_REQUIRED -> BillCheckVerdict.CHECK_REQUIRED
            worstEvaluated == BillCheckDimensionVerdict.MINOR_DEVIATION -> BillCheckVerdict.MINOR_DEVIATION
            worstEvaluated == BillCheckDimensionVerdict.MATCH && !missingExpectedForEnteredField ->
                BillCheckVerdict.MATCH
            else -> BillCheckVerdict.INSUFFICIENT_DATA
        }

        // 6. Structured rule-based findings (ordered by priority)
        val findings = buildFindings(
            meterType = meterType,
            consumptionUnit = consumptionUnit,
            totalDays = totalDays,
            coveredDays = coveredDays,
            isInterpolated = isInterpolated,
            costStatus = costResult.status,
            uncoveredTariffDays = costResult.uncoveredTariffDays,
            totalConsumption = totalConsumptionComparison,
            combinedConsumptionVerdict = combinedConsumptionVerdict,
            htComparison = htComparison,
            ntComparison = ntComparison,
            costComparison = costComparison,
            prepaymentComparison = prepaymentComparison,
        )

        val breakdown = BillCheckCostBreakdown(
            energyCostEur = costResult.energyCostEur,
            htCostEur = costResult.htCostEur,
            ntCostEur = costResult.ntCostEur,
            freshWaterCostEur = costResult.freshWaterCostEur,
            wastewaterCostEur = costResult.wastewaterCostEur,
            baseCostEur = costResult.baseCostEur,
            bonusCreditEur = costResult.bonusCreditEur,
            feedInCreditEur = costResult.feedInCreditEur,
            grossSupplyCostEur = costResult.grossCostEur,
            netCostEur = costResult.netCostEur,
            gasRawM3 = if (meterType == MeterType.GAS && hasReadings) costResult.totalRawConsumption else null,
            gasThermalKwh = if (meterType == MeterType.GAS && hasReadings) costResult.gasThermalKwh else null,
            gasZFactor = if (meterType == MeterType.GAS) gasZFactor else null,
            gasCalorificValueHs = if (meterType == MeterType.GAS) gasHs else null,
            costStatus = costResult.status,
            coveredTariffDays = costResult.coveredTariffDays,
            uncoveredTariffDays = costResult.uncoveredTariffDays,
        )

        return BillCheckResult(
            contractId = input.contractId,
            supplyPointId = input.supplyPointId,
            meterType = meterType,
            range = range,
            totalDays = totalDays,
            coveredDays = coveredDays,
            isInterpolated = isInterpolated,
            verdict = overallVerdict,
            consumptionUnit = consumptionUnit,
            consumption = totalConsumptionComparison,
            htConsumption = htComparison,
            ntConsumption = ntComparison,
            expectedGasRawM3 = if (meterType == MeterType.GAS && hasReadings) costResult.totalRawConsumption else null,
            expectedGasThermalKwh = if (meterType == MeterType.GAS && hasReadings) costResult.gasThermalKwh else null,
            grossCost = costComparison,
            prepayments = prepaymentComparison,
            balance = balanceComparison,
            breakdown = breakdown,
            findings = findings,
        )
    }

    private fun buildConsumptionComparison(
        expected: BigDecimal?,
        billed: BigDecimal?,
    ): BillMetricComparison {
        if (expected == null || billed == null) {
            return BillMetricComparison(expected = expected, billed = billed)
        }
        val delta = billed.subtract(expected).roundReading()
        val deltaPercent = computeDeltaPercent(delta, expected)
        val verdict = classifyConsumption(delta, expected, deltaPercent)
        return BillMetricComparison(
            expected = expected,
            billed = billed,
            delta = delta,
            deltaPercent = deltaPercent,
            verdict = verdict,
        )
    }

    private fun buildCostComparison(
        expected: BigDecimal?,
        billed: BigDecimal?,
    ): BillMetricComparison {
        if (expected == null || billed == null) {
            return BillMetricComparison(expected = expected, billed = billed)
        }
        val delta = billed.subtract(expected).roundCurrency()
        val deltaPercent = computeDeltaPercent(delta, expected)
        val verdict = classifyCost(delta, deltaPercent)
        return BillMetricComparison(
            expected = expected,
            billed = billed,
            delta = delta,
            deltaPercent = deltaPercent,
            verdict = verdict,
        )
    }

    private fun buildPrepaymentComparison(
        expected: BigDecimal?,
        billed: BigDecimal?,
    ): BillMetricComparison {
        if (expected == null || billed == null) {
            return BillMetricComparison(expected = expected, billed = billed)
        }
        val delta = billed.subtract(expected).roundCurrency()
        val deltaPercent = computeDeltaPercent(delta, expected)
        val verdict = classifyPrepayments(delta)
        return BillMetricComparison(
            expected = expected,
            billed = billed,
            delta = delta,
            deltaPercent = deltaPercent,
            verdict = verdict,
        )
    }

    private fun classifyConsumption(
        delta: BigDecimal,
        expected: BigDecimal,
        deltaPercent: BigDecimal?,
    ): BillCheckDimensionVerdict {
        val absDelta = delta.abs()
        if (absDelta.compareTo(BigDecimal.ZERO) == 0) return BillCheckDimensionVerdict.MATCH
        if (expected.compareTo(BigDecimal.ZERO) == 0 || deltaPercent == null) {
            return BillCheckDimensionVerdict.CHECK_REQUIRED
        }
        val absPct = deltaPercent.abs()
        return when {
            absPct <= CONSUMPTION_MATCH_PERCENT -> BillCheckDimensionVerdict.MATCH
            absPct <= CONSUMPTION_MINOR_PERCENT -> BillCheckDimensionVerdict.MINOR_DEVIATION
            else -> BillCheckDimensionVerdict.CHECK_REQUIRED
        }
    }

    private fun classifyCost(
        deltaEur: BigDecimal,
        deltaPercent: BigDecimal?,
    ): BillCheckDimensionVerdict {
        val absEur = deltaEur.abs()
        val absPct = deltaPercent?.abs()
        return when {
            absEur <= COST_MATCH_EUR || (absPct != null && absPct <= COST_MATCH_PERCENT) ->
                BillCheckDimensionVerdict.MATCH
            absEur <= COST_MINOR_EUR || (absPct != null && absPct <= COST_MINOR_PERCENT) ->
                BillCheckDimensionVerdict.MINOR_DEVIATION
            else -> BillCheckDimensionVerdict.CHECK_REQUIRED
        }
    }

    private fun classifyPrepayments(deltaEur: BigDecimal): BillCheckDimensionVerdict {
        val absEur = deltaEur.abs()
        return when {
            absEur <= PREPAYMENT_MATCH_EUR -> BillCheckDimensionVerdict.MATCH
            absEur <= PREPAYMENT_MINOR_EUR -> BillCheckDimensionVerdict.MINOR_DEVIATION
            else -> BillCheckDimensionVerdict.CHECK_REQUIRED
        }
    }

    private fun buildFindings(
        meterType: MeterType,
        consumptionUnit: MeasurementUnit,
        totalDays: Long,
        coveredDays: Long,
        isInterpolated: Boolean,
        costStatus: CostCalculationStatus,
        uncoveredTariffDays: Long,
        totalConsumption: BillMetricComparison,
        combinedConsumptionVerdict: BillCheckDimensionVerdict?,
        htComparison: BillMetricComparison?,
        ntComparison: BillMetricComparison?,
        costComparison: BillMetricComparison,
        prepaymentComparison: BillMetricComparison,
    ): List<BillCheckFinding> = buildList {
        // 1. HT/NT individual register deviation (e.g. swapped HT/NT registers even if total matches)
        if (meterType == MeterType.ELECTRICITY_DUAL_HT_NT && htComparison != null && ntComparison != null) {
            val htV = htComparison.verdict
            val ntV = ntComparison.verdict
            val worstSplit = worstDimensionVerdict(listOfNotNull(htV, ntV))
            if (worstSplit != null && worstSplit != BillCheckDimensionVerdict.MATCH) {
                add(
                    BillCheckFinding.HtNtRegisterDeviation(
                        htExpectedKwh = htComparison.expected ?: BigDecimal.ZERO,
                        htBilledKwh = htComparison.billed,
                        htDeltaKwh = htComparison.delta,
                        ntExpectedKwh = ntComparison.expected ?: BigDecimal.ZERO,
                        ntBilledKwh = ntComparison.billed,
                        ntDeltaKwh = ntComparison.delta,
                        totalMatchedDespiteSplit = totalConsumption.verdict == BillCheckDimensionVerdict.MATCH,
                        severity = worstSplit.toFindingSeverity(),
                    ),
                )
            }
        }

        // 2. Total consumption deviation
        val totalConsV = totalConsumption.verdict
        if (totalConsV != null && totalConsV != BillCheckDimensionVerdict.MATCH && totalConsumption.delta != null) {
            add(
                BillCheckFinding.ConsumptionDeviation(
                    delta = totalConsumption.delta,
                    deltaPercent = totalConsumption.deltaPercent,
                    unit = consumptionUnit,
                    direction = directionOf(totalConsumption.delta),
                    severity = totalConsV.toFindingSeverity(),
                ),
            )
        }

        // 3. Tariff / Price / Bonus deviation
        val costV = costComparison.verdict
        if (costV != null && costV != BillCheckDimensionVerdict.MATCH && costComparison.delta != null) {
            val consumptionMatched = combinedConsumptionVerdict == BillCheckDimensionVerdict.MATCH
            val consumptionNotEntered = combinedConsumptionVerdict == null
            val disproportionateCostDeviation = isDisproportionateCostDeviation(
                totalConsumption = totalConsumption,
                costComparison = costComparison,
            )
            if (consumptionMatched || consumptionNotEntered || disproportionateCostDeviation) {
                add(
                    BillCheckFinding.TariffOrPriceDeviation(
                        costDeltaEur = costComparison.delta,
                        costDeltaPercent = costComparison.deltaPercent,
                        consumptionMatched = consumptionMatched,
                        direction = directionOf(costComparison.delta),
                        severity = costV.toFindingSeverity(),
                    ),
                )
            }
        }

        // 4. Prepayment deviation
        val prepayV = prepaymentComparison.verdict
        if (
            prepayV != null &&
            prepayV != BillCheckDimensionVerdict.MATCH &&
            prepaymentComparison.delta != null &&
            prepaymentComparison.expected != null &&
            prepaymentComparison.billed != null
        ) {
            add(
                BillCheckFinding.PrepaymentDeviation(
                    deltaEur = prepaymentComparison.delta,
                    expectedPrepaymentsEur = prepaymentComparison.expected,
                    billedPrepaymentsEur = prepaymentComparison.billed,
                    direction = directionOf(prepaymentComparison.delta),
                    severity = prepayV.toFindingSeverity(),
                ),
            )
        }

        // 5. Reading coverage & boundary interpolation diagnostics
        if (coveredDays == 0L) {
            add(BillCheckFinding.NoReadingsInPeriod(totalDays = totalDays))
        } else if (coveredDays < totalDays) {
            val ratio = BigDecimal.valueOf(coveredDays).divide(
                BigDecimal.valueOf(totalDays),
                4,
                RoundingMode.HALF_UP,
            )
            val severity = if (ratio < PARTIAL_COVERAGE_WARNING_RATIO) {
                BillCheckFindingSeverity.WARNING
            } else {
                BillCheckFindingSeverity.INFO
            }
            add(
                BillCheckFinding.PartialReadingCoverage(
                    coveredDays = coveredDays,
                    totalDays = totalDays,
                    severity = severity,
                ),
            )
        }
        if (coveredDays > 0L && isInterpolated) {
            add(
                BillCheckFinding.BoundaryInterpolated(
                    coveredDays = coveredDays,
                    totalDays = totalDays,
                ),
            )
        }

        // 6. Tariff completeness / missing factors / overlaps
        if (costStatus != CostCalculationStatus.COMPLETE) {
            add(
                BillCheckFinding.IncompleteTariffCoverage(
                    costStatus = costStatus,
                    uncoveredTariffDays = uncoveredTariffDays,
                    totalDays = totalDays,
                ),
            )
        }
    }

    private fun isDisproportionateCostDeviation(
        totalConsumption: BillMetricComparison,
        costComparison: BillMetricComparison,
    ): Boolean {
        val consDelta = totalConsumption.delta ?: return false
        val costDelta = costComparison.delta ?: return false
        // Opposite signs (e.g. consumption lower on bill, yet cost higher on bill) clearly point to rate/base/bonus!
        if (consDelta.signum() != 0 && costDelta.signum() != 0 && consDelta.signum() != costDelta.signum()) {
            return true
        }
        val consPct = totalConsumption.deltaPercent?.abs() ?: return false
        val costPct = costComparison.deltaPercent?.abs() ?: return false
        // Cost percentage exceeding consumption percentage by > 3 pp signals an extra tariff/base-fee discrepancy.
        return costPct.subtract(consPct) > DISPROPORTIONATE_RATE_GAP_PERCENT
    }

    private fun computeDeltaPercent(delta: BigDecimal, expected: BigDecimal): BigDecimal? {
        val absExpected = expected.abs()
        if (absExpected.compareTo(BigDecimal.ZERO) == 0) return null
        return delta
            .multiply(ONE_HUNDRED)
            .divide(absExpected, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
            .setScale(1, RoundingMode.HALF_UP)
    }

    private fun directionOf(delta: BigDecimal): DeviationDirection =
        if (delta >= BigDecimal.ZERO) DeviationDirection.HIGHER_ON_BILL else DeviationDirection.LOWER_ON_BILL

    private fun BillCheckDimensionVerdict.toFindingSeverity(): BillCheckFindingSeverity = when (this) {
        BillCheckDimensionVerdict.MATCH -> BillCheckFindingSeverity.INFO
        BillCheckDimensionVerdict.MINOR_DEVIATION -> BillCheckFindingSeverity.WARNING
        BillCheckDimensionVerdict.CHECK_REQUIRED -> BillCheckFindingSeverity.CRITICAL
    }

    private fun worstDimensionVerdict(verdicts: List<BillCheckDimensionVerdict>): BillCheckDimensionVerdict? {
        if (verdicts.isEmpty()) return null
        return when {
            verdicts.any { it == BillCheckDimensionVerdict.CHECK_REQUIRED } -> BillCheckDimensionVerdict.CHECK_REQUIRED
            verdicts.any { it == BillCheckDimensionVerdict.MINOR_DEVIATION } -> BillCheckDimensionVerdict.MINOR_DEVIATION
            else -> BillCheckDimensionVerdict.MATCH
        }
    }

    private fun resolveComparisonUnit(
        meterType: MeterType,
        requestedUnit: MeasurementUnit?,
        hasGasThermalKwh: Boolean,
    ): MeasurementUnit = when (meterType) {
        MeterType.GAS -> when (requestedUnit) {
            MeasurementUnit.KWH -> MeasurementUnit.KWH
            MeasurementUnit.CUBIC_METER -> MeasurementUnit.CUBIC_METER
            null -> if (hasGasThermalKwh) MeasurementUnit.KWH else MeasurementUnit.CUBIC_METER
        }
        else -> meterType.defaultRegisterRoles.first().unit
    }

    private fun primaryRolesFor(meterType: MeterType): List<RegisterRole> = when (meterType) {
        MeterType.ELECTRICITY_SINGLE -> listOf(RegisterRole.SINGLE_TARIFF)
        MeterType.ELECTRICITY_DUAL_HT_NT -> listOf(RegisterRole.HIGH_TARIFF_HT, RegisterRole.LOW_TARIFF_NT)
        MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> listOf(RegisterRole.GRID_IMPORT, RegisterRole.SINGLE_TARIFF)
        MeterType.PV_FEED_IN_ONLY -> listOf(RegisterRole.PV_FEED_IN)
        MeterType.BALCONY_SOLAR -> listOf(RegisterRole.SOLAR_GENERATION)
        MeterType.GAS -> listOf(RegisterRole.GAS_VOLUME)
        MeterType.HEAT_KWH -> listOf(RegisterRole.HEAT_ENERGY)
        MeterType.WATER_COLD,
        MeterType.WATER_HOT,
        MeterType.WATER_GARDEN,
        -> listOf(RegisterRole.WATER_VOLUME)
    }

    private fun computePrimaryCoveredDays(
        meterType: MeterType,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        range: DateRange,
    ): Long {
        val roles = primaryRolesFor(meterType)
        val coveredRanges = roles
            .mapNotNull { timelinesByRole[it] }
            .flatMap { tl -> ConsumptionInterpolator.consumptionForRange(tl, range).coveredRanges }
        if (coveredRanges.isEmpty()) return 0L
        return mergeCoveredRanges(coveredRanges).sumOf { it.dayCount }
    }

    private fun detectBoundaryInterpolation(
        meterType: MeterType,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        range: DateRange,
    ): Boolean {
        val roles = primaryRolesFor(meterType)
        for (role in roles) {
            val timeline = timelinesByRole[role] ?: continue
            for (interval in timeline.intervals) {
                if (interval.isSameDayDelta) continue
                val overlap = interval.coveredDateRange.intersect(range) ?: continue
                if (overlap.dayCount < interval.totalDays) {
                    return true
                }
            }
        }
        return false
    }

    private fun mergeCoveredRanges(ranges: List<DateRange>): List<DateRange> {
        val sorted = ranges.sortedWith(compareBy<DateRange>({ it.startInclusive }, { it.endInclusive }))
        val merged = mutableListOf(sorted.first())
        for (idx in 1 until sorted.size) {
            val curr = sorted[idx]
            val last = merged.last()
            if (!curr.startInclusive.isAfter(last.endInclusive.plusDays(1))) {
                val end = if (curr.endInclusive.isAfter(last.endInclusive)) curr.endInclusive else last.endInclusive
                merged[merged.lastIndex] = DateRange(last.startInclusive, end)
            } else {
                merged.add(curr)
            }
        }
        return merged
    }

    private fun resolveRepresentativeGasFactors(
        contractWithPeriods: ContractWithPeriods,
        range: DateRange,
    ): Pair<BigDecimal?, BigDecimal?> {
        val overlapping = contractWithPeriods.tariffPeriods
            .sortedBy { it.validFrom }
            .filter { p ->
                val end = p.validUntil ?: range.endInclusive
                !end.isBefore(p.validFrom) && DateRange(p.validFrom, end).intersect(range) != null
            }
        val firstWithFactors = overlapping.firstOrNull { it.gasZFactor != null && it.gasCalorificValueHs != null }
            ?: return null to null
        return firstWithFactors.gasZFactor to firstWithFactors.gasCalorificValueHs
    }

    private fun resolveContractDurationSpan(
        contractWithPeriods: ContractWithPeriods,
        asOfDate: LocalDate,
    ): DateRange? {
        val periods = contractWithPeriods.tariffPeriods
        if (periods.isEmpty()) return null
        val minStart = periods.minOf { it.validFrom }
        val hasOpenEnd = periods.any { it.validUntil == null }
        val maxEnd = if (hasOpenEnd) {
            if (asOfDate.isBefore(minStart)) minStart else asOfDate
        } else {
            periods.mapNotNull { it.validUntil }.maxOrNull() ?: asOfDate
        }
        val safeEnd = if (maxEnd.isBefore(minStart)) minStart else maxEnd
        return DateRange(minStart, safeEnd)
    }

    private fun clampToContractEndIfFixedTerm(
        cycle: DateRange,
        contractWithPeriods: ContractWithPeriods,
    ): DateRange {
        val periods = contractWithPeriods.tariffPeriods
        if (periods.isEmpty() || periods.any { it.validUntil == null }) return cycle
        val maxEnd = periods.mapNotNull { it.validUntil }.maxOrNull() ?: return cycle
        val clampedEnd = if (maxEnd.isBefore(cycle.endInclusive) && !maxEnd.isBefore(cycle.startInclusive)) {
            maxEnd
        } else {
            cycle.endInclusive
        }
        return DateRange(cycle.startInclusive, clampedEnd)
    }

    private fun hasTariffOverlap(
        contractWithPeriods: ContractWithPeriods,
        range: DateRange,
    ): Boolean = contractWithPeriods.tariffPeriods.any { period ->
        val end = period.validUntil ?: range.endInclusive
        !end.isBefore(period.validFrom) && DateRange(period.validFrom, end).intersect(range) != null
    }

    private fun buildTimelinesByRole(
        supplyPointMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
    ): Map<RegisterRole, ConsumptionTimeline> {
        val readingsByRegister = allReadings.groupBy { it.registerId }
        val segmentsByRole = mutableMapOf<RegisterRole, MutableList<RegisterReadingSegment>>()
        for (mwr in supplyPointMeters) {
            for (register in mwr.registers) {
                val seg = RegisterReadingSegment(
                    registerId = register.id,
                    role = register.role,
                    unit = register.unit,
                    rolloverDigits = register.effectiveRolloverDigits(mwr.meter.rolloverDigits),
                    readings = readingsByRegister[register.id].orEmpty(),
                )
                segmentsByRole.getOrPut(register.role) { mutableListOf() }.add(seg)
            }
        }
        return segmentsByRole.mapValues { (role, segments) ->
            ConsumptionInterpolator.buildTimeline(segments, role.unit)
        }
    }
}
