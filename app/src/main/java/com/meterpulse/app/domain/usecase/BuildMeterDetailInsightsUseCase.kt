package com.meterpulse.app.domain.usecase

import com.meterpulse.app.domain.math.ConsumptionTimeline
import com.meterpulse.app.domain.math.DomainMathConfig
import com.meterpulse.app.domain.math.roundReading
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

data class LatestRegisterReadingSummary(
    val register: MeterRegister,
    val latestReading: Reading?,
    val latestDelta: BigDecimal?,
    val latestDailyAverage: BigDecimal?,
)

data class MeterDetailChartPoint(
    val yearMonth: YearMonth,
    val dailyAverage: BigDecimal,
    val dailyAverageDouble: Double,
    val monthConsumption: BigDecimal,
    val coveredDays: Long,
    val actualReadingDates: List<LocalDate>,
)

data class MeterDetailReadingMarker(
    val date: LocalDate,
    val yearMonth: YearMonth,
    val monthSlotIndex: Int,
    val dayFractionInMonth: Float,
    /** Normalized curve X coordinate in `[0f .. (points.size - 1).toFloat()]`. */
    val curvePosition: Float,
)

data class MeterDetailChartData(
    val points: List<MeterDetailChartPoint> = emptyList(),
    val readingMarkers: List<MeterDetailReadingMarker> = emptyList(),
    val overallDailyAverage: BigDecimal? = null,
    val unit: MeasurementUnit = MeasurementUnit.KWH,
    val isCombinedDualTariff: Boolean = false,
    val isGeneration: Boolean = false,
    val isGridImportOfBidirectional: Boolean = false,
) {
    val hasEnoughData: Boolean
        get() = points.size >= 2

    val overallDailyAverageDouble: Double?
        get() = overallDailyAverage?.toDouble()?.takeIf { it.isFinite() }
}

data class ReadingMonthCell(
    val yearMonth: YearMonth,
    val readingCount: Int,
    val hasReadings: Boolean,
)

data class ReadingRhythmSummary(
    val totalReadingEvents: Int,
    val daysSinceLastReading: Long?,
    val averageIntervalDays: Int?,
    val latestReadingDate: LocalDate?,
)

data class ReadingActivityStripData(
    val availableYears: List<Int>,
    val selectedYear: Int,
    val months: List<ReadingMonthCell>,
    val rhythm: ReadingRhythmSummary,
)

data class TimelineReadingRow(
    val item: ReadingHistoryItem,
    val intensityFraction: Float?,
)

data class TimelineMonthGroup(
    val yearMonth: YearMonth,
    val rows: List<TimelineReadingRow>,
    val gapDaysAfterGroup: Long?,
)

data class MeterDetailInsights(
    val latestRegisterReadings: List<LatestRegisterReadingSummary> = emptyList(),
    val latestReadingDate: LocalDate? = null,
    val chart: MeterDetailChartData = MeterDetailChartData(),
    val activityStrip: ReadingActivityStripData? = null,
    val effectiveMonthFilter: YearMonth? = null,
    val timelineGroups: List<TimelineMonthGroup> = emptyList(),
    val visibleHistoryCount: Int = 0,
)

object BuildMeterDetailInsightsUseCase {

    const val TIMELINE_GAP_THRESHOLD_DAYS: Long = 30L

    fun build(
        meterWithRegisters: MeterWithRegisters,
        meterReadings: List<Reading>,
        chartScopeMeters: List<MeterWithRegisters>,
        chartTimelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        allReadings: List<Reading>,
        history: List<ReadingHistoryItem>,
        asOfDate: LocalDate,
        selectedActivityYear: Int? = null,
        selectedMonthFilter: YearMonth? = null,
    ): MeterDetailInsights {
        val latestRegisterReadings = buildLatestRegisterReadings(meterWithRegisters, history)
        val latestReadingDate = latestRegisterReadings
            .mapNotNull { it.latestReading?.readingDate }
            .maxOrNull()

        val chart = buildChartData(
            meterType = meterWithRegisters.meter.meterType,
            chartScopeMeters = chartScopeMeters,
            chartTimelinesByRole = chartTimelinesByRole,
            allReadings = allReadings,
            asOfDate = asOfDate,
        )

        val (activityStrip, effectiveMonthFilter) = buildActivityStrip(
            meterReadings = meterReadings,
            asOfDate = asOfDate,
            selectedActivityYear = selectedActivityYear,
            selectedMonthFilter = selectedMonthFilter,
        )

        val timelineGroups = buildTimelineGroups(
            history = history,
            effectiveMonthFilter = effectiveMonthFilter,
        )
        val visibleCount = timelineGroups.sumOf { it.rows.size }

        return MeterDetailInsights(
            latestRegisterReadings = latestRegisterReadings,
            latestReadingDate = latestReadingDate,
            chart = chart,
            activityStrip = activityStrip,
            effectiveMonthFilter = effectiveMonthFilter,
            timelineGroups = timelineGroups,
            visibleHistoryCount = visibleCount,
        )
    }

