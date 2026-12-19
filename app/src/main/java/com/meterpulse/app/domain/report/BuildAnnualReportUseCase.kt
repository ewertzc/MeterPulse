package com.meterpulse.app.domain.report

import com.meterpulse.app.domain.math.BalconySolarSavingsCalculator
import com.meterpulse.app.domain.math.BillingCycleResolver
import com.meterpulse.app.domain.math.BonusAllocationMode
import com.meterpulse.app.domain.math.ConsumptionInterpolator
import com.meterpulse.app.domain.math.ConsumptionTimeline
import com.meterpulse.app.domain.math.DateRange
import com.meterpulse.app.domain.math.DomainMathConfig
import com.meterpulse.app.domain.math.RegisterReadingSegment
import com.meterpulse.app.domain.math.SavingsRateSource
import com.meterpulse.app.domain.math.StepDeltaResult
import com.meterpulse.app.domain.math.TariffCostCalculator
import com.meterpulse.app.domain.math.calendarMonthFraction
import com.meterpulse.app.domain.math.roundCurrency
import com.meterpulse.app.domain.math.roundReading
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Pure-Kotlin aggregator for MeterPulse annual & billing-cycle PDF reports (`BigDecimal`,
 * zero `android.*` imports, strictly excludes secrets/HA settings).
 */
object BuildAnnualReportUseCase {

    private val AVERAGE_DAYS_PER_MONTH = BigDecimal("30.4375")
    private val INVALID_FILENAME_CHARS = Regex("""[/\\:*?"<>|\p{Cntrl}]+""")
    private val WHITESPACE_OR_UNDERSCORE = Regex("""[\s_]+""")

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

