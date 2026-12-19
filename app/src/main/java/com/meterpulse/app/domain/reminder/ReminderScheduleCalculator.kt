package com.meterpulse.app.domain.reminder

import com.meterpulse.app.domain.math.BillingCycleResolver
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Pure-Kotlin, deterministic scheduling, smart-skip, and contract deadline engine for MeterPulse
 * reminders. Accepts explicit [LocalDate] / [LocalDateTime] inputs so every calendar edge case
 * (leap years, month-end transitions, WorkManager jitter, smart-skip windows) is unit-testable.
 */
object ReminderScheduleCalculator {

    const val DEFAULT_RECENT_READING_WINDOW_DAYS = 3L
    const val DEFAULT_SNOOZE_HOURS = 24L
    const val DEFAULT_CONTRACT_CHECK_HOUR = 9
    const val DEFAULT_CONTRACT_CHECK_MINUTE = 0
    const val NOTIFICATION_ID_CONTRACT_BASE = 2000
    private const val NOTIFICATION_ID_CONTRACT_SLOTS = 100_000L

    /**
     * Resolves the calendar date in [yearMonth] for [daySpec].
     * - [ReminderDaySpec.FixedDay] returns that day (`1..28`).
     * - [ReminderDaySpec.LastDayOfMonth] returns the exact last day (28/29 Feb, 30, or 31).
     */
    fun resolveTargetDateForMonth(
        yearMonth: YearMonth,
        daySpec: ReminderDaySpec,
    ): LocalDate = when (daySpec) {
        is ReminderDaySpec.FixedDay -> yearMonth.atDay(daySpec.day)
        ReminderDaySpec.LastDayOfMonth -> yearMonth.atEndOfMonth()
    }

    /**
     * Computes the next monthly reading reminder timestamp strictly after [now].
     * When [earliestDate] is provided, any candidate date before [earliestDate] is skipped.
     */
    fun nextReadingTriggerDateTime(
        now: LocalDateTime,
        config: ReminderConfig,
        earliestDate: LocalDate? = null,
    ): LocalDateTime {
        val anchorDate = if (earliestDate != null && earliestDate.isAfter(now.toLocalDate())) {
            earliestDate
        } else {
            now.toLocalDate()
        }

        var cursorMonth = YearMonth.from(anchorDate)
        repeat(24) {
            val candidateDate = resolveTargetDateForMonth(cursorMonth, config.readingDaySpec)
            val candidateDateTime = candidateDate.atTime(config.readingHour, config.readingMinute)
            val meetsEarliest = earliestDate == null || !candidateDate.isBefore(earliestDate)
            if (meetsEarliest && candidateDateTime.isAfter(now)) {
                return candidateDateTime
            }
            cursorMonth = cursorMonth.plusMonths(1)
        }

        // Fallback unreachable for valid configs, kept for totality.
        return resolveTargetDateForMonth(YearMonth.from(now).plusMonths(1), config.readingDaySpec)
            .atTime(config.readingHour, config.readingMinute)
    }

    /**
     * Computes the next regular monthly reminder after a completed run at [completedAt].
     *
     * Always enforces `earliestDate = completedAt.toLocalDate().plusDays(1)` so clock or
     * WorkManager jitter (e.g., worker executing a few seconds before the configured wall time)
     * can NEVER reschedule a duplicate run on the same day.
     */
    fun nextReadingTriggerAfterRun(
        completedAt: LocalDateTime,
        config: ReminderConfig,
    ): LocalDateTime = nextReadingTriggerDateTime(
        now = completedAt,
        config = config,
        earliestDate = completedAt.toLocalDate().plusDays(1),
    )

    /**
     * Computes the +24 h snooze trigger timestamp.
     */
    fun snoozeTriggerDateTime(
        now: LocalDateTime,
        hours: Long = DEFAULT_SNOOZE_HOURS,
    ): LocalDateTime {
        require(hours > 0L) { "Snooze hours must be positive, got $hours." }
        return now.plusHours(hours)
    }

    /**
     * Computes the next daily contract/billing-cycle check timestamp strictly after [now].
     */
    fun nextDailyContractCheckDateTime(
        now: LocalDateTime,
        hour: Int = DEFAULT_CONTRACT_CHECK_HOUR,
        minute: Int = DEFAULT_CONTRACT_CHECK_MINUTE,
    ): LocalDateTime {
        val todayCandidate = now.toLocalDate().atTime(hour, minute)
        return if (todayCandidate.isAfter(now)) {
            todayCandidate
        } else {
            now.toLocalDate().plusDays(1).atTime(hour, minute)
        }
    }

    /**
     * Computes the next daily contract check strictly on the following calendar day after a run,
     * preventing same-day duplicate executions caused by early WorkManager jitter.
     */
    fun nextDailyContractCheckAfterRun(
        completedAt: LocalDateTime,
        hour: Int = DEFAULT_CONTRACT_CHECK_HOUR,
        minute: Int = DEFAULT_CONTRACT_CHECK_MINUTE,
    ): LocalDateTime = completedAt.toLocalDate().plusDays(1).atTime(hour, minute)

