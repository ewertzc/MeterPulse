package com.meterpulse.app.domain.backup

import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate

/**
 * Pure Kotlin referential & structural integrity validator executed before any Room restore transaction.
 */
object BackupValidator {

    private const val MAX_REPORTED_ISSUES = 50

    fun isSafePhotoFileName(fileName: String): Boolean {
        if (fileName.isBlank() || fileName.length > BackupLimits.MAX_PHOTO_FILENAME_LENGTH) return false
        if (fileName.contains('/') || fileName.contains('\\') || fileName.contains(':')) return false
        if (fileName.contains("..") || fileName.contains('\u0000')) return false
        if (fileName == "." || fileName.startsWith('.')) return false
        return fileName.all { ch ->
            ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '_' || ch == '-' || ch == '.'
        }
    }

    fun validate(backup: MeterPulseBackupV1): BackupValidationResult {
        val issues = mutableListOf<BackupValidationIssue>()
        fun addIssue(code: BackupValidationIssueCode, table: String, detail: String) {
            if (issues.size < MAX_REPORTED_ISSUES) {
                issues.add(BackupValidationIssue(code = code, table = table, detail = detail))
            }
        }

        if (backup.schemaVersion != BackupLimits.CURRENT_SCHEMA_VERSION) {
            addIssue(
                BackupValidationIssueCode.UNSUPPORTED_SCHEMA_VERSION,
                "metadata",
                "schemaVersion=${backup.schemaVersion}",
            )
        }

        val totalRecords = backup.supplyPoints.size +
            backup.meters.size +
            backup.meterRegisters.size +
            backup.readings.size +
            backup.meterReplacements.size +
            backup.meterReplacementRegisters.size +
            backup.contracts.size +
            backup.tariffPeriods.size
        if (totalRecords > BackupLimits.MAX_TOTAL_RECORDS) {
            addIssue(
                BackupValidationIssueCode.TOO_MANY_RECORDS,
                "metadata",
                "totalRecords=$totalRecords",
            )
        }

        // 1. Supply points
        val supplyPointIds = HashSet<Long>(backup.supplyPoints.size)
        for (sp in backup.supplyPoints) {
            if (sp.id <= 0L) addIssue(BackupValidationIssueCode.INVALID_PRIMARY_KEY, "supply_points", "id=${sp.id}")
            if (!supplyPointIds.add(sp.id)) {
                addIssue(BackupValidationIssueCode.DUPLICATE_PRIMARY_KEY, "supply_points", "id=${sp.id}")
            }
            if (sp.name.isBlank()) {
                addIssue(BackupValidationIssueCode.INVALID_RANGE, "supply_points", "id=${sp.id} blank name")
            }
            if (!isValidEnum<UtilityMedium>(sp.primaryMedium)) {
                addIssue(BackupValidationIssueCode.INVALID_ENUM, "supply_points", "primaryMedium=${sp.primaryMedium}")
            }
        }

        // 2. Meters
        val meterIds = HashSet<Long>(backup.meters.size)
        for (meter in backup.meters) {
            if (meter.id <= 0L) addIssue(BackupValidationIssueCode.INVALID_PRIMARY_KEY, "meters", "id=${meter.id}")
            if (!meterIds.add(meter.id)) {
                addIssue(BackupValidationIssueCode.DUPLICATE_PRIMARY_KEY, "meters", "id=${meter.id}")
            }
            if (meter.supplyPointId !in supplyPointIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "meters",
                    "meter=${meter.id} -> supplyPoint=${meter.supplyPointId}",
                )
            }
            if (meter.name.isBlank()) {
                addIssue(BackupValidationIssueCode.INVALID_RANGE, "meters", "id=${meter.id} blank name")
            }
            if (!isValidEnum<MeterType>(meter.meterType)) {
                addIssue(BackupValidationIssueCode.INVALID_ENUM, "meters", "meterType=${meter.meterType}")
            }
            if (meter.rolloverDigits != null && meter.rolloverDigits !in 1..12) {
                addIssue(
                    BackupValidationIssueCode.INVALID_RANGE,
                    "meters",
                    "meter=${meter.id} rolloverDigits=${meter.rolloverDigits}",
                )
            }
            val installedOn = meter.installedOn?.let { raw ->
                parseIsoDate(raw) ?: run {
                    addIssue(BackupValidationIssueCode.INVALID_DATE, "meters", "installedOn=$raw")
                    null
                }
            }
            val removedOn = meter.removedOn?.let { raw ->
                parseIsoDate(raw) ?: run {
                    addIssue(BackupValidationIssueCode.INVALID_DATE, "meters", "removedOn=$raw")
                    null
                }
            }
            if (installedOn != null && removedOn != null && removedOn.isBefore(installedOn)) {
                addIssue(
                    BackupValidationIssueCode.INVALID_RANGE,
                    "meters",
                    "meter=${meter.id} removedOn < installedOn",
                )
            }
        }

