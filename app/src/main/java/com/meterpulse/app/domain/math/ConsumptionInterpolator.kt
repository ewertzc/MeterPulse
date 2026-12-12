package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Readings belonging to one physical meter register segment.
 * Multiple segments represent a continuous chain across meter replacements (Zählerwechsel).
 */
data class RegisterReadingSegment(
    val registerId: Long,
    val role: RegisterRole,
    val unit: MeasurementUnit,
    val rolloverDigits: Int? = null,
    val readings: List<Reading>,
)

sealed interface StepDeltaResult {
    data class Valid(
        val delta: BigDecimal,
        val wasRollover: Boolean,
    ) : StepDeltaResult

    data class NegativeDeltaWithoutRollover(
        val previousValue: BigDecimal,
        val currentValue: BigDecimal,
    ) : StepDeltaResult

    data object MissingRolloverDigits : StepDeltaResult

    data class ExceedsRolloverCapacity(
        val rolloverDigits: Int,
        val previousValue: BigDecimal,
        val currentValue: BigDecimal,
    ) : StepDeltaResult
}

sealed interface TimelineIssue {
    val registerId: Long

    data class NegativeDeltaWithoutRollover(
        override val registerId: Long,
        val previousReading: Reading,
        val currentReading: Reading,
    ) : TimelineIssue

    data class MissingRolloverDigits(
        override val registerId: Long,
        val previousReading: Reading,
        val currentReading: Reading,
    ) : TimelineIssue

    data class ExceedsRolloverCapacity(
        override val registerId: Long,
        val rolloverDigits: Int,
        val previousReading: Reading,
        val currentReading: Reading,
    ) : TimelineIssue
}

/**
 * A single valid consumption interval between two consecutive readings on one physical register.
 *
 * For multi-day intervals (`totalDays > 0`), consumption is linearly distributed over the
 * half-open calendar interval `[startDate, endDateExclusive)`, which equals the inclusive
 * calendar day span `[startDate, endDateExclusive.minusDays(1)]` of length `totalDays`.
 * For same-day readings (`totalDays == 0`), `isSameDayDelta = true` attributes the delta
 * deterministically to `startDate` without dividing by zero.
 */
data class ConsumptionInterval(
    val registerId: Long,
    val startDate: LocalDate,
    val endDateExclusive: LocalDate,
    val totalDays: Long,
    val exactDelta: BigDecimal,
    val wasRollover: Boolean,
    val isSameDayDelta: Boolean,
) {
    val delta: BigDecimal
        get() = exactDelta.roundReading()

    val coveredDateRange: DateRange
        get() = if (isSameDayDelta) {
            DateRange(startDate, startDate)
        } else {
            DateRange(startDate, endDateExclusive.minusDays(1))
        }

    val dailyAverage: BigDecimal?
        get() = if (totalDays > 0L) {
            exactDelta
                .divide(BigDecimal.valueOf(totalDays), DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
                .roundReading()
        } else {
            null
        }
}

data class ConsumptionTimeline(
    val unit: MeasurementUnit,
    val intervals: List<ConsumptionInterval>,
    val issues: List<TimelineIssue> = emptyList(),
) {
    val hasIssues: Boolean
        get() = issues.isNotEmpty()

    val firstCoveredDate: LocalDate?
        get() = intervals.minOfOrNull { it.coveredDateRange.startInclusive }

    val lastCoveredDate: LocalDate?
        get() = intervals.maxOfOrNull { it.coveredDateRange.endInclusive }

    val totalConsumption: BigDecimal
        get() = intervals.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.exactDelta) }.roundReading()
}

data class RangeConsumption(
    val range: DateRange,
    val unit: MeasurementUnit,
    val totalConsumption: BigDecimal,
    internal val exactTotalConsumption: BigDecimal,
    val coveredDays: Long,
    val totalRangeDays: Long,
    val dailyAverage: BigDecimal?,
    internal val exactDailyAverage: BigDecimal?,
    val coveredRanges: List<DateRange>,
)

data class MonthlyConsumptionBucket(
    val yearMonth: YearMonth,
    val unit: MeasurementUnit,
    val consumption: BigDecimal,
    val coveredDays: Long,
    val totalMonthDays: Long,
    val dailyAverage: BigDecimal?,
)

data class QuarterlyConsumptionBucket(
    val yearQuarter: YearQuarter,
    val unit: MeasurementUnit,
    val consumption: BigDecimal,
    val coveredDays: Long,
    val totalQuarterDays: Long,
    val dailyAverage: BigDecimal?,
)

