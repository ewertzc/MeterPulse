package com.meterpulse.app.domain.usecase

import com.meterpulse.app.domain.math.BalconySolarSavingsCalculator
import com.meterpulse.app.domain.math.BalconySolarSummary
import com.meterpulse.app.domain.math.BonusAllocationMode
import com.meterpulse.app.domain.math.ConsumptionInterpolator
import com.meterpulse.app.domain.math.ConsumptionOutlierDetector
import com.meterpulse.app.domain.math.ConsumptionTimeline
import com.meterpulse.app.domain.math.DateRange
import com.meterpulse.app.domain.math.DomainMathConfig
import com.meterpulse.app.domain.math.OutlierAssessment
import com.meterpulse.app.domain.math.PeriodCostResult
import com.meterpulse.app.domain.math.PrepaymentProjectionEngine
import com.meterpulse.app.domain.math.PrepaymentProjectionResult
import com.meterpulse.app.domain.math.PrepaymentThresholds
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.math.RegisterReadingSegment
import com.meterpulse.app.domain.math.StepDeltaResult
import com.meterpulse.app.domain.math.TariffCostCalculator
import com.meterpulse.app.domain.math.roundCurrency
import com.meterpulse.app.domain.math.roundReading
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

enum class SparklineTrend {
    UP,
    DOWN,
    FLAT,
    NONE,
}

data class MeterSparklineData(
    val monthlyValues: List<Double> = emptyList(),
    val trend: SparklineTrend = SparklineTrend.NONE,
    val firstMonth: YearMonth? = null,
    val lastMonth: YearMonth? = null,
) {
    val hasEnoughData: Boolean
        get() = monthlyValues.size >= 2
}

data class CostMixSegment(
    val meterId: Long,
    val supplyPointId: Long,
    val meterName: String,
    val medium: UtilityMedium,
    val projectedNetCostEur: BigDecimal,
    val shareFraction: Float,
)

data class RegisterSummary(
    val register: MeterRegister,
    val latestReading: Reading?,
    val previousReading: Reading?,
    val deltaSincePrevious: BigDecimal?,
    val daysSincePrevious: Long?,
    val dailyAverage: BigDecimal?,
    val wasLatestRollover: Boolean,
)

data class MeterCardSummary(
    val meterWithRegisters: MeterWithRegisters,
    val registerSummaries: List<RegisterSummary>,
    val latestReadingDate: LocalDate?,
    val activeContractName: String?,
    val projection: PrepaymentProjectionResult?,
    val observedPeriodCost: PeriodCostResult?,
    val readingCount: Int,
    val sparkline: MeterSparklineData = MeterSparklineData(),
    val latestOutlier: OutlierAssessment? = null,
    val balconySolarSummary: BalconySolarSummary? = null,
)

data class ContractAmpelItem(
    val meterId: Long,
    val supplyPointId: Long,
    val meterName: String,
    val medium: UtilityMedium,
    val providerName: String,
    val tariffName: String,
    val projection: PrepaymentProjectionResult,
    val hasPrepaymentConfigured: Boolean,
    val prepaymentCoverageFraction: Float?,
)

data class AggregatedPrepaymentSummary(
    val status: PrepaymentTrafficLight,
    val projectedBalanceEur: BigDecimal?,
    val projectedNetCostEur: BigDecimal?,
    val projectedPrepaymentTotalEur: BigDecimal?,
    val projectedContractCount: Int,
    val activeContractCount: Int,
    val contractItems: List<ContractAmpelItem>,
    val costMixSegments: List<CostMixSegment> = emptyList(),
    val totalPositiveProjectedCostEur: BigDecimal? = null,
    val hasAnyPrepaymentConfigured: Boolean = false,
)

data class ArchivedMeterSummary(
    val meterWithRegisters: MeterWithRegisters,
    val readingCount: Int,
)

data class DashboardSnapshot(
    val activeMeters: List<MeterCardSummary>,
    val archivedMeterCount: Int,
    val ampelSummary: AggregatedPrepaymentSummary,
    val asOfDate: LocalDate,
    val archivedMeters: List<ArchivedMeterSummary> = emptyList(),
)

