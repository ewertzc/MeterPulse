package com.meterpulse.app.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalBackupDomainTest {

    private fun validSampleBackup(includeReadings: Boolean = true): MeterPulseBackupV1 {
        val readings = if (includeReadings) {
            listOf(
                BackupReading(
                    id = 100L,
                    registerId = 10L,
                    readingDate = "2026-01-01",
                    recordedAtEpochMillis = 1_700_000_000_000L,
                    value = "12710.0",
                    readingKind = "INITIAL",
                    isRollover = false,
                    note = "Startwert",
                    reportedToProvider = true,
                    photoFileName = "reading_abc123.jpg",
                ),
                BackupReading(
                    id = 101L,
                    registerId = 10L,
                    readingDate = "2026-03-01",
                    recordedAtEpochMillis = 1_705_000_000_000L,
                    value = "12717.0",
                    readingKind = "REPLACEMENT_CLOSING",
                    isRollover = false,
                    note = null,
                    reportedToProvider = false,
                    photoFileName = null,
                ),
                BackupReading(
                    id = 102L,
                    registerId = 11L,
                    readingDate = "2026-03-01",
                    recordedAtEpochMillis = 1_705_000_001_000L,
                    value = "0.0",
                    readingKind = "REPLACEMENT_OPENING",
                    isRollover = false,
                    note = "Neuer Zähler",
                    reportedToProvider = false,
                    photoFileName = null,
                ),
            )
        } else {
            emptyList()
        }

        val replacements = if (includeReadings) {
            listOf(
                BackupMeterReplacement(
                    id = 200L,
                    supplyPointId = 1L,
                    oldMeterId = 1L,
                    newMeterId = 2L,
                    removedOn = "2026-03-01",
                    installedOn = "2026-03-01",
                    note = "Eichtausch",
                ),
            )
        } else {
            emptyList()
        }

        val replacementLinks = if (includeReadings) {
            listOf(
                BackupMeterReplacementRegister(
                    id = 201L,
                    replacementId = 200L,
                    oldRegisterId = 10L,
                    oldClosingReadingId = 101L,
                    oldClosingValue = "12717.0",
                    newRegisterId = 11L,
                    newOpeningReadingId = 102L,
                    newOpeningValue = "0.0",
                ),
            )
        } else {
            emptyList()
        }

        return MeterPulseBackupV1(
            schemaVersion = 1,
            exportedAtEpochMillis = 1_710_000_000_000L,
            appVersionName = "0.1.0",
            supplyPoints = listOf(
                BackupSupplyPoint(
                    id = 1L,
                    name = "Wärme Wohnung",
                    primaryMedium = "HEAT",
                    createdAtEpochMillis = 1_700_000_000_000L,
                ),
            ),
            meters = listOf(
                BackupMeter(
                    id = 1L,
                    supplyPointId = 1L,
                    name = "QUNDIS Alt",
                    meterType = "HEAT_KWH",
                    meterNumber = "Q-111",
                    location = "Flur",
                    rolloverDigits = 6,
                    installedOn = "2020-01-01",
                    removedOn = "2026-03-01",
                    isActive = false,
                    createdAtEpochMillis = 1_700_000_000_000L,
                ),
                BackupMeter(
                    id = 2L,
                    supplyPointId = 1L,
                    name = "QUNDIS Neu",
                    meterType = "HEAT_KWH",
                    meterNumber = "Q-222",
                    location = "Flur",
                    rolloverDigits = 6,
                    installedOn = "2026-03-01",
                    removedOn = null,
                    isActive = true,
                    createdAtEpochMillis = 1_705_000_000_000L,
                ),
            ),
            meterRegisters = listOf(
                BackupMeterRegister(
                    id = 10L,
                    meterId = 1L,
                    role = "HEAT_ENERGY",
                    obisCode = null,
                    medium = "HEAT",
                    unit = "KWH",
                    rolloverDigits = null,
                    sortOrder = 0,
                ),
                BackupMeterRegister(
                    id = 11L,
                    meterId = 2L,
                    role = "HEAT_ENERGY",
                    obisCode = null,
                    medium = "HEAT",
                    unit = "KWH",
                    rolloverDigits = null,
                    sortOrder = 0,
                ),
            ),
            readings = readings,
            meterReplacements = replacements,
            meterReplacementRegisters = replacementLinks,
            contracts = listOf(
                BackupContract(
                    id = 300L,
                    supplyPointId = 1L,
                    providerName = "Stadtwerke",
                    tariffName = "Fernwärme Basis",
                    contractNumber = "FW-42",
                    billingCycleStartMonth = 1,
                    billingCycleStartDay = 1,
                    prepaymentMonthsPerYear = 12,
                    isActive = true,
                    notes = null,
                    createdAtEpochMillis = 1_700_000_000_000L,
                ),
            ),
            tariffPeriods = listOf(
                BackupTariffPeriod(
                    id = 301L,
                    contractId = 300L,
                    validFrom = "2026-01-01",
                    validUntil = null,
                    basePriceEurPerMonth = "25.00",
                    monthlyPrepaymentEur = "95.00",
                    annualBonusEur = "0.00",
                    workPriceCtPerKwh = "12.50",
                    excludeWastewater = false,
                ),
            ),
        )
    }

    @Test
    fun `roundtrips full 8-table backup JSON without leaking paths or secrets`() {
        val original = validSampleBackup(includeReadings = true)
        val encoded = BackupSerializer.encode(original)

        assertFalse(encoded.contains("/data/"))
        assertFalse(encoded.contains("Authorization"))
        assertFalse(encoded.contains("homeAssistantToken"))

        val decoded = BackupSerializer.decode(encoded)
        assertTrue(decoded is BackupDecodeResult.Success)
        val restored = (decoded as BackupDecodeResult.Success).backup
        assertEquals(original, restored)

        val validation = BackupValidator.validate(restored)
        assertTrue(validation is BackupValidationResult.Valid)
        val summary = (validation as BackupValidationResult.Valid).summary
        assertEquals(1, summary.schemaVersion)
        assertEquals(2, summary.meterCount)
        assertEquals(3, summary.readingCount)
        assertEquals(1, summary.replacementCount)
        assertEquals(1, summary.contractCount)
        assertEquals(1, summary.photoReferenceCount)
    }

    @Test
    fun `accepts valid backup with zero readings`() {
        val backupNoReadings = validSampleBackup(includeReadings = false)
        val encoded = BackupSerializer.encode(backupNoReadings)
        val decoded = BackupSerializer.decode(encoded) as BackupDecodeResult.Success
        val validation = BackupValidator.validate(decoded.backup)
        assertTrue(validation is BackupValidationResult.Valid)
        assertEquals(0, (validation as BackupValidationResult.Valid).summary.readingCount)
    }

    @Test
    fun `rejects unsupported schema version and malformed JSON`() {
        val futureJson = """{"schemaVersion": 2, "exportedAtEpochMillis": 1, "appVersionName": "1.0"}"""
        val res = BackupSerializer.decode(futureJson)
        assertTrue(res is BackupDecodeResult.UnsupportedSchemaVersion)
        assertEquals(2, (res as BackupDecodeResult.UnsupportedSchemaVersion).foundVersion)

        assertTrue(BackupSerializer.decode("{}") is BackupDecodeResult.MalformedJson)
        assertTrue(BackupSerializer.decode("not json") is BackupDecodeResult.MalformedJson)
        assertTrue(BackupSerializer.decode("   ") is BackupDecodeResult.MalformedJson)
    }

    @Test
    fun `rejects broken foreign keys, unsafe absolute photo paths, and invalid enums`() {
        val brokenFk = validSampleBackup().copy(
            readings = listOf(
                BackupReading(
                    id = 1L,
                    registerId = 9999L, // nonexistent register
                    readingDate = "2026-01-01",
                    recordedAtEpochMillis = 1000L,
                    value = "100.0",
                    readingKind = "REGULAR",
                    isRollover = false,
                    reportedToProvider = false,
                    photoFileName = "/data/user/0/com.meterpulse.app/files/reading_photos/a.jpg",
                ),
            ),
            meterReplacementRegisters = emptyList(),
        )

        val result = BackupValidator.validate(brokenFk)
        assertTrue(result is BackupValidationResult.Invalid)
        val codes = (result as BackupValidationResult.Invalid).issues.map { it.code }
        assertTrue(BackupValidationIssueCode.BROKEN_FOREIGN_KEY in codes)
        assertTrue(BackupValidationIssueCode.UNSAFE_PHOTO_FILENAME in codes)

        assertFalse(BackupValidator.isSafePhotoFileName("../secret.jpg"))
        assertFalse(BackupValidator.isSafePhotoFileName("/data/local/a.jpg"))
        assertFalse(BackupValidator.isSafePhotoFileName("sub\\a.jpg"))
        assertTrue(BackupValidator.isSafePhotoFileName("reading_550e8400-e29b-41d4-a716-446655440000.jpg"))

        val badEnum = validSampleBackup().copy(
            meters = validSampleBackup().meters.map { it.copy(meterType = "UNKNOWN_METER") },
        )
        val enumResult = BackupValidator.validate(badEnum)
        assertTrue(enumResult is BackupValidationResult.Invalid)
        assertTrue(
            (enumResult as BackupValidationResult.Invalid).issues.any {
                it.code == BackupValidationIssueCode.INVALID_ENUM
            },
        )
    }
}