    /**
     * Computes a non-negative delay in milliseconds between [now] and [target].
     */
    fun delayMillisBetween(
        now: LocalDateTime,
        target: LocalDateTime,
    ): Long = Duration.between(now, target).toMillis().coerceAtLeast(0L)

    /**
     * Evaluates whether a monthly reading reminder should fire or be silently skipped (Smart Skip).
     *
     * A meter is considered up-to-date when at least one of its registers has a reading either:
     * - in the same calendar month (`YearMonth`) as [asOfDate], OR
     * - within the last [recentWindowDays] days (`[asOfDate - recentWindowDays, asOfDate]`),
     *   which cleanly suppresses reminders right across month boundaries (e.g. read Jan 30 -> Feb 1).
     */
    fun evaluateSmartSkip(
        activeMeters: List<MeterWithRegisters>,
        readings: List<Reading>,
        asOfDate: LocalDate,
        recentWindowDays: Long = DEFAULT_RECENT_READING_WINDOW_DAYS,
    ): SmartSkipDecision {
        val enabledMeters = activeMeters.filter { it.meter.isActive }
        if (enabledMeters.isEmpty()) {
            return SmartSkipDecision(
                shouldNotify = false,
                activeMeterCount = 0,
                missingMeterNames = emptyList(),
                reason = SmartSkipReason.NO_ACTIVE_METERS,
            )
        }

        val currentMonth = YearMonth.from(asOfDate)
        val recentCutoff = asOfDate.minusDays(recentWindowDays.coerceAtLeast(0L))
        val readingsByRegisterId = readings.groupBy { it.registerId }

        val missingNames = enabledMeters
            .filter { mwr ->
                val meterReadings = mwr.registers.flatMap { reg ->
                    readingsByRegisterId[reg.id].orEmpty()
                }
                val hasCurrentReading = meterReadings.any { reading ->
                    val date = reading.readingDate
                    val inCurrentMonth = YearMonth.from(date) == currentMonth && !date.isAfter(asOfDate)
                    val inRecentWindow = !date.isBefore(recentCutoff) && !date.isAfter(asOfDate)
                    inCurrentMonth || inRecentWindow
                }
                !hasCurrentReading
            }
            .map { it.meter.name }

        return if (missingNames.isEmpty()) {
            SmartSkipDecision(
                shouldNotify = false,
                activeMeterCount = enabledMeters.size,
                missingMeterNames = emptyList(),
                reason = SmartSkipReason.ALL_METERS_CURRENT,
            )
        } else {
            SmartSkipDecision(
                shouldNotify = true,
                activeMeterCount = enabledMeters.size,
                missingMeterNames = missingNames,
                reason = SmartSkipReason.READINGS_NEEDED,
            )
        }
    }

