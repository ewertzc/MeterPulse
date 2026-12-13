package com.meterpulse.app.data.reminder

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.meterpulse.app.domain.reminder.ReminderConfig
import com.meterpulse.app.domain.reminder.ReminderScheduleCalculator
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReminderWorkScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

    fun syncAll(
        config: ReminderConfig,
        backupReminderEnabled: Boolean = false,
        now: LocalDateTime = LocalDateTime.now(),
    ) {
        syncReadingReminder(config = config, now = now, afterCompletedRun = false)
        syncDailyMaintenanceCheck(
            contractReminderEnabled = config.contractReminderEnabled,
            backupReminderEnabled = backupReminderEnabled,
            now = now,
            afterCompletedRun = false,
        )
    }

    fun syncReadingReminder(
        config: ReminderConfig,
        now: LocalDateTime = LocalDateTime.now(),
        afterCompletedRun: Boolean = false,
    ) {
        val workManager = WorkManager.getInstance(context)
        if (!config.readingReminderEnabled) {
            workManager.cancelUniqueWork(WORK_READING_REMINDER)
            workManager.cancelUniqueWork(WORK_READING_REMINDER_SNOOZE)
            return
        }

        val target = if (afterCompletedRun) {
            ReminderScheduleCalculator.nextReadingTriggerAfterRun(completedAt = now, config = config)
        } else {
            ReminderScheduleCalculator.nextReadingTriggerDateTime(now = now, config = config)
        }
        val delayMillis = ReminderScheduleCalculator.delayMillisBetween(now = now, target = target)
            .coerceAtLeast(MIN_SCHEDULE_DELAY_MS)

        val request = OneTimeWorkRequestBuilder<ReadingReminderWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ReadingReminderWorker.KEY_IS_SNOOZE to false))
            .build()

        workManager.enqueueUniqueWork(
            WORK_READING_REMINDER,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /**
     * Schedules a one-shot +24 h snooze job under a separate unique work name so it never
     * overwrites the regular monthly schedule.
     */
    fun scheduleReadingSnooze(
        now: LocalDateTime = LocalDateTime.now(),
        hours: Long = ReminderScheduleCalculator.DEFAULT_SNOOZE_HOURS,
    ) {
        val target = ReminderScheduleCalculator.snoozeTriggerDateTime(now = now, hours = hours)
        val delayMillis = ReminderScheduleCalculator.delayMillisBetween(now = now, target = target)
            .coerceAtLeast(MIN_SCHEDULE_DELAY_MS)

        val request = OneTimeWorkRequestBuilder<ReadingReminderWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ReadingReminderWorker.KEY_IS_SNOOZE to true))
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_READING_REMINDER_SNOOZE,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /**
     * Mutually manages the shared daily maintenance worker ([ContractReminderWorker]) for both
     * contract deadlines and 30-day/error backup reminders. Only cancels the worker when BOTH
     * toggles are disabled.
     */
    fun syncDailyMaintenanceCheck(
        contractReminderEnabled: Boolean,
        backupReminderEnabled: Boolean,
        now: LocalDateTime = LocalDateTime.now(),
        afterCompletedRun: Boolean = false,
    ) {
        val workManager = WorkManager.getInstance(context)
        if (!contractReminderEnabled && !backupReminderEnabled) {
            workManager.cancelUniqueWork(WORK_CONTRACT_REMINDER)
            return
        }

        val target = if (afterCompletedRun) {
            ReminderScheduleCalculator.nextDailyContractCheckAfterRun(completedAt = now)
        } else {
            ReminderScheduleCalculator.nextDailyContractCheckDateTime(now = now)
        }
        val delayMillis = ReminderScheduleCalculator.delayMillisBetween(now = now, target = target)
            .coerceAtLeast(MIN_SCHEDULE_DELAY_MS)

        val request = OneTimeWorkRequestBuilder<ContractReminderWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .build()

        workManager.enqueueUniqueWork(
            WORK_CONTRACT_REMINDER,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    companion object {
        const val WORK_READING_REMINDER = "meterpulse_reading_reminder"
        const val WORK_READING_REMINDER_SNOOZE = "meterpulse_reading_reminder_snooze"
        const val WORK_CONTRACT_REMINDER = "meterpulse_contract_reminder"
        private const val MIN_SCHEDULE_DELAY_MS = 1_000L
    }
}