data class YearlyConsumptionBucket(
    val year: Int,
    val unit: MeasurementUnit,
    val consumption: BigDecimal,
    val coveredDays: Long,
    val totalYearDays: Long,
    val dailyAverage: BigDecimal?,
)

object ConsumptionInterpolator {

    fun computeStepDelta(
        previousValue: BigDecimal,
        currentValue: BigDecimal,
        isRollover: Boolean,
        rolloverDigits: Int?,
    ): StepDeltaResult {
        if (currentValue >= previousValue) {
            return StepDeltaResult.Valid(
                delta = currentValue.subtract(previousValue),
                wasRollover = false,
            )
        }
        if (!isRollover) {
            return StepDeltaResult.NegativeDeltaWithoutRollover(
                previousValue = previousValue,
                currentValue = currentValue,
            )
        }
        if (rolloverDigits == null) {
            return StepDeltaResult.MissingRolloverDigits
        }
        val modulus = BigDecimal.TEN.pow(rolloverDigits)
        if (
            previousValue < BigDecimal.ZERO ||
            currentValue < BigDecimal.ZERO ||
            previousValue >= modulus ||
            currentValue >= modulus
        ) {
            return StepDeltaResult.ExceedsRolloverCapacity(
                rolloverDigits = rolloverDigits,
                previousValue = previousValue,
                currentValue = currentValue,
            )
        }
        val wrappedDelta = modulus.subtract(previousValue).add(currentValue)
        return StepDeltaResult.Valid(
            delta = wrappedDelta,
            wasRollover = true,
        )
    }

    fun buildTimeline(segment: RegisterReadingSegment): ConsumptionTimeline =
        buildTimeline(listOf(segment), segment.unit)

    /**
     * Builds a unified consumption timeline across one or more sequential physical meter segments
     * (meter replacements). Each segment's readings are processed strictly within that physical
     * meter so replacements never create artificial jumps, and multi-day removal/install gaps
     * naturally contribute 0 consumption.
     */
    fun buildTimeline(
        segments: List<RegisterReadingSegment>,
        unit: MeasurementUnit = segments.firstOrNull()?.unit ?: MeasurementUnit.KWH,
    ): ConsumptionTimeline {
        val intervals = mutableListOf<ConsumptionInterval>()
        val issues = mutableListOf<TimelineIssue>()

        for (segment in segments) {
            val sorted = segment.readings.sortedWith(
                compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }),
            )
            if (sorted.size < 2) continue

