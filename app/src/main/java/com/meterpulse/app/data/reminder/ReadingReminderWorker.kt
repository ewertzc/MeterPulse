package com.meterpulse.app.data.reminder

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.meterpulse.app.domain.reminder.ReminderScheduleCalculator
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.repository.ReminderRepository
import com.meterpulse.app.domain.time.TimeProvider
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first

@HiltWorker
class ReadingReminderWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val reminderRepository: ReminderRepository,
    private val meterRepository: MeterRepository,
    private val readingRepository: ReadingRepository,
    private val notificationManager: ReminderNotificationManager,
    private val workScheduler: ReminderWorkScheduler,
    private val timeProvider: TimeProvider,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val isSnooze = inputData.getBoolean(KEY_IS_SNOOZE, false)
        val config = reminderRepository.getConfig()

        if (!isSnooze && !config.readingReminderEnabled) {
            return Result.success()
        }

        val meters = meterRepository.observeAllMetersWithRegisters().first()
        val readings = readingRepository.observeAllReadings().first()
        val decision = ReminderScheduleCalculator.evaluateSmartSkip(
            activeMeters = meters,
            readings = readings,
            asOfDate = timeProvider.today(),
            smartSkipEnabled = config.smartSkipEnabled,
        )

        if (decision.shouldNotify) {
            notificationManager.showReadingReminder(decision.missingMeterNames)
        }

        // Only regular monthly runs reschedule the next monthly occurrence strictly past today;
        // snooze runs never schedule another snooze and never overwrite the regular monthly job.
        if (!isSnooze && config.readingReminderEnabled) {
            workScheduler.syncReadingReminder(
                config = config,
                now = LocalDateTime.now(),
                afterCompletedRun = true,
            )
        }

        return Result.success()
    }

    companion object {
        const val KEY_IS_SNOOZE = "is_snooze"
    }
}
