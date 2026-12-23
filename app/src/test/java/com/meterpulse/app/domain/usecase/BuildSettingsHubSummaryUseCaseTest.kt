package com.meterpulse.app.domain.usecase

import com.meterpulse.app.domain.backup.AutoBackupConfig
import com.meterpulse.app.domain.backup.AutoBackupMode
import com.meterpulse.app.domain.backup.AutoBackupStatus
import com.meterpulse.app.domain.backup.BackupHealthEvaluator
import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import com.meterpulse.app.domain.homeassistant.HomeAssistantConfig
import com.meterpulse.app.domain.homeassistant.HomeAssistantSyncStatus
import com.meterpulse.app.domain.reminder.ReminderConfig
import com.meterpulse.app.domain.reminder.ReminderDaySpec
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildSettingsHubSummaryUseCaseTest {

    private val utc = ZoneOffset.UTC
    private val nowEpoch = Instant.parse("2026-12-23T12:00:00Z").toEpochMilli()

    @Test
    fun `reminders summary distinguishes off, partial, and full active configurations`() {
        val off = BuildSettingsHubSummaryUseCase.buildRemindersSummary(
            reminderConfig = ReminderConfig(),
            backupReminderEnabled = false,
        )
        assertFalse(off.isAnyEnabled)
        assertEquals(0, off.activeRuleCount)

        val active = BuildSettingsHubSummaryUseCase.buildRemindersSummary(
            reminderConfig = ReminderConfig(
                readingReminderEnabled = true,
                readingDaySpec = ReminderDaySpec.LastDayOfMonth,
                readingHour = 17,
                readingMinute = 0,
                contractReminderEnabled = true,
                contractLeadDays = 30,
            ),
            backupReminderEnabled = true,
        )
        assertTrue(active.isAnyEnabled)
        assertEquals(3, active.activeRuleCount)
        assertEquals(17, active.readingHour)
        assertEquals(30, active.contractLeadDays)
    }

    @Test
    fun `backup hub summary maps all health states and folder statuses deterministically`() {
        val recentBackupEpoch = Instant.parse("2026-12-19T10:00:00Z").toEpochMilli()
        val overdueBackupEpoch = Instant.parse("2026-11-01T10:00:00Z").toEpochMilli()

        // 1. NO_DATA -> neutral, calm
        val noDataCfg = AutoBackupConfig()
        val noDataHealth = BackupHealthEvaluator.evaluate(0, 0, noDataCfg, nowEpoch)
        val noData = BuildSettingsHubSummaryUseCase.buildBackupSummary(noDataCfg, noDataHealth, utc)
        assertEquals(BackupHubState.NO_DATA, noData.state)
        assertEquals(SettingsHubTone.NEUTRAL, noData.tone)

        // 2. NEVER_BACKED_UP -> warning
        val neverHealth = BackupHealthEvaluator.evaluate(2, 10, noDataCfg, nowEpoch)
        val never = BuildSettingsHubSummaryUseCase.buildBackupSummary(noDataCfg, neverHealth, utc)
        assertEquals(BackupHubState.NEVER_BACKED_UP, never.state)
        assertEquals(SettingsHubTone.WARNING, never.tone)
        assertNull(never.lastBackupDate)

        // 3. Auto-backup connected & up to date -> OK + folder + date
        val autoOkCfg = AutoBackupConfig(
            treeUri = "content://tree/meterpulse",
            folderDisplayName = "MeterPulse",
            mode = AutoBackupMode.ON_NEW_READING,
            lastBackupEpochMillis = recentBackupEpoch,
            lastBackupWasAutomatic = true,
            lastAutoBackupStatus = AutoBackupStatus.SUCCESS,
        )
        val autoOkHealth = BackupHealthEvaluator.evaluate(2, 10, autoOkCfg, nowEpoch)
        val autoOk = BuildSettingsHubSummaryUseCase.buildBackupSummary(autoOkCfg, autoOkHealth, utc)
        assertEquals(BackupHubState.AUTO_BACKUP_CONNECTED, autoOk.state)
        assertEquals(SettingsHubTone.OK, autoOk.tone)
        assertEquals("MeterPulse", autoOk.folderDisplayName)
        assertEquals(LocalDate.of(2026, 12, 19), autoOk.lastBackupDate)

        // 4. Manual backup overdue -> WARNING + days
        val manualOverdueCfg = AutoBackupConfig(lastBackupEpochMillis = overdueBackupEpoch)
        val manualOverdueHealth = BackupHealthEvaluator.evaluate(2, 10, manualOverdueCfg, nowEpoch)
        val manualOverdue = BuildSettingsHubSummaryUseCase.buildBackupSummary(manualOverdueCfg, manualOverdueHealth, utc)
        assertEquals(BackupHubState.MANUAL_BACKUP_OVERDUE, manualOverdue.state)
        assertEquals(SettingsHubTone.WARNING, manualOverdue.tone)
        assertTrue((manualOverdue.daysSinceLastBackup ?: 0L) > 30L)

        // 5. Auto-backup permission revoked -> ERROR
        val revokedCfg = autoOkCfg.copy(lastAutoBackupStatus = AutoBackupStatus.PERMISSION_REVOKED)
        val revokedHealth = BackupHealthEvaluator.evaluate(2, 10, revokedCfg, nowEpoch)
        val revoked = BuildSettingsHubSummaryUseCase.buildBackupSummary(revokedCfg, revokedHealth, utc)
        assertEquals(BackupHubState.AUTO_BACKUP_ERROR_PERMISSION, revoked.state)
        assertEquals(SettingsHubTone.ERROR, revoked.tone)

        // 6. Auto-backup write error -> ERROR
        val writeErrCfg = autoOkCfg.copy(lastAutoBackupStatus = AutoBackupStatus.WRITE_ERROR)
        val writeErrHealth = BackupHealthEvaluator.evaluate(2, 10, writeErrCfg, nowEpoch)
        val writeErr = BuildSettingsHubSummaryUseCase.buildBackupSummary(writeErrCfg, writeErrHealth, utc)
        assertEquals(BackupHubState.AUTO_BACKUP_ERROR_WRITE, writeErr.state)
        assertEquals(SettingsHubTone.ERROR, writeErr.tone)
    }

    @Test
    fun `home assistant hub summary distinguishes disabled, incomplete, sync error, and ready states`() {
        val disabled = BuildSettingsHubSummaryUseCase.buildHomeAssistantSummary(
            haConfig = HomeAssistantConfig(enabled = false),
            haHasToken = false,
            zoneId = utc,
        )
        assertEquals(HomeAssistantHubState.DISABLED, disabled.state)
        assertEquals(SettingsHubTone.NEUTRAL, disabled.tone)

        val incomplete = BuildSettingsHubSummaryUseCase.buildHomeAssistantSummary(
            haConfig = HomeAssistantConfig(enabled = true, baseUrl = "http://homeassistant.local:8123"),
            haHasToken = false,
            zoneId = utc,
        )
        assertEquals(HomeAssistantHubState.SETUP_INCOMPLETE, incomplete.state)
        assertEquals(SettingsHubTone.WARNING, incomplete.tone)

        val syncErr = BuildSettingsHubSummaryUseCase.buildHomeAssistantSummary(
            haConfig = HomeAssistantConfig(
                enabled = true,
                baseUrl = "http://homeassistant.local:8123",
                sensorMappings = mapOf(1L to "sensor.strom_kwh"),
                lastSyncStatus = HomeAssistantSyncStatus.ERROR,
                lastSyncErrorCode = HaSyncErrorCode.UNREACHABLE,
            ),
            haHasToken = true,
            zoneId = utc,
        )
        assertEquals(HomeAssistantHubState.SYNC_ERROR, syncErr.state)
        assertEquals(SettingsHubTone.ERROR, syncErr.tone)
        assertEquals(1, syncErr.mappedSensorCount)

        val ready = BuildSettingsHubSummaryUseCase.buildHomeAssistantSummary(
            haConfig = HomeAssistantConfig(
                enabled = true,
                baseUrl = "http://homeassistant.local:8123",
                sensorMappings = mapOf(1L to "sensor.strom", 2L to "sensor.waerme", 3L to "   "),
                lastSyncEpochMillis = nowEpoch,
                lastSyncStatus = HomeAssistantSyncStatus.SUCCESS,
            ),
            haHasToken = true,
            zoneId = utc,
        )
        assertEquals(HomeAssistantHubState.ENABLED_READY, ready.state)
        assertEquals(SettingsHubTone.OK, ready.tone)
        assertEquals(2, ready.mappedSensorCount)
        assertEquals(LocalDate.of(2026, 12, 23), ready.lastSyncDate)
    }
}
