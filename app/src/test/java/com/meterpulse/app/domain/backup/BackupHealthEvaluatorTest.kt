package com.meterpulse.app.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupHealthEvaluatorTest {

    private val dayMs = 86_400_000L
    private val nowMs = 1_800_000_000_000L

    @Test
    fun `no meters and no readings yields NO_DATA and hides banner even with stale error`() {
        val result = BackupHealthEvaluator.evaluate(
            meterCount = 0,
            readingCount = 0,
            config = AutoBackupConfig(
                treeUri = "content://tree/backup",
                lastAutoBackupStatus = AutoBackupStatus.WRITE_ERROR,
                lastAutoBackupErrorDetail = "Disk full",
            ),
            nowEpochMillis = nowMs,
        )

        assertEquals(BackupHealthStatus.NO_DATA, result.status)
        assertFalse(result.shouldShowBanner)
        assertEquals(BackupQuickAction.NONE, result.recommendedAction)
        assertNull(result.daysSinceLastBackup)
    }

    @Test
    fun `data present with no prior backup yields NEVER_BACKED_UP and chooses manual vs auto action`() {
        val noFolder = BackupHealthEvaluator.evaluate(
            meterCount = 2,
            readingCount = 12,
            config = AutoBackupConfig(treeUri = null, lastBackupEpochMillis = null),
            nowEpochMillis = nowMs,
        )
        assertEquals(BackupHealthStatus.NEVER_BACKED_UP, noFolder.status)
        assertTrue(noFolder.shouldShowBanner)
        assertEquals(BackupQuickAction.MANUAL_JSON_EXPORT, noFolder.recommendedAction)
        assertNull(noFolder.daysSinceLastBackup)

        val withFolder = BackupHealthEvaluator.evaluate(
            meterCount = 2,
            readingCount = 12,
            config = AutoBackupConfig(treeUri = "content://tree/backup", lastBackupEpochMillis = null),
            nowEpochMillis = nowMs,
        )
        assertEquals(BackupHealthStatus.NEVER_BACKED_UP, withFolder.status)
        assertTrue(withFolder.shouldShowBanner)
        assertEquals(BackupQuickAction.RUN_AUTO_BACKUP_NOW, withFolder.recommendedAction)
    }

    @Test
    fun `day 30 stays UP_TO_DATE while day 31 becomes OVERDUE using AutoBackupPolicy threshold`() {
        val day30 = BackupHealthEvaluator.evaluate(
            meterCount = 1,
            readingCount = 5,
            config = AutoBackupConfig(
                lastBackupEpochMillis = nowMs - (30L * dayMs),
            ),
            nowEpochMillis = nowMs,
        )
        assertEquals(BackupHealthStatus.UP_TO_DATE, day30.status)
        assertFalse(day30.shouldShowBanner)
        assertEquals(30L, day30.daysSinceLastBackup)
        assertEquals(BackupQuickAction.NONE, day30.recommendedAction)

        val day31 = BackupHealthEvaluator.evaluate(
            meterCount = 1,
            readingCount = 5,
            config = AutoBackupConfig(
                lastBackupEpochMillis = nowMs - (31L * dayMs),
            ),
            nowEpochMillis = nowMs,
        )
        assertEquals(BackupHealthStatus.OVERDUE, day31.status)
        assertTrue(day31.shouldShowBanner)
        assertEquals(31L, day31.daysSinceLastBackup)
        assertEquals(BackupQuickAction.MANUAL_JSON_EXPORT, day31.recommendedAction)
    }

    @Test
    fun `AUTO_BACKUP_ERROR overrides fresh backup timestamp while folder is connected`() {
        val permissionRevoked = BackupHealthEvaluator.evaluate(
            meterCount = 3,
            readingCount = 20,
            config = AutoBackupConfig(
                treeUri = "content://tree/backup",
                lastBackupEpochMillis = nowMs - (1L * dayMs), // only 1 day old!
                lastAutoBackupStatus = AutoBackupStatus.PERMISSION_REVOKED,
            ),
            nowEpochMillis = nowMs,
        )
        assertEquals(BackupHealthStatus.AUTO_BACKUP_ERROR, permissionRevoked.status)
        assertTrue(permissionRevoked.shouldShowBanner)
        assertEquals(AutoBackupStatus.PERMISSION_REVOKED, permissionRevoked.autoBackupErrorStatus)
        assertEquals(BackupQuickAction.RECONNECT_AUTO_BACKUP_FOLDER, permissionRevoked.recommendedAction)
        assertEquals(1L, permissionRevoked.daysSinceLastBackup)

        val writeError = BackupHealthEvaluator.evaluate(
            meterCount = 3,
            readingCount = 20,
            config = AutoBackupConfig(
                treeUri = "content://tree/backup",
                lastBackupEpochMillis = nowMs, // 0 days old!
                lastAutoBackupStatus = AutoBackupStatus.WRITE_ERROR,
                lastAutoBackupErrorDetail = "ENOSPC",
            ),
            nowEpochMillis = nowMs,
        )
        assertEquals(BackupHealthStatus.AUTO_BACKUP_ERROR, writeError.status)
        assertTrue(writeError.shouldShowBanner)
        assertEquals(AutoBackupStatus.WRITE_ERROR, writeError.autoBackupErrorStatus)
        assertEquals("ENOSPC", writeError.errorDetail)
        assertEquals(BackupQuickAction.RUN_AUTO_BACKUP_NOW, writeError.recommendedAction)
    }

    @Test
    fun `disconnected folder suppresses stale AUTO_BACKUP_ERROR status`() {
        val disconnectedWithRecentBackup = BackupHealthEvaluator.evaluate(
            meterCount = 2,
            readingCount = 8,
            config = AutoBackupConfig(
                treeUri = null,
                lastBackupEpochMillis = nowMs - (5L * dayMs),
                lastAutoBackupStatus = AutoBackupStatus.PERMISSION_REVOKED,
            ),
            nowEpochMillis = nowMs,
        )
        assertEquals(BackupHealthStatus.UP_TO_DATE, disconnectedWithRecentBackup.status)
        assertFalse(disconnectedWithRecentBackup.shouldShowBanner)
        assertNull(disconnectedWithRecentBackup.autoBackupErrorStatus)
    }

    @Test
    fun `backward system clock jump clamps daysSinceLastBackup to zero safely`() {
        val futureTimestamp = nowMs + (10L * dayMs)
        val result = BackupHealthEvaluator.evaluate(
            meterCount = 2,
            readingCount = 10,
            config = AutoBackupConfig(
                lastBackupEpochMillis = futureTimestamp,
            ),
            nowEpochMillis = nowMs,
        )
        assertEquals(BackupHealthStatus.UP_TO_DATE, result.status)
        assertEquals(0L, result.daysSinceLastBackup)
        assertFalse(result.shouldShowBanner)
    }
}
