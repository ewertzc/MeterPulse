package com.meterpulse.app.domain.report

import com.meterpulse.app.domain.math.BalconySolarSavingsCalculator
import com.meterpulse.app.domain.math.BillingCycleResolver
import com.meterpulse.app.domain.math.BonusAllocationMode
import com.meterpulse.app.domain.math.ConsumptionInterpolator
import com.meterpulse.app.domain.math.ConsumptionTimeline
import com.meterpulse.app.domain.math.DateRange
import com.meterpulse.app.domain.math.DomainMathConfig
import com.meterpulse.app.domain.math.RegisterReadingSegment
import com.meterpulse.app.domain.math.ResolvedSavingsRateContext
import com.meterpulse.app.domain.math.SavingsRateSource
import com.meterpulse.app.domain.math.StepDeltaResult
import com.meterpulse.app.domain.math.TariffCostCalculator
import com.meterpulse.app.domain.math.calendarMonthFraction
import com.meterpulse.app.domain.math.roundCurrency
import com.meterpulse.app.domain.math.roundReading
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin aggregator for MeterPulse annual & billing-cycle PDF reports (`BigDecimal`,
 * zero `android.*` imports, strictly excludes secrets/HA settings).
 */
object BuildAnnualReportUseCase {

    const val MIN_COMPARISON_DAYS: Long = 60L

    private val AVERAGE_DAYS_PER_MONTH = BigDecimal("30.4375")
    private val INVALID_FILENAME_CHARS = Regex("""[/\\:*?"<>|\p{Cntrl}]+""")
    private val WHITESPACE_OR_UNDERSCORE = Regex("""[\s_]+""")

    private sealed interface EvaluatedPeriodSlot {
        val isPrimary: Boolean

        data class CalendarYearSlot(
            val year: Int,
            override val isPrimary: Boolean,
        ) : EvaluatedPeriodSlot

        data class BillingCycleSlot(
            val isCurrent: Boolean,
            override val isPrimary: Boolean,
        ) : EvaluatedPeriodSlot
    }

    private data class ResolvedBillingCycles(
        val previousFull: DateRange,
        val currentFull: DateRange,
        val currentEffective: DateRange,
    )

    private data class MeterPeriodEvaluation(
        val meterId: Long,
        val meterType: MeterType,
        val periodKey: ReportPeriodKey,
        val isPrimary: Boolean,
        val effectivePeriodRange: DateRange,
        val coveredDays: Long,
        val rawConsumptionByRole: Map<RegisterRole, BigDecimal>,
        val totalConsumptionRaw: BigDecimal,
        val nativeUnit: MeasurementUnit,
        val gasThermalKwh: BigDecimal?,
        val averagePerDay: BigDecimal?,
        val averagePerMonth: BigDecimal?,
        val baseCostEur: BigDecimal?,
        val energyCostEur: BigDecimal?,
        val feedInCreditEur: BigDecimal?,
        val bonusCreditEur: BigDecimal?,
        val netCostEur: BigDecimal?,
        val prepaymentsEur: BigDecimal?,
        val balanceEur: BigDecimal?,
        val effectiveUnitPrice: EffectiveUnitPrice?,
        val solarSavingsEur: BigDecimal?,
        val solarSavingsEstimated: Boolean,
        val solarSavingsRateCtPerKwh: BigDecimal?,
    )

    fun discoverAvailableYears(
        allReadings: List<Reading>,
        asOfDate: LocalDate,
    ): List<Int> {
        val years = allReadings.mapTo(LinkedHashSet()) { it.readingDate.year }
        years.add(asOfDate.year)
        return years.sortedDescending()
    }

    fun sanitizeFileSlug(raw: String, maxLength: Int = 36): String {
        val replaced = raw
            .replace(INVALID_FILENAME_CHARS, "_")
            .replace(WHITESPACE_OR_UNDERSCORE, "_")
            .trim('_', '-', '.')
        return replaced.take(maxLength).trimEnd('_', '-', '.')
    }

    fun normalizeComparisonSpec(
        periodSpec: ReportPeriodSpec,
        comparisonSpec: ReportComparisonSpec,
    ): ReportComparisonSpec = when (periodSpec) {
        is ReportPeriodSpec.CalendarYear -> {
            val years = (comparisonSpec as? ReportComparisonSpec.CalendarYears)
                ?.comparisonYears
                ?.filter { it != periodSpec.year }
                ?.toSet()
                .orEmpty()
            if (years.isEmpty()) ReportComparisonSpec.None else ReportComparisonSpec.CalendarYears(years)
        }

        ReportPeriodSpec.CurrentBillingCycle -> {
            if (comparisonSpec is ReportComparisonSpec.PreviousBillingCycle) {
                ReportComparisonSpec.PreviousBillingCycle
            } else {
                ReportComparisonSpec.None
            }
        }
    }

    /**
     * Smart default for calendar-year exports: preselects `primaryYear - 1` only if that year is
     * selectable in [availableYears] and at least one target meter in [scope] has measured days.
     */
    fun resolveDefaultComparisonYears(
        allMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
        scope: ReportScope,
        primaryYear: Int,
        availableYears: List<Int>,
        asOfDate: LocalDate,
    ): Set<Int> {
        val candidateYear = primaryYear - 1
        if (candidateYear !in availableYears) return emptySet()
        return if (hasMeasuredDataForCalendarYear(allMeters, allReadings, scope, candidateYear, asOfDate)) {
            setOf(candidateYear)
        } else {
            emptySet()
        }
    }

    fun hasMeasuredDataForCalendarYear(
        allMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
        scope: ReportScope,
        year: Int,
        asOfDate: LocalDate,
    ): Boolean {
        val targetMeters = resolveTargetMeters(allMeters, scope)
        if (targetMeters.isEmpty()) return false
        val readingsByRegisterId = allReadings.groupBy { it.registerId }
        val metersBySupplyPoint = allMeters.groupBy { it.meter.supplyPointId }
        val range = resolveCalendarYearRange(year, asOfDate)
        return targetMeters.any { active ->
            val timelines = buildTimelinesByRole(
                supplyPointMeters = metersBySupplyPoint[active.meter.supplyPointId].orEmpty(),
                readingsByRegisterId = readingsByRegisterId,
            )
            timelines.values.any { timeline ->
                ConsumptionInterpolator.consumptionForRange(timeline, range).coveredDays > 0L
            }
        }
    }