    /**
     * Evaluates the exact Y coordinate on a horizontal-tangent cubic Bézier spline (`P_0 .. P_{N-1}`)
     * at the normalized X coordinate [curvePosition] in `[0f .. (yValues.size - 1).toFloat()]`.
     *
     * Matches `cubicTo(midX, y0, midX, y1, x1, y1)` where `midX = (x0 + x1) / 2`:
     * - `xNorm(t) = 1.5*t - 1.5*t^2 + t^3` (strictly increasing on `[0, 1]`)
     * - `yNorm(t) = 3*t^2 - 2*t^3`
     */
    fun evaluateHorizontalBezierY(
        curvePosition: Float,
        yValues: List<Float>,
    ): Float {
        if (yValues.isEmpty()) return 0f
        if (yValues.size == 1) return yValues.first()

        val maxIndex = (yValues.size - 1).toFloat()
        val clampedPos = if (curvePosition.isFinite()) curvePosition.coerceIn(0f, maxIndex) else 0f
        val segIndex = clampedPos.toInt().coerceIn(0, yValues.size - 2)
        val s = (clampedPos - segIndex.toFloat()).toDouble().coerceIn(0.0, 1.0)
        if (s <= 0.0) return yValues[segIndex]
        if (s >= 1.0) return yValues[segIndex + 1]

        var lo = 0.0
        var hi = 1.0
        for (ignored in 0 until 24) {
            val mid = (lo + hi) * 0.5
            val xNorm = 1.5 * mid - 1.5 * mid * mid + mid * mid * mid
            if (xNorm == s) {
                lo = mid
                hi = mid
                break
            } else if (xNorm < s) {
                lo = mid
            } else {
                hi = mid
            }
        }
        val t = (lo + hi) * 0.5
        val smoothY = (t * t * (3.0 - 2.0 * t)).toFloat()
        val y0 = yValues[segIndex]
        val y1 = yValues[segIndex + 1]
        return y0 + (y1 - y0) * smoothY
    }

    private fun buildLatestRegisterReadings(
        meterWithRegisters: MeterWithRegisters,
        history: List<ReadingHistoryItem>,
    ): List<LatestRegisterReadingSummary> {
        val newestByRegisterId = LinkedHashMap<Long, ReadingHistoryItem>()
        for (item in history) {
            if (item.register.id !in newestByRegisterId) {
                newestByRegisterId[item.register.id] = item
            }
        }
        return meterWithRegisters.registers
            .sortedBy { it.sortOrder }
            .map { register ->
                val latest = newestByRegisterId[register.id]
                LatestRegisterReadingSummary(
                    register = register,
                    latestReading = latest?.reading,
                    latestDelta = latest?.deltaFromPrevious,
                    latestDailyAverage = latest?.dailyAverage,
                )
            }
    }

