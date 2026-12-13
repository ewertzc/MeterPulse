package com.meterpulse.app.domain.backup

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoBackupPolicyTest {

    @Test
    fun `filename whitelist accepts only exact MeterPulse auto-backup pattern and rejects other files`() {
        val generated = AutoBackupPolicy.formatAutoBackupFileName(LocalDateTime.of(2026, 12, 13, 18, 5, 9))
        assertEquals("MeterPulse-AutoBackup-20261213-180509.json", generated)
        assertTrue(AutoBackupPolicy.isAutoBackupFileName(generated))

        // Unrelated files, manual exports, or tampered names MUST be rejected.
        assertFalse(AutoBackupPolicy.isAutoBackupFileName("meterpulse_backup_2026-12-13.json"))
        assertFalse(AutoBackupPolicy.isAutoBackupFileName("MeterPulse-AutoBackup-20261213-180509.json.bak"))
        assertFalse(AutoBackupPolicy.isAutoBackupFileName("MeterPulse-AutoBackup-2026-12-13.json"))
        assertFalse(AutoBackupPolicy.isAutoBackupFileName("../MeterPulse-AutoBackup-20261213-180509.json"))
        assertFalse(AutoBackupPolicy.isAutoBackupFileName("vacation.jpg"))
        assertFalse(AutoBackupPolicy.isAutoBackupFileName("notes.txt"))
    }

    @Test
    fun `rotation prunes strictly oldest auto-backups by filename timestamp and never touches unrelated files`() {
        val entries = listOf(
            // Deliberately invert lastModifiedMillis to prove filename timestamp takes precedence.
            AutoBackupFileEntry("1", "MeterPulse-AutoBackup-20261201-080000.json", lastModifiedMillis = 9999L),
            AutoBackupFileEntry("2", "MeterPulse-AutoBackup-20261205-120000.json", lastModifiedMillis = 1000L),
            AutoBackupFileEntry("3", "MeterPulse-AutoBackup-20261210-180000.json", lastModifiedMillis = 2000L),
            AutoBackupFileEntry("4", "MeterPulse-AutoBackup-20261212-093000.json", lastModifiedMillis = 3000L),
            AutoBackupFileEntry("5", "MeterPulse-AutoBackup-20261213-180000.json", lastModifiedMillis = 4000L),
            AutoBackupFileEntry("6", "meterpulse_backup_2026-12-01.json", lastModifiedMillis = 100L),
            AutoBackupFileEntry("7", "important_tax_doc.pdf", lastModifiedMillis = 50L),
        )

        val prunedKeep3 = AutoBackupPolicy.selectFilesToPrune(entries, retentionCount = 3)
        assertEquals(
            listOf("MeterPulse-AutoBackup-20261205-120000.json", "MeterPulse-AutoBackup-20261201-080000.json"),
            prunedKeep3.map { it.displayName },
        )

        val prunedKeep5 = AutoBackupPolicy.selectFilesToPrune(entries, retentionCount = 5)
        assertTrue("Exactly 5 auto-backups present -> nothing pruned", prunedKeep5.isEmpty())

        val prunedKeep10 = AutoBackupPolicy.selectFilesToPrune(entries, retentionCount = 10)
        assertTrue(prunedKeep10.isEmpty())
    }

    @Test
    fun `backup reminder fires after 30 days, resets on manual backup, and alerts on auto-backup failure`() {
        val dayMillis = 86_400_000L
        val base = 1_750_000_000_000L

        // Disabled -> never notify
        val disabled = AutoBackupPolicy.evaluateBackupReminder(
            config = AutoBackupConfig(reminderEnabled = false, lastBackupEpochMillis = null),
            nowEpochMillis = base,
        )
        assertFalse(disabled.shouldNotify)
        assertEquals(BackupReminderReason.OK, disabled.reason)

        // Never backed up -> overdue
        val neverBackedUp = AutoBackupPolicy.evaluateBackupReminder(
            config = AutoBackupConfig(reminderEnabled = true, lastBackupEpochMillis = null),
            nowEpochMillis = base,
        )
        assertTrue(neverBackedUp.shouldNotify)
        assertEquals(BackupReminderReason.OVERDUE, neverBackedUp.reason)

        // Day 29 since manual backup -> OK
        val day29 = AutoBackupPolicy.evaluateBackupReminder(
            config = AutoBackupConfig(
                reminderEnabled = true,
                lastBackupEpochMillis = base - (29L * dayMillis),
                lastBackupWasAutomatic = false,
            ),
            nowEpochMillis = base,
        )
        assertFalse(day29.shouldNotify)
        assertEquals(BackupReminderReason.OK, day29.reason)
        assertEquals(29L, day29.daysSinceLastBackup)

        // Day 30 -> overdue
        val day30 = AutoBackupPolicy.evaluateBackupReminder(
            config = AutoBackupConfig(
                reminderEnabled = true,
                lastBackupEpochMillis = base - (30L * dayMillis),
            ),
            nowEpochMillis = base,
        )
        assertTrue(day30.shouldNotify)
        assertEquals(BackupReminderReason.OVERDUE, day30.reason)

        // Cooldown active (notified 3 days ago) -> suppressed
        val cooldown = AutoBackupPolicy.evaluateBackupReminder(
            config = AutoBackupConfig(
                reminderEnabled = true,
                lastBackupEpochMillis = base - (35L * dayMillis),
                lastBackupReminderEpochMillis = base - (3L * dayMillis),
            ),
            nowEpochMillis = base,
        )
        assertFalse(cooldown.shouldNotify)
        assertEquals(BackupReminderReason.OVERDUE, cooldown.reason)

        // Recent backup (< 30 days) BUT auto-backup permission revoked -> alert!
        val failed = AutoBackupPolicy.evaluateBackupReminder(
            config = AutoBackupConfig(
                reminderEnabled = true,
                lastBackupEpochMillis = base - (5L * dayMillis),
                lastAutoBackupStatus = AutoBackupStatus.PERMISSION_REVOKED,
            ),
            nowEpochMillis = base,
        )
        assertTrue(failed.shouldNotify)
        assertEquals(BackupReminderReason.LAST_AUTO_FAILED, failed.reason)
    }

    @Test
    fun `auto-backup JSON payload never contains Home Assistant tokens or credentials`() {
        val snapshot = MeterPulseBackupV1(
            schemaVersion = BackupLimits.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMillis = 1_750_000_000_000L,
            appVersionName = "1.1.0",
            supplyPoints = emptyList(),
            meters = emptyList(),
            meterRegisters = emptyList(),
            readings = emptyList(),
            meterReplacements = emptyList(),
            meterReplacementRegisters = emptyList(),
            contracts = emptyList(),
            tariffPeriods = emptyList(),
        )
        val encoded = BackupSerializer.encode(snapshot).lowercase()
        assertFalse(encoded.contains("token"))
        assertFalse(encoded.contains("bearer"))
        assertFalse(encoded.contains("password"))
        assertFalse(encoded.contains("homeassistant"))
        assertFalse(encoded.contains("secret"))
    }
}