            for (index in 1 until sorted.size) {
                val prev = sorted[index - 1]
                val curr = sorted[index]
                val days = ChronoUnit.DAYS.between(prev.readingDate, curr.readingDate)
                if (days < 0L) continue

                when (
                    val step = computeStepDelta(
                        previousValue = prev.value,
                        currentValue = curr.value,
                        isRollover = curr.isRollover,
                        rolloverDigits = segment.rolloverDigits,
                    )
                ) {
                    is StepDeltaResult.Valid -> {
                        intervals.add(
                            ConsumptionInterval(
                                registerId = segment.registerId,
                                startDate = prev.readingDate,
                                endDateExclusive = curr.readingDate,
                                totalDays = days,
                                exactDelta = step.delta,
                                wasRollover = step.wasRollover,
                                isSameDayDelta = days == 0L,
                            ),
                        )
                    }

                    is StepDeltaResult.NegativeDeltaWithoutRollover -> {
                        issues.add(
                            TimelineIssue.NegativeDeltaWithoutRollover(
                                registerId = segment.registerId,
                                previousReading = prev,
                                currentReading = curr,
                            ),
                        )
                    }

                    StepDeltaResult.MissingRolloverDigits -> {
                        issues.add(
                            TimelineIssue.MissingRolloverDigits(
                                registerId = segment.registerId,
                                previousReading = prev,
                                currentReading = curr,
                            ),
                        )
                    }

                    is StepDeltaResult.ExceedsRolloverCapacity -> {
                        issues.add(
                            TimelineIssue.ExceedsRolloverCapacity(
                                registerId = segment.registerId,
                                rolloverDigits = step.rolloverDigits,
                                previousReading = prev,
                                currentReading = curr,
                            ),
                        )
                    }
                }
            }
        }

        intervals.sortWith(compareBy<ConsumptionInterval>({ it.startDate }, { it.endDateExclusive }))
        return ConsumptionTimeline(
            unit = unit,
            intervals = intervals,
            issues = issues,
        )
    }

    fun consumptionForRange(
        timeline: ConsumptionTimeline,
        range: DateRange,
    ): RangeConsumption {
        var exactTotal = BigDecimal.ZERO
        val rawCoveredRanges = mutableListOf<DateRange>()

        for (interval in timeline.intervals) {
            if (interval.isSameDayDelta) {
                if (range.contains(interval.startDate)) {
                    exactTotal = exactTotal.add(interval.exactDelta)
                }
            } else {
                val overlap = interval.coveredDateRange.intersect(range) ?: continue
                rawCoveredRanges.add(overlap)
                val sliceDelta = if (overlap.dayCount == interval.totalDays) {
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
                exactTotal = exactTotal.add(sliceDelta)
            }
        }

        val mergedCovered = mergeDateRanges(rawCoveredRanges)
        val coveredDays = mergedCovered.sumOf { it.dayCount }
        val exactDailyAverage = if (coveredDays > 0L) {
            exactTotal.divide(
                BigDecimal.valueOf(coveredDays),
                DomainMathConfig.INTERMEDIATE_SCALE,
                DomainMathConfig.ROUNDING_MODE,
            )
        } else {
            null
        }

        return RangeConsumption(
            range = range,
            unit = timeline.unit,
            totalConsumption = exactTotal.roundReading(),
            exactTotalConsumption = exactTotal,
            coveredDays = coveredDays,
            totalRangeDays = range.dayCount,
            dailyAverage = exactDailyAverage?.roundReading(),
            exactDailyAverage = exactDailyAverage,
            coveredRanges = mergedCovered,
        )
    }

    fun monthlyBuckets(
        timeline: ConsumptionTimeline,
        fromMonth: YearMonth? = null,
        toMonth: YearMonth? = null,
    ): List<MonthlyConsumptionBucket> {
        val start = fromMonth ?: timeline.firstCoveredDate?.let { YearMonth.from(it) } ?: return emptyList()
        val end = toMonth ?: timeline.lastCoveredDate?.let { YearMonth.from(it) } ?: return emptyList()
        if (end.isBefore(start)) return emptyList()

        val result = mutableListOf<MonthlyConsumptionBucket>()
        var cursor = start
        while (!cursor.isAfter(end)) {
            val stats = consumptionForRange(timeline, DateRange.ofMonth(cursor))
            result.add(
                MonthlyConsumptionBucket(
                    yearMonth = cursor,
                    unit = timeline.unit,
                    consumption = stats.totalConsumption,
                    coveredDays = stats.coveredDays,
                    totalMonthDays = stats.totalRangeDays,
                    dailyAverage = stats.dailyAverage,
                ),
            )
            cursor = cursor.plusMonths(1)
        }
        return result
    }

    fun quarterlyBuckets(
        timeline: ConsumptionTimeline,
        fromQuarter: YearQuarter? = null,
        toQuarter: YearQuarter? = null,
    ): List<QuarterlyConsumptionBucket> {
        val start = fromQuarter ?: timeline.firstCoveredDate?.let { YearQuarter.from(it) } ?: return emptyList()
        val end = toQuarter ?: timeline.lastCoveredDate?.let { YearQuarter.from(it) } ?: return emptyList()
        if (end < start) return emptyList()

        val result = mutableListOf<QuarterlyConsumptionBucket>()
        var cursor = start
        while (cursor <= end) {
            val stats = consumptionForRange(timeline, DateRange.ofQuarter(cursor))
            result.add(
                QuarterlyConsumptionBucket(
                    yearQuarter = cursor,
                    unit = timeline.unit,
                    consumption = stats.totalConsumption,
                    coveredDays = stats.coveredDays,
                    totalQuarterDays = stats.totalRangeDays,
                    dailyAverage = stats.dailyAverage,
                ),
            )
            cursor = cursor.next()
        }
        return result
    }

    fun yearlyBuckets(
        timeline: ConsumptionTimeline,
        fromYear: Int? = null,
        toYear: Int? = null,
    ): List<YearlyConsumptionBucket> {
        val start = fromYear ?: timeline.firstCoveredDate?.year ?: return emptyList()
        val end = toYear ?: timeline.lastCoveredDate?.year ?: return emptyList()
        if (end < start) return emptyList()

        return (start..end).map { year ->
            val stats = consumptionForRange(timeline, DateRange.ofYear(year))
            YearlyConsumptionBucket(
                year = year,
                unit = timeline.unit,
                consumption = stats.totalConsumption,
                coveredDays = stats.coveredDays,
                totalYearDays = stats.totalRangeDays,
                dailyAverage = stats.dailyAverage,
            )
        }
    }
}