data class ReadingHistoryItem(
    val reading: Reading,
    val register: MeterRegister,
    val deltaFromPrevious: BigDecimal?,
    val daysFromPrevious: Long?,
    val dailyAverage: BigDecimal?,
    val wasRollover: Boolean,
)

object BuildDashboardSnapshotUseCase {

    fun build(
        allMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
        allContracts: List<ContractWithPeriods>,
        asOfDate: LocalDate,
        thresholds: PrepaymentThresholds = PrepaymentThresholds(),
    ): DashboardSnapshot {
        val readingsByRegisterId = allReadings.groupBy { it.registerId }
        val metersBySupplyPoint = allMeters.groupBy { it.meter.supplyPointId }
        val contractsBySupplyPoint = allContracts.groupBy { it.contract.supplyPointId }

        val activeMeters = allMeters
            .filter { it.meter.isActive }
            .sortedWith(compareBy({ it.meter.meterType.primaryMedium.ordinal }, { it.meter.name.lowercase() }, { it.meter.id }))
        val archivedMeters = allMeters
            .filter { !it.meter.isActive }
            .sortedWith(
                compareByDescending<MeterWithRegisters> { it.meter.removedOn }
                    .thenBy { it.meter.name.lowercase() }
                    .thenBy { it.meter.id },
            )
            .map { archived ->
                ArchivedMeterSummary(
                    meterWithRegisters = archived,
                    readingCount = archived.registers.sumOf { reg -> readingsByRegisterId[reg.id]?.size ?: 0 },
                )
            }
        val archivedCount = archivedMeters.size

        val contractItems = mutableListOf<ContractAmpelItem>()
        val meterSummaries = activeMeters.map { activeMeter ->
            val supplyPointId = activeMeter.meter.supplyPointId
            val supplyPointMeters = metersBySupplyPoint[supplyPointId].orEmpty()
            val timelinesByRole = buildTimelinesByRole(supplyPointMeters, readingsByRegisterId)

            val registerSummaries = activeMeter.registers
                .sortedBy { it.sortOrder }
                .map { register ->
                    buildRegisterSummary(
                        register = register,
                        meterRolloverDigits = activeMeter.meter.rolloverDigits,
                        readings = readingsByRegisterId[register.id].orEmpty(),
                        roleTimeline = timelinesByRole[register.role],
                    )
                }

            val latestDate = registerSummaries.mapNotNull { it.latestReading?.readingDate }.maxOrNull()
            val supplyPointContracts = contractsBySupplyPoint[supplyPointId].orEmpty()
            val isBalconySolar = activeMeter.meter.meterType.isBalconySolar
            val activeContracts = supplyPointContracts.filter { it.contract.isActive }
            val primaryContract = if (isBalconySolar) {
                null
            } else {
                activeContracts.firstOrNull()?.contract
                    ?: supplyPointContracts.firstOrNull()?.contract
            }

            val balconySolarSummary = if (isBalconySolar) {
                BalconySolarSavingsCalculator.buildSummary(
                    timeline = timelinesByRole[RegisterRole.SOLAR_GENERATION],
                    balconySolarContracts = supplyPointContracts,
                    allMeters = allMeters,
                    allContracts = allContracts,
                    asOfDate = asOfDate,
                )
            } else {
                null
            }

            val projection = if (!isBalconySolar && supplyPointContracts.isNotEmpty()) {
                PrepaymentProjectionEngine.projectBillingCycle(
                    meterType = activeMeter.meter.meterType,
                    timelinesByRole = timelinesByRole,
                    contracts = supplyPointContracts,
                    asOfDate = asOfDate,
                    thresholds = thresholds,
                )
            } else {
                null
            }

            if (!isBalconySolar && projection != null && primaryContract != null && activeContracts.isNotEmpty()) {
                val hasPrepaymentConfigured =
                    (projection.projectedPrepaymentTotalEur ?: BigDecimal.ZERO) > BigDecimal.ZERO
                val prepaymentCoverageFraction = computePrepaymentCoverageFraction(
                    projectedPrepaymentTotalEur = projection.projectedPrepaymentTotalEur,
                    projectedNetCostEur = projection.projectedNetCostEur,
                    hasPrepaymentConfigured = hasPrepaymentConfigured,
                )
                contractItems.add(
                    ContractAmpelItem(
                        meterId = activeMeter.meter.id,
                        supplyPointId = supplyPointId,
                        meterName = activeMeter.meter.name,
                        medium = activeMeter.meter.meterType.primaryMedium,
                        providerName = primaryContract.providerName,
                        tariffName = primaryContract.tariffName,
                        projection = projection,
                        hasPrepaymentConfigured = hasPrepaymentConfigured,
                        prepaymentCoverageFraction = prepaymentCoverageFraction,
                    ),
                )
            }

            val observedPeriodCost = if (isBalconySolar) {
                null
            } else {
                computeObservedPeriodCost(
                    meter = activeMeter,
                    timelinesByRole = timelinesByRole,
                    contracts = supplyPointContracts,
                    projection = projection,
                    asOfDate = asOfDate,
                )
            }

            val sparkline = buildSparklineData(
                meterType = activeMeter.meter.meterType,
                timelinesByRole = timelinesByRole,
                asOfDate = asOfDate,
            )

            val meterReadingCount = activeMeter.registers.sumOf { reg ->
                readingsByRegisterId[reg.id]?.size ?: 0
            }

            // Evaluate each register strictly against its own role timeline; pick the most severe outlier.
            val latestOutlier = activeMeter.registers
                .mapNotNull { reg ->
                    val roleTimeline = timelinesByRole[reg.role] ?: return@mapNotNull null
                    ConsumptionOutlierDetector.evaluateLatestInterval(
                        timeline = roleTimeline,
                        registerRole = reg.role,
                    )
                }
                .sortedWith(
                    compareByDescending<OutlierAssessment> { it.level.ordinal }
                        .thenByDescending { it.percentAboveBaseline },
                )
                .firstOrNull()

            MeterCardSummary(
                meterWithRegisters = activeMeter,
                registerSummaries = registerSummaries,
                latestReadingDate = latestDate,
                activeContractName = primaryContract?.let { "${it.providerName} · ${it.tariffName}" },
                projection = projection,
                observedPeriodCost = observedPeriodCost,
                readingCount = meterReadingCount,
                sparkline = sparkline,
                latestOutlier = latestOutlier,
                balconySolarSummary = balconySolarSummary,
            )
        }

        val ampelSummary = aggregateAmpel(
            contractItems = contractItems,
            hasMeters = activeMeters.any { !it.meter.meterType.isBalconySolar },
            thresholds = thresholds,
        )

        return DashboardSnapshot(
            activeMeters = meterSummaries,
            archivedMeterCount = archivedCount,
            ampelSummary = ampelSummary,
            asOfDate = asOfDate,
            archivedMeters = archivedMeters,
        )
    }

