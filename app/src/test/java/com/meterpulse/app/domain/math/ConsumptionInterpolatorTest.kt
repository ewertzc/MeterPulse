package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsumptionInterpolatorTest {

    @Test
    fun `irregular reading interval interpolates day-accurately across month boundary`() {
        val segment = RegisterReadingSegment(
            registerId = 1L,
            role = RegisterRole.SINGLE_TARIFF,
            unit = MeasurementUnit.KWH,
            readings = listOf(
                reading(id = 1L, date = LocalDate.of(2026, 1, 16), value = "1000.000"),
                reading(id = 2L, date = LocalDate.of(2026, 2, 15), value = "1300.000"),
            ),
        )

        val timeline = ConsumptionInterpolator.buildTimeline(segment)
        assertFalse(timeline.hasIssues)
        assertEquals(BigDecimal("300.000"), timeline.totalConsumption)

        val months = ConsumptionInterpolator.monthlyBuckets(timeline)
        assertEquals(2, months.size)
        // Jan 16..31 = 16 days out of 30 -> 160.000 kWh
        assertEquals(YearMonth.of(2026, 1), months[0].yearMonth)
        assertEquals(16L, months[0].coveredDays)
        assertEquals(BigDecimal("160.000"), months[0].consumption)
        assertEquals(BigDecimal("10.000"), months[0].dailyAverage)

        // Feb 1..14 = 14 days out of 30 -> 140.000 kWh
        assertEquals(YearMonth.of(2026, 2), months[1].yearMonth)
        assertEquals(14L, months[1].coveredDays)
        assertEquals(BigDecimal("140.000"), months[1].consumption)
        assertEquals(BigDecimal("10.000"), months[1].dailyAverage)
    }

    @Test
    fun `handles leap year February with exact 29 calendar days`() {
        val segment = RegisterReadingSegment(
            registerId = 1L,
            role = RegisterRole.SINGLE_TARIFF,
            unit = MeasurementUnit.KWH,
            readings = listOf(
                reading(id = 1L, date = LocalDate.of(2024, 2, 1), value = "2000.000"),
                reading(id = 2L, date = LocalDate.of(2024, 3, 1), value = "2290.000"),
            ),
        )

        val timeline = ConsumptionInterpolator.buildTimeline(segment)
        val feb = ConsumptionInterpolator.monthlyBuckets(timeline).single()
        assertEquals(YearMonth.of(2024, 2), feb.yearMonth)
        assertEquals(29L, feb.coveredDays)
        assertEquals(29L, feb.totalMonthDays)
        assertEquals(BigDecimal("290.000"), feb.consumption)
        assertEquals(BigDecimal("10.000"), feb.dailyAverage)
    }

    @Test
    fun `computes quarterly and yearly buckets accurately across full year`() {
        val segment = RegisterReadingSegment(
            registerId = 1L,
            role = RegisterRole.SINGLE_TARIFF,
            unit = MeasurementUnit.KWH,
            readings = listOf(
                reading(id = 1L, date = LocalDate.of(2026, 1, 1), value = "1000.000"),
                reading(id = 2L, date = LocalDate.of(2027, 1, 1), value = "4650.000"),
            ),
        )

        val timeline = ConsumptionInterpolator.buildTimeline(segment)
        val quarters = ConsumptionInterpolator.quarterlyBuckets(timeline)
        assertEquals(4, quarters.size)
        // 10.000 kWh/day in 2026: Q1=90d, Q2=91d, Q3=92d, Q4=92d
        assertEquals(BigDecimal("900.000"), quarters[0].consumption)
        assertEquals(BigDecimal("910.000"), quarters[1].consumption)
        assertEquals(BigDecimal("920.000"), quarters[2].consumption)
        assertEquals(BigDecimal("920.000"), quarters[3].consumption)

        val yearly = ConsumptionInterpolator.yearlyBuckets(timeline).single()
        assertEquals(2026, yearly.year)
        assertEquals(BigDecimal("3650.000"), yearly.consumption)
        assertEquals(BigDecimal("10.000"), yearly.dailyAverage)
    }

    @Test
    fun `meter replacement maintains seamless continuity on same-day swap and multi-day gap`() {
        // Old meter: Jan 1 (1000) -> Jun 15 closing (2650) = 1650 kWh over 165 days (10/day)
        // Gap: Jun 15..Jun 19 (no meter installed -> 0 kWh)
        // New meter: Jun 20 opening (12.500) -> Jul 20 (312.500) = 300 kWh over 30 days (10/day)
        val oldSegment = RegisterReadingSegment(
            registerId = 10L,
            role = RegisterRole.SINGLE_TARIFF,
            unit = MeasurementUnit.KWH,
            readings = listOf(
                reading(id = 1L, registerId = 10L, date = LocalDate.of(2026, 1, 1), value = "1000.000"),
                reading(
                    id = 2L,
                    registerId = 10L,
                    date = LocalDate.of(2026, 6, 15),
                    value = "2650.000",
                    kind = ReadingKind.REPLACEMENT_CLOSING,
                ),
            ),
        )
        val newSegment = RegisterReadingSegment(
            registerId = 20L,
            role = RegisterRole.SINGLE_TARIFF,
            unit = MeasurementUnit.KWH,
            readings = listOf(
                reading(
                    id = 3L,
                    registerId = 20L,
                    date = LocalDate.of(2026, 6, 20),
                    value = "12.500",
                    kind = ReadingKind.REPLACEMENT_OPENING,
                ),
                reading(id = 4L, registerId = 20L, date = LocalDate.of(2026, 7, 20), value = "312.500"),
            ),
        )

        val timeline = ConsumptionInterpolator.buildTimeline(listOf(oldSegment, newSegment))
        assertFalse(timeline.hasIssues)
        // Total = 1650 + 300 = 1950 (zero artificial jump from 2650 -> 12.500!)
        assertEquals(BigDecimal("1950.000"), timeline.totalConsumption)

        // June covers Jun 1..14 (14 days = 140) + Jun 20..30 (11 days = 110) = 250 kWh, 25 covered days
        val june = ConsumptionInterpolator.consumptionForRange(
            timeline,
            DateRange.ofMonth(YearMonth.of(2026, 6)),
        )
        assertEquals(BigDecimal("250.000"), june.totalConsumption)
        assertEquals(25L, june.coveredDays)
        assertEquals(BigDecimal("10.000"), june.dailyAverage)
    }

    @Test
    fun `rollover computes exact wrap delta only when explicitly flagged`() {
        val fiveDigit = ConsumptionInterpolator.computeStepDelta(
            previousValue = BigDecimal("99850.500"),
            currentValue = BigDecimal("120.250"),
            isRollover = true,
            rolloverDigits = 5,
        )
        assertTrue(fiveDigit is StepDeltaResult.Valid)
        assertEquals(BigDecimal("269.750"), (fiveDigit as StepDeltaResult.Valid).delta.roundReading())
        assertTrue(fiveDigit.wasRollover)

        val sixDigit = ConsumptionInterpolator.computeStepDelta(
            previousValue = BigDecimal("999990.000"),
            currentValue = BigDecimal("15.500"),
            isRollover = true,
            rolloverDigits = 6,
        )
        assertTrue(sixDigit is StepDeltaResult.Valid)
        assertEquals(BigDecimal("25.500"), (sixDigit as StepDeltaResult.Valid).delta.roundReading())

        // Without explicit rollover flag -> MUST NOT silently wrap
        val unflagged = ConsumptionInterpolator.computeStepDelta(
            previousValue = BigDecimal("99850.500"),
            currentValue = BigDecimal("120.250"),
            isRollover = false,
            rolloverDigits = 5,
        )
        assertTrue(unflagged is StepDeltaResult.NegativeDeltaWithoutRollover)

        // Flagged rollover without configured digits -> explicit error
        val missingDigits = ConsumptionInterpolator.computeStepDelta(
            previousValue = BigDecimal("99850.500"),
            currentValue = BigDecimal("120.250"),
            isRollover = true,
            rolloverDigits = null,
        )
        assertTrue(missingDigits is StepDeltaResult.MissingRolloverDigits)
    }

    @Test
    fun `unflagged negative delta emits timeline issue instead of corrupting totals`() {
        val segment = RegisterReadingSegment(
            registerId = 1L,
            role = RegisterRole.SINGLE_TARIFF,
            unit = MeasurementUnit.KWH,
            rolloverDigits = 5,
            readings = listOf(
                reading(id = 1L, date = LocalDate.of(2026, 1, 1), value = "500.000"),
                reading(id = 2L, date = LocalDate.of(2026, 2, 1), value = "450.000", isRollover = false),
            ),
        )

        val timeline = ConsumptionInterpolator.buildTimeline(segment)
        assertTrue(timeline.hasIssues)
        assertTrue(timeline.issues.single() is TimelineIssue.NegativeDeltaWithoutRollover)
        assertEquals(BigDecimal("0.000"), timeline.totalConsumption)
    }

    @Test
    fun `same-day duplicate readings preserve total delta deterministically without division by zero`() {
        val segment = RegisterReadingSegment(
            registerId = 1L,
            role = RegisterRole.SINGLE_TARIFF,
            unit = MeasurementUnit.KWH,
            readings = listOf(
                reading(id = 1L, date = LocalDate.of(2026, 3, 1), value = "100.000", recordedAt = 1000L),
                reading(id = 2L, date = LocalDate.of(2026, 3, 11), value = "200.000", recordedAt = 2000L),
                reading(id = 3L, date = LocalDate.of(2026, 3, 11), value = "205.000", recordedAt = 3000L),
                reading(id = 4L, date = LocalDate.of(2026, 3, 21), value = "305.000", recordedAt = 4000L),
            ),
        )

        val timeline = ConsumptionInterpolator.buildTimeline(segment)
        assertFalse(timeline.hasIssues)
        assertEquals(BigDecimal("205.000"), timeline.totalConsumption)

        val march = ConsumptionInterpolator.consumptionForRange(
            timeline,
            DateRange.ofMonth(YearMonth.of(2026, 3)),
        )
        assertEquals(BigDecimal("205.000"), march.totalConsumption)
        assertEquals(20L, march.coveredDays)
    }

    @Test
    fun `zero consumption interval produces zero delta and zero daily average`() {
        val segment = RegisterReadingSegment(
            registerId = 1L,
            role = RegisterRole.WATER_VOLUME,
            unit = MeasurementUnit.CUBIC_METER,
            readings = listOf(
                reading(id = 1L, date = LocalDate.of(2026, 11, 1), value = "42.500"),
                reading(id = 2L, date = LocalDate.of(2026, 12, 1), value = "42.500"),
            ),
        )

        val timeline = ConsumptionInterpolator.buildTimeline(segment)
        val nov = ConsumptionInterpolator.consumptionForRange(
            timeline,
            DateRange.ofMonth(YearMonth.of(2026, 11)),
        )
        assertEquals(BigDecimal("0.000"), nov.totalConsumption)
        assertEquals(BigDecimal("0.000"), nov.dailyAverage)
        assertEquals(30L, nov.coveredDays)
    }

    private fun reading(
        id: Long,
        registerId: Long = 1L,
        date: LocalDate,
        value: String,
        recordedAt: Long = id * 1000L,
        kind: ReadingKind = ReadingKind.REGULAR,
        isRollover: Boolean = false,
    ): Reading = Reading(
        id = id,
        registerId = registerId,
        readingDate = date,
        recordedAtEpochMillis = recordedAt,
        value = BigDecimal(value),
        kind = kind,
        isRollover = isRollover,
    )
}
