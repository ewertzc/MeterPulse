package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingPlausibilityCheckerTest {

    private val today = LocalDate.of(2026, 6, 15)

    @Test
    fun `valid normal reading produces clean report with delta and daily rate`() {
        val existing = listOf(
            reading(1L, LocalDate.of(2026, 5, 1), "1000.000"),
            reading(2L, LocalDate.of(2026, 6, 1), "1310.000"), // 10 kWh/day
        )

        val report = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 6, 11),
            candidateValue = BigDecimal("1415.000"), // 10.5 kWh/day
            isRolloverMarked = false,
            existingReadings = existing,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 6,
            asOfDate = today,
        )

        assertTrue(report.isClean)
        assertEquals(BigDecimal("105.000"), report.estimatedDelta)
        assertEquals(BigDecimal("10.500"), report.estimatedDailyRate)
    }

    @Test
    fun `detects backwards reading warning when counter decreases far from rollover ceiling`() {
        val existing = listOf(
            reading(1L, LocalDate.of(2026, 5, 1), "4500.000"),
        )

        val report = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 6, 1),
            candidateValue = BigDecimal("4450.000"),
            isRolloverMarked = false,
            existingReadings = existing,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 5,
            asOfDate = today,
        )

        assertTrue(report.hasWarnings)
        assertTrue(report.findings.any { it is PlausibilityFinding.BackwardsReading })
    }

    @Test
    fun `auto-detects likely rollover near counter ceiling and suggests wrapped delta`() {
        val existing = listOf(
            reading(1L, LocalDate.of(2026, 5, 1), "99400.000"),
        )

        val report = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 6, 1),
            candidateValue = BigDecimal("150.000"),
            isRolloverMarked = false,
            existingReadings = existing,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 5,
            asOfDate = today,
        )

        val rolloverFinding = report.findings.filterIsInstance<PlausibilityFinding.LikelyRolloverDetected>().single()
        assertEquals(BigDecimal("750.000"), rolloverFinding.suggestedWrappedDelta)
        assertEquals(5, rolloverFinding.rolloverDigits)
        assertFalse(report.findings.any { it is PlausibilityFinding.BackwardsReading })
    }

    @Test
    fun `confirmed rollover computes wrapped daily rate cleanly and flags rollover without wrap`() {
        val existing = listOf(
            reading(1L, LocalDate.of(2026, 4, 1), "99100.000"),
            reading(2L, LocalDate.of(2026, 5, 1), "99400.000"), // 10 kWh/day
        )

        val confirmed = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 6, 1),
            candidateValue = BigDecimal("99710.000"),
            isRolloverMarked = true,
            existingReadings = existing,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 5,
            asOfDate = today,
        )
        assertTrue(confirmed.findings.any { it is PlausibilityFinding.RolloverFlagWithoutWrap })

        val actualWrap = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 6, 1),
            candidateValue = BigDecimal("10.000"), // wrapped delta = 600 + 10 = 610 over 31d -> ~19.68/day (< 3x baseline)
            isRolloverMarked = true,
            existingReadings = existing,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 5,
            asOfDate = today,
        )
        assertTrue(actualWrap.isClean)
        assertEquals(BigDecimal("610.000"), actualWrap.estimatedDelta)
    }

    @Test
    fun `flags implausible spike above 3x baseline but ignores harmless variance below floor`() {
        val normalHistory = listOf(
            reading(1L, LocalDate.of(2026, 4, 1), "1000.000"),
            reading(2L, LocalDate.of(2026, 5, 1), "1300.000"), // 10 kWh/day
        )
        val spikeReport = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 5, 11),
            candidateValue = BigDecimal("1800.000"), // 50 kWh/day = 5x baseline!
            isRolloverMarked = false,
            existingReadings = normalHistory,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 6,
            asOfDate = today,
        )
        val spike = spikeReport.findings.filterIsInstance<PlausibilityFinding.ImplausibleJump>().single()
        assertEquals(BigDecimal("50.000"), spike.candidateDailyRate)
        assertEquals(BigDecimal("5.00"), spike.ratioToBaseline)

        // Low vacation baseline (0.5 kWh/day) followed by normal 3.0 kWh/day (below 5 kWh/day floor) -> clean
        val vacationHistory = listOf(
            reading(1L, LocalDate.of(2026, 4, 1), "1000.000"),
            reading(2L, LocalDate.of(2026, 5, 1), "1015.000"), // 0.5 kWh/day
        )
        val afterVacation = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 5, 11),
            candidateValue = BigDecimal("1045.000"), // 3.0 kWh/day
            isRolloverMarked = false,
            existingReadings = vacationHistory,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 6,
            asOfDate = today,
        )
        assertTrue(afterVacation.isClean)
    }

    @Test
    fun `electricity plausibility allows EV full charge within 100 kWh excess but still catches +500 kWh typo`() {
        val history = listOf(
            reading(1L, LocalDate.of(2026, 4, 1), "1000.000"),
            reading(2L, LocalDate.of(2026, 5, 1), "1300.000"), // 10 kWh/day baseline
        )

        // EV charge: +70 kWh over 2 days (35 kWh/day = 3.5x, excess = 50 kWh <= 100 kWh) -> clean!
        val evCharge = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 5, 3),
            candidateValue = BigDecimal("1370.000"),
            isRolloverMarked = false,
            existingReadings = history,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 6,
            asOfDate = today,
        )
        assertTrue("EV charge (+70 kWh over 2 days) must stay plausible", evCharge.isClean)

        // Real typo / large jump: +500 kWh over 2 days (250 kWh/day, excess = 480 kWh > 100 kWh) -> ImplausibleJump!
        val typoJump = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 5, 3),
            candidateValue = BigDecimal("1800.000"),
            isRolloverMarked = false,
            existingReadings = history,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 6,
            asOfDate = today,
        )
        assertTrue(typoJump.hasWarnings)
        assertTrue(typoJump.findings.any { it is PlausibilityFinding.ImplausibleJump })
    }

    @Test
    fun `flags negative value, capacity overflow, backdated inconsistency, future date, and duplicate date`() {
        val existing = listOf(
            reading(1L, LocalDate.of(2026, 5, 1), "1000.000"),
            reading(2L, LocalDate.of(2026, 6, 1), "1200.000"),
        )

        val negative = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 6, 10),
            candidateValue = BigDecimal("-5.000"),
            isRolloverMarked = false,
            existingReadings = existing,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 5,
            asOfDate = today,
        )
        assertTrue(negative.hasErrors)
        assertTrue(negative.findings.any { it is PlausibilityFinding.NegativeValue })

        val overflow = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 6, 10),
            candidateValue = BigDecimal("100000.000"),
            isRolloverMarked = false,
            existingReadings = existing,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 5,
            asOfDate = today,
        )
        assertTrue(overflow.hasErrors)
        assertTrue(overflow.findings.any { it is PlausibilityFinding.ExceedsRolloverCapacity })

        // Backdated reading on May 15 higher than June 1 (1200) -> ExceedsNextReading
        val backdatedBad = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 5, 15),
            candidateValue = BigDecimal("1250.000"),
            isRolloverMarked = false,
            existingReadings = existing,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 6,
            asOfDate = today,
        )
        assertTrue(backdatedBad.findings.any { it is PlausibilityFinding.ExceedsNextReading })

        // Future + duplicate checks
        val futureReport = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 6, 20),
            candidateValue = BigDecimal("1250.000"),
            isRolloverMarked = false,
            existingReadings = existing,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 6,
            asOfDate = today,
        )
        assertTrue(futureReport.findings.any { it is PlausibilityFinding.FutureDate })

        val duplicateReport = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 6, 1),
            candidateValue = BigDecimal("1205.000"),
            isRolloverMarked = false,
            existingReadings = existing,
            registerRole = RegisterRole.SINGLE_TARIFF,
            rolloverDigits = 6,
            asOfDate = today,
        )
        assertTrue(duplicateReport.findings.any { it is PlausibilityFinding.DuplicateDate })
    }

    private fun reading(
        id: Long,
        date: LocalDate,
        value: String,
    ): Reading = Reading(
        id = id,
        registerId = 1L,
        readingDate = date,
        recordedAtEpochMillis = id * 1000L,
        value = BigDecimal(value),
    )
}
