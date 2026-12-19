package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ConsumptionOutlierDetectorTest {

    private fun reading(
        id: Long,
        date: LocalDate,
        value: String,
        registerId: Long = 10L,
        isRollover: Boolean = false,
        kind: ReadingKind = ReadingKind.REGULAR,
    ): Reading = Reading(
        id = id,
        registerId = registerId,
        readingDate = date,
        recordedAtEpochMillis = id * 1000L,
        value = BigDecimal(value),
        kind = kind,
        isRollover = isRollover,
    )

    @Test
    fun `returns null when fewer than 2 historical intervals exist (no false alarms on new meters)`() {
        val readings = listOf(
            reading(1L, LocalDate.of(2026, 1, 1), "1000"),
            reading(2L, LocalDate.of(2026, 1, 31), "1300"), // only 1 interval (10 kWh/d)
        )
        val result = ConsumptionOutlierDetector.evaluateCandidate(
            candidateDate = LocalDate.of(2026, 2, 10),
            candidateValue = BigDecimal("1900"), // 60 kWh/d -> would be huge, but < 2 prior intervals
            isRolloverMarked = false,
            existingRegisterReadings = readings,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = null,
        )
        assertNull(result)
    }

    @Test
    fun `median baseline stays robust despite one prior outlier and classifies +50 percent vs 3x jump`() {
        // Prior intervals: 10 kWh/d, 10 kWh/d, 50 kWh/d (one prior spike), 10 kWh/d -> median = 10 kWh/d!
        val history = listOf(
            reading(1L, LocalDate.of(2026, 1, 1), "1000"),
            reading(2L, LocalDate.of(2026, 1, 11), "1100"), // 10 kWh/d
            reading(3L, LocalDate.of(2026, 1, 21), "1200"), // 10 kWh/d
            reading(4L, LocalDate.of(2026, 1, 31), "1700"), // 50 kWh/d (historical anomaly)
            reading(5L, LocalDate.of(2026, 2, 10), "1800"), // 10 kWh/d
        )

        // +40% (14 kWh/d) -> clean
        val normal = ConsumptionOutlierDetector.evaluateCandidate(
            candidateDate = LocalDate.of(2026, 2, 20),
            candidateValue = BigDecimal("1940"),
            isRolloverMarked = false,
            existingRegisterReadings = history,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = null,
        )
        assertNull(normal)

        // +80% (18 kWh/d over 20 days -> +360 kWh, excess +160 kWh > 100 kWh EV buffer) -> UNUSUALLY_HIGH
        val high = ConsumptionOutlierDetector.evaluateCandidate(
            candidateDate = LocalDate.of(2026, 3, 2),
            candidateValue = BigDecimal("2160"),
            isRolloverMarked = false,
            existingRegisterReadings = history,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = null,
        )
        assertNotNull(high)
        assertEquals(OutlierLevel.UNUSUALLY_HIGH, high!!.level)
        assertEquals(80, high.percentAboveBaseline)
        assertEquals(BigDecimal("10.000"), high.baselineMedianDailyRate)

        // 4.0x (40 kWh/d) -> EXTREME_JUMP
        val extreme = ConsumptionOutlierDetector.evaluateCandidate(
            candidateDate = LocalDate.of(2026, 2, 20),
            candidateValue = BigDecimal("2200"),
            isRolloverMarked = false,
            existingRegisterReadings = history,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = null,
        )
        assertNotNull(extreme)
        assertEquals(OutlierLevel.EXTREME_JUMP, extreme!!.level)
        assertEquals(300, extreme.percentAboveBaseline)
        assertEquals(BigDecimal("4.0"), extreme.ratioToBaseline)
    }

    @Test
    fun `ignores same-day intervals and excludes edited reading ID from baseline`() {
        val history = listOf(
            reading(1L, LocalDate.of(2026, 1, 1), "1000"),
            reading(2L, LocalDate.of(2026, 1, 11), "1100"), // 10/d
            reading(3L, LocalDate.of(2026, 1, 21), "1200"), // 10/d
            reading(4L, LocalDate.of(2026, 1, 31), "1300"), // 10/d
        )

        // Same-day candidate -> ignored (0 days, no Div/0)
        val sameDay = ConsumptionOutlierDetector.evaluateCandidate(
            candidateDate = LocalDate.of(2026, 1, 31),
            candidateValue = BigDecimal("1800"),
            isRolloverMarked = false,
            existingRegisterReadings = history,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = null,
        )
        assertNull(sameDay)

        // Editing reading #4 from 1300 to 1650 (35/d vs median 10/d from intervals 1-2 & 2-3)
        val editedExtreme = ConsumptionOutlierDetector.evaluateCandidate(
            candidateDate = LocalDate.of(2026, 1, 31),
            candidateValue = BigDecimal("1650"),
            isRolloverMarked = false,
            existingRegisterReadings = history,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = null,
            editingReadingId = 4L,
        )
        assertNotNull(editedExtreme)
        assertEquals(OutlierLevel.EXTREME_JUMP, editedExtreme!!.level)
        assertEquals(2, editedExtreme.historicalIntervalCount)
    }

    @Test
    fun `handles meter replacement and rollover cleanly without false reset alerts`() {
        val oldSegment = RegisterReadingSegment(
            registerId = 10L,
            role = RegisterRole.SINGLE_TARIFF,
            unit = MeasurementUnit.KWH,
            rolloverDigits = 5,
            readings = listOf(
                reading(1L, LocalDate.of(2026, 1, 1), "99700"),
                reading(2L, LocalDate.of(2026, 1, 11), "99800"), // 10/d
                reading(3L, LocalDate.of(2026, 1, 21), "99900"), // 10/d
                // Confirmed rollover across 100000: 99900 -> 0 -> 100 = 200 kWh over 10 days? Wait: 100 over 10 days = 10/d
                reading(4L, LocalDate.of(2026, 1, 31), "0", isRollover = true, kind = ReadingKind.REPLACEMENT_CLOSING),
            ),
        )
        val newSegment = RegisterReadingSegment(
            registerId = 11L,
            role = RegisterRole.SINGLE_TARIFF,
            unit = MeasurementUnit.KWH,
            rolloverDigits = 5,
            readings = listOf(
                reading(5L, LocalDate.of(2026, 1, 31), "0", registerId = 11L, kind = ReadingKind.REPLACEMENT_OPENING),
                reading(6L, LocalDate.of(2026, 2, 10), "110", registerId = 11L), // 11/d -> completely normal!
            ),
        )
        val timeline = ConsumptionInterpolator.buildTimeline(listOf(oldSegment, newSegment), MeasurementUnit.KWH)
        val latestCheck = ConsumptionOutlierDetector.evaluateLatestInterval(
            timeline = timeline,
            registerRole = RegisterRole.SINGLE_TARIFF,
        )
        assertNull("Normal 11 kWh/d after rollover & replacement must not trigger outlier", latestCheck)
    }

    @Test
    fun `evaluateLatestInterval flags anomalous final interval for Overview badge`() {
        val segment = RegisterReadingSegment(
            registerId = 20L,
            role = RegisterRole.GAS_VOLUME,
            unit = MeasurementUnit.CUBIC_METER,
            rolloverDigits = null,
            readings = listOf(
                reading(1L, LocalDate.of(2026, 1, 1), "100", registerId = 20L),
                reading(2L, LocalDate.of(2026, 1, 11), "130", registerId = 20L), // 3 m3/d
                reading(3L, LocalDate.of(2026, 1, 21), "160", registerId = 20L), // 3 m3/d
                reading(4L, LocalDate.of(2026, 1, 31), "220", registerId = 20L), // 6 m3/d (+100%)
            ),
        )
        val timeline = ConsumptionInterpolator.buildTimeline(segment)
        val assessment = ConsumptionOutlierDetector.evaluateLatestInterval(timeline, RegisterRole.GAS_VOLUME)
        assertNotNull(assessment)
        assertEquals(OutlierLevel.UNUSUALLY_HIGH, assessment!!.level)
        assertEquals(100, assessment.percentAboveBaseline)
    }

    @Test
    fun `electricity EV charging burst within 100 kWh excess does not warn while real typo jump still warns`() {
        val history = listOf(
            reading(1L, LocalDate.of(2026, 1, 1), "1000"),
            reading(2L, LocalDate.of(2026, 1, 11), "1100"), // 10 kWh/d
            reading(3L, LocalDate.of(2026, 1, 21), "1200"), // 10 kWh/d
            reading(4L, LocalDate.of(2026, 1, 31), "1300"), // 10 kWh/d
        )

        // Normal EV charge: +70 kWh over 2 days (35 kWh/d = 3.5x, excess = 50 kWh <= 100 kWh) -> clean!
        val evChargeSingle = ConsumptionOutlierDetector.evaluateCandidate(
            candidateDate = LocalDate.of(2026, 2, 2),
            candidateValue = BigDecimal("1370"),
            isRolloverMarked = false,
            existingRegisterReadings = history,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = null,
        )
        assertNull("EV full charge (+70 kWh over 2 days) must not trigger false outlier warning", evChargeSingle)

        // HT dual-tariff EV charge: +90 kWh over 2 days (excess = 70 kWh <= 100 kWh) -> clean!
        val evChargeHt = ConsumptionOutlierDetector.evaluateCandidate(
            candidateDate = LocalDate.of(2026, 2, 2),
            candidateValue = BigDecimal("1390"),
            isRolloverMarked = false,
            existingRegisterReadings = history,
            registerRole = RegisterRole.HIGH_TARIFF_HT,
            rolloverDigits = null,
        )
        assertNull("EV charge on HT register within 100 kWh excess must not trigger outlier warning", evChargeHt)

        // Real typo / large jump: +500 kWh over 2 days (250 kWh/d, excess = 480 kWh > 100 kWh) -> EXTREME_JUMP!
        val realTypo = ConsumptionOutlierDetector.evaluateCandidate(
            candidateDate = LocalDate.of(2026, 2, 2),
            candidateValue = BigDecimal("1800"),
            isRolloverMarked = false,
            existingRegisterReadings = history,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = null,
        )
        assertNotNull("Large +500 kWh jump over 2 days must still trigger outlier warning", realTypo)
        assertEquals(OutlierLevel.EXTREME_JUMP, realTypo!!.level)
    }
}
