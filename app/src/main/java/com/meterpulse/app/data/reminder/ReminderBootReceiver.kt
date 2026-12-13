package com.meterpulse.app.data.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.meterpulse.app.data.backup.AutoBackupWorkScheduler
import com.meterpulse.app.data.widget.GlanceWidgetRefresher
import com.meterpulse.app.domain.repository.AutoBackupRepository
import com.meterpulse.app.domain.repository.ReminderRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@AndroidEntryPoint
class ReminderBootReceiver : BroadcastReceiver() {

    @Inject
    lateinit var reminderRepository: ReminderRepository

    @Inject
    lateinit var autoBackupRepository: AutoBackupRepository

    @Inject
    lateinit var workScheduler: ReminderWorkScheduler

    @Inject
    lateinit var autoBackupWorkScheduler: AutoBackupWorkScheduler

    @Inject
    lateinit var glanceWidgetRefresher: GlanceWidgetRefresher

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val reminderConfig = reminderRepository.getConfig()
                val autoBackupConfig = autoBackupRepository.getConfig()
                workScheduler.syncAll(
                    config = reminderConfig,
                    backupReminderEnabled = autoBackupConfig.reminderEnabled,
                )
                autoBackupWorkScheduler.syncSchedule(autoBackupConfig)
                glanceWidgetRefresher.refreshPlacedWidgetsNow()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
