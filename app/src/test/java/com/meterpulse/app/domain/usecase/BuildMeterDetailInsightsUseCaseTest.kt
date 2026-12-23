package com.meterpulse.app.domain.usecase

import com.meterpulse.app.domain.math.ConsumptionInterpolator
import com.meterpulse.app.domain.math.ConsumptionTimeline
import com.meterpulse.app.domain.math.RegisterReadingSegment
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildMeterDetailInsightsUseCaseTest {

    private fun buildTimelines(
        meters: List<MeterWithRegisters>,
        readings: List<Reading>,
    ): Map<RegisterRole, ConsumptionTimeline> {
        val byReg = readings.groupBy { it.registerId }
        val byRole = mutableMapOf<RegisterRole, MutableList<RegisterReadingSegment>>()
        for (mwr in meters) {
            for (reg in mwr.registers) {
                byRole.getOrPut(reg.role) { mutableListOf() }.add(
                    RegisterReadingSegment(
                        registerId = reg.id,
                        role = reg.role,
                        unit = reg.unit,
                        rolloverDigits = reg.effectiveRolloverDigits(mwr.meter.rolloverDigits),
                        readings = byReg[reg.id].orEmpty(),
                    ),
                )
            }
        }
        return byRole.mapValues { (role, segs) -> ConsumptionInterpolator.buildTimeline(segs, role.unit) }
    }

    @Test
    fun `chart points match dashboard sparkline, compute exact markers, rhythm, intensity, and over-30d gap`() {
        val meter = MeterWithRegisters(
            meter = Meter(
                id = 1L,
                supplyPointId = 10L,
                name = "Gasheizung",
                meterType = MeterType.GAS,
                meterNumber = "GAS-01",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 101L, meterId = 1L, role = RegisterRole.GAS_VOLUME, sortOrder = 0),
            ),
        )
        // Winter peak in Jan (10 m3/d), summer baseload Apr..Jul (2 m3/d), gap > 30 days between Jul and Nov,
        // and two readings in Nov (01.11 + 25.11).
        val readings = listOf(
            Reading(id = 1L, registerId = 101L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
            Reading(id = 2L, registerId = 101L, readingDate = LocalDate.of(2026, 1, 31), recordedAtEpochMillis = 2L, value = BigDecimal("1300")),
            Reading(id = 3L, registerId = 101L, readingDate = LocalDate.of(2026, 4, 1), recordedAtEpochMillis = 3L, value = BigDecimal("1420")),
            Reading(id = 4L, registerId = 101L, readingDate = LocalDate.of(2026, 7, 15), recordedAtEpochMillis = 4L, value = BigDecimal("1630")),
            Reading(id = 5L, registerId = 101L, readingDate = LocalDate.of(2026, 11, 1), recordedAtEpochMillis = 5L, value = BigDecimal("1957")),
            Reading(id = 6L, registerId = 101L, readingDate = LocalDate.of(2026, 11, 25), recordedAtEpochMillis = 6L, value = BigDecimal("2197")),
        )
        val asOf = LocalDate.of(2026, 12, 5)
        val history = BuildDashboardSnapshotUseCase.buildMeterHistory(meter, readings)
        val timelines = buildTimelines(listOf(meter), readings)

        val dashboard = BuildDashboardSnapshotUseCase.build(
            allMeters = listOf(meter),
            allReadings = readings,
            allContracts = emptyList(),
            asOfDate = asOf,
        )
        val insights = BuildMeterDetailInsightsUseCase.build(
            meterWithRegisters = meter,
            meterReadings = readings,
            chartScopeMeters = listOf(meter),
            chartTimelinesByRole = timelines,
            allReadings = readings,
            history = history,
            asOfDate = asOf,
        )

        // 1. Curve consistency with Overview sparkline
        val expectedSparkline = dashboard.activeMeters.single().sparkline.monthlyValues
        assertTrue(insights.chart.hasEnoughData)
        assertEquals(MeasurementUnit.CUBIC_METER, insights.chart.unit)
        assertEquals(expectedSparkline, insights.chart.points.map { it.dailyAverageDouble })
        assertNotNull(insights.chart.overallDailyAverage)

        // 2. Real reading markers strictly within [0 .. points.lastIndex]
        assertEquals(6, insights.chart.readingMarkers.size)
        val maxPos = (insights.chart.points.size - 1).toFloat()
        assertTrue(insights.chart.readingMarkers.all { it.curvePosition in 0f..maxPos })
        // Nov has two actual reading dates (01.11 and 25.11) with distinct curve positions
        val novMarkers = insights.chart.readingMarkers.filter { it.yearMonth == YearMonth.of(2026, 11) }
        assertEquals(2, novMarkers.size)
        assertTrue(novMarkers[1].curvePosition > novMarkers[0].curvePosition)

        // 3. 12-month strip & rhythm (6 distinct dates from Jan 1 to Nov 25 = 328 days / 5 = 65.6 -> 66 days; last 10 days ago)
        val strip = insights.activityStrip
        assertNotNull(strip)
        assertEquals(listOf(2026), strip!!.availableYears)
        assertEquals(12, strip.months.size)
        assertEquals(2, strip.months[0].readingCount) // Jan (01.01, 31.01)
        assertEquals(0, strip.months[1].readingCount) // Feb
        assertEquals(2, strip.months[10].readingCount) // Nov (01.11, 25.11)
        assertEquals(6, strip.rhythm.totalReadingEvents)
        assertEquals(10L, strip.rhythm.daysSinceLastReading)
        assertEquals(66, strip.rhythm.averageIntervalDays)

        // 4. Timeline grouping, intensity normalization & >30d gap indicator
        assertEquals(4, insights.timelineGroups.size) // Nov, Jul, Apr, Jan
        assertEquals(YearMonth.of(2026, 11), insights.timelineGroups[0].yearMonth)
        // Gap between 2026-11-01 (oldest in Nov) and 2026-07-15 (newest in Jul) = 109 days > 30
        assertEquals(109L, insights.timelineGroups[0].gapDaysAfterGroup)
        // Gap between 2026-07-15 and 2026-04-01 = 105 days > 30
        assertEquals(105L, insights.timelineGroups[1].gapDaysAfterGroup)
        // Gap between 2026-04-01 and 2026-01-31 = 60 days > 30
        assertEquals(60L, insights.timelineGroups[2].gapDaysAfterGroup)
        assertNull(insights.timelineGroups[3].gapDaysAfterGroup)

        // Intensity: Nov 25 (10 m3/d) and Jan 31 (10 m3/d) are 1.0f; Jul 15 (2 m3/d) is 0.2f; initial Jan 1 has null
        val novPeak = insights.timelineGroups[0].rows.first()
        assertEquals(1.0f, novPeak.intensityFraction!!, 0.01f)
        val julLow = insights.timelineGroups[1].rows.single()
        assertEquals(0.2f, julLow.intensityFraction!!, 0.02f)
        val janInitial = insights.timelineGroups[3].rows.last()
        assertNull(janInitial.intensityFraction)
    }

    @Test
    fun `HT-NT dual-tariff deduplicates same-day visits, scales intensity per register role, and combines chart curve`() {
        val dualMeter = MeterWithRegisters(
            meter = Meter(
                id = 2L,
                supplyPointId = 20L,
                name = "Wärmepumpe HT/NT",
                meterType = MeterType.ELECTRICITY_DUAL_HT_NT,
                meterNumber = "DUAL-1",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 201L, meterId = 2L, role = RegisterRole.HIGH_TARIFF_HT, obisCode = "1.8.1", sortOrder = 0),
                MeterRegister(id = 202L, meterId = 2L, role = RegisterRole.LOW_TARIFF_NT, obisCode = "1.8.2", sortOrder = 1),
            ),
        )
        val readings = listOf(
            Reading(id = 1L, registerId = 201L, readingDate = LocalDate.of(2025, 11, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
            Reading(id = 2L, registerId = 202L, readingDate = LocalDate.of(2025, 11, 1), recordedAtEpochMillis = 1L, value = BigDecimal("500")),
            Reading(id = 3L, registerId = 201L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 2L, value = BigDecimal("1610")), // 10 kWh/d
            Reading(id = 4L, registerId = 202L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 2L, value = BigDecimal("622")),  // 2 kWh/d
            Reading(id = 5L, registerId = 201L, readingDate = LocalDate.of(2026, 3, 1), recordedAtEpochMillis = 3L, value = BigDecimal("1905")), // 5 kWh/d
            Reading(id = 6L, registerId = 202L, readingDate = LocalDate.of(2026, 3, 1), recordedAtEpochMillis = 3L, value = BigDecimal("740")),  // 2 kWh/d
        )
        val asOf = LocalDate.of(2026, 3, 1)
        val history = BuildDashboardSnapshotUseCase.buildMeterHistory(dualMeter, readings)
        val timelines = buildTimelines(listOf(dualMeter), readings)

        val insights = BuildMeterDetailInsightsUseCase.build(
            meterWithRegisters = dualMeter,
            meterReadings = readings,
            chartScopeMeters = listOf(dualMeter),
            chartTimelinesByRole = timelines,
            allReadings = readings,
            history = history,
            asOfDate = asOf,
            selectedActivityYear = 2026,
            selectedMonthFilter = YearMonth.of(2026, 3),
        )

        assertTrue(insights.chart.isCombinedDualTariff)
        assertFalse(insights.chart.isGeneration)
        // Multi-year available: [2026, 2025]
        val strip = insights.activityStrip!!
        assertEquals(listOf(2026, 2025), strip.availableYears)
        assertEquals(2026, strip.selectedYear)
        // Same-day HT+NT reading counts as 1 event per month, not 2!
        assertEquals(1, strip.months[0].readingCount) // Jan 2026
        assertEquals(1, strip.months[2].readingCount) // Mar 2026
        assertEquals(3, strip.rhythm.totalReadingEvents)
        assertEquals(0L, strip.rhythm.daysSinceLastReading) // Today

        // Active month filter restricts timeline to March 2026 (2 rows: HT + NT) and preserves global role-peak scaling!
        assertEquals(YearMonth.of(2026, 3), insights.effectiveMonthFilter)
        assertEquals(1, insights.timelineGroups.size)
        assertEquals(2, insights.visibleHistoryCount)
        val marRows = insights.timelineGroups.single().rows
        val htRow = marRows.first { it.item.register.role == RegisterRole.HIGH_TARIFF_HT }
        val ntRow = marRows.first { it.item.register.role == RegisterRole.LOW_TARIFF_NT }
        // HT peak was 10 kWh/d (Jan), Mar is 5 kWh/d -> 0.5f; NT peak is 2 kWh/d -> 1.0f!
        assertEquals(0.5f, htRow.intensityFraction!!, 0.02f)
        assertEquals(1.0f, ntRow.intensityFraction!!, 0.02f)
        assertNull(insights.timelineGroups.single().gapDaysAfterGroup)
    }

    @Test
    fun `Balcony Solar sets generation flag, handles under-2-months gracefully, and clears stale year-month filter`() {
        val solar = MeterWithRegisters(
            meter = Meter(
                id = 3L,
                supplyPointId = 30L,
                name = "Balkonkraftwerk",
                meterType = MeterType.BALCONY_SOLAR,
                meterNumber = "BKW-800",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 301L, meterId = 3L, role = RegisterRole.SOLAR_GENERATION, sortOrder = 0),
            ),
        )
        val readings = listOf(
            Reading(id = 1L, registerId = 301L, readingDate = LocalDate.of(2026, 6, 1), recordedAtEpochMillis = 1L, value = BigDecimal("100")),
            Reading(id = 2L, registerId = 301L, readingDate = LocalDate.of(2026, 6, 15), recordedAtEpochMillis = 2L, value = BigDecimal("142")),
        )
        val asOf = LocalDate.of(2026, 6, 16)
        val history = BuildDashboardSnapshotUseCase.buildMeterHistory(solar, readings)
        val timelines = buildTimelines(listOf(solar), readings)

        val insights = BuildMeterDetailInsightsUseCase.build(
            meterWithRegisters = solar,
            meterReadings = readings,
            chartScopeMeters = listOf(solar),
            chartTimelinesByRole = timelines,
            allReadings = readings,
            history = history,
            asOfDate = asOf,
            selectedActivityYear = 2025, // stale year -> falls back to 2026
            selectedMonthFilter = YearMonth.of(2025, 12), // stale month -> cleared
        )

        assertTrue(insights.chart.isGeneration)
        assertFalse(insights.chart.hasEnoughData)
        assertEquals(2026, insights.activityStrip!!.selectedYear)
        assertNull(insights.effectiveMonthFilter)
        assertEquals(1L, insights.activityStrip.rhythm.daysSinceLastReading) // Yesterday
        assertEquals(14, insights.activityStrip.rhythm.averageIntervalDays)
    }

    @Test
    fun `evaluateHorizontalBezierY lands exactly on cubic Bezier endpoints, midpoint, and interior points`() {
        val ys = listOf(100f, 20f, 80f)
        // Endpoints & vertices exact
        assertEquals(100f, BuildMeterDetailInsightsUseCase.evaluateHorizontalBezierY(0f, ys), 1e-3f)
        assertEquals(20f, BuildMeterDetailInsightsUseCase.evaluateHorizontalBezierY(1f, ys), 1e-3f)
        assertEquals(80f, BuildMeterDetailInsightsUseCase.evaluateHorizontalBezierY(2f, ys), 1e-3f)
        // Exact midpoint of first segment (s = 0.5 -> t = 0.5 -> smoothY = 0.5)
        assertEquals(60f, BuildMeterDetailInsightsUseCase.evaluateHorizontalBezierY(0.5f, ys), 1e-3f)
        // Parametric check at t = 0.25 on segment 1 (y0 = 20, y1 = 80):
        // xNorm(0.25) = 1.5*0.25 - 1.5*0.0625 + 0.015625 = 0.296875 -> curvePos = 1.296875
        // yNorm(0.25) = 3*0.0625 - 2*0.015625 = 0.15625 -> y = 20 + 60 * 0.15625 = 29.375
        assertEquals(
            29.375f,
            BuildMeterDetailInsightsUseCase.evaluateHorizontalBezierY(1.296875f, ys),
            0.05f,
        )
        // Out-of-bounds clamping & NaN safety
        assertEquals(100f, BuildMeterDetailInsightsUseCase.evaluateHorizontalBezierY(-5f, ys), 1e-3f)
        assertEquals(80f, BuildMeterDetailInsightsUseCase.evaluateHorizontalBezierY(99f, ys), 1e-3f)
        assertEquals(100f, BuildMeterDetailInsightsUseCase.evaluateHorizontalBezierY(Float.NaN, ys), 1e-3f)
    }
}