    fun hasMeasuredDataForPreviousCycle(
        allMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
        allContracts: List<ContractWithPeriods>,
        scope: ReportScope,
        asOfDate: LocalDate,
    ): Boolean {
        val targetMeters = resolveTargetMeters(allMeters, scope)
        if (targetMeters.isEmpty()) return false
        val readingsByRegisterId = allReadings.groupBy { it.registerId }
        val metersBySupplyPoint = allMeters.groupBy { it.meter.supplyPointId }
        val contractsBySupplyPoint = allContracts.groupBy { it.contract.supplyPointId }
        return targetMeters.any { active ->
            val spContracts = contractsBySupplyPoint[active.meter.supplyPointId].orEmpty()
            val activeContract = resolveActiveContract(
                isBalconySolar = active.meter.meterType.isBalconySolar,
                supplyPointContracts = spContracts,
            )
            val cycles = resolveBillingCycleRanges(activeContract, asOfDate)
            val timelines = buildTimelinesByRole(
                supplyPointMeters = metersBySupplyPoint[active.meter.supplyPointId].orEmpty(),
                readingsByRegisterId = readingsByRegisterId,
            )
            timelines.values.any { timeline ->
                ConsumptionInterpolator.consumptionForRange(timeline, cycles.previousFull).coveredDays > 0L
            }
        }
    }

    fun buildSuggestedFileName(
        periodSpec: ReportPeriodSpec,
        scope: ReportScope,
        singleMeterName: String?,
        asOfDate: LocalDate,
        comparisonSpec: ReportComparisonSpec = ReportComparisonSpec.None,
    ): String {
        val normalized = normalizeComparisonSpec(periodSpec, comparisonSpec)
        val periodPart = when (periodSpec) {
            is ReportPeriodSpec.CalendarYear -> when (normalized) {
                ReportComparisonSpec.None -> periodSpec.year.toString()
                is ReportComparisonSpec.CalendarYears -> {
                    val allYears = (normalized.comparisonYears + periodSpec.year).sorted()
                    if (allYears.size == 2) {
                        val otherYear = normalized.comparisonYears.first()
                        "${periodSpec.year}-vs-$otherYear"
                    } else {
                        "${allYears.first()}-${allYears.last()}"
                    }
                }
                ReportComparisonSpec.PreviousBillingCycle -> periodSpec.year.toString()
            }

            ReportPeriodSpec.CurrentBillingCycle -> when (normalized) {
                ReportComparisonSpec.PreviousBillingCycle -> "Cycle-${asOfDate.year}-vs-${asOfDate.year - 1}"
                else -> "Cycle-${asOfDate.year}"
            }
        }
        val slug = if (scope is ReportScope.SingleMeter && !singleMeterName.isNullOrBlank()) {
            sanitizeFileSlug(singleMeterName)
        } else {
            ""
        }
        return if (slug.isNotEmpty()) {
            "MeterPulse-Report-$periodPart-$slug.pdf"
        } else {
            "MeterPulse-Report-$periodPart.pdf"
        }
    }

    fun build(
        allMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
        allContracts: List<ContractWithPeriods>,
        periodSpec: ReportPeriodSpec,
        scope: ReportScope,
        asOfDate: LocalDate,
        comparisonSpec: ReportComparisonSpec = ReportComparisonSpec.None,
    ): AnnualReportData {
        val availableYears = discoverAvailableYears(allReadings, asOfDate)
        val normalizedComparison = normalizeComparisonSpec(periodSpec, comparisonSpec)
        val readingsByRegisterId = allReadings.groupBy { it.registerId }
        val metersBySupplyPoint = allMeters.groupBy { it.meter.supplyPointId }
        val contractsBySupplyPoint = allContracts.groupBy { it.contract.supplyPointId }
        val targetMeters = resolveTargetMeters(allMeters, scope)

        val periodSlots = buildChronologicalPeriodSlots(periodSpec, normalizedComparison)
        val isMultiYear = periodSlots.size >= 2 && targetMeters.isNotEmpty()
        val primarySlotIndex = periodSlots.indexOfFirst { it.isPrimary }.coerceAtLeast(0)

        val timelinesBySupplyPoint = mutableMapOf<Long, Map<RegisterRole, ConsumptionTimeline>>()
        val solarRateContextBySupplyPoint = mutableMapOf<Long, ResolvedSavingsRateContext>()

        // Evaluate every target meter across all selected chronological slots via the single core.
        val evaluationsByMeterId = LinkedHashMap<Long, List<MeterPeriodEvaluation>>(targetMeters.size)
        for (activeMeter in targetMeters) {
            val spId = activeMeter.meter.supplyPointId
            val spMeters = metersBySupplyPoint[spId].orEmpty()
            val spContracts = contractsBySupplyPoint[spId].orEmpty()
            val timelines = timelinesBySupplyPoint.getOrPut(spId) {
                buildTimelinesByRole(spMeters, readingsByRegisterId)
            }
            val isBalconySolar = activeMeter.meter.meterType.isBalconySolar
            val activeContract = resolveActiveContract(isBalconySolar, spContracts)
            val solarRateContext = if (isBalconySolar) {
                solarRateContextBySupplyPoint.getOrPut(spId) {
                    BalconySolarSavingsCalculator.resolveRateContext(
                        balconySolarContracts = spContracts,
                        allMeters = allMeters,
                        allContracts = allContracts,
                        asOfDate = asOfDate,
                    )
                }
            } else {
                null
            }

            val evals = periodSlots.map { slot ->
                evaluateMeterForSlot(
                    activeMeter = activeMeter,
                    activeContract = activeContract,
                    supplyPointContracts = spContracts,
                    timelinesByRole = timelines,
                    solarRateContext = solarRateContext,
                    slot = slot,
                    asOfDate = asOfDate,
                )
            }
            evaluationsByMeterId[activeMeter.meter.id] = evals
        }

        val sections = targetMeters.map { activeMeter ->
            val spId = activeMeter.meter.supplyPointId
            val spContracts = contractsBySupplyPoint[spId].orEmpty()
            val activeContract = resolveActiveContract(
                isBalconySolar = activeMeter.meter.meterType.isBalconySolar,
                supplyPointContracts = spContracts,
            )
            val slotEvals = evaluationsByMeterId.getValue(activeMeter.meter.id)
            val primaryEval = slotEvals[primarySlotIndex]

            val meterComparison = if (isMultiYear) {
                buildMeterComparison(
                    meterType = activeMeter.meter.meterType,
                    evaluations = slotEvals,
                )
            } else {
                null
            }

            buildMeterSectionFromEvaluation(
                activeMeter = activeMeter,
                activeContract = activeContract,
                readingsByRegisterId = readingsByRegisterId,
                primaryEval = primaryEval,
                multiYearComparison = meterComparison,
            )
        }

        val defaultFallbackRange = resolveCalendarYearRange(
            year = (periodSpec as? ReportPeriodSpec.CalendarYear)?.year ?: asOfDate.year,
            asOfDate = asOfDate,
        )
        val overallRange = if (sections.isNotEmpty()) {
            DateRange(
                startInclusive = sections.minOf { it.effectivePeriodRange.startInclusive },
                endInclusive = sections.maxOf { it.effectivePeriodRange.endInclusive },
            )
        } else {
            defaultFallbackRange
        }
        val hasDistinctPeriods = sections.map { it.effectivePeriodRange }.distinct().size > 1

        val primarySlotEvals = targetMeters.map { evaluationsByMeterId.getValue(it.meter.id)[primarySlotIndex] }
        val primaryTotals = aggregateHouseholdSlot(primarySlotEvals)

        val priorSlotEvalsForPrimary = if (isMultiYear && primarySlotIndex > 0) {
            targetMeters.map { evaluationsByMeterId.getValue(it.meter.id)[primarySlotIndex - 1] }
        } else {
            null
        }
        val mediumShares = computeMediumShares(
            primaryEvaluations = primarySlotEvals,
            priorEvaluations = priorSlotEvalsForPrimary,
        )

        val householdComparison = if (isMultiYear) {
            buildHouseholdComparison(
                periodSlots = periodSlots,
                targetMeters = targetMeters,
                evaluationsByMeterId = evaluationsByMeterId,
                hasDistinctMeterPeriods = hasDistinctPeriods,
                asOfDate = asOfDate,
            )
        } else {
            null
        }

        val singleMeterName = (scope as? ReportScope.SingleMeter)?.let {
            sections.firstOrNull()?.meterName
        }

        return AnnualReportData(
            periodSpec = periodSpec,
            overallRange = overallRange,
            generatedOn = asOfDate,
            scope = scope,
            totalNetCostEur = primaryTotals.totalNetCostEur,
            totalPrepaymentsEur = primaryTotals.totalPrepaymentsEur,
            totalBalanceEur = primaryTotals.totalBalanceEur,
            mediumShares = mediumShares,
            meterSections = sections,
            availableYears = availableYears,
            suggestedFileName = buildSuggestedFileName(
                periodSpec = periodSpec,
                scope = scope,
                singleMeterName = singleMeterName,
                asOfDate = asOfDate,
                comparisonSpec = normalizedComparison,
            ),
            totalSolarSavingsEur = primaryTotals.totalSolarSavingsEur,
            comparisonSpec = normalizedComparison,
            householdComparison = householdComparison,
        )
    }

