package com.meterpulse.app.data.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@AndroidEntryPoint
class ReminderSnoozeReceiver : BroadcastReceiver() {

    @Inject
    lateinit var notificationManager: ReminderNotificationManager

    @Inject
    lateinit var workScheduler: ReminderWorkScheduler

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderIntents.ACTION_SNOOZE_READING_REMINDER) return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                notificationManager.cancelReadingReminder()
                workScheduler.scheduleReadingSnooze()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
