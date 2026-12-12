package com.meterpulse.app.domain.backup

import kotlinx.serialization.Serializable

object BackupLimits {
    const val CURRENT_SCHEMA_VERSION: Int = 1
    const val MAX_BACKUP_BYTES: Long = 20L * 1024L * 1024L // 20 MB
    const val MAX_TOTAL_RECORDS: Int = 200_000
    const val MAX_PHOTO_FILENAME_LENGTH: Int = 128
}

/**
 * Versioned, 100% offline JSON snapshot covering all 8 Room v1 tables.
 * Strictly excludes credentials, Home Assistant tokens, DataStore secrets, and absolute private file paths.
 */
@Serializable
data class MeterPulseBackupV1(
    val schemaVersion: Int,
    val exportedAtEpochMillis: Long,
    val appVersionName: String,
    val supplyPoints: List<BackupSupplyPoint> = emptyList(),
    val meters: List<BackupMeter> = emptyList(),
    val meterRegisters: List<BackupMeterRegister> = emptyList(),
    val readings: List<BackupReading> = emptyList(),
    val meterReplacements: List<BackupMeterReplacement> = emptyList(),
    val meterReplacementRegisters: List<BackupMeterReplacementRegister> = emptyList(),
    val contracts: List<BackupContract> = emptyList(),
    val tariffPeriods: List<BackupTariffPeriod> = emptyList(),
)

@Serializable
data class BackupSupplyPoint(
    val id: Long,
    val name: String,
    val primaryMedium: String,
    val createdAtEpochMillis: Long,
)

@Serializable
data class BackupMeter(
    val id: Long,
    val supplyPointId: Long,
    val name: String,
    val meterType: String,
    val meterNumber: String,
    val location: String? = null,
    val rolloverDigits: Int? = null,
    val installedOn: String? = null,
    val removedOn: String? = null,
    val isActive: Boolean,
    val createdAtEpochMillis: Long,
)

@Serializable
data class BackupMeterRegister(
    val id: Long,
    val meterId: Long,
    val role: String,
    val obisCode: String? = null,
    val medium: String,
    val unit: String,
    val rolloverDigits: Int? = null,
    val sortOrder: Int,
)

@Serializable
data class BackupReading(
    val id: Long,
    val registerId: Long,
    val readingDate: String,
    val recordedAtEpochMillis: Long,
    val value: String,
    val readingKind: String,
    val isRollover: Boolean,
    val note: String? = null,
    val reportedToProvider: Boolean,
    /** Safe single-segment filename inside private app storage (never an absolute filesystem path). */
    val photoFileName: String? = null,
)

@Serializable
data class BackupMeterReplacement(
    val id: Long,
    val supplyPointId: Long,
    val oldMeterId: Long,
    val newMeterId: Long,
    val removedOn: String,
    val installedOn: String,
    val note: String? = null,
)

@Serializable
data class BackupMeterReplacementRegister(
    val id: Long,
    val replacementId: Long,
    val oldRegisterId: Long? = null,
    val oldClosingReadingId: Long? = null,
    val oldClosingValue: String? = null,
    val newRegisterId: Long? = null,
    val newOpeningReadingId: Long? = null,
    val newOpeningValue: String? = null,
)

@Serializable
data class BackupContract(
    val id: Long,
    val supplyPointId: Long,
    val providerName: String,
    val tariffName: String,
    val contractNumber: String? = null,
    val billingCycleStartMonth: Int,
    val billingCycleStartDay: Int,
    val prepaymentMonthsPerYear: Int,
    val isActive: Boolean,
    val notes: String? = null,
    val createdAtEpochMillis: Long,
)

@Serializable
data class BackupTariffPeriod(
    val id: Long,
    val contractId: Long,
    val validFrom: String,
    val validUntil: String? = null,
    val basePriceEurPerMonth: String,
    val monthlyPrepaymentEur: String,
    val annualBonusEur: String,
    val workPriceCtPerKwh: String? = null,
    val workPriceHtCtPerKwh: String? = null,
    val workPriceNtCtPerKwh: String? = null,
    val feedInTariffCtPerKwh: String? = null,
    val gasZFactor: String? = null,
    val gasCalorificValueHs: String? = null,
    val waterPriceEurPerM3: String? = null,
    val wastewaterPriceEurPerM3: String? = null,
    val excludeWastewater: Boolean,
)

data class BackupSummary(
    val schemaVersion: Int,
    val exportedAtEpochMillis: Long,
    val appVersionName: String,
    val supplyPointCount: Int,
    val meterCount: Int,
    val registerCount: Int,
    val readingCount: Int,
    val replacementCount: Int,
    val contractCount: Int,
    val tariffPeriodCount: Int,
    val photoReferenceCount: Int,
)

enum class BackupValidationIssueCode {
    UNSUPPORTED_SCHEMA_VERSION,
    TOO_MANY_RECORDS,
    INVALID_PRIMARY_KEY,
    DUPLICATE_PRIMARY_KEY,
    DUPLICATE_REGISTER_ROLE,
    BROKEN_FOREIGN_KEY,
    INVALID_ENUM,
    INVALID_DATE,
    INVALID_DECIMAL,
    INVALID_RANGE,
    UNSAFE_PHOTO_FILENAME,
}

data class BackupValidationIssue(
    val code: BackupValidationIssueCode,
    val table: String,
    val detail: String,
)

sealed interface BackupValidationResult {
    data class Valid(val summary: BackupSummary) : BackupValidationResult
    data class Invalid(val issues: List<BackupValidationIssue>) : BackupValidationResult
}

sealed interface BackupDecodeResult {
    data class Success(val backup: MeterPulseBackupV1) : BackupDecodeResult
    data class UnsupportedSchemaVersion(val foundVersion: Int) : BackupDecodeResult
    data class MalformedJson(val reason: String) : BackupDecodeResult
}
