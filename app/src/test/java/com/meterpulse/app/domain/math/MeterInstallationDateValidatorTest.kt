package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.backup.BackupLimits
import com.meterpulse.app.domain.backup.BackupMeter
import com.meterpulse.app.domain.backup.BackupMeterRegister
import com.meterpulse.app.domain.backup.BackupMeterReplacement
import com.meterpulse.app.domain.backup.BackupSerializer
import com.meterpulse.app.domain.backup.BackupSupplyPoint
import com.meterpulse.app.domain.backup.BackupValidationResult
import com.meterpulse.app.domain.backup.BackupValidator
import com.meterpulse.app.domain.backup.MeterPulseBackupV1
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterReplacement
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.Reading
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeterInstallationDateValidatorTest {

    private val today = LocalDate.of(2026, 12, 13)

    @Test
    fun `rejects future installation date and archived removal-date conflict`() {
        val future = MeterInstallationDateValidator.validate(
            candidateInstalledOn = today.plusDays(1),
            asOfDate = today,
        )
        assertFalse(future.isValid)
        assertEquals(InstallationDateError.FutureDate(today), future.error)

        val archivedRemoved = LocalDate.of(2026, 6, 30)
        val afterRemoval = MeterInstallationDateValidator.validate(
            candidateInstalledOn = LocalDate.of(2026, 7, 1),
            asOfDate = today,
            removedOn = archivedRemoved,
        )
        assertFalse(afterRemoval.isValid)
        assertEquals(InstallationDateError.AfterRemovalDate(archivedRemoved), afterRemoval.error)

        // Exact max selectable date for archived meter is min(today, removedOn).
        assertEquals(
            archivedRemoved,
            MeterInstallationDateValidator.resolveMaxSelectableDate(today, archivedRemoved),
        )
    }

    @Test
    fun `flags earliest reading before installation date as non-blocking hint and clears once aligned`() {
        val meter = Meter(
            id = 5L,
            supplyPointId = 1L,
            name = "Hausstrom",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "EL-5",
            installedOn = LocalDate.of(2026, 12, 13),
            createdAtEpochMillis = 1L,
        )
        val readings = listOf(
            Reading(1L, 50L, LocalDate.of(2024, 3, 15), 1L, BigDecimal("1000")),
            Reading(2L, 50L, LocalDate.of(2025, 1, 1), 2L, BigDecimal("4200")),
            Reading(3L, 99L, LocalDate.of(2020, 1, 1), 3L, BigDecimal("50")), // other meter -> ignored
        )

        val warningResult = MeterInstallationDateValidator.validateForMeter(
            meter = meter,
            candidateInstalledOn = LocalDate.of(2026, 12, 13),
            meterRegisterIds = setOf(50L),
            readings = readings,
            replacements = emptyList(),
            asOfDate = today,
        )
        assertTrue("Hint must be non-blocking", warningResult.isValid)
        assertEquals(LocalDate.of(2024, 3, 15), warningResult.earliestReadingBeforeInstalledOn)

        // Applying the 1-tap suggestion resolves the hint cleanly.
        val aligned = MeterInstallationDateValidator.validateForMeter(
            meter = meter,
            candidateInstalledOn = LocalDate.of(2024, 3, 15),
            meterRegisterIds = setOf(50L),
            readings = readings,
            replacements = emptyList(),
            asOfDate = today,
        )
        assertTrue(aligned.isValid)
        assertNull(aligned.earliestReadingBeforeInstalledOn)
    }

    @Test
    fun `detects predecessor removal conflict in replacement chain and defaults picker date safely when null`() {
        val replacement = MeterReplacement(
            id = 1L,
            supplyPointId = 1L,
            oldMeterId = 1L,
            newMeterId = 2L,
            removedOn = LocalDate.of(2026, 3, 1),
            installedOn = LocalDate.of(2026, 3, 1),
        )

        val conflict = MeterInstallationDateValidator.validate(
            candidateInstalledOn = LocalDate.of(2026, 2, 20),
            asOfDate = today,
            predecessorRemovedOn = MeterInstallationDateValidator.findPredecessorRemovedOn(2L, listOf(replacement)),
        )
        assertTrue("Predecessor hint stays non-blocking so user can correct historical records", conflict.isValid)
        assertEquals(LocalDate.of(2026, 3, 1), conflict.predecessorRemovedOnConflict)

        // Null installedOn opens picker on earliestReadingDate (or today if no readings exist).
        assertEquals(
            LocalDate.of(2024, 5, 1),
            MeterInstallationDateValidator.resolveInitialPickerDate(
                currentInstalledOn = null,
                earliestReadingDate = LocalDate.of(2024, 5, 1),
                asOfDate = today,
                removedOn = null,
            ),
        )
        assertEquals(
            today,
            MeterInstallationDateValidator.resolveInitialPickerDate(
                currentInstalledOn = null,
                earliestReadingDate = null,
                asOfDate = today,
                removedOn = null,
            ),
        )
    }

    @Test
    fun `updated meter installation date roundtrips cleanly through BackupSerializer and BackupValidator`() {
        val updatedMeter = Meter(
            id = 2L,
            supplyPointId = 1L,
            name = "QUNDIS Neu",
            meterType = MeterType.HEAT_KWH,
            meterNumber = "Q-222",
            installedOn = LocalDate.of(2025, 11, 15),
            removedOn = null,
            isActive = true,
            createdAtEpochMillis = 100L,
        )
        val backup = MeterPulseBackupV1(
            schemaVersion = BackupLimits.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMillis = 200L,
            appVersionName = "1.1.0",
            supplyPoints = listOf(BackupSupplyPoint(1L, "Wärme", "HEAT", 100L)),
            meters = listOf(
                BackupMeter(1L, 1L, "QUNDIS Alt", "HEAT_KWH", "Q-111", null, 6, "2020-01-01", "2025-11-15", false, 50L),
                BackupMeter(
                    id = updatedMeter.id,
                    supplyPointId = updatedMeter.supplyPointId,
                    name = updatedMeter.name,
                    meterType = updatedMeter.meterType.name,
                    meterNumber = updatedMeter.meterNumber,
                    location = updatedMeter.location,
                    rolloverDigits = updatedMeter.rolloverDigits,
                    installedOn = updatedMeter.installedOn?.toString(),
                    removedOn = updatedMeter.removedOn?.toString(),
                    isActive = updatedMeter.isActive,
                    createdAtEpochMillis = updatedMeter.createdAtEpochMillis,
                ),
            ),
            meterRegisters = listOf(
                BackupMeterRegister(10L, 1L, "HEAT_ENERGY", null, "HEAT", "KWH", 6, 0),
                BackupMeterRegister(11L, 2L, "HEAT_ENERGY", null, "HEAT", "KWH", 6, 0),
            ),
            readings = emptyList(),
            meterReplacements = listOf(
                BackupMeterReplacement(1L, 1L, 1L, 2L, "2025-11-15", "2025-11-15", null),
            ),
            meterReplacementRegisters = emptyList(),
            contracts = emptyList(),
            tariffPeriods = emptyList(),
        )

        val encoded = BackupSerializer.encode(backup)
        val decoded = BackupSerializer.decode(encoded)
        assertTrue(decoded is com.meterpulse.app.domain.backup.BackupDecodeResult.Success)
        val validated = BackupValidator.validate(
            (decoded as com.meterpulse.app.domain.backup.BackupDecodeResult.Success).backup,
        )
        assertTrue("Updated meter installedOn must pass BackupValidator", validated is BackupValidationResult.Valid)
    }
}
