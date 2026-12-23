package com.meterpulse.app.domain.usecase

import com.meterpulse.app.domain.backup.AutoBackupConfig
import com.meterpulse.app.domain.backup.AutoBackupStatus
import com.meterpulse.app.domain.backup.BackupHealthAssessment
import com.meterpulse.app.domain.backup.BackupHealthStatus
import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import com.meterpulse.app.domain.homeassistant.HomeAssistantConfig
import com.meterpulse.app.domain.homeassistant.HomeAssistantSyncStatus
import com.meterpulse.app.domain.reminder.ReminderConfig
import com.meterpulse.app.domain.reminder.ReminderDaySpec
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class SettingsHubTone {
    NEUTRAL,
    OK,
    WARNING,
    ERROR,
}

data class RemindersHubSummary(
    val isAnyEnabled: Boolean = false,
    val readingEnabled: Boolean = false,
    val readingDaySpec: ReminderDaySpec = ReminderDaySpec.LastDayOfMonth,
    val readingHour: Int = ReminderConfig.DEFAULT_READING_HOUR,
    val readingMinute: Int = ReminderConfig.DEFAULT_READING_MINUTE,
    val contractEnabled: Boolean = false,
    val contractLeadDays: Int = ReminderConfig.DEFAULT_CONTRACT_LEAD_DAYS,
    val backupReminderEnabled: Boolean = false,
    val activeRuleCount: Int = 0,
)

enum class BackupHubState {
    NO_DATA,
    NEVER_BACKED_UP,
    MANUAL_BACKUP_OK,
    MANUAL_BACKUP_OVERDUE,
    AUTO_BACKUP_CONNECTED,
    AUTO_BACKUP_OVERDUE,
    AUTO_BACKUP_ERROR_PERMISSION,
    AUTO_BACKUP_ERROR_WRITE,
}

data class BackupHubSummary(
    val state: BackupHubState = BackupHubState.NO_DATA,
    val tone: SettingsHubTone = SettingsHubTone.NEUTRAL,
    val folderDisplayName: String? = null,
    val lastBackupDate: LocalDate? = null,
    val daysSinceLastBackup: Long? = null,
)

enum class HomeAssistantHubState {
    DISABLED,
    SETUP_INCOMPLETE,
    SYNC_ERROR,
    ENABLED_READY,
}

data class HomeAssistantHubSummary(
    val state: HomeAssistantHubState = HomeAssistantHubState.DISABLED,
    val tone: SettingsHubTone = SettingsHubTone.NEUTRAL,
    val mappedSensorCount: Int = 0,
    val lastSyncDate: LocalDate? = null,
)

data class SettingsHubSummary(
    val reminders: RemindersHubSummary = RemindersHubSummary(),
    val backup: BackupHubSummary = BackupHubSummary(),
    val homeAssistant: HomeAssistantHubSummary = HomeAssistantHubSummary(),
)

/**
 * Pure-Kotlin builder deriving live hub row summaries and semantic status tones for the
 * Settings Hub screen (zero `android.*` imports, deterministic [ZoneId] date conversion).
 */
object BuildSettingsHubSummaryUseCase {

    fun build(
        reminderConfig: ReminderConfig,
        autoBackupConfig: AutoBackupConfig,
        backupHealth: BackupHealthAssessment,
        haConfig: HomeAssistantConfig,
        haHasToken: Boolean,
        zoneId: ZoneId,
    ): SettingsHubSummary = SettingsHubSummary(
        reminders = buildRemindersSummary(
            reminderConfig = reminderConfig,
            backupReminderEnabled = autoBackupConfig.reminderEnabled,
        ),
        backup = buildBackupSummary(
            autoBackupConfig = autoBackupConfig,
            backupHealth = backupHealth,
            zoneId = zoneId,
        ),
        homeAssistant = buildHomeAssistantSummary(
            haConfig = haConfig,
            haHasToken = haHasToken,
            zoneId = zoneId,
        ),
    )

    fun buildRemindersSummary(
        reminderConfig: ReminderConfig,
        backupReminderEnabled: Boolean,
    ): RemindersHubSummary {
        val activeCount = listOf(
            reminderConfig.readingReminderEnabled,
            reminderConfig.contractReminderEnabled,
            backupReminderEnabled,
        ).count { it }
        return RemindersHubSummary(
            isAnyEnabled = activeCount > 0,
            readingEnabled = reminderConfig.readingReminderEnabled,
            readingDaySpec = reminderConfig.readingDaySpec,
            readingHour = reminderConfig.readingHour,
            readingMinute = reminderConfig.readingMinute,
            contractEnabled = reminderConfig.contractReminderEnabled,
            contractLeadDays = reminderConfig.contractLeadDays,
            backupReminderEnabled = backupReminderEnabled,
            activeRuleCount = activeCount,
        )
    }

