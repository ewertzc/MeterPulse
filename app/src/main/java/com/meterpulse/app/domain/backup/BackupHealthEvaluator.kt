package com.meterpulse.app.domain.backup

/**
 * Calm, deterministic in-app backup health status displayed inside Settings.
 */
enum class BackupHealthStatus {
    /** No meters or readings recorded yet -> stay silent. */
    NO_DATA,

    /** User has local data, but no manual or automatic backup has been recorded yet. */
    NEVER_BACKED_UP,

    /** Last manual or automatic backup is older than the 30-day threshold. */
    OVERDUE,

    /** Configured auto-backup folder failed (`PERMISSION_REVOKED` or `WRITE_ERROR`). */
    AUTO_BACKUP_ERROR,

    /** Last backup is within the 30-day threshold and no auto-backup error exists -> stay silent. */
    UP_TO_DATE,
}

enum class BackupQuickAction {
    NONE,
    MANUAL_JSON_EXPORT,
    RUN_AUTO_BACKUP_NOW,
    RECONNECT_AUTO_BACKUP_FOLDER,
}

data class BackupHealthAssessment(
    val status: BackupHealthStatus = BackupHealthStatus.NO_DATA,
    val daysSinceLastBackup: Long? = null,
    val autoBackupErrorStatus: AutoBackupStatus? = null,
    val errorDetail: String? = null,
    val recommendedAction: BackupQuickAction = BackupQuickAction.NONE,
) {
    val shouldShowBanner: Boolean
        get() = status == BackupHealthStatus.NEVER_BACKED_UP ||
            status == BackupHealthStatus.OVERDUE ||
            status == BackupHealthStatus.AUTO_BACKUP_ERROR
}

/**
 * Pure-Kotlin evaluator for the calm in-app backup status banner in Settings (0 `android.*` imports).
 *
 * Reuses [AutoBackupPolicy.DEFAULT_REMINDER_MAX_AGE_DAYS] (`30L`) as single source of truth:
 * - `NO_DATA` when `meterCount <= 0 && readingCount <= 0`.
 * - `AUTO_BACKUP_ERROR` wins over timestamps whenever a folder is still linked and the last
 *   auto-backup ended with `PERMISSION_REVOKED` or `WRITE_ERROR`.
 * - `NEVER_BACKED_UP` when `lastBackupEpochMillis == null`.
 * - `OVERDUE` when `daysSinceLastBackup > maxAgeDays` (day 31+); `UP_TO_DATE` for `<= 30` days.
 * - Guards against backward system clock jumps via `.coerceAtLeast(0L)`.
 */
object BackupHealthEvaluator {

    fun evaluate(
        meterCount: Int,
        readingCount: Int,
        config: AutoBackupConfig,
        nowEpochMillis: Long,
        maxAgeDays: Long = AutoBackupPolicy.DEFAULT_REMINDER_MAX_AGE_DAYS,
    ): BackupHealthAssessment {
        val hasUserData = meterCount > 0 || readingCount > 0
        if (!hasUserData) {
            return BackupHealthAssessment(status = BackupHealthStatus.NO_DATA)
        }

        val daysSince = config.lastBackupEpochMillis?.let { lastEpoch ->
            (nowEpochMillis - lastEpoch).coerceAtLeast(0L) / AutoBackupPolicy.MILLIS_PER_DAY
        }

        val hasAutoBackupError = config.hasFolderConfigured && (
            config.lastAutoBackupStatus == AutoBackupStatus.PERMISSION_REVOKED ||
                config.lastAutoBackupStatus == AutoBackupStatus.WRITE_ERROR
            )
        if (hasAutoBackupError) {
            val action = if (config.lastAutoBackupStatus == AutoBackupStatus.PERMISSION_REVOKED) {
                BackupQuickAction.RECONNECT_AUTO_BACKUP_FOLDER
            } else {
                BackupQuickAction.RUN_AUTO_BACKUP_NOW
            }
            return BackupHealthAssessment(
                status = BackupHealthStatus.AUTO_BACKUP_ERROR,
                daysSinceLastBackup = daysSince,
                autoBackupErrorStatus = config.lastAutoBackupStatus,
                errorDetail = config.lastAutoBackupErrorDetail,
                recommendedAction = action,
            )
        }

        val defaultBackupAction = if (config.hasFolderConfigured) {
            BackupQuickAction.RUN_AUTO_BACKUP_NOW
        } else {
            BackupQuickAction.MANUAL_JSON_EXPORT
        }

        if (daysSince == null) {
            return BackupHealthAssessment(
                status = BackupHealthStatus.NEVER_BACKED_UP,
                daysSinceLastBackup = null,
                recommendedAction = defaultBackupAction,
            )
        }

        val safeMaxAge = maxAgeDays.coerceAtLeast(1L)
        if (daysSince > safeMaxAge) {
            return BackupHealthAssessment(
                status = BackupHealthStatus.OVERDUE,
                daysSinceLastBackup = daysSince,
                recommendedAction = defaultBackupAction,
            )
        }

        return BackupHealthAssessment(
            status = BackupHealthStatus.UP_TO_DATE,
            daysSinceLastBackup = daysSince,
            recommendedAction = BackupQuickAction.NONE,
        )
    }
}
