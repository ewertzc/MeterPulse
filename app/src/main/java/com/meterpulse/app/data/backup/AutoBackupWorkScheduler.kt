package com.meterpulse.app.data.backup

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.meterpulse.app.domain.backup.AutoBackupConfig
import com.meterpulse.app.domain.backup.AutoBackupMode
import com.meterpulse.app.domain.repository.AutoBackupRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AutoBackupWorkScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val autoBackupRepository: AutoBackupRepository,
) {

    fun syncSchedule(config: AutoBackupConfig) {
        val workManager = WorkManager.getInstance(context)
        if (!config.hasFolderConfigured || config.mode == AutoBackupMode.OFF) {
            cancelAll()
            return
        }

        when (config.mode) {
            AutoBackupMode.WEEKLY -> {
                workManager.cancelUniqueWork(WORK_AUTO_BACKUP_DEBOUNCED)
                val weeklyRequest = PeriodicWorkRequestBuilder<AutoBackupWorker>(
                    repeatInterval = 7L,
                    repeatIntervalTimeUnit = TimeUnit.DAYS,
                ).build()
                workManager.enqueueUniquePeriodicWork(
                    WORK_AUTO_BACKUP_WEEKLY,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    weeklyRequest,
                )
            }
            AutoBackupMode.ON_NEW_READING -> {
                workManager.cancelUniqueWork(WORK_AUTO_BACKUP_WEEKLY)
            }
            AutoBackupMode.OFF -> cancelAll()
        }
    }

    /**
     * Enqueues a debounced one-shot auto-backup when the user selected [AutoBackupMode.ON_NEW_READING]
     * and has a valid SAF target folder configured. Rapid consecutive reading entries collapse cleanly
     * into a single JSON backup file.
     */
    suspend fun scheduleDebouncedAfterReadingIfEnabled() {
        val config = autoBackupRepository.getConfig()
        if (!config.hasFolderConfigured || config.mode != AutoBackupMode.ON_NEW_READING) {
            return
        }
        val request = OneTimeWorkRequestBuilder<AutoBackupWorker>()
            .setInitialDelay(DEBOUNCE_DELAY_SECONDS, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_AUTO_BACKUP_DEBOUNCED,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancelAll() {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(WORK_AUTO_BACKUP_DEBOUNCED)
        workManager.cancelUniqueWork(WORK_AUTO_BACKUP_WEEKLY)
    }

    companion object {
        const val WORK_AUTO_BACKUP_DEBOUNCED = "meterpulse_auto_backup_debounced"
        const val WORK_AUTO_BACKUP_WEEKLY = "meterpulse_auto_backup_weekly"
        private const val DEBOUNCE_DELAY_SECONDS = 60L
    }
}
