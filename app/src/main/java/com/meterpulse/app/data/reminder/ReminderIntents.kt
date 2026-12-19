package com.meterpulse.app.data.reminder

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.meterpulse.app.MainActivity

enum class ReminderLaunchAction {
    OPEN_OVERVIEW,
    OPEN_QUICK_READING,
    OPEN_SCANNER,
    OPEN_METER_ROUND,
    OPEN_CREATE_METER,
    OPEN_CONTRACTS,
    OPEN_SETTINGS,
}

object ReminderIntents {
    const val EXTRA_LAUNCH_ACTION = "com.meterpulse.app.extra.REMINDER_LAUNCH_ACTION"
    const val ACTION_SNOOZE_READING_REMINDER = "com.meterpulse.app.action.SNOOZE_READING_REMINDER"

    fun createLaunchIntent(
        context: Context,
        action: ReminderLaunchAction,
    ): Intent = Intent(context, MainActivity::class.java).apply {
        this.action = "com.meterpulse.app.action.LAUNCH_${action.name}"
        this.data = Uri.parse("meterpulse://launch/${action.name.lowercase()}")
        putExtra(EXTRA_LAUNCH_ACTION, action.name)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP
    }

    fun parseLaunchAction(intent: Intent?): ReminderLaunchAction? {
        val raw = intent?.getStringExtra(EXTRA_LAUNCH_ACTION) ?: return null
        return ReminderLaunchAction.entries.firstOrNull { it.name == raw }
    }

    fun clearLaunchAction(intent: Intent?) {
        intent?.removeExtra(EXTRA_LAUNCH_ACTION)
    }
}