    fun buildBackupSummary(
        autoBackupConfig: AutoBackupConfig,
        backupHealth: BackupHealthAssessment,
        zoneId: ZoneId,
    ): BackupHubSummary {
        val lastBackupDate = autoBackupConfig.lastBackupEpochMillis?.let { epoch ->
            Instant.ofEpochMilli(epoch).atZone(zoneId).toLocalDate()
        }
        val folderName = autoBackupConfig.folderDisplayName?.takeIf { it.isNotBlank() }

        val (state, tone) = when (backupHealth.status) {
            BackupHealthStatus.AUTO_BACKUP_ERROR -> {
                val errState = if (backupHealth.autoBackupErrorStatus == AutoBackupStatus.PERMISSION_REVOKED) {
                    BackupHubState.AUTO_BACKUP_ERROR_PERMISSION
                } else {
                    BackupHubState.AUTO_BACKUP_ERROR_WRITE
                }
                errState to SettingsHubTone.ERROR
            }

            BackupHealthStatus.OVERDUE -> {
                val overdueState = if (autoBackupConfig.hasFolderConfigured) {
                    BackupHubState.AUTO_BACKUP_OVERDUE
                } else {
                    BackupHubState.MANUAL_BACKUP_OVERDUE
                }
                overdueState to SettingsHubTone.WARNING
            }

            BackupHealthStatus.NEVER_BACKED_UP -> {
                if (autoBackupConfig.hasFolderConfigured) {
                    BackupHubState.AUTO_BACKUP_CONNECTED to SettingsHubTone.WARNING
                } else {
                    BackupHubState.NEVER_BACKED_UP to SettingsHubTone.WARNING
                }
            }

            BackupHealthStatus.UP_TO_DATE -> {
                if (autoBackupConfig.hasFolderConfigured) {
                    BackupHubState.AUTO_BACKUP_CONNECTED to SettingsHubTone.OK
                } else {
                    BackupHubState.MANUAL_BACKUP_OK to SettingsHubTone.OK
                }
            }

            BackupHealthStatus.NO_DATA -> {
                if (autoBackupConfig.hasFolderConfigured) {
                    BackupHubState.AUTO_BACKUP_CONNECTED to SettingsHubTone.NEUTRAL
                } else {
                    BackupHubState.NO_DATA to SettingsHubTone.NEUTRAL
                }
            }
        }

        return BackupHubSummary(
            state = state,
            tone = tone,
            folderDisplayName = folderName,
            lastBackupDate = lastBackupDate,
            daysSinceLastBackup = backupHealth.daysSinceLastBackup,
        )
    }

    fun buildHomeAssistantSummary(
        haConfig: HomeAssistantConfig,
        haHasToken: Boolean,
        zoneId: ZoneId,
    ): HomeAssistantHubSummary {
        val mappedCount = haConfig.sensorMappings.count { (_, entityId) -> entityId.isNotBlank() }
        val lastSyncDate = haConfig.lastSyncEpochMillis?.let { epoch ->
            Instant.ofEpochMilli(epoch).atZone(zoneId).toLocalDate()
        }

        val (state, tone) = when {
            !haConfig.enabled ->
                HomeAssistantHubState.DISABLED to SettingsHubTone.NEUTRAL
            !haHasToken || haConfig.baseUrl.isBlank() ->
                HomeAssistantHubState.SETUP_INCOMPLETE to SettingsHubTone.WARNING
            haConfig.lastSyncStatus == HomeAssistantSyncStatus.ERROR &&
                haConfig.lastSyncErrorCode != HaSyncErrorCode.NONE ->
                HomeAssistantHubState.SYNC_ERROR to SettingsHubTone.ERROR
            else ->
                HomeAssistantHubState.ENABLED_READY to SettingsHubTone.OK
        }

        return HomeAssistantHubSummary(
            state = state,
            tone = tone,
            mappedSensorCount = mappedCount,
            lastSyncDate = lastSyncDate,
        )
    }
}