    fun buildMeterHistory(
        meterWithRegisters: MeterWithRegisters,
        readings: List<Reading>,
    ): List<ReadingHistoryItem> {
        val registerById = meterWithRegisters.registers.associateBy { it.id }
        val readingsByRegister = readings.groupBy { it.registerId }
        val items = mutableListOf<ReadingHistoryItem>()

        for ((registerId, regReadings) in readingsByRegister) {
            val register = registerById[registerId] ?: continue
            val sorted = regReadings.sortedWith(
                compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }),
            )
            val rolloverDigits = register.effectiveRolloverDigits(meterWithRegisters.meter.rolloverDigits)

            sorted.forEachIndexed { index, current ->
                if (index == 0) {
                    items.add(
                        ReadingHistoryItem(
                            reading = current,
                            register = register,
                            deltaFromPrevious = null,
                            daysFromPrevious = null,
                            dailyAverage = null,
                            wasRollover = false,
                        ),
                    )
                } else {
                    val previous = sorted[index - 1]
                    val days = ChronoUnit.DAYS.between(previous.readingDate, current.readingDate)
                    val step = ConsumptionInterpolator.computeStepDelta(
                        previousValue = previous.value,
                        currentValue = current.value,
                        isRollover = current.isRollover,
                        rolloverDigits = rolloverDigits,
                    )
                    val valid = step as? StepDeltaResult.Valid
                    val delta = valid?.delta?.roundReading()
                    val dailyAvg = if (valid != null && days > 0L) {
                        valid.delta
                            .divide(
                                BigDecimal.valueOf(days),
                                DomainMathConfig.INTERMEDIATE_SCALE,
                                DomainMathConfig.ROUNDING_MODE,
                            )
                            .roundReading()
                    } else {
                        null
                    }
                    items.add(
                        ReadingHistoryItem(
                            reading = current,
                            register = register,
                            deltaFromPrevious = delta,
                            daysFromPrevious = days,
                            dailyAverage = dailyAvg,
                            wasRollover = valid?.wasRollover == true,
                        ),
                    )
                }
            }
        }

        return items.sortedWith(
            compareByDescending<ReadingHistoryItem> { it.reading.readingDate }
                .thenByDescending { it.reading.recordedAtEpochMillis }
                .thenBy { it.register.sortOrder }
                .thenByDescending { it.reading.id },
        )
    }

    private fun buildTimelinesByRole(
        supplyPointMeters: List<MeterWithRegisters>,
        readingsByRegisterId: Map<Long, List<Reading>>,
    ): Map<RegisterRole, ConsumptionTimeline> {
        val segmentsByRole = mutableMapOf<RegisterRole, MutableList<RegisterReadingSegment>>()
        for (mwr in supplyPointMeters) {
            for (register in mwr.registers) {
                val regReadings = readingsByRegisterId[register.id].orEmpty()
                val segment = RegisterReadingSegment(
                    registerId = register.id,
                    role = register.role,
                    unit = register.unit,
                    rolloverDigits = register.effectiveRolloverDigits(mwr.meter.rolloverDigits),
                    readings = regReadings,
                )
                segmentsByRole.getOrPut(register.role) { mutableListOf() }.add(segment)
            }
        }
        return segmentsByRole.mapValues { (role, segments) ->
            ConsumptionInterpolator.buildTimeline(segments, role.unit)
        }
    }

    private fun buildRegisterSummary(
        register: MeterRegister,
        meterRolloverDigits: Int?,
        readings: List<Reading>,
        roleTimeline: ConsumptionTimeline?,
    ): RegisterSummary {
        val sorted = readings.sortedWith(
            compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }),
        )
        val latest = sorted.lastOrNull()
        val previous = if (sorted.size >= 2) sorted[sorted.lastIndex - 1] else null

        var delta: BigDecimal? = null
        var days: Long? = null
        var dailyAvg: BigDecimal? = null
        var wasRollover = false

        if (latest != null && previous != null) {
            val stepDays = ChronoUnit.DAYS.between(previous.readingDate, latest.readingDate)
            days = stepDays
            val step = ConsumptionInterpolator.computeStepDelta(
                previousValue = previous.value,
                currentValue = latest.value,
                isRollover = latest.isRollover,
                rolloverDigits = register.effectiveRolloverDigits(meterRolloverDigits),
            )
            if (step is StepDeltaResult.Valid) {
                delta = step.delta.roundReading()
                wasRollover = step.wasRollover
                if (stepDays > 0L) {
                    dailyAvg = step.delta
                        .divide(
                            BigDecimal.valueOf(stepDays),
                            DomainMathConfig.INTERMEDIATE_SCALE,
                            DomainMathConfig.ROUNDING_MODE,
                        )
                        .roundReading()
                }
            }
        }

        if (dailyAvg == null && roleTimeline != null) {
            val first = roleTimeline.firstCoveredDate
            val last = roleTimeline.lastCoveredDate
            if (first != null && last != null) {
                dailyAvg = ConsumptionInterpolator.consumptionForRange(
                    timeline = roleTimeline,
                    range = DateRange(first, last),
                ).dailyAverage
            }
        }

        return RegisterSummary(
            register = register,
            latestReading = latest,
            previousReading = previous,
            deltaSincePrevious = delta,
            daysSincePrevious = days,
            dailyAverage = dailyAvg,
            wasLatestRollover = wasRollover,
        )
    }

    private fun computeObservedPeriodCost(
        meter: MeterWithRegisters,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        contracts: List<ContractWithPeriods>,
        projection: PrepaymentProjectionResult?,
        asOfDate: LocalDate,
    ): PeriodCostResult? {
        if (contracts.isEmpty()) return null
        val cycle = projection?.billingCycle ?: return null
        val end = if (asOfDate.isBefore(cycle.endInclusive)) asOfDate else cycle.endInclusive
        if (end.isBefore(cycle.startInclusive)) return null
        val window = DateRange(cycle.startInclusive, end)
        val result = TariffCostCalculator.calculatePeriodCost(
            range = window,
            meterType = meter.meter.meterType,
            timelinesByRole = timelinesByRole,
            contracts = contracts,
            bonusAllocationMode = BonusAllocationMode.NONE,
        )
        return if (result.coveredConsumptionDays > 0L && result.hasCosts) result else null
    }

    private fun aggregateAmpel(
        contractItems: List<ContractAmpelItem>,
        hasMeters: Boolean,
        thresholds: PrepaymentThresholds,
    ): AggregatedPrepaymentSummary {
        if (!hasMeters || contractItems.isEmpty()) {
            return AggregatedPrepaymentSummary(
                status = PrepaymentTrafficLight.NO_CONTRACT_DATA,
                projectedBalanceEur = null,
                projectedNetCostEur = null,
                projectedPrepaymentTotalEur = null,
                projectedContractCount = 0,
                activeContractCount = contractItems.size,
                contractItems = contractItems,
            )
        }

        val projected = contractItems.filter { item ->
            item.projection.status == PrepaymentTrafficLight.CREDIT ||
                item.projection.status == PrepaymentTrafficLight.ON_TRACK ||
                item.projection.status == PrepaymentTrafficLight.DEFICIT
        }

        if (projected.isEmpty()) {
            val fallbackStatus = when {
                contractItems.any { it.projection.status == PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA } ->
                    PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA
                contractItems.any { it.projection.status == PrepaymentTrafficLight.INSUFFICIENT_DATA } ->
                    PrepaymentTrafficLight.INSUFFICIENT_DATA
                else -> PrepaymentTrafficLight.NO_CONTRACT_DATA
            }
            return AggregatedPrepaymentSummary(
                status = fallbackStatus,
                projectedBalanceEur = null,
                projectedNetCostEur = null,
                projectedPrepaymentTotalEur = null,
                projectedContractCount = 0,
                activeContractCount = contractItems.size,
                contractItems = contractItems,
            )
        }

        val totalNetCost = projected.fold(BigDecimal.ZERO) { acc, item ->
            acc.add(item.projection.projectedNetCostEur ?: BigDecimal.ZERO)
        }.roundCurrency()
        val totalPrepayment = projected.fold(BigDecimal.ZERO) { acc, item ->
            acc.add(item.projection.projectedPrepaymentTotalEur ?: BigDecimal.ZERO)
        }.roundCurrency()
        val totalBalance = totalPrepayment.subtract(totalNetCost).roundCurrency()

        val status = when {
            totalNetCost <= BigDecimal.ZERO -> PrepaymentTrafficLight.CREDIT
            totalPrepayment <= BigDecimal.ZERO -> PrepaymentTrafficLight.DEFICIT
            else -> {
                val ratio = totalNetCost.divide(
                    totalPrepayment,
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
                when {
                    ratio <= thresholds.creditMaxRatio -> PrepaymentTrafficLight.CREDIT
                    ratio <= thresholds.onTrackMaxRatio -> PrepaymentTrafficLight.ON_TRACK
                    else -> PrepaymentTrafficLight.DEFICIT
                }
            }
        }

        val positiveCostItems = projected.filter { item ->
            val netCost = item.projection.projectedNetCostEur
            netCost != null && netCost > BigDecimal.ZERO
        }
        val totalPositiveCostExact = positiveCostItems.fold(BigDecimal.ZERO) { acc, item ->
            acc.add(item.projection.projectedNetCostEur!!)
        }
        val costMixSegments = if (totalPositiveCostExact > BigDecimal.ZERO) {
            positiveCostItems
                .sortedWith(
                    compareByDescending<ContractAmpelItem> { it.projection.projectedNetCostEur!! }
                        .thenBy { it.medium.ordinal }
                        .thenBy { it.meterName.lowercase() }
                        .thenBy { it.meterId },
                )
                .map { item ->
                    val cost = item.projection.projectedNetCostEur!!.roundCurrency()
                    val share = item.projection.projectedNetCostEur
                        .divide(
                            totalPositiveCostExact,
                            DomainMathConfig.INTERMEDIATE_SCALE,
                            DomainMathConfig.ROUNDING_MODE,
                        )
                        .toFloat()
                        .takeIf { it.isFinite() }
                        ?.coerceIn(0f, 1f)
                        ?: 0f
                    CostMixSegment(
                        meterId = item.meterId,
                        supplyPointId = item.supplyPointId,
                        meterName = item.meterName,
                        medium = item.medium,
                        projectedNetCostEur = cost,
                        shareFraction = share,
                    )
                }
        } else {
            emptyList()
        }

        val totalPositiveCostRounded = if (totalPositiveCostExact > BigDecimal.ZERO) {
            totalPositiveCostExact.roundCurrency()
        } else {
            null
        }
        val hasAnyPrepayment = projected.any { it.hasPrepaymentConfigured }

        return AggregatedPrepaymentSummary(
            status = status,
            projectedBalanceEur = totalBalance,
            projectedNetCostEur = totalNetCost,
            projectedPrepaymentTotalEur = totalPrepayment,
            projectedContractCount = projected.size,
            activeContractCount = contractItems.size,
            contractItems = contractItems,
            costMixSegments = costMixSegments,
            totalPositiveProjectedCostEur = totalPositiveCostRounded,
            hasAnyPrepaymentConfigured = hasAnyPrepayment,
        )
    }

    private const val SPARKLINE_MAX_MONTHS = 12
    private const val SPARKLINE_TREND_THRESHOLD = 0.03
    private const val SPARKLINE_MIN_TRAILING_MONTH_DAYS = 2L

    internal data class MonthlyDailyAverageEntry(
        val yearMonth: YearMonth,
        val dailyAverage: BigDecimal,
        val dailyAverageDouble: Double,
        val monthConsumption: BigDecimal,
        val coveredDays: Long,
    )

    internal fun primaryCurveRolesFor(meterType: MeterType): List<RegisterRole> = when (meterType) {
        MeterType.ELECTRICITY_DUAL_HT_NT -> listOf(RegisterRole.HIGH_TARIFF_HT, RegisterRole.LOW_TARIFF_NT)
        MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> listOf(RegisterRole.GRID_IMPORT)
        else -> listOf(meterType.defaultRegisterRoles.first())
    }

    internal fun computeMonthlyDailyAverageSeries(
        meterType: MeterType,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        asOfDate: LocalDate,
        maxMonths: Int = SPARKLINE_MAX_MONTHS,
    ): List<MonthlyDailyAverageEntry> {
        val roles = primaryCurveRolesFor(meterType)
        val timelines = roles.mapNotNull { timelinesByRole[it] }
        if (timelines.isEmpty()) return emptyList()

        val lastCovered = timelines.mapNotNull { it.lastCoveredDate }.maxOrNull() ?: return emptyList()
        val effectiveLastDate = if (lastCovered.isAfter(asOfDate)) asOfDate else lastCovered
        val endMonth = YearMonth.from(effectiveLastDate)
        val startMonth = endMonth.minusMonths((maxMonths - 1).coerceAtLeast(0).toLong())

        val rawEntries = mutableListOf<MonthlyDailyAverageEntry>()
        var cursor = startMonth
        while (!cursor.isAfter(endMonth)) {
            val range = DateRange(cursor.atDay(1), cursor.atEndOfMonth())
            var monthTotal = BigDecimal.ZERO
            var maxCoveredDays = 0L
            for (timeline in timelines) {
                val stats = ConsumptionInterpolator.consumptionForRange(timeline, range)
                if (stats.coveredDays > 0L) {
                    maxCoveredDays = maxOf(maxCoveredDays, stats.coveredDays)
                    monthTotal = monthTotal.add(stats.totalConsumption)
                }
            }
            if (maxCoveredDays > 0L) {
                // Daily average per month (kWh/d or m3/d) avoids artificial cliffs in partial current months.
                val dailyAvgDecimal = monthTotal
                    .divide(
                        BigDecimal.valueOf(maxCoveredDays),
                        DomainMathConfig.INTERMEDIATE_SCALE,
                        DomainMathConfig.ROUNDING_MODE,
                    )
                    .roundReading()
                    .max(BigDecimal.ZERO)
                val dailyAvgDouble = dailyAvgDecimal.toDouble()
                if (dailyAvgDouble.isFinite()) {
                    rawEntries.add(
                        MonthlyDailyAverageEntry(
                            yearMonth = cursor,
                            dailyAverage = dailyAvgDecimal,
                            dailyAverageDouble = dailyAvgDouble.coerceAtLeast(0.0),
                            monthConsumption = monthTotal.roundReading().max(BigDecimal.ZERO),
                            coveredDays = maxCoveredDays,
                        ),
                    )
                }
            }
            cursor = cursor.plusMonths(1)
        }

        // Guard against 1-day partial trailing month noise when enough prior months exist.
        return if (
            rawEntries.size >= 3 &&
            rawEntries.last().coveredDays < SPARKLINE_MIN_TRAILING_MONTH_DAYS
        ) {
            rawEntries.dropLast(1)
        } else {
            rawEntries
        }
    }

    private fun buildSparklineData(
        meterType: MeterType,
        timelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        asOfDate: LocalDate,
    ): MeterSparklineData {
        val entries = computeMonthlyDailyAverageSeries(
            meterType = meterType,
            timelinesByRole = timelinesByRole,
            asOfDate = asOfDate,
        )

        val values = entries.map { it.dailyAverageDouble }
        if (values.size < 2) {
            return MeterSparklineData(
                monthlyValues = values,
                trend = SparklineTrend.NONE,
                firstMonth = entries.firstOrNull()?.yearMonth,
                lastMonth = entries.lastOrNull()?.yearMonth,
            )
        }

        val prev = values[values.lastIndex - 1]
        val latest = values.last()
        val trend = when {
            prev <= 0.0 && latest <= 0.0 -> SparklineTrend.FLAT
            prev <= 0.0 && latest > 0.0 -> SparklineTrend.UP
            else -> {
                val relChange = (latest - prev) / prev
                when {
                    relChange > SPARKLINE_TREND_THRESHOLD -> SparklineTrend.UP
                    relChange < -SPARKLINE_TREND_THRESHOLD -> SparklineTrend.DOWN
                    else -> SparklineTrend.FLAT
                }
            }
        }

        return MeterSparklineData(
            monthlyValues = values,
            trend = trend,
            firstMonth = entries.first().yearMonth,
            lastMonth = entries.last().yearMonth,
        )
    }

    private fun computePrepaymentCoverageFraction(
        projectedPrepaymentTotalEur: BigDecimal?,
        projectedNetCostEur: BigDecimal?,
        hasPrepaymentConfigured: Boolean,
    ): Float? {
        if (!hasPrepaymentConfigured || projectedPrepaymentTotalEur == null || projectedNetCostEur == null) {
            return null
        }
        if (projectedNetCostEur <= BigDecimal.ZERO) {
            return 1f
        }
        val ratio = projectedPrepaymentTotalEur
            .divide(
                projectedNetCostEur,
                DomainMathConfig.INTERMEDIATE_SCALE,
                DomainMathConfig.ROUNDING_MODE,
            )
            .toFloat()
        return if (ratio.isFinite()) ratio.coerceAtLeast(0f) else null
    }
}
