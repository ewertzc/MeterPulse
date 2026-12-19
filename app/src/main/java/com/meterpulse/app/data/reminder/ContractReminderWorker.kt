package com.meterpulse.app.data.reminder

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.meterpulse.app.domain.backup.AutoBackupPolicy
import com.meterpulse.app.domain.reminder.ReminderScheduleCalculator
import com.meterpulse.app.domain.repository.AutoBackupRepository
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReminderRepository
import com.meterpulse.app.domain.time.TimeProvider
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.LocalDateTime
import kotlinx.coroutines.flow.first

@HiltWorker
class ContractReminderWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val reminderRepository: ReminderRepository,
    private val autoBackupRepository: AutoBackupRepository,
    private val contractRepository: ContractRepository,
    private val meterRepository: MeterRepository,
    private val notificationManager: ReminderNotificationManager,
    private val workScheduler: ReminderWorkScheduler,
    private val timeProvider: TimeProvider,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val reminderConfig = reminderRepository.getConfig()
        val autoBackupConfig = autoBackupRepository.getConfig()

        if (!reminderConfig.contractReminderEnabled && !autoBackupConfig.reminderEnabled) {
            return Result.success()
        }

        val today = timeProvider.today()
        val nowEpochMillis = timeProvider.nowEpochMillis()

        if (reminderConfig.contractReminderEnabled) {
            val activeSupplyPointIds = meterRepository.observeActiveMetersWithRegisters()
                .first()
                .filter { !it.meter.meterType.isBalconySolar }
                .map { it.meter.supplyPointId }
                .toSet()
            val contracts = contractRepository.observeAllContractsWithPeriods().first()
            val alreadyNotified = reminderRepository.getNotifiedDeadlineKeys()
            val dueEvents = ReminderScheduleCalculator.findDueContractDeadlines(
                contracts = contracts,
                asOfDate = today,
                leadDays = reminderConfig.contractLeadDays,
                alreadyNotifiedKeys = alreadyNotified,
                activeSupplyPointIds = activeSupplyPointIds,
            )

            val postedKeys = mutableSetOf<String>()
            for (event in dueEvents) {
                if (notificationManager.showContractDeadlineReminder(event)) {
                    postedKeys.add(event.eventKey)
                }
            }
            if (postedKeys.isNotEmpty()) {
                reminderRepository.markDeadlinesNotified(eventKeys = postedKeys, asOfDate = today)
            }
        }

        if (autoBackupConfig.reminderEnabled) {
            val backupDecision = AutoBackupPolicy.evaluateBackupReminder(
                config = autoBackupConfig,
                nowEpochMillis = nowEpochMillis,
            )
            if (backupDecision.shouldNotify && notificationManager.showBackupReminder(backupDecision)) {
                autoBackupRepository.recordBackupReminderPosted(nowEpochMillis)
            }
        }

        workScheduler.syncDailyMaintenanceCheck(
            contractReminderEnabled = reminderConfig.contractReminderEnabled,
            backupReminderEnabled = autoBackupConfig.reminderEnabled,
            now = LocalDateTime.now(),
            afterCompletedRun = true,
        )

        return Result.success()
    }
}
