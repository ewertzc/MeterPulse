package com.meterpulse.app.domain.backup

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

enum class AutoBackupMode {
    OFF,
    ON_NEW_READING,
    WEEKLY,
}

enum class AutoBackupStatus {
    NONE,
    SUCCESS,
    PERMISSION_REVOKED,
    WRITE_ERROR,
}

data class AutoBackupConfig(
    val treeUri: String? = null,
    val folderDisplayName: String? = null,
    val mode: AutoBackupMode = AutoBackupMode.OFF,
    val retentionCount: Int = AutoBackupPolicy.DEFAULT_RETENTION_COUNT,
    val reminderEnabled: Boolean = false,
    val lastBackupEpochMillis: Long? = null,
    val lastBackupWasAutomatic: Boolean = false,
    val lastAutoBackupStatus: AutoBackupStatus = AutoBackupStatus.NONE,
    val lastAutoBackupErrorDetail: String? = null,
    val lastBackupReminderEpochMillis: Long? = null,
) {
    val hasFolderConfigured: Boolean
        get() = !treeUri.isNullOrBlank()
}

data class AutoBackupFileEntry(
    val id: String,
    val displayName: String,
    val lastModifiedMillis: Long = 0L,
)

enum class BackupReminderReason {
    OK,
    OVERDUE,
    LAST_AUTO_FAILED,
}

data class BackupReminderDecision(
    val shouldNotify: Boolean,
    val reason: BackupReminderReason,
    val daysSinceLastBackup: Long?,
)

/**
 * Pure-Kotlin policy for MeterPulse automatic SAF folder backups:
 * - Strict filename whitelist (`MeterPulse-AutoBackup-YYYYMMDD-HHmmss.json`) so unrelated files
 *   and manual exports inside the user's folder are NEVER touched.
 * - Deterministic rotation sorting primarily by embedded filename timestamp descending.
 * - 30-day staleness and auto-backup failure reminder evaluation with cooldown deduplication.
 */
object AutoBackupPolicy {

    const val FILE_PREFIX = "MeterPulse-AutoBackup-"
    const val FILE_SUFFIX = ".json"
    const val DEFAULT_RETENTION_COUNT = 5
    const val DEFAULT_REMINDER_MAX_AGE_DAYS = 30L
    const val DEFAULT_REMINDER_COOLDOWN_DAYS = 7L

    val ALLOWED_RETENTION_COUNTS: List<Int> = listOf(3, 5, 10)

    private val FILENAME_REGEX = Regex("""^MeterPulse-AutoBackup-(\d{8}-\d{6})\.json$""")
    private val TIMESTAMP_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    internal const val MILLIS_PER_DAY = 86_400_000L

    fun formatAutoBackupFileName(timestamp: LocalDateTime): String =
        "$FILE_PREFIX${timestamp.format(TIMESTAMP_FORMATTER)}$FILE_SUFFIX"

    /**
     * Strict whitelist check: returns true ONLY for exact MeterPulse auto-backup filenames
     * (`MeterPulse-AutoBackup-YYYYMMDD-HHmmss.json`), rejecting path separators, manual exports,
     * and any other user files.
     */
    fun isAutoBackupFileName(displayName: String): Boolean =
        FILENAME_REGEX.matches(displayName)

    /**
     * Extracts the sortable `YYYYMMDD-HHmmss` key from a valid auto-backup filename, or null.
     */
    fun extractTimestampKey(displayName: String): String? =
        FILENAME_REGEX.matchEntire(displayName)?.groupValues?.getOrNull(1)

    /**
     * Selects strictly the oldest excess auto-backup files to delete after a successful write.
     *
     * Rules:
     * - Non-whitelisted files are ALWAYS ignored (never returned for deletion).
     * - Valid auto-backups are sorted newest-first primarily by their embedded filename timestamp
     *   (`YYYYMMDD-HHmmss` descending), with `lastModifiedMillis` descending as tiebreaker.
     * - Keeps the newest `retentionCount` entries and returns only the older overflow entries.
     */
    fun selectFilesToPrune(
        entries: List<AutoBackupFileEntry>,
        retentionCount: Int,
    ): List<AutoBackupFileEntry> {
        val safeRetention = retentionCount.coerceAtLeast(1)
        val managed = entries.filter { isAutoBackupFileName(it.displayName) }
        if (managed.size <= safeRetention) return emptyList()

        val sortedNewestFirst = managed.sortedWith(
            compareByDescending<AutoBackupFileEntry> { extractTimestampKey(it.displayName).orEmpty() }
                .thenByDescending { it.lastModifiedMillis }
                .thenByDescending { it.displayName },
        )
        return sortedNewestFirst.drop(safeRetention)
    }

    /**
     * Evaluates whether a subtle backup reminder notification should be posted.
     *
     * Triggers when:
     * 1. The last automatic backup failed (`PERMISSION_REVOKED` or `WRITE_ERROR`), OR
     * 2. No successful backup (manual or automatic) exists yet, OR
     * 3. The last successful backup is `>= maxAgeDays` (default 30) days old.
     *
     * Respects [cooldownDays] since [AutoBackupConfig.lastBackupReminderEpochMillis] to avoid
     * daily reminder spam while still allowing immediate alerts on a newly detected failure.
     */
    fun evaluateBackupReminder(
        config: AutoBackupConfig,
        nowEpochMillis: Long,
        maxAgeDays: Long = DEFAULT_REMINDER_MAX_AGE_DAYS,
        cooldownDays: Long = DEFAULT_REMINDER_COOLDOWN_DAYS,
    ): BackupReminderDecision {
        if (!config.reminderEnabled) {
            return BackupReminderDecision(
                shouldNotify = false,
                reason = BackupReminderReason.OK,
                daysSinceLastBackup = computeDaysSince(config.lastBackupEpochMillis, nowEpochMillis),
            )
        }

        val daysSinceBackup = computeDaysSince(config.lastBackupEpochMillis, nowEpochMillis)
        val cooldownMillis = cooldownDays.coerceAtLeast(1L) * MILLIS_PER_DAY
        val inCooldown = config.lastBackupReminderEpochMillis != null &&
            (nowEpochMillis - config.lastBackupReminderEpochMillis) in 0L until cooldownMillis

        val autoFailed = config.lastAutoBackupStatus == AutoBackupStatus.PERMISSION_REVOKED ||
            config.lastAutoBackupStatus == AutoBackupStatus.WRITE_ERROR

        if (autoFailed) {
            return BackupReminderDecision(
                shouldNotify = !inCooldown,
                reason = BackupReminderReason.LAST_AUTO_FAILED,
                daysSinceLastBackup = daysSinceBackup,
            )
        }

        val isOverdue = daysSinceBackup == null || daysSinceBackup >= maxAgeDays.coerceAtLeast(1L)
        if (isOverdue) {
            return BackupReminderDecision(
                shouldNotify = !inCooldown,
                reason = BackupReminderReason.OVERDUE,
                daysSinceLastBackup = daysSinceBackup,
            )
        }

        return BackupReminderDecision(
            shouldNotify = false,
            reason = BackupReminderReason.OK,
            daysSinceLastBackup = daysSinceBackup,
        )
    }

    private fun computeDaysSince(thenEpochMillis: Long?, nowEpochMillis: Long): Long? {
        if (thenEpochMillis == null) return null
        val diff = (nowEpochMillis - thenEpochMillis).coerceAtLeast(0L)
        return diff / MILLIS_PER_DAY
    }

    fun formatTimestampUtc(epochMillis: Long): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneOffset.UTC)
}
