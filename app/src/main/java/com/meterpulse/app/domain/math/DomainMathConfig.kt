package com.meterpulse.app.domain.math

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

object DomainMathConfig {
    const val READING_SCALE: Int = 3
    const val CURRENCY_SCALE: Int = 2
    const val RATE_SCALE: Int = 6
    const val RATIO_SCALE: Int = 4
    const val INTERMEDIATE_SCALE: Int = 12

    val ROUNDING_MODE: RoundingMode = RoundingMode.HALF_UP
    val MATH_CONTEXT: MathContext = MathContext(18, ROUNDING_MODE)
    val HUNDRED: BigDecimal = BigDecimal("100")
    val TWELVE: BigDecimal = BigDecimal("12")
}

fun BigDecimal.roundReading(): BigDecimal =
    setScale(DomainMathConfig.READING_SCALE, DomainMathConfig.ROUNDING_MODE)

fun BigDecimal.roundCurrency(): BigDecimal =
    setScale(DomainMathConfig.CURRENCY_SCALE, DomainMathConfig.ROUNDING_MODE)

fun BigDecimal.roundRate(): BigDecimal =
    setScale(DomainMathConfig.RATE_SCALE, DomainMathConfig.ROUNDING_MODE)

fun BigDecimal.roundRatio(): BigDecimal =
    setScale(DomainMathConfig.RATIO_SCALE, DomainMathConfig.ROUNDING_MODE)

fun BigDecimal.ctToEurExact(): BigDecimal =
    divide(DomainMathConfig.HUNDRED, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)

/**
 * Inclusive calendar date range [startInclusive, endInclusive].
 */
data class DateRange(
    val startInclusive: LocalDate,
    val endInclusive: LocalDate,
) {
    init {
        require(!endInclusive.isBefore(startInclusive)) {
            "endInclusive ($endInclusive) must not be before startInclusive ($startInclusive)."
        }
    }

    val dayCount: Long
        get() = ChronoUnit.DAYS.between(startInclusive, endInclusive) + 1L

    fun contains(date: LocalDate): Boolean =
        !date.isBefore(startInclusive) && !date.isAfter(endInclusive)

    fun intersect(other: DateRange): DateRange? {
        val start = if (startInclusive.isAfter(other.startInclusive)) startInclusive else other.startInclusive
        val end = if (endInclusive.isBefore(other.endInclusive)) endInclusive else other.endInclusive
        return if (end.isBefore(start)) null else DateRange(start, end)
    }

    companion object {
        fun ofMonth(yearMonth: YearMonth): DateRange =
            DateRange(yearMonth.atDay(1), yearMonth.atEndOfMonth())

        fun ofQuarter(yearQuarter: YearQuarter): DateRange =
            DateRange(yearQuarter.startDate, yearQuarter.endDate)

        fun ofYear(year: Int): DateRange =
            DateRange(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31))
    }
}

data class YearQuarter(
    val year: Int,
    val quarter: Int,
) : Comparable<YearQuarter> {
    init {
        require(quarter in 1..4) { "quarter must be in 1..4, got $quarter." }
    }

    val startMonth: YearMonth
        get() = YearMonth.of(year, (quarter - 1) * 3 + 1)

    val endMonth: YearMonth
        get() = YearMonth.of(year, quarter * 3)

    val startDate: LocalDate
        get() = startMonth.atDay(1)

    val endDate: LocalDate
        get() = endMonth.atEndOfMonth()

    fun next(): YearQuarter =
        if (quarter == 4) YearQuarter(year + 1, 1) else YearQuarter(year, quarter + 1)

    override fun compareTo(other: YearQuarter): Int {
        val yearCmp = year.compareTo(other.year)
        return if (yearCmp != 0) yearCmp else quarter.compareTo(other.quarter)
    }

    companion object {
        fun from(date: LocalDate): YearQuarter =
            YearQuarter(date.year, ((date.monthValue - 1) / 3) + 1)
    }
}

/**
 * Computes exact calendar-month fraction covered by [range]:
 * each calendar day in month M contributes `1 / M.lengthOfMonth()`.
 * Every complete calendar month equals exactly `1`, and every complete 12-month year
 * (including leap years) equals exactly `12`.
 */
internal fun calendarMonthFraction(range: DateRange): BigDecimal {
    var totalMonths = BigDecimal.ZERO
    var cursorMonth = YearMonth.from(range.startInclusive)
    val lastMonth = YearMonth.from(range.endInclusive)

    while (!cursorMonth.isAfter(lastMonth)) {
        val monthRange = DateRange.ofMonth(cursorMonth)
        val overlap = range.intersect(monthRange)
        if (overlap != null) {
            val monthLength = cursorMonth.lengthOfMonth().toLong()
            val fraction = if (overlap.dayCount == monthLength) {
                BigDecimal.ONE
            } else {
                BigDecimal.valueOf(overlap.dayCount).divide(
                    BigDecimal.valueOf(monthLength),
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
            }
            totalMonths = totalMonths.add(fraction)
        }
        cursorMonth = cursorMonth.plusMonths(1)
    }
    return totalMonths
}

/**
 * Merges overlapping or adjacent inclusive [DateRange]s into sorted disjoint ranges.
 */
internal fun mergeDateRanges(ranges: List<DateRange>): List<DateRange> {
    if (ranges.isEmpty()) return emptyList()
    val sorted = ranges.sortedWith(compareBy<DateRange>({ it.startInclusive }, { it.endInclusive }))
    val merged = mutableListOf(sorted.first())
    for (index in 1 until sorted.size) {
        val current = sorted[index]
        val last = merged.last()
        if (!current.startInclusive.isAfter(last.endInclusive.plusDays(1))) {
            val newEnd = if (current.endInclusive.isAfter(last.endInclusive)) current.endInclusive else last.endInclusive
            merged[merged.lastIndex] = DateRange(last.startInclusive, newEnd)
        } else {
            merged.add(current)
        }
    }
    return merged
}

/**
 * Returns the uncovered sub-ranges of [totalRange] after removing [coveredRanges].
 */
internal fun subtractDateRanges(
    totalRange: DateRange,
    coveredRanges: List<DateRange>,
): List<DateRange> {
    val clipped = coveredRanges.mapNotNull { it.intersect(totalRange) }
    val merged = mergeDateRanges(clipped)
    if (merged.isEmpty()) return listOf(totalRange)

    val gaps = mutableListOf<DateRange>()
    var cursor = totalRange.startInclusive
    for (covered in merged) {
        if (cursor.isBefore(covered.startInclusive)) {
            gaps.add(DateRange(cursor, covered.startInclusive.minusDays(1)))
        }
        cursor = covered.endInclusive.plusDays(1)
    }
    if (!cursor.isAfter(totalRange.endInclusive)) {
        gaps.add(DateRange(cursor, totalRange.endInclusive))
    }
    return gaps
}