    fun buildSuggestedFileName(
        periodSpec: ReportPeriodSpec,
        scope: ReportScope,
        singleMeterName: String?,
        asOfDate: LocalDate,
    ): String {
        val periodPart = when (periodSpec) {
            is ReportPeriodSpec.CalendarYear -> periodSpec.year.toString()
            ReportPeriodSpec.CurrentBillingCycle -> "Cycle-${asOfDate.year}"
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
    ): AnnualReportData {
        val availableYears = discoverAvailableYears(allReadings, asOfDate)
        val readingsByRegisterId = allReadings.groupBy { it.registerId }
        val metersBySupplyPoint = allMeters.groupBy { it.meter.supplyPointId }
        val contractsBySupplyPoint = allContracts.groupBy { it.contract.supplyPointId }

        val activeMeters = allMeters
            .filter { it.meter.isActive }
            .sortedWith(
                compareBy<MeterWithRegisters>(
                    { it.meter.meterType.primaryMedium.ordinal },
                    { it.meter.name.lowercase() },
                    { it.meter.id },
                ),
            )

        val targetMeters = when (scope) {
            ReportScope.AllActiveMeters -> activeMeters
            is ReportScope.SingleMeter -> activeMeters.filter { it.meter.id == scope.meterId }
        }

        val sections = targetMeters.map { activeMeter ->
            buildMeterSection(
                activeMeter = activeMeter,
                supplyPointMeters = metersBySupplyPoint[activeMeter.meter.supplyPointId].orEmpty(),
                supplyPointContracts = contractsBySupplyPoint[activeMeter.meter.supplyPointId].orEmpty(),
                allMeters = allMeters,
                allContracts = allContracts,
                readingsByRegisterId = readingsByRegisterId,
                periodSpec = periodSpec,
                asOfDate = asOfDate,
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

        val sectionsWithCosts = sections.filter { !it.meterType.isBalconySolar && it.netCostEur != null }
        val totalNetCost = if (sectionsWithCosts.isNotEmpty()) {
            sectionsWithCosts.fold(BigDecimal.ZERO) { acc, s -> acc.add(s.netCostEur!!) }.roundCurrency()
        } else {
            null
        }
        val sectionsWithPrepayments = sections.filter { !it.meterType.isBalconySolar && it.prepaymentsEur != null }
        val totalPrepayments = if (sectionsWithPrepayments.isNotEmpty()) {
            sectionsWithPrepayments.fold(BigDecimal.ZERO) { acc, s -> acc.add(s.prepaymentsEur!!) }.roundCurrency()
        } else {
            null
        }
        val totalBalance = if (totalNetCost != null && totalPrepayments != null && totalPrepayments > BigDecimal.ZERO) {
            totalPrepayments.subtract(totalNetCost).roundCurrency()
        } else {
            null
        }
        val solarSavingsSections = sections.filter { it.meterType.isBalconySolar && it.solarSavingsEur != null }
        val totalSolarSavings = if (solarSavingsSections.isNotEmpty()) {
            solarSavingsSections.fold(BigDecimal.ZERO) { acc, s -> acc.add(s.solarSavingsEur!!) }.roundCurrency()
        } else {
            null
        }

        val mediumShares = computeMediumShares(sectionsWithCosts)
        val singleMeterName = (scope as? ReportScope.SingleMeter)?.let {
            sections.firstOrNull()?.meterName
        }

        return AnnualReportData(
            periodSpec = periodSpec,
            overallRange = overallRange,
            generatedOn = asOfDate,
            scope = scope,
            totalNetCostEur = totalNetCost,
            totalPrepaymentsEur = totalPrepayments,
            totalBalanceEur = totalBalance,
            mediumShares = mediumShares,
            meterSections = sections,
            availableYears = availableYears,
            suggestedFileName = buildSuggestedFileName(
                periodSpec = periodSpec,
                scope = scope,
                singleMeterName = singleMeterName,
                asOfDate = asOfDate,
            ),
            totalSolarSavingsEur = totalSolarSavings,
        )
    }

    private fun buildMeterSection(
        activeMeter: MeterWithRegisters,
        supplyPointMeters: List<MeterWithRegisters>,
        supplyPointContracts: List<ContractWithPeriods>,
        allMeters: List<MeterWithRegisters>,
        allContracts: List<ContractWithPeriods>,
        readingsByRegisterId: Map<Long, List<Reading>>,
        periodSpec: ReportPeriodSpec,
        asOfDate: LocalDate,
    ): AnnualReportMeterSection {
        val isBalconySolar = activeMeter.meter.meterType.isBalconySolar
        val activeContract = if (isBalconySolar) {
            null
        } else {
            supplyPointContracts.firstOrNull { it.contract.isActive }?.contract
                ?: supplyPointContracts.firstOrNull()?.contract
        }

        val effectiveRange = when (periodSpec) {
            is ReportPeriodSpec.CalendarYear -> resolveCalendarYearRange(periodSpec.year, asOfDate)
            ReportPeriodSpec.CurrentBillingCycle -> {
                if (activeContract != null) {
                    val fullCycle = BillingCycleResolver.resolveBillingCycle(
                        anchorMonth = activeContract.billingCycleStartMonth,
                        anchorDay = activeContract.billingCycleStartDay,
                        asOfDate = asOfDate,
                    )
                    val end = if (asOfDate.isBefore(fullCycle.endInclusive)) asOfDate else fullCycle.endInclusive
                    if (end.isBefore(fullCycle.startInclusive)) fullCycle else DateRange(fullCycle.startInclusive, end)
                } else {
                    resolveCalendarYearRange(asOfDate.year, asOfDate)
                }
            }
        }

        val timelinesByRole = buildTimelinesByRole(supplyPointMeters, readingsByRegisterId)

        val costResult = TariffCostCalculator.calculatePeriodCost(
            range = effectiveRange,
            meterType = activeMeter.meter.meterType,
            timelinesByRole = timelinesByRole,
            contracts = supplyPointContracts,
            bonusAllocationMode = BonusAllocationMode.ONCE_PER_BILLING_YEAR,
        )

        val sortedRegisters = activeMeter.registers.sortedBy { it.sortOrder }
        val registerSummaries = sortedRegisters.map { register ->
            val regReadings = readingsByRegisterId[register.id]
                .orEmpty()
                .sortedWith(compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }))
            val inRange = regReadings.filter { effectiveRange.contains(it.readingDate) }
            val startReading = inRange.firstOrNull()
                ?: regReadings.lastOrNull { it.readingDate.isBefore(effectiveRange.startInclusive) }
            val endReading = inRange.lastOrNull()
            val roleConsumption = costResult.rawConsumptionByRole[register.role] ?: BigDecimal.ZERO.roundReading()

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

        val dailyAvg = costResult.dailyAverageRaw
        val monthlyAvg = dailyAvg?.multiply(AVERAGE_DAYS_PER_MONTH)?.roundReading()

        val combinedEnergyCost = combineVariableCosts(
            energyCostEur = costResult.energyCostEur,
            htCostEur = costResult.htCostEur,
            ntCostEur = costResult.ntCostEur,
            freshWaterCostEur = costResult.freshWaterCostEur,
            wastewaterCostEur = costResult.wastewaterCostEur,
        )

        val prepaymentsEur = if (isBalconySolar) {
            null
        } else {
            computePrepaymentsForRange(
                range = effectiveRange,
                contracts = supplyPointContracts,
            )
        }
        val balanceEur = if (!isBalconySolar && costResult.netCostEur != null && prepaymentsEur != null && prepaymentsEur > BigDecimal.ZERO) {
            prepaymentsEur.subtract(costResult.netCostEur).roundCurrency()
        } else {
            null
        }

        val solarSavings = if (isBalconySolar) {
            val rateContext = BalconySolarSavingsCalculator.resolveRateContext(
                balconySolarContracts = supplyPointContracts,
                allMeters = allMeters,
                allContracts = allContracts,
                asOfDate = asOfDate,
            )
            BalconySolarSavingsCalculator.calculatePeriodSavings(
                range = effectiveRange,
                timeline = timelinesByRole[RegisterRole.SOLAR_GENERATION],
                rateContext = rateContext,
            )
        } else {
            null
        }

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
            totalConsumptionRaw = costResult.totalRawConsumption,
            nativeUnit = costResult.nativeUnit,
            gasThermalKwh = costResult.gasThermalKwh,
            averagePerMonth = monthlyAvg,
            averagePerDay = dailyAvg,
            coveredDays = costResult.coveredConsumptionDays,
            baseCostEur = if (isBalconySolar) null else costResult.baseCostEur,
            energyCostEur = if (isBalconySolar) null else combinedEnergyCost,
            feedInCreditEur = if (isBalconySolar) null else costResult.feedInCreditEur,
            bonusCreditEur = if (isBalconySolar) null else costResult.bonusCreditEur,
            netCostEur = if (isBalconySolar) null else costResult.netCostEur,
            prepaymentsEur = prepaymentsEur,
            balanceEur = balanceEur,
            readingRows = readingRows,
            solarSavingsEur = solarSavings?.savingsEur,
            solarSavingsEstimated = solarSavings?.rateSource == SavingsRateSource.AUTO_ELECTRICITY_RATE,
            solarSavingsRateCtPerKwh = solarSavings?.effectiveRateCtPerKwh,
        )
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
        sectionsWithCosts: List<AnnualReportMeterSection>,
    ): List<AnnualReportMediumShare> {
        val positiveByMedium = sectionsWithCosts
            .filter { (it.netCostEur ?: BigDecimal.ZERO) > BigDecimal.ZERO }
            .groupBy { it.medium }
            .mapValues { (_, list) ->
                list.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.netCostEur!!) }.roundCurrency()
            }
            .filterValues { it > BigDecimal.ZERO }

        val totalPositive = positiveByMedium.values.fold(BigDecimal.ZERO) { acc, v -> acc.add(v) }
        if (totalPositive <= BigDecimal.ZERO) return emptyList()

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
                AnnualReportMediumShare(
                    medium = medium,
                    netCostEur = cost,
                    sharePercent = pct,
                )
            }
    }

    private fun resolveCalendarYearRange(year: Int, asOfDate: LocalDate): DateRange {
        val start = LocalDate.of(year, 1, 1)
        val yearEnd = LocalDate.of(year, 12, 31)
        val end = if (year == asOfDate.year && asOfDate.isBefore(yearEnd)) asOfDate else yearEnd
        return DateRange(start, end)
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