    private fun resolveTargetMeters(
        allMeters: List<MeterWithRegisters>,
        scope: ReportScope,
    ): List<MeterWithRegisters> {
        val activeMeters = allMeters
            .filter { it.meter.isActive }
            .sortedWith(
                compareBy<MeterWithRegisters>(
                    { it.meter.meterType.primaryMedium.ordinal },
                    { it.meter.name.lowercase() },
                    { it.meter.id },
                ),
            )
        return when (scope) {
            ReportScope.AllActiveMeters -> activeMeters
            is ReportScope.SingleMeter -> activeMeters.filter { it.meter.id == scope.meterId }
        }
    }

    private fun resolveActiveContract(
        isBalconySolar: Boolean,
        supplyPointContracts: List<ContractWithPeriods>,
    ): Contract? = if (isBalconySolar) {
        null
    } else {
        supplyPointContracts.firstOrNull { it.contract.isActive }?.contract
            ?: supplyPointContracts.firstOrNull()?.contract
    }

    private fun buildChronologicalPeriodSlots(
        periodSpec: ReportPeriodSpec,
        normalizedComparison: ReportComparisonSpec,
    ): List<EvaluatedPeriodSlot> = when (periodSpec) {
        is ReportPeriodSpec.CalendarYear -> {
            val compYears = (normalizedComparison as? ReportComparisonSpec.CalendarYears)
                ?.comparisonYears
                .orEmpty()
            val allYears = (compYears + periodSpec.year).distinct().sorted()
            allYears.map { year ->
                EvaluatedPeriodSlot.CalendarYearSlot(
                    year = year,
                    isPrimary = year == periodSpec.year,
                )
            }
        }

        ReportPeriodSpec.CurrentBillingCycle -> {
            if (normalizedComparison is ReportComparisonSpec.PreviousBillingCycle) {
                listOf(
                    EvaluatedPeriodSlot.BillingCycleSlot(isCurrent = false, isPrimary = false),
                    EvaluatedPeriodSlot.BillingCycleSlot(isCurrent = true, isPrimary = true),
                )
            } else {
                listOf(
                    EvaluatedPeriodSlot.BillingCycleSlot(isCurrent = true, isPrimary = true),
                )
            }
        }
    }

