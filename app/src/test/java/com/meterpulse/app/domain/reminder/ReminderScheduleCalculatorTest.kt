package com.meterpulse.app.domain.reminder

import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderScheduleCalculatorTest {

    private fun meter(id: Long, name: String, active: Boolean = true): MeterWithRegisters =
        MeterWithRegisters(
            meter = Meter(
                id = id,
                supplyPointId = id * 10L,
                name = name,
                meterType = MeterType.ELECTRICITY_SINGLE,
                meterNumber = "M-$id",
                isActive = active,
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(
                    id = id * 100L,
                    meterId = id,
                    role = RegisterRole.SINGLE_TARIFF,
                    sortOrder = 0,
                ),
            ),
        )

    private fun reading(registerId: Long, date: LocalDate): Reading =
        Reading(
            id = registerId * 1000L + date.dayOfYear,
            registerId = registerId,
            readingDate = date,
            recordedAtEpochMillis = 1L,
            value = BigDecimal("1000.0"),
        )

    @Test
    fun `last day of month handles leap year Feb 29, non-leap Feb 28, 30-day and 31-day months`() {
        assertEquals(
            LocalDate.of(2028, 2, 29),
            ReminderScheduleCalculator.resolveTargetDateForMonth(YearMonth.of(2028, 2), ReminderDaySpec.LastDayOfMonth),
        )
        assertEquals(
            LocalDate.of(2027, 2, 28),
            ReminderScheduleCalculator.resolveTargetDateForMonth(YearMonth.of(2027, 2), ReminderDaySpec.LastDayOfMonth),
        )
        assertEquals(
            LocalDate.of(2026, 4, 30),
            ReminderScheduleCalculator.resolveTargetDateForMonth(YearMonth.of(2026, 4), ReminderDaySpec.LastDayOfMonth),
        )
        assertEquals(
            LocalDate.of(2026, 1, 31),
            ReminderScheduleCalculator.resolveTargetDateForMonth(YearMonth.of(2026, 1), ReminderDaySpec.LastDayOfMonth),
        )
    }

    @Test
    fun `nextReadingTriggerDateTime schedules today when before target time and next month when passed`() {
        val config = ReminderConfig(
            readingReminderEnabled = true,
            readingDaySpec = ReminderDaySpec.LastDayOfMonth,
            readingHour = 18,
            readingMinute = 0,
        )

        val beforeTrigger = LocalDateTime.of(2028, 1, 31, 17, 30)
        assertEquals(
            LocalDateTime.of(2028, 1, 31, 18, 0),
            ReminderScheduleCalculator.nextReadingTriggerDateTime(beforeTrigger, config),
        )

        // Past 18:00 on Jan 31 in leap year 2028 -> Feb 29 18:00
        val afterTrigger = LocalDateTime.of(2028, 1, 31, 18, 0)
        assertEquals(
            LocalDateTime.of(2028, 2, 29, 18, 0),
            ReminderScheduleCalculator.nextReadingTriggerDateTime(afterTrigger, config),
        )

        // Year rollover Dec 31 19:00 -> Jan 31 next year 18:00
        val yearEnd = LocalDateTime.of(2026, 12, 31, 19, 0)
        assertEquals(
            LocalDateTime.of(2027, 1, 31, 18, 0),
            ReminderScheduleCalculator.nextReadingTriggerDateTime(yearEnd, config),
        )
    }

    @Test
    fun `nextReadingTriggerAfterRun prevents same-day loop under early WorkManager jitter`() {
        val config = ReminderConfig(
            readingReminderEnabled = true,
            readingDaySpec = ReminderDaySpec.LastDayOfMonth,
            readingHour = 18,
            readingMinute = 0,
        )

        // Worker woke up 5 seconds early at 17:59:55 on March 31 -> must still advance to April 30!
        val earlyJitterRun = LocalDateTime.of(2026, 3, 31, 17, 59, 55)
        val next = ReminderScheduleCalculator.nextReadingTriggerAfterRun(earlyJitterRun, config)
        assertEquals(LocalDateTime.of(2026, 4, 30, 18, 0), next)

        // Fixed day 15 early jitter at 17:58 on Dec 15 -> advances to Jan 15 next year!
        val fixedConfig = config.copy(readingDaySpec = ReminderDaySpec.FixedDay(15))
        val fixedJitter = LocalDateTime.of(2026, 12, 15, 17, 58, 0)
        assertEquals(
            LocalDateTime.of(2027, 1, 15, 18, 0),
            ReminderScheduleCalculator.nextReadingTriggerAfterRun(fixedJitter, fixedConfig),
        )
    }

    @Test
    fun `nextDailyContractCheckAfterRun always advances to tomorrow even under early jitter`() {
        val earlyRun = LocalDateTime.of(2026, 6, 10, 8, 59, 40)
        assertEquals(
            LocalDateTime.of(2026, 6, 11, 9, 0),
            ReminderScheduleCalculator.nextDailyContractCheckAfterRun(earlyRun),
        )
    }

    @Test
    fun `smart skip suppresses notification when all active meters have readings this month`() {
        val m1 = meter(1L, "Electricity")
        val m2 = meter(2L, "Water")
        val decision = ReminderScheduleCalculator.evaluateSmartSkip(
            activeMeters = listOf(m1, m2),
            readings = listOf(
                reading(100L, LocalDate.of(2026, 5, 2)),
                reading(200L, LocalDate.of(2026, 5, 28)),
            ),
            asOfDate = LocalDate.of(2026, 5, 31),
        )

        assertFalse(decision.shouldNotify)
        assertEquals(SmartSkipReason.ALL_METERS_CURRENT, decision.reason)
        assertTrue(decision.missingMeterNames.isEmpty())
    }

    @Test
    fun `smart skip suppresses notification across month boundary within 3-day recent window`() {
        val m1 = meter(1L, "Electricity")
        // Read on Jan 30, reminder fires on Feb 1 (2 days later) -> still within 3-day window!
        val decision = ReminderScheduleCalculator.evaluateSmartSkip(
            activeMeters = listOf(m1),
            readings = listOf(reading(100L, LocalDate.of(2026, 1, 30))),
            asOfDate = LocalDate.of(2026, 2, 1),
        )

        assertFalse(decision.shouldNotify)
        assertEquals(SmartSkipReason.ALL_METERS_CURRENT, decision.reason)
    }

    @Test
    fun `smart skip notifies with missing meter names when at least one active meter is overdue`() {
        val m1 = meter(1L, "Electricity")
        val m2 = meter(2L, "Gas")
        val archived = meter(3L, "Old Meter", active = false)

        val decision = ReminderScheduleCalculator.evaluateSmartSkip(
            activeMeters = listOf(m1, m2, archived),
            readings = listOf(
                reading(100L, LocalDate.of(2026, 5, 10)),
                reading(200L, LocalDate.of(2026, 4, 15)), // stale
            ),
            asOfDate = LocalDate.of(2026, 5, 31),
        )

        assertTrue(decision.shouldNotify)
        assertEquals(SmartSkipReason.READINGS_NEEDED, decision.reason)
        assertEquals(2, decision.activeMeterCount)
        assertEquals(listOf("Gas"), decision.missingMeterNames)
    }

    @Test
    fun `smart skip stays silent when zero active meters exist`() {
        val decision = ReminderScheduleCalculator.evaluateSmartSkip(
            activeMeters = listOf(meter(1L, "Archived", active = false)),
            readings = emptyList(),
            asOfDate = LocalDate.of(2026, 5, 31),
        )

        assertFalse(decision.shouldNotify)
        assertEquals(SmartSkipReason.NO_ACTIVE_METERS, decision.reason)
    }

    @Test
    fun `findDueContractDeadlines detects tariff end and billing cycle end within lead days and deduplicates`() {
        val contractWithEndingTariff = ContractWithPeriods(
            contract = Contract(
                id = 10L,
                supplyPointId = 1L,
                providerName = "Stadtwerke",
                tariffName = "Fix 24",
                billingCycleStartMonth = 7,
                billingCycleStartDay = 1,
                isActive = true,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 101L,
                    contractId = 10L,
                    validFrom = LocalDate.of(2025, 7, 1),
                    validUntil = LocalDate.of(2026, 6, 20),
                ),
            ),
        )

        // Covered by follow-up period -> tariff end must NOT fire, only billing cycle if within lead window.
        val contractWithRenewal = ContractWithPeriods(
            contract = Contract(
                id = 20L,
                supplyPointId = 2L,
                providerName = "EWR",
                tariffName = "Komfort",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                isActive = true,
                createdAtEpochMillis = 2L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 201L,
                    contractId = 20L,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = LocalDate.of(2026, 6, 15),
                ),
                TariffPeriod(
                    id = 202L,
                    contractId = 20L,
                    validFrom = LocalDate.of(2026, 6, 16),
                    validUntil = null,
                ),
            ),
        )

        val inactiveContract = ContractWithPeriods(
            contract = Contract(
                id = 30L,
                supplyPointId = 3L,
                providerName = "Old",
                tariffName = "Legacy",
                billingCycleStartMonth = 7,
                billingCycleStartDay = 1,
                isActive = false,
                createdAtEpochMillis = 3L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 301L,
                    contractId = 30L,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = LocalDate.of(2026, 6, 10),
                ),
            ),
        )

        val asOf = LocalDate.of(2026, 6, 1)

        // 14-day lead time: neither June 20 (19d) nor June 30 (29d) is due yet.
        val due14 = ReminderScheduleCalculator.findDueContractDeadlines(
            contracts = listOf(contractWithEndingTariff, contractWithRenewal, inactiveContract),
            asOfDate = asOf,
            leadDays = 14,
        )
        assertTrue(due14.isEmpty())

        // 30-day lead time: both tariff end (19d) and billing cycle end (29d) for contract 10 fire.
        val due30 = ReminderScheduleCalculator.findDueContractDeadlines(
            contracts = listOf(contractWithEndingTariff, contractWithRenewal, inactiveContract),
            asOfDate = asOf,
            leadDays = 30,
        )
        assertEquals(2, due30.size)
        assertEquals(ContractDeadlineKind.TARIFF_PERIOD_END, due30[0].kind)
        assertEquals(19L, due30[0].daysRemaining)
        assertEquals(ContractDeadlineKind.BILLING_CYCLE_END, due30[1].kind)
        assertEquals(29L, due30[1].daysRemaining)

        // Deduplication suppresses already notified keys.
        val afterDedup = ReminderScheduleCalculator.findDueContractDeadlines(
            contracts = listOf(contractWithEndingTariff, contractWithRenewal, inactiveContract),
            asOfDate = asOf,
            leadDays = 30,
            alreadyNotifiedKeys = setOf(due30[0].eventKey),
        )
        assertEquals(1, afterDedup.size)
        assertEquals(ContractDeadlineKind.BILLING_CYCLE_END, afterDedup[0].kind)
    }

    @Test
    fun `pruneExpiredDeadlineKeys drops past keys and retains current and future keys`() {
        val expiredKey = ReminderScheduleCalculator.buildDeadlineKey(
            ContractDeadlineKind.BILLING_CYCLE_END,
            1L,
            LocalDate.of(2026, 4, 30),
        )
        val activeKey = ReminderScheduleCalculator.buildDeadlineKey(
            ContractDeadlineKind.TARIFF_PERIOD_END,
            1L,
            LocalDate.of(2026, 6, 30),
        )

        val pruned = ReminderScheduleCalculator.pruneExpiredDeadlineKeys(
            keys = setOf(expiredKey, activeKey),
            cutoffDate = LocalDate.of(2026, 5, 1),
        )
        assertEquals(setOf(activeKey), pruned)
    }

    @Test
    fun `contract with 2 tariff periods within same billing cycle emits strictly 1 billing cycle event`() {
        val contractWithPriceChange = ContractWithPeriods(
            contract = Contract(
                id = 41L,
                supplyPointId = 10L,
                providerName = "EWR",
                tariffName = "RWZ Wohnquartier",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                isActive = true,
                createdAtEpochMillis = 100L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 411L,
                    contractId = 41L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = LocalDate.of(2026, 6, 30),
                ),
                TariffPeriod(
                    id = 412L,
                    contractId = 41L,
                    validFrom = LocalDate.of(2026, 7, 1),
                    validUntil = null,
                ),
            ),
        )

        val due = ReminderScheduleCalculator.findDueContractDeadlines(
            contracts = listOf(contractWithPriceChange),
            asOfDate = LocalDate.of(2026, 12, 14),
            leadDays = 30,
            activeSupplyPointIds = setOf(10L),
        )

        assertEquals(1, due.size)
        assertEquals(ContractDeadlineKind.BILLING_CYCLE_END, due.single().kind)
        assertEquals(LocalDate.of(2026, 12, 31), due.single().dueDate)
        assertEquals(17L, due.single().daysRemaining)

        // Cooldown: once marked notified, the same cycle end must not fire again on subsequent days.
        val nextDayDue = ReminderScheduleCalculator.findDueContractDeadlines(
            contracts = listOf(contractWithPriceChange),
            asOfDate = LocalDate.of(2026, 12, 15),
            leadDays = 30,
            alreadyNotifiedKeys = setOf(due.single().eventKey),
            activeSupplyPointIds = setOf(10L),
        )
        assertTrue(nextDayDue.isEmpty())
    }

    @Test
    fun `archived meter contract, expired contract, and inactive contract with identical name emit 0 events`() {
        val archivedMeterContract = ContractWithPeriods(
            contract = Contract(
                id = 51L,
                supplyPointId = 99L, // archived meter -> not in activeSupplyPointIds
                providerName = "EWR",
                tariffName = "RWZ Wohnquartier",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                isActive = true,
                createdAtEpochMillis = 10L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 511L,
                    contractId = 51L,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = null,
                ),
            ),
        )

        val expiredButFlaggedActive = ContractWithPeriods(
            contract = Contract(
                id = 52L,
                supplyPointId = 10L, // active supply point, but all tariff periods ended last year
                providerName = "EWR",
                tariffName = "RWZ Wohnquartier",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                isActive = true,
                createdAtEpochMillis = 20L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 521L,
                    contractId = 52L,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = LocalDate.of(2025, 12, 31),
                ),
            ),
        )

        val inactiveSameName = ContractWithPeriods(
            contract = Contract(
                id = 53L,
                supplyPointId = 10L,
                providerName = "EWR",
                tariffName = "RWZ Wohnquartier",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                isActive = false,
                createdAtEpochMillis = 30L,
            ),
            tariffPeriods = emptyList(),
        )

        val due = ReminderScheduleCalculator.findDueContractDeadlines(
            contracts = listOf(archivedMeterContract, expiredButFlaggedActive, inactiveSameName),
            asOfDate = LocalDate.of(2026, 12, 14),
            leadDays = 30,
            activeSupplyPointIds = setOf(10L),
        )
        assertTrue("Expected 0 events for archived/expired/inactive contracts, got $due", due.isEmpty())
    }

    @Test
    fun `two distinct active contracts sharing cycle end emit 2 events with distinct notification IDs and deduplicate same-supply-point duplicate`() {
        val basisstrom = ContractWithPeriods(
            contract = Contract(
                id = 61L,
                supplyPointId = 1L,
                providerName = "EWR",
                tariffName = "Basisstrom",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                isActive = true,
                createdAtEpochMillis = 100L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 611L,
                    contractId = 61L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = null,
                ),
            ),
        )

        val rwzCurrent = ContractWithPeriods(
            contract = Contract(
                id = 62L,
                supplyPointId = 2L,
                providerName = "EWR",
                tariffName = "RWZ Wohnquartier",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                isActive = true,
                createdAtEpochMillis = 200L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 621L,
                    contractId = 62L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = null,
                ),
            ),
        )

        // Duplicate or future successor on the same supplyPointId (2L) must NOT cause a 3rd notification.
        val rwzDuplicateOrFuture = ContractWithPeriods(
            contract = Contract(
                id = 63L,
                supplyPointId = 2L,
                providerName = "EWR",
                tariffName = "RWZ Wohnquartier",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                isActive = true,
                createdAtEpochMillis = 150L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 631L,
                    contractId = 63L,
                    validFrom = LocalDate.of(2027, 1, 1),
                    validUntil = null,
                ),
            ),
        )

        // Archived meter's leftover active contract with same name must ALSO be excluded.
        val rwzArchivedMeter = ContractWithPeriods(
            contract = Contract(
                id = 64L,
                supplyPointId = 99L,
                providerName = "EWR",
                tariffName = "RWZ Wohnquartier",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                isActive = true,
                createdAtEpochMillis = 50L,
            ),
            tariffPeriods = emptyList(),
        )

        val due = ReminderScheduleCalculator.findDueContractDeadlines(
            contracts = listOf(basisstrom, rwzCurrent, rwzDuplicateOrFuture, rwzArchivedMeter),
            asOfDate = LocalDate.of(2026, 12, 14),
            leadDays = 30,
            activeSupplyPointIds = setOf(1L, 2L),
        )

        assertEquals(2, due.size)
        assertEquals(setOf(61L, 62L), due.map { it.contractId }.toSet())
        assertEquals(2, due.map { it.eventKey }.toSet().size)

        val notifIds = due.map { ReminderScheduleCalculator.notificationIdFor(it.contractId, it.kind) }.toSet()
        assertEquals("Distinct active contracts must receive distinct notification IDs", 2, notifIds.size)
        assertTrue(notifIds.all { it >= ReminderScheduleCalculator.NOTIFICATION_ID_CONTRACT_BASE })
    }
}
