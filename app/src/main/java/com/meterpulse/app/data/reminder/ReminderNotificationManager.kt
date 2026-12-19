package com.meterpulse.app.data.reminder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.meterpulse.app.MainActivity
import com.meterpulse.app.R
import com.meterpulse.app.domain.backup.BackupReminderDecision
import com.meterpulse.app.domain.backup.BackupReminderReason
import com.meterpulse.app.domain.reminder.ContractDeadlineEvent
import com.meterpulse.app.domain.reminder.ContractDeadlineKind
import com.meterpulse.app.domain.reminder.ReminderScheduleCalculator
import com.meterpulse.app.ui.common.GermanNumberFormat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReminderNotificationManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

    fun ensureChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val readingChannel = NotificationChannel(
            CHANNEL_READING_REMINDERS,
            context.getString(R.string.reminder_channel_reading_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.reminder_channel_reading_desc)
        }

        val contractChannel = NotificationChannel(
            CHANNEL_CONTRACT_REMINDERS,
            context.getString(R.string.reminder_channel_contract_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.reminder_channel_contract_desc)
        }

        val backupChannel = NotificationChannel(
            CHANNEL_BACKUP_REMINDERS,
            context.getString(R.string.reminder_channel_backup_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.reminder_channel_backup_desc)
        }

        manager.createNotificationChannel(readingChannel)
        manager.createNotificationChannel(contractChannel)
        manager.createNotificationChannel(backupChannel)
    }

    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * Posts the monthly meter-reading reminder with a one-tap deep link to the Quick-Entry sheet
     * and a "Remind tomorrow" (+24 h snooze) notification action.
     */
    fun showReadingReminder(missingMeterNames: List<String>): Boolean {
        ensureChannels()

        val title = context.getString(R.string.reminder_notif_reading_title)
        val body = when {
            missingMeterNames.isEmpty() ->
                context.getString(R.string.reminder_notif_reading_body_generic)
            missingMeterNames.size == 1 ->
                context.getString(R.string.reminder_notif_reading_body_single, missingMeterNames.first())
            missingMeterNames.size <= 3 ->
                context.getString(
                    R.string.reminder_notif_reading_body_list,
                    missingMeterNames.joinToString(", "),
                )
            else ->
                context.getString(R.string.reminder_notif_reading_body_many, missingMeterNames.size)
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(ReminderIntents.EXTRA_LAUNCH_ACTION, ReminderLaunchAction.OPEN_QUICK_READING.name)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN_QUICK_READING,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snoozeIntent = Intent(context, ReminderSnoozeReceiver::class.java).apply {
            action = ReminderIntents.ACTION_SNOOZE_READING_REMINDER
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_SNOOZE_READING,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_READING_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_meterpulse)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(
                0,
                context.getString(R.string.reminder_notif_action_tomorrow),
                snoozePendingIntent,
            )
            .build()

        return safeNotify(NOTIFICATION_ID_READING, notification)
    }

    /**
     * Posts a contract or billing-cycle deadline notification opening the Contracts tab.
     */
    fun showContractDeadlineReminder(event: ContractDeadlineEvent): Boolean {
        ensureChannels()

        val formattedDate = GermanNumberFormat.formatDate(event.dueDate)
        val contractLabel = "${event.providerName} · ${event.tariffName}"
        val title = when (event.kind) {
            ContractDeadlineKind.TARIFF_PERIOD_END ->
                context.getString(R.string.reminder_notif_contract_tariff_title)
            ContractDeadlineKind.BILLING_CYCLE_END ->
                context.getString(R.string.reminder_notif_contract_cycle_title)
        }
        val body = when (event.kind) {
            ContractDeadlineKind.TARIFF_PERIOD_END ->
                if (event.daysRemaining == 0L) {
                    context.getString(R.string.reminder_notif_contract_tariff_body_today, contractLabel, formattedDate)
                } else {
                    context.getString(
                        R.string.reminder_notif_contract_tariff_body_days,
                        contractLabel,
                        event.daysRemaining,
                        formattedDate,
                    )
                }
            ContractDeadlineKind.BILLING_CYCLE_END ->
                if (event.daysRemaining == 0L) {
                    context.getString(R.string.reminder_notif_contract_cycle_body_today, contractLabel, formattedDate)
                } else {
                    context.getString(
                        R.string.reminder_notif_contract_cycle_body_days,
                        contractLabel,
                        event.daysRemaining,
                        formattedDate,
                    )
                }
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(ReminderIntents.EXTRA_LAUNCH_ACTION, ReminderLaunchAction.OPEN_CONTRACTS.name)
        }
        val notificationId = ReminderScheduleCalculator.notificationIdFor(
            contractId = event.contractId,
            kind = event.kind,
        )
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_CONTRACT_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_meterpulse)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .build()

        return safeNotify(notificationId, notification)
    }

    fun showBackupReminder(decision: BackupReminderDecision): Boolean {
        if (!decision.shouldNotify) return false
        ensureChannels()

        val title = when (decision.reason) {
            BackupReminderReason.LAST_AUTO_FAILED ->
                context.getString(R.string.reminder_notif_backup_failed_title)
            BackupReminderReason.OVERDUE,
            BackupReminderReason.OK ->
                context.getString(R.string.reminder_notif_backup_overdue_title)
        }
        val body = when (decision.reason) {
            BackupReminderReason.LAST_AUTO_FAILED ->
                context.getString(R.string.reminder_notif_backup_failed_body)
            BackupReminderReason.OVERDUE,
            BackupReminderReason.OK -> {
                val days = decision.daysSinceLastBackup
                if (days == null) {
                    context.getString(R.string.reminder_notif_backup_never_body)
                } else {
                    context.getString(R.string.reminder_notif_backup_overdue_days_body, days)
                }
            }
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(ReminderIntents.EXTRA_LAUNCH_ACTION, ReminderLaunchAction.OPEN_SETTINGS.name)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN_SETTINGS,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_BACKUP_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_meterpulse)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .build()

        return safeNotify(NOTIFICATION_ID_BACKUP, notification)
    }

    fun cancelReadingReminder() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_READING)
    }

    private fun safeNotify(notificationId: Int, notification: Notification): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) {
            return false
        }
        manager.notify(notificationId, notification)
        return true
    }

    companion object {
        const val CHANNEL_READING_REMINDERS = "meterpulse_reading_reminders"
        const val CHANNEL_CONTRACT_REMINDERS = "meterpulse_contract_reminders"
        const val CHANNEL_BACKUP_REMINDERS = "meterpulse_backup_reminders"

        const val NOTIFICATION_ID_READING = 1101
        const val NOTIFICATION_ID_BACKUP = 1102

        private const val REQUEST_CODE_OPEN_QUICK_READING = 3101
        private const val REQUEST_CODE_SNOOZE_READING = 3102
        private const val REQUEST_CODE_OPEN_SETTINGS = 3103
    }
}