    private fun evaluateMeterForSlot(
        activeMeter: MeterWithRegisters,
        activeContract: Contract?,
        supplyPointContracts: List<ContractWithPeriods>,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        solarRateContext: ResolvedSavingsRateContext?,
        slot: EvaluatedPeriodSlot,
        asOfDate: LocalDate,
    ): MeterPeriodEvaluation {
        val isBalconySolar = activeMeter.meter.meterType.isBalconySolar
        val (effectiveRange, periodKey) = when (slot) {
            is EvaluatedPeriodSlot.CalendarYearSlot -> {
                resolveCalendarYearRange(slot.year, asOfDate) to ReportPeriodKey.CalendarYear(slot.year)
            }

            is EvaluatedPeriodSlot.BillingCycleSlot -> {
                val cycles = resolveBillingCycleRanges(activeContract, asOfDate)
                if (slot.isCurrent) {
                    cycles.currentEffective to ReportPeriodKey.BillingCycle(
                        isCurrent = true,
                        startYear = cycles.currentFull.startInclusive.year,
                        endYear = cycles.currentFull.endInclusive.year,
                        hasDistinctRanges = false,
                    )
                } else {
                    cycles.previousFull to ReportPeriodKey.BillingCycle(
                        isCurrent = false,
                        startYear = cycles.previousFull.startInclusive.year,
                        endYear = cycles.previousFull.endInclusive.year,
                        hasDistinctRanges = false,
                    )
                }
            }
        }

        val costResult = TariffCostCalculator.calculatePeriodCost(
            range = effectiveRange,
            meterType = activeMeter.meter.meterType,
            timelinesByRole = timelinesByRole,
            contracts = supplyPointContracts,
            bonusAllocationMode = BonusAllocationMode.ONCE_PER_BILLING_YEAR,
        )

        val dailyAvg = costResult.dailyAverageRaw
        val monthlyAvg = dailyAvg?.multiply(AVERAGE_DAYS_PER_MONTH)?.roundReading()

        val combinedEnergyCost = if (isBalconySolar) {
            null
        } else {
            combineVariableCosts(
                energyCostEur = costResult.energyCostEur,
                htCostEur = costResult.htCostEur,
                ntCostEur = costResult.ntCostEur,
                freshWaterCostEur = costResult.freshWaterCostEur,
                wastewaterCostEur = costResult.wastewaterCostEur,
            )
        }

        val netCostEur = if (isBalconySolar) null else costResult.netCostEur
        val prepaymentsEur = if (isBalconySolar) {
            null
        } else {
            computePrepaymentsForRange(
                range = effectiveRange,
                contracts = supplyPointContracts,
            )
        }
        val balanceEur = if (!isBalconySolar && netCostEur != null && prepaymentsEur != null && prepaymentsEur > BigDecimal.ZERO) {
            prepaymentsEur.subtract(netCostEur).roundCurrency()
        } else {
            null
        }

        val effectiveUnitPrice = computeEffectiveUnitPrice(
            meterType = activeMeter.meter.meterType,
            nativeUnit = costResult.nativeUnit,
            totalConsumptionRaw = costResult.totalRawConsumption,
            gasThermalKwh = costResult.gasThermalKwh,
            netCostEur = netCostEur,
        )

        val solarSavings = if (isBalconySolar && solarRateContext != null) {
            BalconySolarSavingsCalculator.calculatePeriodSavings(
                range = effectiveRange,
                timeline = timelinesByRole[RegisterRole.SOLAR_GENERATION],
                rateContext = solarRateContext,
            )
        } else {
            null
        }

        return MeterPeriodEvaluation(
            meterId = activeMeter.meter.id,
            meterType = activeMeter.meter.meterType,
            periodKey = periodKey,
            isPrimary = slot.isPrimary,
            effectivePeriodRange = effectiveRange,
            coveredDays = costResult.coveredConsumptionDays,
            rawConsumptionByRole = costResult.rawConsumptionByRole,
            totalConsumptionRaw = costResult.totalRawConsumption,
            nativeUnit = costResult.nativeUnit,
            gasThermalKwh = costResult.gasThermalKwh,
            averagePerDay = dailyAvg,
            averagePerMonth = monthlyAvg,
            baseCostEur = if (isBalconySolar) null else costResult.baseCostEur,
            energyCostEur = combinedEnergyCost,
            feedInCreditEur = if (isBalconySolar) null else costResult.feedInCreditEur,
            bonusCreditEur = if (isBalconySolar) null else costResult.bonusCreditEur,
            netCostEur = netCostEur,
            prepaymentsEur = prepaymentsEur,
            balanceEur = balanceEur,
            effectiveUnitPrice = effectiveUnitPrice,
            solarSavingsEur = solarSavings?.savingsEur,
            solarSavingsEstimated = solarSavings?.rateSource == SavingsRateSource.AUTO_ELECTRICITY_RATE,
            solarSavingsRateCtPerKwh = solarSavings?.effectiveRateCtPerKwh,
        )
    }

    private fun buildMeterSectionFromEvaluation(
        activeMeter: MeterWithRegisters,
        activeContract: Contract?,
        readingsByRegisterId: Map<Long, List<Reading>>,
        primaryEval: MeterPeriodEvaluation,
        multiYearComparison: AnnualReportMeterComparison?,
    ): AnnualReportMeterSection {
        val effectiveRange = primaryEval.effectivePeriodRange
        val sortedRegisters = activeMeter.registers.sortedBy { it.sortOrder }
        val registerSummaries = sortedRegisters.map { register ->
            val regReadings = readingsByRegisterId[register.id]
                .orEmpty()
                .sortedWith(compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }))
            val inRange = regReadings.filter { effectiveRange.contains(it.readingDate) }
            val startReading = inRange.firstOrNull()
                ?: regReadings.lastOrNull { it.readingDate.isBefore(effectiveRange.startInclusive) }
            val endReading = inRange.lastOrNull()
            val roleConsumption = primaryEval.rawConsumptionByRole[register.role] ?: BigDecimal.ZERO.roundReading()

