package com.meterpulse.app.domain.reminder

import java.time.LocalDate

/**
 * Configures the monthly target day for reading reminders:
 * either a fixed calendar day (`1..28`) or explicitly the last day of each month
 * (28/29 Feb, 30 Apr/Jun/Sep/Nov, 31 Jan/Mar/May/Jul/Aug/Oct/Dec).
 */
sealed interface ReminderDaySpec {
    data class FixedDay(val day: Int) : ReminderDaySpec {
        init {
            require(day in MIN_FIXED_DAY..MAX_FIXED_DAY) {
                "Fixed reminder day must be in $MIN_FIXED_DAY..$MAX_FIXED_DAY, got $day."
            }
        }
    }

    data object LastDayOfMonth : ReminderDaySpec

    companion object {
        const val MIN_FIXED_DAY = 1
        const val MAX_FIXED_DAY = 28
    }
}

/**
 * User-configurable offline reminder settings stored in Jetpack DataStore.
 */
data class ReminderConfig(
    val readingReminderEnabled: Boolean = false,
    val readingDaySpec: ReminderDaySpec = ReminderDaySpec.LastDayOfMonth,
    val readingHour: Int = DEFAULT_READING_HOUR,
    val readingMinute: Int = DEFAULT_READING_MINUTE,
    val contractReminderEnabled: Boolean = false,
    val contractLeadDays: Int = DEFAULT_CONTRACT_LEAD_DAYS,
    val smartSkipEnabled: Boolean = true,
) {
    init {
        require(readingHour in 0..23) { "readingHour must be in 0..23, got $readingHour." }
        require(readingMinute in 0..59) { "readingMinute must be in 0..59, got $readingMinute." }
        require(contractLeadDays in ALLOWED_CONTRACT_LEAD_DAYS) {
            "contractLeadDays must be one of $ALLOWED_CONTRACT_LEAD_DAYS, got $contractLeadDays."
        }
    }

    companion object {
        const val DEFAULT_READING_HOUR = 18
        const val DEFAULT_READING_MINUTE = 0
        const val DEFAULT_CONTRACT_LEAD_DAYS = 30
        val ALLOWED_CONTRACT_LEAD_DAYS: List<Int> = listOf(14, 30, 60, 90)
    }
}

enum class SmartSkipReason {
    NO_ACTIVE_METERS,
    SMART_SKIP_DISABLED,
    YEAR_END_BYPASS,
    ALL_METERS_CURRENT,
    READINGS_NEEDED,
}

data class SmartSkipDecision(
    val shouldNotify: Boolean,
    val activeMeterCount: Int,
    val missingMeterNames: List<String>,
    val reason: SmartSkipReason,
)

enum class ContractDeadlineKind {
    TARIFF_PERIOD_END,
    BILLING_CYCLE_END,
}

/**
 * Upcoming contract or billing-cycle deadline eligible for a reminder notification.
 */
data class ContractDeadlineEvent(
    val eventKey: String,
    val kind: ContractDeadlineKind,
    val contractId: Long,
    val providerName: String,
    val tariffName: String,
    val dueDate: LocalDate,
    val daysRemaining: Long,
)