        // 3. Meter registers
        val registerIds = HashSet<Long>(backup.meterRegisters.size)
        val meterRolePairs = HashSet<Pair<Long, String>>(backup.meterRegisters.size)
        for (reg in backup.meterRegisters) {
            if (reg.id <= 0L) addIssue(BackupValidationIssueCode.INVALID_PRIMARY_KEY, "meter_registers", "id=${reg.id}")
            if (!registerIds.add(reg.id)) {
                addIssue(BackupValidationIssueCode.DUPLICATE_PRIMARY_KEY, "meter_registers", "id=${reg.id}")
            }
            if (reg.meterId !in meterIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "meter_registers",
                    "register=${reg.id} -> meter=${reg.meterId}",
                )
            }
            if (!meterRolePairs.add(reg.meterId to reg.role)) {
                addIssue(
                    BackupValidationIssueCode.DUPLICATE_REGISTER_ROLE,
                    "meter_registers",
                    "meter=${reg.meterId} role=${reg.role}",
                )
            }
            if (!isValidEnum<RegisterRole>(reg.role)) {
                addIssue(BackupValidationIssueCode.INVALID_ENUM, "meter_registers", "role=${reg.role}")
            }
            if (!isValidEnum<UtilityMedium>(reg.medium)) {
                addIssue(BackupValidationIssueCode.INVALID_ENUM, "meter_registers", "medium=${reg.medium}")
            }
            if (!isValidEnum<MeasurementUnit>(reg.unit)) {
                addIssue(BackupValidationIssueCode.INVALID_ENUM, "meter_registers", "unit=${reg.unit}")
            }
            if (reg.rolloverDigits != null && reg.rolloverDigits !in 1..12) {
                addIssue(
                    BackupValidationIssueCode.INVALID_RANGE,
                    "meter_registers",
                    "register=${reg.id} rolloverDigits=${reg.rolloverDigits}",
                )
            }
        }

        // 4. Readings
        val readingIds = HashSet<Long>(backup.readings.size)
        var photoRefCount = 0
        for (reading in backup.readings) {
            if (reading.id <= 0L) addIssue(BackupValidationIssueCode.INVALID_PRIMARY_KEY, "readings", "id=${reading.id}")
            if (!readingIds.add(reading.id)) {
                addIssue(BackupValidationIssueCode.DUPLICATE_PRIMARY_KEY, "readings", "id=${reading.id}")
            }
            if (reading.registerId !in registerIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "readings",
                    "reading=${reading.id} -> register=${reading.registerId}",
                )
            }
            if (parseIsoDate(reading.readingDate) == null) {
                addIssue(BackupValidationIssueCode.INVALID_DATE, "readings", "readingDate=${reading.readingDate}")
            }
            val decValue = parseDecimal(reading.value)
            if (decValue == null) {
                addIssue(BackupValidationIssueCode.INVALID_DECIMAL, "readings", "value=${reading.value}")
            } else if (decValue < BigDecimal.ZERO) {
                addIssue(BackupValidationIssueCode.INVALID_RANGE, "readings", "reading=${reading.id} negative value")
            }
            if (!isValidEnum<ReadingKind>(reading.readingKind)) {
                addIssue(BackupValidationIssueCode.INVALID_ENUM, "readings", "readingKind=${reading.readingKind}")
            }
            val photoName = reading.photoFileName
            if (photoName != null) {
                if (!isSafePhotoFileName(photoName)) {
                    addIssue(
                        BackupValidationIssueCode.UNSAFE_PHOTO_FILENAME,
                        "readings",
                        "reading=${reading.id} photoFileName",
                    )
                } else {
                    photoRefCount++
                }
            }
        }

        // 5. Meter replacements
        val replacementIds = HashSet<Long>(backup.meterReplacements.size)
        for (rep in backup.meterReplacements) {
            if (rep.id <= 0L) {
                addIssue(BackupValidationIssueCode.INVALID_PRIMARY_KEY, "meter_replacements", "id=${rep.id}")
            }
            if (!replacementIds.add(rep.id)) {
                addIssue(BackupValidationIssueCode.DUPLICATE_PRIMARY_KEY, "meter_replacements", "id=${rep.id}")
            }
            if (rep.supplyPointId !in supplyPointIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "meter_replacements",
                    "replacement=${rep.id} -> supplyPoint=${rep.supplyPointId}",
                )
            }
            if (rep.oldMeterId !in meterIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "meter_replacements",
                    "replacement=${rep.id} -> oldMeter=${rep.oldMeterId}",
                )
            }
            if (rep.newMeterId !in meterIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "meter_replacements",
                    "replacement=${rep.id} -> newMeter=${rep.newMeterId}",
                )
            }
            if (rep.oldMeterId == rep.newMeterId) {
                addIssue(
                    BackupValidationIssueCode.INVALID_RANGE,
                    "meter_replacements",
                    "replacement=${rep.id} oldMeterId == newMeterId",
                )
            }
            if (parseIsoDate(rep.removedOn) == null) {
                addIssue(BackupValidationIssueCode.INVALID_DATE, "meter_replacements", "removedOn=${rep.removedOn}")
            }
            if (parseIsoDate(rep.installedOn) == null) {
                addIssue(BackupValidationIssueCode.INVALID_DATE, "meter_replacements", "installedOn=${rep.installedOn}")
            }
        }

        // 6. Meter replacement register links
        val repRegIds = HashSet<Long>(backup.meterReplacementRegisters.size)
        for (link in backup.meterReplacementRegisters) {
            if (link.id <= 0L) {
                addIssue(BackupValidationIssueCode.INVALID_PRIMARY_KEY, "meter_replacement_registers", "id=${link.id}")
            }
            if (!repRegIds.add(link.id)) {
                addIssue(BackupValidationIssueCode.DUPLICATE_PRIMARY_KEY, "meter_replacement_registers", "id=${link.id}")
            }
            if (link.replacementId !in replacementIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "meter_replacement_registers",
                    "link=${link.id} -> replacement=${link.replacementId}",
                )
            }
            if (link.oldRegisterId != null && link.oldRegisterId !in registerIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "meter_replacement_registers",
                    "link=${link.id} -> oldRegister=${link.oldRegisterId}",
                )
            }
            if (link.newRegisterId != null && link.newRegisterId !in registerIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "meter_replacement_registers",
                    "link=${link.id} -> newRegister=${link.newRegisterId}",
                )
            }
            if (link.oldClosingReadingId != null && link.oldClosingReadingId !in readingIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "meter_replacement_registers",
                    "link=${link.id} -> oldClosingReading=${link.oldClosingReadingId}",
                )
            }
            if (link.newOpeningReadingId != null && link.newOpeningReadingId !in readingIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "meter_replacement_registers",
                    "link=${link.id} -> newOpeningReading=${link.newOpeningReadingId}",
                )
            }
            if (link.oldClosingValue != null && parseDecimal(link.oldClosingValue) == null) {
                addIssue(
                    BackupValidationIssueCode.INVALID_DECIMAL,
                    "meter_replacement_registers",
                    "oldClosingValue=${link.oldClosingValue}",
                )
            }
            if (link.newOpeningValue != null && parseDecimal(link.newOpeningValue) == null) {
                addIssue(
                    BackupValidationIssueCode.INVALID_DECIMAL,
                    "meter_replacement_registers",
                    "newOpeningValue=${link.newOpeningValue}",
                )
            }
        }

        // 7. Contracts
        val contractIds = HashSet<Long>(backup.contracts.size)
        for (contract in backup.contracts) {
            if (contract.id <= 0L) {
                addIssue(BackupValidationIssueCode.INVALID_PRIMARY_KEY, "contracts", "id=${contract.id}")
            }
            if (!contractIds.add(contract.id)) {
                addIssue(BackupValidationIssueCode.DUPLICATE_PRIMARY_KEY, "contracts", "id=${contract.id}")
            }
            if (contract.supplyPointId !in supplyPointIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "contracts",
                    "contract=${contract.id} -> supplyPoint=${contract.supplyPointId}",
                )
            }
            if (contract.billingCycleStartMonth !in 1..12 ||
                contract.billingCycleStartDay !in 1..31 ||
                contract.prepaymentMonthsPerYear !in 1..12
            ) {
                addIssue(
                    BackupValidationIssueCode.INVALID_RANGE,
                    "contracts",
                    "contract=${contract.id} invalid billing cycle",
                )
            }
        }

        // 8. Tariff periods
        val periodIds = HashSet<Long>(backup.tariffPeriods.size)
        for (period in backup.tariffPeriods) {
            if (period.id <= 0L) {
                addIssue(BackupValidationIssueCode.INVALID_PRIMARY_KEY, "tariff_periods", "id=${period.id}")
            }
            if (!periodIds.add(period.id)) {
                addIssue(BackupValidationIssueCode.DUPLICATE_PRIMARY_KEY, "tariff_periods", "id=${period.id}")
            }
            if (period.contractId !in contractIds) {
                addIssue(
                    BackupValidationIssueCode.BROKEN_FOREIGN_KEY,
                    "tariff_periods",
                    "period=${period.id} -> contract=${period.contractId}",
                )
            }
            val validFrom = parseIsoDate(period.validFrom)
            if (validFrom == null) {
                addIssue(BackupValidationIssueCode.INVALID_DATE, "tariff_periods", "validFrom=${period.validFrom}")
            }
            val validUntil = period.validUntil?.let { raw ->
                parseIsoDate(raw) ?: run {
                    addIssue(BackupValidationIssueCode.INVALID_DATE, "tariff_periods", "validUntil=$raw")
                    null
                }
            }
            if (validFrom != null && validUntil != null && validUntil.isBefore(validFrom)) {
                addIssue(
                    BackupValidationIssueCode.INVALID_RANGE,
                    "tariff_periods",
                    "period=${period.id} validUntil < validFrom",
                )
            }
            val requiredDecimals = listOf(
                "basePriceEurPerMonth" to period.basePriceEurPerMonth,
                "monthlyPrepaymentEur" to period.monthlyPrepaymentEur,
                "annualBonusEur" to period.annualBonusEur,
            )
            for ((field, raw) in requiredDecimals) {
                val parsed = parseDecimal(raw)
                if (parsed == null) {
                    addIssue(BackupValidationIssueCode.INVALID_DECIMAL, "tariff_periods", "$field=$raw")
                } else if (parsed < BigDecimal.ZERO) {
                    addIssue(BackupValidationIssueCode.INVALID_RANGE, "tariff_periods", "$field negative")
                }
            }
            val optionalDecimals = listOf(
                "workPriceCtPerKwh" to period.workPriceCtPerKwh,
                "workPriceHtCtPerKwh" to period.workPriceHtCtPerKwh,
                "workPriceNtCtPerKwh" to period.workPriceNtCtPerKwh,
                "feedInTariffCtPerKwh" to period.feedInTariffCtPerKwh,
                "gasZFactor" to period.gasZFactor,
                "gasCalorificValueHs" to period.gasCalorificValueHs,
                "waterPriceEurPerM3" to period.waterPriceEurPerM3,
                "wastewaterPriceEurPerM3" to period.wastewaterPriceEurPerM3,
            )
            for ((field, raw) in optionalDecimals) {
                if (raw != null) {
                    val parsed = parseDecimal(raw)
                    if (parsed == null) {
                        addIssue(BackupValidationIssueCode.INVALID_DECIMAL, "tariff_periods", "$field=$raw")
                    } else if (parsed < BigDecimal.ZERO) {
                        addIssue(BackupValidationIssueCode.INVALID_RANGE, "tariff_periods", "$field negative")
                    }
                }
            }
        }

        if (issues.isNotEmpty()) {
            return BackupValidationResult.Invalid(issues)
        }

        return BackupValidationResult.Valid(
            BackupSummary(
                schemaVersion = backup.schemaVersion,
                exportedAtEpochMillis = backup.exportedAtEpochMillis,
                appVersionName = backup.appVersionName,
                supplyPointCount = backup.supplyPoints.size,
                meterCount = backup.meters.size,
                registerCount = backup.meterRegisters.size,
                readingCount = backup.readings.size,
                replacementCount = backup.meterReplacements.size,
                contractCount = backup.contracts.size,
                tariffPeriodCount = backup.tariffPeriods.size,
                photoReferenceCount = photoRefCount,
            ),
        )
    }

    private inline fun <reified T : Enum<T>> isValidEnum(raw: String): Boolean =
        enumValues<T>().any { it.name == raw }

    private fun parseIsoDate(raw: String): LocalDate? =
        runCatching { LocalDate.parse(raw) }.getOrNull()

    private fun parseDecimal(raw: String): BigDecimal? =
        runCatching { BigDecimal(raw) }.getOrNull()
}