    private fun buildChartData(
        meterType: MeterType,
        chartScopeMeters: List<MeterWithRegisters>,
        chartTimelinesByRole: Map<RegisterRole, ConsumptionTimeline>,
        allReadings: List<Reading>,
        asOfDate: LocalDate,
    ): MeterDetailChartData {
        val chartRoles = BuildDashboardSnapshotUseCase.primaryCurveRolesFor(meterType)
        val primaryUnit = chartRoles.first().unit
        val isCombinedDualTariff = meterType == MeterType.ELECTRICITY_DUAL_HT_NT
        val isGeneration = meterType.isBalconySolar || meterType == MeterType.PV_FEED_IN_ONLY
        val isGridImportOfBidirectional = meterType == MeterType.ELECTRICITY_BIDIRECTIONAL_PV

        val series = BuildDashboardSnapshotUseCase.computeMonthlyDailyAverageSeries(
            meterType = meterType,
            timelinesByRole = chartTimelinesByRole,
            asOfDate = asOfDate,
        )
        if (series.size < 2) {
            return MeterDetailChartData(
                points = emptyList(),
                readingMarkers = emptyList(),
                overallDailyAverage = null,
                unit = primaryUnit,
                isCombinedDualTariff = isCombinedDualTariff,
                isGeneration = isGeneration,
                isGridImportOfBidirectional = isGridImportOfBidirectional,
            )
        }

        val firstMonth = series.first().yearMonth
        val lastMonth = series.last().yearMonth
        val windowStart = firstMonth.atDay(1)
        val windowEnd = lastMonth.atEndOfMonth()

        val chartRoleSet = chartRoles.toSet()
        val chartRegisterIds = chartScopeMeters
            .flatMap { it.registers }
            .filter { it.role in chartRoleSet }
            .mapTo(HashSet()) { it.id }

        val actualReadingDates = allReadings
            .asSequence()
            .filter { it.registerId in chartRegisterIds }
            .map { it.readingDate }
            .filter { !it.isBefore(windowStart) && !it.isAfter(windowEnd) }
            .distinct()
            .sorted()
            .toList()

        val datesByYearMonth = actualReadingDates.groupBy { YearMonth.from(it) }
        val monthSlotIndexByYm = series.mapIndexed { idx, entry -> entry.yearMonth to idx }.toMap()
        val maxCurvePosition = (series.size - 1).toFloat()

        val points = series.map { entry ->
            MeterDetailChartPoint(
                yearMonth = entry.yearMonth,
                dailyAverage = entry.dailyAverage,
                dailyAverageDouble = entry.dailyAverageDouble,
                monthConsumption = entry.monthConsumption,
                coveredDays = entry.coveredDays,
                actualReadingDates = datesByYearMonth[entry.yearMonth].orEmpty(),
            )
        }

        val markers = actualReadingDates.mapNotNull { date ->
            val ym = YearMonth.from(date)
            val slotIndex = monthSlotIndexByYm[ym] ?: return@mapNotNull null
            val dayFraction = ((date.dayOfMonth - 0.5f) / ym.lengthOfMonth().toFloat()).coerceIn(0f, 1f)
            val curvePos = (slotIndex.toFloat() + (dayFraction - 0.5f)).coerceIn(0f, maxCurvePosition)
            MeterDetailReadingMarker(
                date = date,
                yearMonth = ym,
                monthSlotIndex = slotIndex,
                dayFractionInMonth = dayFraction,
                curvePosition = curvePos,
            )
        }

        val totalConsumption = series.fold(BigDecimal.ZERO) { acc, entry -> acc.add(entry.monthConsumption) }
        val totalCoveredDays = series.sumOf { it.coveredDays }
        val overallDailyAverage = if (totalCoveredDays > 0L) {
            totalConsumption
                .divide(
                    BigDecimal.valueOf(totalCoveredDays),
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
                .roundReading()
                .max(BigDecimal.ZERO)
        } else {
            null
        }

        return MeterDetailChartData(
            points = points,
            readingMarkers = markers,
            overallDailyAverage = overallDailyAverage,
            unit = primaryUnit,
            isCombinedDualTariff = isCombinedDualTariff,
            isGeneration = isGeneration,
            isGridImportOfBidirectional = isGridImportOfBidirectional,
        )
    }

    private fun buildActivityStrip(
        meterReadings: List<Reading>,
        asOfDate: LocalDate,
        selectedActivityYear: Int?,
        selectedMonthFilter: YearMonth?,
    ): Pair<ReadingActivityStripData?, YearMonth?> {
        val distinctDates = meterReadings
            .map { it.readingDate }
            .distinct()
            .sorted()

        if (distinctDates.isEmpty()) {
            return null to null
        }

        val availableYears = distinctDates
            .map { it.year }
            .distinct()
            .sortedDescending()
        val resolvedYear = selectedActivityYear?.takeIf { it in availableYears } ?: availableYears.first()

        val countsByYearMonth = distinctDates
            .groupingBy { YearMonth.from(it) }
            .eachCount()

        val months = (1..12).map { monthNum ->
            val ym = YearMonth.of(resolvedYear, monthNum)
            val count = countsByYearMonth[ym] ?: 0
            ReadingMonthCell(
                yearMonth = ym,
                readingCount = count,
                hasReadings = count > 0,
            )
        }

        val latestDate = distinctDates.last()
        val daysSinceLast = ChronoUnit.DAYS.between(latestDate, asOfDate).coerceAtLeast(0L)
        val averageIntervalDays = if (distinctDates.size >= 2) {
            val totalSpanDays = ChronoUnit.DAYS.between(distinctDates.first(), latestDate)
            if (totalSpanDays > 0L) {
                BigDecimal.valueOf(totalSpanDays)
                    .divide(
                        BigDecimal.valueOf((distinctDates.size - 1).toLong()),
                        0,
                        RoundingMode.HALF_UP,
                    )
                    .toInt()
                    .coerceAtLeast(1)
            } else {
                0
            }
        } else {
            null
        }

        val effectiveFilter = selectedMonthFilter?.takeIf { ym ->
            ym.year == resolvedYear && (countsByYearMonth[ym] ?: 0) > 0
        }

        val strip = ReadingActivityStripData(
            availableYears = availableYears,
            selectedYear = resolvedYear,
            months = months,
            rhythm = ReadingRhythmSummary(
                totalReadingEvents = distinctDates.size,
                daysSinceLastReading = daysSinceLast,
                averageIntervalDays = averageIntervalDays,
                latestReadingDate = latestDate,
            ),
        )
        return strip to effectiveFilter
    }

    private fun buildTimelineGroups(
        history: List<ReadingHistoryItem>,
        effectiveMonthFilter: YearMonth?,
    ): List<TimelineMonthGroup> {
        if (history.isEmpty()) return emptyList()

        // Normalize intensity against each register role's full-meter peak so filtered months retain true scale.
        val maxDailyByRole = HashMap<RegisterRole, BigDecimal>()
        for (item in history) {
            val avg = item.dailyAverage ?: continue
            if (avg > BigDecimal.ZERO) {
                val currentMax = maxDailyByRole[item.register.role]
                if (currentMax == null || avg > currentMax) {
                    maxDailyByRole[item.register.role] = avg
                }
            }
        }

        val visibleHistory = if (effectiveMonthFilter != null) {
            history.filter { YearMonth.from(it.reading.readingDate) == effectiveMonthFilter }
        } else {
            history
        }
        if (visibleHistory.isEmpty()) return emptyList()

        val grouped = LinkedHashMap<YearMonth, MutableList<TimelineReadingRow>>()
        for (item in visibleHistory) {
            val ym = YearMonth.from(item.reading.readingDate)
            val maxForRole = maxDailyByRole[item.register.role]
            val intensity = if (item.dailyAverage != null && maxForRole != null && maxForRole > BigDecimal.ZERO) {
                item.dailyAverage
                    .divide(maxForRole, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                    .toFloat()
                    .takeIf { it.isFinite() }
                    ?.coerceIn(0f, 1f)
            } else {
                null
            }
            grouped.getOrPut(ym) { mutableListOf() }.add(
                TimelineReadingRow(
                    item = item,
                    intensityFraction = intensity,
                ),
            )
        }

        val groupEntries = grouped.entries.toList()
        return groupEntries.mapIndexed { idx, (ym, rows) ->
            val gapDays = if (effectiveMonthFilter == null && idx < groupEntries.lastIndex) {
                val oldestInCurrentGroup = rows.last().item.reading.readingDate
                val newestInOlderGroup = groupEntries[idx + 1].value.first().item.reading.readingDate
                val diff = ChronoUnit.DAYS.between(newestInOlderGroup, oldestInCurrentGroup)
                if (diff > TIMELINE_GAP_THRESHOLD_DAYS) diff else null
            } else {
                null
            }
            TimelineMonthGroup(
                yearMonth = ym,
                rows = rows,
                gapDaysAfterGroup = gapDays,
            )
        }
    }
}