    /**
     * Discovers upcoming contract tariff-period end dates and billing-cycle closing dates within
     * `0..leadDays` from [asOfDate], excluding:
     * - inactive contracts (`!contract.isActive`),
     * - contracts whose `supplyPointId` has no active meter when [activeSupplyPointIds] is provided,
     * - expired contracts whose tariff periods have all ended strictly before [asOfDate],
     * - future contracts that have not started before the current billing cycle end,
     * - duplicate `(contractId, kind, dueDate)` keys or duplicate `BILLING_CYCLE_END` notifications
     *   for the same `(supplyPointId, dueDate)`,
     * - any deadline already recorded in [alreadyNotifiedKeys] (ensuring at most one reminder per
     *   contract deadline within the lead window).
     */
    fun findDueContractDeadlines(
        contracts: List<ContractWithPeriods>,
        asOfDate: LocalDate,
        leadDays: Int,
        alreadyNotifiedKeys: Set<String> = emptySet(),
        activeSupplyPointIds: Set<Long>? = null,
    ): List<ContractDeadlineEvent> {
        val safeLeadDays = leadDays.coerceAtLeast(0).toLong()
        val results = mutableListOf<ContractDeadlineEvent>()
        val seenKeys = LinkedHashSet<String>(alreadyNotifiedKeys)

        val eligibleContracts = contracts
            .distinctBy { it.contract.id }
            .filter { cwp ->
                val contract = cwp.contract
                if (!contract.isActive) return@filter false
                if (activeSupplyPointIds != null && contract.supplyPointId !in activeSupplyPointIds) {
                    return@filter false
                }
                val hasCurrentOrFuturePeriod = cwp.tariffPeriods.isEmpty() ||
                    cwp.tariffPeriods.any { period ->
                        period.validUntil == null || !period.validUntil.isBefore(asOfDate)
                    }
                hasCurrentOrFuturePeriod
            }

        data class BillingCycleCandidate(
            val cwp: ContractWithPeriods,
            val cycleEnd: LocalDate,
            val daysRemaining: Long,
        )

        val billingCandidates = mutableListOf<BillingCycleCandidate>()

        for (cwp in eligibleContracts) {
            val contract = cwp.contract

            // 1) Bounded tariff period ending soon without a follow-up period covering the next day.
            val sortedPeriods = cwp.tariffPeriods.sortedBy { it.validFrom }
            for (period in sortedPeriods) {
                val endDate = period.validUntil ?: continue
                val daysRemaining = ChronoUnit.DAYS.between(asOfDate, endDate)
                if (daysRemaining !in 0L..safeLeadDays) continue

                val hasFollowUpPeriod = sortedPeriods.any { next ->
                    next.id != period.id &&
                        !next.validFrom.isAfter(endDate.plusDays(1)) &&
                        (next.validUntil == null || next.validUntil.isAfter(endDate))
                }
                if (hasFollowUpPeriod) continue

                val eventKey = buildDeadlineKey(
                    kind = ContractDeadlineKind.TARIFF_PERIOD_END,
                    contractId = contract.id,
                    dueDate = endDate,
                )
                if (seenKeys.add(eventKey)) {
                    results.add(
                        ContractDeadlineEvent(
                            eventKey = eventKey,
                            kind = ContractDeadlineKind.TARIFF_PERIOD_END,
                            contractId = contract.id,
                            providerName = contract.providerName,
                            tariffName = contract.tariffName,
                            dueDate = endDate,
                            daysRemaining = daysRemaining,
                        ),
                    )
                }
            }

            // 2) Upcoming billing cycle end date ("Abrechnungsstichtag").
            val billingCycle = BillingCycleResolver.resolveBillingCycle(
                anchorMonth = contract.billingCycleStartMonth,
                anchorDay = contract.billingCycleStartDay,
                asOfDate = asOfDate,
            )
            val cycleEnd = billingCycle.endInclusive
            val daysUntilCycleEnd = ChronoUnit.DAYS.between(asOfDate, cycleEnd)
            val coversCurrentCycle = cwp.tariffPeriods.isEmpty() ||
                cwp.tariffPeriods.any { !it.validFrom.isAfter(cycleEnd) }
            if (daysUntilCycleEnd in 0L..safeLeadDays && coversCurrentCycle) {
                billingCandidates.add(
                    BillingCycleCandidate(
                        cwp = cwp,
                        cycleEnd = cycleEnd,
                        daysRemaining = daysUntilCycleEnd,
                    ),
                )
            }
        }

        // At most one BILLING_CYCLE_END event per (supplyPointId, cycleEnd): pick the canonical
        // current contract (covering asOfDate first, then newest createdAtEpochMillis / id).
        val canonicalBillingBySupplyPoint = billingCandidates
            .groupBy { it.cwp.contract.supplyPointId to it.cycleEnd }
            .values
            .map { group ->
                group.maxWith(
                    compareBy<BillingCycleCandidate>(
                        { cand -> cand.cwp.tariffPeriods.any { it.covers(asOfDate) } },
                        { it.cwp.contract.createdAtEpochMillis },
                        { it.cwp.contract.id },
                    ),
                )
            }

        for (candidate in canonicalBillingBySupplyPoint) {
            val contract = candidate.cwp.contract
            val eventKey = buildDeadlineKey(
                kind = ContractDeadlineKind.BILLING_CYCLE_END,
                contractId = contract.id,
                dueDate = candidate.cycleEnd,
            )
            if (seenKeys.add(eventKey)) {
                results.add(
                    ContractDeadlineEvent(
                        eventKey = eventKey,
                        kind = ContractDeadlineKind.BILLING_CYCLE_END,
                        contractId = contract.id,
                        providerName = contract.providerName,
                        tariffName = contract.tariffName,
                        dueDate = candidate.cycleEnd,
                        daysRemaining = candidate.daysRemaining,
                    ),
                )
            }
        }

        return results.sortedWith(
            compareBy<ContractDeadlineEvent>({ it.daysRemaining }, { it.kind.ordinal }, { it.contractId }),
        )
    }

    /**
     * Builds a deterministic deduplication key encoding kind, contractId, and ISO due date.
     */
    fun buildDeadlineKey(
        kind: ContractDeadlineKind,
        contractId: Long,
        dueDate: LocalDate,
    ): String = "${kind.name}:$contractId:$dueDate"

    /**
     * Deterministic, collision-free notification ID per `(contractId, kind)` so distinct active
     * contracts never overwrite each other and repeated dispatches for the same contract + kind
     * update in place instead of stacking duplicate notifications.
     */
    fun notificationIdFor(
        contractId: Long,
        kind: ContractDeadlineKind,
    ): Int {
        val slot = ((contractId and 0x7FFF_FFFFL) % NOTIFICATION_ID_CONTRACT_SLOTS).toInt()
        val stride = ContractDeadlineKind.entries.size.coerceAtLeast(2)
        return NOTIFICATION_ID_CONTRACT_BASE + (slot * stride) + kind.ordinal
    }

    /**
     * Prunes deduplication keys whose due date is older than [cutoffDate] so DataStore stays bounded.
     */
    fun pruneExpiredDeadlineKeys(
        keys: Set<String>,
        cutoffDate: LocalDate,
    ): Set<String> = keys.filterTo(LinkedHashSet()) { key ->
        val rawDate = key.substringAfterLast(':', missingDelimiterValue = "")
        val parsed = runCatching { LocalDate.parse(rawDate) }.getOrNull()
        parsed == null || !parsed.isBefore(cutoffDate)
    }
}