            AnnualReportRegisterSummary(
                role = register.role,
                obisCode = register.obisCode,
                unit = register.unit,
                startReadingDate = startReading?.readingDate,
                startReadingValue = startReading?.value,
                endReadingDate = endReading?.readingDate,
                endReadingValue = endReading?.value,
                consumptionInPeriod = roleConsumption,
            )
        }

        val readingRows = buildReadingRowsInRange(
            meterWithRegisters = activeMeter,
            readingsByRegisterId = readingsByRegisterId,
            range = effectiveRange,
        )

        return AnnualReportMeterSection(
            meterId = activeMeter.meter.id,
            meterName = activeMeter.meter.name,
            medium = activeMeter.meter.meterType.primaryMedium,
            meterType = activeMeter.meter.meterType,
            meterNumber = activeMeter.meter.meterNumber,
            providerName = activeContract?.providerName,
            tariffName = activeContract?.tariffName,
            contractNumber = activeContract?.contractNumber?.takeIf { it.isNotBlank() },
            effectivePeriodRange = effectiveRange,
            registerSummaries = registerSummaries,
            totalConsumptionRaw = primaryEval.totalConsumptionRaw,
            nativeUnit = primaryEval.nativeUnit,
            gasThermalKwh = primaryEval.gasThermalKwh,
            averagePerMonth = primaryEval.averagePerMonth,
            averagePerDay = primaryEval.averagePerDay,
            coveredDays = primaryEval.coveredDays,
            baseCostEur = primaryEval.baseCostEur,
            energyCostEur = primaryEval.energyCostEur,
            feedInCreditEur = primaryEval.feedInCreditEur,
            bonusCreditEur = primaryEval.bonusCreditEur,
            netCostEur = primaryEval.netCostEur,
            prepaymentsEur = primaryEval.prepaymentsEur,
            balanceEur = primaryEval.balanceEur,
            readingRows = readingRows,
            solarSavingsEur = primaryEval.solarSavingsEur,
            solarSavingsEstimated = primaryEval.solarSavingsEstimated,
            solarSavingsRateCtPerKwh = primaryEval.solarSavingsRateCtPerKwh,
            effectiveUnitPrice = primaryEval.effectiveUnitPrice,
            multiYearComparison = multiYearComparison,
        )
    }

    private fun buildMeterComparison(
        meterType: MeterType,
        evaluations: List<MeterPeriodEvaluation>,
    ): AnnualReportMeterComparison {
        val isPositivePolarity = meterType.isBalconySolar || meterType == MeterType.PV_FEED_IN_ONLY

        val rows = evaluations.mapIndexed { idx, curr ->
            val prior = if (idx > 0) evaluations[idx - 1] else null
            val consumptionDelta = prior?.let {
                computeSingleDelta(
                    priorValue = it.totalConsumptionRaw,
                    priorDays = it.coveredDays,
                    currentValue = curr.totalConsumptionRaw,
                    currentDays = curr.coveredDays,
                    isCurrency = false,
                )
            }
            val netCostDelta = if (!meterType.isBalconySolar && prior != null) {
                computeSingleDelta(
                    priorValue = prior.netCostEur,
                    priorDays = prior.coveredDays,
                    currentValue = curr.netCostEur,
                    currentDays = curr.coveredDays,
                    isCurrency = true,
                )
            } else {
                null
            }
            val solarSavingsDelta = if (meterType.isBalconySolar && prior != null) {
                computeSingleDelta(
                    priorValue = prior.solarSavingsEur,
                    priorDays = prior.coveredDays,
                    currentValue = curr.solarSavingsEur,
                    currentDays = curr.coveredDays,
                    isCurrency = true,
                )
            } else {
                null
            }

            AnnualReportMeterYearRow(
                periodKey = curr.periodKey,
                isPrimary = curr.isPrimary,
                effectivePeriodRange = curr.effectivePeriodRange,
                coveredDays = curr.coveredDays,
                totalConsumptionRaw = curr.totalConsumptionRaw,
                nativeUnit = curr.nativeUnit,
                gasThermalKwh = curr.gasThermalKwh,
                averagePerDay = curr.averagePerDay,
                netCostEur = curr.netCostEur,
                effectiveUnitPrice = curr.effectiveUnitPrice,
                consumptionDelta = consumptionDelta,
                netCostDelta = netCostDelta,
                solarSavingsEur = curr.solarSavingsEur,
                solarSavingsEstimated = curr.solarSavingsEstimated,
                solarSavingsDelta = solarSavingsDelta,
            )
        }

        val hasTotalTrend = evaluations.size >= 3
        val first = evaluations.first()
        val last = evaluations.last()
        val totalTrendConsumption = if (hasTotalTrend) {
            computeSingleDelta(
                priorValue = first.totalConsumptionRaw,
                priorDays = first.coveredDays,
                currentValue = last.totalConsumptionRaw,
                currentDays = last.coveredDays,
                isCurrency = false,
            )
        } else {
            null
        }
        val totalTrendNetCost = if (hasTotalTrend && !meterType.isBalconySolar) {
            computeSingleDelta(
                priorValue = first.netCostEur,
                priorDays = first.coveredDays,
                currentValue = last.netCostEur,
                currentDays = last.coveredDays,
                isCurrency = true,
            )
        } else {
            null
        }
        val totalTrendSolarSavings = if (hasTotalTrend && meterType.isBalconySolar) {
            computeSingleDelta(
                priorValue = first.solarSavingsEur,
                priorDays = first.coveredDays,
                currentValue = last.solarSavingsEur,
                currentDays = last.coveredDays,
                isCurrency = true,
            )
        } else {
            null
        }

        return AnnualReportMeterComparison(
            rows = rows,
            totalTrendConsumptionDelta = totalTrendConsumption,
            totalTrendNetCostDelta = totalTrendNetCost,
            totalTrendSolarSavingsDelta = totalTrendSolarSavings,
            isPositivePolarity = isPositivePolarity,
        )
    }

    private data class HouseholdSlotTotals(
        val coveredDays: Long,
        val totalNetCostEur: BigDecimal?,
        val totalPrepaymentsEur: BigDecimal?,
        val totalBalanceEur: BigDecimal?,
        val totalSolarSavingsEur: BigDecimal?,
    )

    private fun aggregateHouseholdSlot(
        slotEvaluations: List<MeterPeriodEvaluation>,
    ): HouseholdSlotTotals {
        val utilityWithCosts = slotEvaluations.filter { !it.meterType.isBalconySolar && it.netCostEur != null }
        val totalNetCost = if (utilityWithCosts.isNotEmpty()) {
            utilityWithCosts.fold(BigDecimal.ZERO) { acc, e -> acc.add(e.netCostEur!!) }.roundCurrency()
        } else {
            null
        }
        val utilityWithPrepayments = slotEvaluations.filter { !it.meterType.isBalconySolar && it.prepaymentsEur != null }
        val totalPrepayments = if (utilityWithPrepayments.isNotEmpty()) {
            utilityWithPrepayments.fold(BigDecimal.ZERO) { acc, e -> acc.add(e.prepaymentsEur!!) }.roundCurrency()
        } else {
            null
        }
        val totalBalance = if (totalNetCost != null && totalPrepayments != null && totalPrepayments > BigDecimal.ZERO) {
            totalPrepayments.subtract(totalNetCost).roundCurrency()
        } else {
            null
        }
        val solarWithSavings = slotEvaluations.filter { it.meterType.isBalconySolar && it.solarSavingsEur != null }
        val totalSolarSavings = if (solarWithSavings.isNotEmpty()) {
            solarWithSavings.fold(BigDecimal.ZERO) { acc, e -> acc.add(e.solarSavingsEur!!) }.roundCurrency()
        } else {
            null
        }
        val coveredDays = utilityWithCosts.maxOfOrNull { it.coveredDays }
            ?: slotEvaluations.filter { !it.meterType.isBalconySolar }.maxOfOrNull { it.coveredDays }
            ?: slotEvaluations.maxOfOrNull { it.coveredDays }
            ?: 0L

        return HouseholdSlotTotals(
            coveredDays = coveredDays,
            totalNetCostEur = totalNetCost,
            totalPrepaymentsEur = totalPrepayments,
            totalBalanceEur = totalBalance,
            totalSolarSavingsEur = totalSolarSavings,
        )
    }

    private fun buildHouseholdComparison(
        periodSlots: List<EvaluatedPeriodSlot>,
        targetMeters: List<MeterWithRegisters>,
        evaluationsByMeterId: Map<Long, List<MeterPeriodEvaluation>>,
        hasDistinctMeterPeriods: Boolean,
        asOfDate: LocalDate,
    ): AnnualReportHouseholdComparison {
        val evalsPerSlot = periodSlots.indices.map { slotIdx ->
            targetMeters.map { mwr -> evaluationsByMeterId.getValue(mwr.meter.id)[slotIdx] }
        }
        val totalsPerSlot = evalsPerSlot.map { aggregateHouseholdSlot(it) }

        val rows = periodSlots.mapIndexed { idx, slot ->
            val currEvals = evalsPerSlot[idx]
            val currTotals = totalsPerSlot[idx]
            val periodKey = when (slot) {
                is EvaluatedPeriodSlot.CalendarYearSlot -> ReportPeriodKey.CalendarYear(slot.year)
                is EvaluatedPeriodSlot.BillingCycleSlot -> {
                    val sampleCycleKey = currEvals
                        .firstOrNull { !it.meterType.isBalconySolar }
                        ?.periodKey as? ReportPeriodKey.BillingCycle
                        ?: currEvals.firstOrNull()?.periodKey as? ReportPeriodKey.BillingCycle
                    ReportPeriodKey.BillingCycle(
                        isCurrent = slot.isCurrent,
                        startYear = sampleCycleKey?.startYear ?: if (slot.isCurrent) asOfDate.year else asOfDate.year - 1,
                        endYear = sampleCycleKey?.endYear ?: if (slot.isCurrent) asOfDate.year else asOfDate.year - 1,
                        hasDistinctRanges = hasDistinctMeterPeriods,
                    )
                }
            }

            val costDelta = if (idx > 0) {
                computeAggregateCostDelta(
                    priorMeters = evalsPerSlot[idx - 1]
                        .filter { !it.meterType.isBalconySolar }
                        .associateBy { it.meterId },
                    currentMeters = currEvals
                        .filter { !it.meterType.isBalconySolar }
                        .associateBy { it.meterId },
                    priorTotalValue = totalsPerSlot[idx - 1].totalNetCostEur,
                    currentTotalValue = currTotals.totalNetCostEur,
                    valueSelector = { it.netCostEur },
                )
            } else {
                null
            }

            val solarDelta = if (idx > 0) {
                computeAggregateCostDelta(
                    priorMeters = evalsPerSlot[idx - 1]
                        .filter { it.meterType.isBalconySolar }
                        .associateBy { it.meterId },
                    currentMeters = currEvals
                        .filter { it.meterType.isBalconySolar }
                        .associateBy { it.meterId },
                    priorTotalValue = totalsPerSlot[idx - 1].totalSolarSavingsEur,
                    currentTotalValue = currTotals.totalSolarSavingsEur,
                    valueSelector = { it.solarSavingsEur },
                )
            } else {
                null
            }

            AnnualReportHouseholdYearRow(
                periodKey = periodKey,
                isPrimary = slot.isPrimary,
                coveredDays = currTotals.coveredDays,
                totalNetCostEur = currTotals.totalNetCostEur,
                totalPrepaymentsEur = currTotals.totalPrepaymentsEur,
                totalBalanceEur = currTotals.totalBalanceEur,
                costDelta = costDelta,
                totalSolarSavingsEur = currTotals.totalSolarSavingsEur,
                solarSavingsDelta = solarDelta,
            )
        }

        val hasTotalTrend = periodSlots.size >= 3
        val totalTrendCostDelta = if (hasTotalTrend) {
            computeAggregateCostDelta(
                priorMeters = evalsPerSlot.first()
                    .filter { !it.meterType.isBalconySolar }
                    .associateBy { it.meterId },
                currentMeters = evalsPerSlot.last()
                    .filter { !it.meterType.isBalconySolar }
                    .associateBy { it.meterId },
                priorTotalValue = totalsPerSlot.first().totalNetCostEur,
                currentTotalValue = totalsPerSlot.last().totalNetCostEur,
                valueSelector = { it.netCostEur },
            )
        } else {
            null
        }
        val totalTrendSolarDelta = if (hasTotalTrend) {
            computeAggregateCostDelta(
                priorMeters = evalsPerSlot.first()
                    .filter { it.meterType.isBalconySolar }
                    .associateBy { it.meterId },
                currentMeters = evalsPerSlot.last()
                    .filter { it.meterType.isBalconySolar }
                    .associateBy { it.meterId },
                priorTotalValue = totalsPerSlot.first().totalSolarSavingsEur,
                currentTotalValue = totalsPerSlot.last().totalSolarSavingsEur,
                valueSelector = { it.solarSavingsEur },
            )
        } else {
            null
        }

        return AnnualReportHouseholdComparison(
            rows = rows,
            totalTrendCostDelta = totalTrendCostDelta,
            totalTrendSolarSavingsDelta = totalTrendSolarDelta,
        )
    }

    private fun computeSingleDelta(
        priorValue: BigDecimal?,
        priorDays: Long,
        currentValue: BigDecimal?,
        currentDays: Long,
        isCurrency: Boolean,
        requirePositiveDaysForAbsolute: Boolean = !isCurrency,
    ): PeriodComparisonDelta {
        if (priorValue == null || currentValue == null) {
            return PeriodComparisonDelta(
                absoluteDelta = null,
                percentDelta = null,
                isDayNormalized = false,
                isPartialPeriodExcluded = false,
                dayCountDifference = 0L,
            )
        }
        val rawAbs = currentValue.subtract(priorValue).let {
            if (isCurrency) it.roundCurrency() else it.roundReading()
        }
        val absDelta = if (requirePositiveDaysForAbsolute && (priorDays <= 0L || currentDays <= 0L)) {
            null
        } else {
            rawAbs
        }
        val dayDiff = abs(currentDays - priorDays)
        if (priorDays < MIN_COMPARISON_DAYS || currentDays < MIN_COMPARISON_DAYS) {
            return PeriodComparisonDelta(
                absoluteDelta = absDelta,
                percentDelta = null,
                isDayNormalized = false,
                isPartialPeriodExcluded = true,
                dayCountDifference = dayDiff,
            )
        }

        val isNormalized = priorDays != currentDays
        val normalizedPrior = if (isNormalized) {
            priorValue
                .multiply(BigDecimal.valueOf(currentDays))
                .divide(
                    BigDecimal.valueOf(priorDays),
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
        } else {
            priorValue
        }

        val pct = if (normalizedPrior > BigDecimal.ZERO) {
            currentValue
                .subtract(normalizedPrior)
                .multiply(DomainMathConfig.HUNDRED)
                .divide(
                    normalizedPrior,
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
                .setScale(1, DomainMathConfig.ROUNDING_MODE)
        } else {
            null
        }

        return PeriodComparisonDelta(
            absoluteDelta = absDelta,
            percentDelta = pct,
            isDayNormalized = isNormalized && pct != null,
            isPartialPeriodExcluded = false,
            dayCountDifference = dayDiff,
        )
    }

    /**
     * Computes a fair aggregate delta across multiple meters (household or medium total).
     * If any active priced meter participating in either compared period has `< 60` covered days
     * or missing value in either period (e.g. a newly added meter in the later year), percentage
     * comparison is suppressed via `isPartialPeriodExcluded = true` to avoid artificial jumps.
     */
    private fun computeAggregateCostDelta(
        priorMeters: Map<Long, MeterPeriodEvaluation>,
        currentMeters: Map<Long, MeterPeriodEvaluation>,
        priorTotalValue: BigDecimal?,
        currentTotalValue: BigDecimal?,
        valueSelector: (MeterPeriodEvaluation) -> BigDecimal?,
    ): PeriodComparisonDelta {
        if (priorTotalValue == null || currentTotalValue == null) {
            return PeriodComparisonDelta(
                absoluteDelta = null,
                percentDelta = null,
                isDayNormalized = false,
                isPartialPeriodExcluded = false,
                dayCountDifference = 0L,
            )
        }
        val participatingIds = (priorMeters.keys + currentMeters.keys).filter { id ->
            priorMeters[id]?.let(valueSelector) != null || currentMeters[id]?.let(valueSelector) != null
        }
        val absDelta = currentTotalValue.subtract(priorTotalValue).roundCurrency()
        if (participatingIds.isEmpty()) {
            return PeriodComparisonDelta(
                absoluteDelta = absDelta,
                percentDelta = null,
                isDayNormalized = false,
                isPartialPeriodExcluded = false,
                dayCountDifference = 0L,
            )
        }

        var anyDayDiff = false
        var maxDayDiff = 0L
        for (id in participatingIds) {
            val p = priorMeters[id]
            val c = currentMeters[id]
            val pVal = p?.let(valueSelector)
            val cVal = c?.let(valueSelector)
            val pDays = p?.coveredDays ?: 0L
            val cDays = c?.coveredDays ?: 0L
            if (pVal == null || cVal == null || pDays < MIN_COMPARISON_DAYS || cDays < MIN_COMPARISON_DAYS) {
                return PeriodComparisonDelta(
                    absoluteDelta = absDelta,
                    percentDelta = null,
                    isDayNormalized = false,
                    isPartialPeriodExcluded = true,
                    dayCountDifference = abs(cDays - pDays),
                )
            }
            if (pDays != cDays) {
                anyDayDiff = true
                maxDayDiff = maxOf(maxDayDiff, abs(cDays - pDays))
            }
        }

        val normalizedPriorExact = participatingIds.fold(BigDecimal.ZERO) { acc, id ->
            val p = priorMeters.getValue(id)
            val c = currentMeters.getValue(id)
            val pVal = valueSelector(p)!!
            val normalized = if (p.coveredDays == c.coveredDays) {
                pVal
            } else {
                pVal
                    .multiply(BigDecimal.valueOf(c.coveredDays))
                    .divide(
                        BigDecimal.valueOf(p.coveredDays),
                        DomainMathConfig.INTERMEDIATE_SCALE,
                        DomainMathConfig.ROUNDING_MODE,
                    )
            }
            acc.add(normalized)
        }

        val pct = if (normalizedPriorExact > BigDecimal.ZERO) {
            currentTotalValue
                .subtract(normalizedPriorExact)
                .multiply(DomainMathConfig.HUNDRED)
                .divide(
                    normalizedPriorExact,
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
                .setScale(1, DomainMathConfig.ROUNDING_MODE)
        } else {
            null
        }

        return PeriodComparisonDelta(
            absoluteDelta = absDelta,
            percentDelta = pct,
            isDayNormalized = anyDayDiff && pct != null,
            isPartialPeriodExcluded = false,
            dayCountDifference = maxDayDiff,
        )
    }

    private fun computeEffectiveUnitPrice(
        meterType: MeterType,
        nativeUnit: MeasurementUnit,
        totalConsumptionRaw: BigDecimal,
        gasThermalKwh: BigDecimal?,
        netCostEur: BigDecimal?,
    ): EffectiveUnitPrice? {
        if (meterType.isBalconySolar || netCostEur == null) return null
        return when {
            meterType == MeterType.GAS && gasThermalKwh != null && gasThermalKwh > BigDecimal.ZERO -> {
                val ctPerKwh = netCostEur
                    .multiply(DomainMathConfig.HUNDRED)
                    .divide(gasThermalKwh, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                    .setScale(2, DomainMathConfig.ROUNDING_MODE)
                EffectiveUnitPrice(value = ctPerKwh, unit = EffectivePriceUnit.CT_PER_KWH)
            }

            nativeUnit == MeasurementUnit.KWH && totalConsumptionRaw > BigDecimal.ZERO -> {
                val ctPerKwh = netCostEur
                    .multiply(DomainMathConfig.HUNDRED)
                    .divide(totalConsumptionRaw, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                    .setScale(2, DomainMathConfig.ROUNDING_MODE)
                EffectiveUnitPrice(value = ctPerKwh, unit = EffectivePriceUnit.CT_PER_KWH)
            }

            nativeUnit == MeasurementUnit.CUBIC_METER && totalConsumptionRaw > BigDecimal.ZERO -> {
                val eurPerM3 = netCostEur
                    .divide(totalConsumptionRaw, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                    .setScale(2, DomainMathConfig.ROUNDING_MODE)
                EffectiveUnitPrice(value = eurPerM3, unit = EffectivePriceUnit.EUR_PER_M3)
            }

            else -> null
        }
    }

    private fun buildReadingRowsInRange(
        meterWithRegisters: MeterWithRegisters,
        readingsByRegisterId: Map<Long, List<Reading>>,
        range: DateRange,
    ): List<AnnualReportReadingRow> {
        val rows = mutableListOf<Pair<Int, AnnualReportReadingRow>>()
        for (register in meterWithRegisters.registers.sortedBy { it.sortOrder }) {
            val sorted = readingsByRegisterId[register.id]
                .orEmpty()
                .sortedWith(compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }))
            val rolloverDigits = register.effectiveRolloverDigits(meterWithRegisters.meter.rolloverDigits)

            sorted.forEachIndexed { idx, current ->
                if (!range.contains(current.readingDate)) return@forEachIndexed
                var delta: BigDecimal? = null
                var wasRollover = false
                if (idx > 0) {
                    val prev = sorted[idx - 1]
                    val step = ConsumptionInterpolator.computeStepDelta(
                        previousValue = prev.value,
                        currentValue = current.value,
                        isRollover = current.isRollover,
                        rolloverDigits = rolloverDigits,
                    )
                    if (step is StepDeltaResult.Valid) {
                        delta = step.delta.roundReading()
                        wasRollover = step.wasRollover
                    }
                }
                rows.add(
                    register.sortOrder to AnnualReportReadingRow(
                        date = current.readingDate,
                        registerRole = register.role,
                        obisCode = register.obisCode,
                        unit = register.unit,
                        value = current.value,
                        deltaFromPrevious = delta,
                        wasRollover = wasRollover,
                        reportedToProvider = current.reportedToProvider,
                    ),
                )
            }
        }
        return rows
            .sortedWith(compareBy<Pair<Int, AnnualReportReadingRow>>({ it.second.date }, { it.first }))
            .map { it.second }
    }

    private fun computePrepaymentsForRange(
        range: DateRange,
        contracts: List<ContractWithPeriods>,
    ): BigDecimal? {
        if (contracts.isEmpty()) return null
        val (resolved, overlaps) = TariffCostCalculator.resolveAndValidatePeriods(contracts)
        if (resolved.isEmpty() || overlaps.isNotEmpty()) return null
        val slices = TariffCostCalculator.partitionRangeByPeriods(range, resolved)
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

    private fun combineVariableCosts(
        energyCostEur: BigDecimal?,
        htCostEur: BigDecimal?,
        ntCostEur: BigDecimal?,
        freshWaterCostEur: BigDecimal?,
        wastewaterCostEur: BigDecimal?,
    ): BigDecimal? {
        val parts = listOfNotNull(energyCostEur, htCostEur, ntCostEur, freshWaterCostEur, wastewaterCostEur)
        if (parts.isEmpty()) return null
        return parts.fold(BigDecimal.ZERO) { acc, v -> acc.add(v) }.roundCurrency()
    }

    private fun computeMediumShares(
        primaryEvaluations: List<MeterPeriodEvaluation>,
        priorEvaluations: List<MeterPeriodEvaluation>?,
    ): List<AnnualReportMediumShare> {
        val utilityPrimary = primaryEvaluations.filter { !it.meterType.isBalconySolar && it.netCostEur != null }
        val positiveByMedium = utilityPrimary
            .filter { (it.netCostEur ?: BigDecimal.ZERO) > BigDecimal.ZERO }
            .groupBy { it.meterType.primaryMedium }
            .mapValues { (_, list) ->
                list.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.netCostEur!!) }.roundCurrency()
            }
            .filterValues { it > BigDecimal.ZERO }

        val totalPositive = positiveByMedium.values.fold(BigDecimal.ZERO) { acc, v -> acc.add(v) }
        if (totalPositive <= BigDecimal.ZERO) return emptyList()

        val utilityPriorByMedium = priorEvaluations
            ?.filter { !it.meterType.isBalconySolar }
            ?.groupBy { it.meterType.primaryMedium }
        val utilityPrimaryByMedium = primaryEvaluations
            .filter { !it.meterType.isBalconySolar }
            .groupBy { it.meterType.primaryMedium }

        return positiveByMedium.entries
            .sortedWith(
                compareByDescending<Map.Entry<UtilityMedium, BigDecimal>> { it.value }
                    .thenBy { it.key.ordinal },
            )
            .map { (medium, cost) ->
                val pct = cost
                    .multiply(BigDecimal("100"))
                    .divide(totalPositive, 2, RoundingMode.HALF_UP)
                    .toDouble()
                    .roundToInt()
                    .coerceIn(0, 100)

                val priorDelta = if (utilityPriorByMedium != null) {
                    val priorMediumList = utilityPriorByMedium[medium].orEmpty()
                    val primaryMediumList = utilityPrimaryByMedium[medium].orEmpty()
                    val priorWithCost = priorMediumList.filter { it.netCostEur != null }
                    val priorTotal = if (priorWithCost.isNotEmpty()) {
                        priorWithCost.fold(BigDecimal.ZERO) { acc, e -> acc.add(e.netCostEur!!) }.roundCurrency()
                    } else {
                        null
                    }
                    computeAggregateCostDelta(
                        priorMeters = priorMediumList.associateBy { it.meterId },
                        currentMeters = primaryMediumList.associateBy { it.meterId },
                        priorTotalValue = priorTotal,
                        currentTotalValue = cost,
                        valueSelector = { it.netCostEur },
                    )
                } else {
                    null
                }

                AnnualReportMediumShare(
                    medium = medium,
                    netCostEur = cost,
                    sharePercent = pct,
                    priorPeriodDelta = priorDelta,
                )
            }
    }

    private fun resolveCalendarYearRange(year: Int, asOfDate: LocalDate): DateRange {
        val start = LocalDate.of(year, 1, 1)
        val yearEnd = LocalDate.of(year, 12, 31)
        val end = if (year == asOfDate.year && asOfDate.isBefore(yearEnd)) asOfDate else yearEnd
        return DateRange(start, end)
    }

    private fun resolveBillingCycleRanges(
        activeContract: Contract?,
        asOfDate: LocalDate,
    ): ResolvedBillingCycles = if (activeContract != null) {
        val currentFull = BillingCycleResolver.resolveBillingCycle(
            anchorMonth = activeContract.billingCycleStartMonth,
            anchorDay = activeContract.billingCycleStartDay,
            asOfDate = asOfDate,
        )
        val currentEnd = if (asOfDate.isBefore(currentFull.endInclusive)) asOfDate else currentFull.endInclusive
        val currentEffective = if (currentEnd.isBefore(currentFull.startInclusive)) {
            currentFull
        } else {
            DateRange(currentFull.startInclusive, currentEnd)
        }
        val previousFull = BillingCycleResolver.resolveBillingCycle(
            anchorMonth = activeContract.billingCycleStartMonth,
            anchorDay = activeContract.billingCycleStartDay,
            asOfDate = currentFull.startInclusive.minusDays(1),
        )
        ResolvedBillingCycles(
            previousFull = previousFull,
            currentFull = currentFull,
            currentEffective = currentEffective,
        )
    } else {
        val currentFull = DateRange.ofYear(asOfDate.year)
        val currentEffective = resolveCalendarYearRange(asOfDate.year, asOfDate)
        val previousFull = DateRange.ofYear(asOfDate.year - 1)
        ResolvedBillingCycles(
            previousFull = previousFull,
            currentFull = currentFull,
            currentEffective = currentEffective,
        )
    }

    private fun buildTimelinesByRole(
        supplyPointMeters: List<MeterWithRegisters>,
        readingsByRegisterId: Map<Long, List<Reading>>,
    ): Map<RegisterRole, ConsumptionTimeline> {
        val segmentsByRole = mutableMapOf<RegisterRole, MutableList<RegisterReadingSegment>>()
        for (mwr in supplyPointMeters) {
            for (register in mwr.registers) {
                val seg = RegisterReadingSegment(
                    registerId = register.id,
                    role = register.role,
                    unit = register.unit,
                    rolloverDigits = register.effectiveRolloverDigits(mwr.meter.rolloverDigits),
                    readings = readingsByRegisterId[register.id].orEmpty(),
                )
                segmentsByRole.getOrPut(register.role) { mutableListOf() }.add(seg)
            }
        }
        return segmentsByRole.mapValues { (role, segments) ->
            ConsumptionInterpolator.buildTimeline(segments, role.unit)
        }
    }
}
