package com.meterpulse.app.data.backup

import android.net.Uri
import com.meterpulse.app.BuildConfig
import com.meterpulse.app.data.csv.SafBoundedIo
import com.meterpulse.app.data.csv.SafReadTextResult
import com.meterpulse.app.data.local.dao.BackupDao
import com.meterpulse.app.data.local.entity.ContractEntity
import com.meterpulse.app.data.local.entity.MeterEntity
import com.meterpulse.app.data.local.entity.MeterRegisterEntity
import com.meterpulse.app.data.local.entity.MeterReplacementEntity
import com.meterpulse.app.data.local.entity.MeterReplacementRegisterEntity
import com.meterpulse.app.data.local.entity.ReadingEntity
import com.meterpulse.app.data.local.entity.SupplyPointEntity
import com.meterpulse.app.data.local.entity.TariffPeriodEntity
import com.meterpulse.app.data.ocr.ReadingPhotoStorage
import com.meterpulse.app.domain.backup.AutoBackupPolicy
import com.meterpulse.app.domain.backup.AutoBackupStatus
import com.meterpulse.app.domain.backup.BackupContract
import com.meterpulse.app.domain.backup.BackupDecodeResult
import com.meterpulse.app.domain.backup.BackupLimits
import com.meterpulse.app.domain.backup.BackupMeter
import com.meterpulse.app.domain.backup.BackupMeterRegister
import com.meterpulse.app.domain.backup.BackupMeterReplacement
import com.meterpulse.app.domain.backup.BackupMeterReplacementRegister
import com.meterpulse.app.domain.backup.BackupReading
import com.meterpulse.app.domain.backup.BackupSerializer
import com.meterpulse.app.domain.backup.BackupSummary
import com.meterpulse.app.domain.backup.BackupSupplyPoint
import com.meterpulse.app.domain.backup.BackupTariffPeriod
import com.meterpulse.app.domain.backup.BackupValidationIssue
import com.meterpulse.app.domain.backup.BackupValidationResult
import com.meterpulse.app.domain.backup.BackupValidator
import com.meterpulse.app.domain.backup.MeterPulseBackupV1
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.domain.repository.AutoBackupRepository
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.domain.widget.WidgetRefresher
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface BackupExportResult {
    data class Success(val summary: BackupSummary) : BackupExportResult
    data class Failure(val reason: String?) : BackupExportResult
}

sealed interface AutoBackupExecutionResult {
    data class Success(
        val fileName: String,
        val summary: BackupSummary,
        val prunedCount: Int,
    ) : AutoBackupExecutionResult

    data class PermissionRevoked(val reason: String?) : AutoBackupExecutionResult
    data class WriteError(val reason: String?) : AutoBackupExecutionResult
}

sealed interface BackupInspectResult {
    data class Ready(
        val backup: MeterPulseBackupV1,
        val summary: BackupSummary,
        val missingLocalPhotoCount: Int,
        val displayName: String?,
    ) : BackupInspectResult

    data class FileTooLarge(val maxBytes: Long) : BackupInspectResult
    data object EmptyFile : BackupInspectResult
    data class UnsupportedSchemaVersion(val foundVersion: Int) : BackupInspectResult
    data class MalformedJson(val reason: String) : BackupInspectResult
    data class ValidationFailed(val issues: List<BackupValidationIssue>) : BackupInspectResult
    data class ReadError(val reason: String?) : BackupInspectResult
}

sealed interface BackupRestoreResult {
    data class Success(
        val summary: BackupSummary,
        val clearedPhotoReferenceCount: Int,
    ) : BackupRestoreResult

    data class Failure(val reason: String?) : BackupRestoreResult
}

@Singleton
class LocalBackupRepository @Inject constructor(
    private val backupDao: BackupDao,
    private val safIo: SafBoundedIo,
    private val safTreeStore: SafTreeBackupStore,
    private val autoBackupRepository: AutoBackupRepository,
    private val photoStorage: ReadingPhotoStorage,
    private val timeProvider: TimeProvider,
    private val widgetRefresher: WidgetRefresher,
) {

    suspend fun exportBackupToUri(uri: Uri): BackupExportResult = withContext(Dispatchers.IO) {
        val snapshot = createSnapshot()
        val encoded = BackupSerializer.encode(snapshot)
        safIo.writeUtf8(uri) { writer ->
            writer.write(encoded)
        }.fold(
            onSuccess = {
                autoBackupRepository.recordManualBackupSuccess(snapshot.exportedAtEpochMillis)
                BackupExportResult.Success(summary = buildSummary(snapshot))
            },
            onFailure = { error -> BackupExportResult.Failure(error.message) },
        )
    }

    /**
     * Writes an automatic versioned JSON backup into the persisted SAF folder using the exact
     * same zero-secret [createSnapshot] + [BackupSerializer.encode] pipeline as manual export,
     * then prunes strictly whitelisted excess auto-backups ONLY after write succeeds.
     */
    suspend fun exportAutoBackupToTree(
        treeUri: Uri,
        retentionCount: Int,
    ): AutoBackupExecutionResult = withContext(Dispatchers.IO) {
        val snapshot = createSnapshot()
        val encoded = BackupSerializer.encode(snapshot)
        val localTimestamp = LocalDateTime.ofInstant(
            Instant.ofEpochMilli(snapshot.exportedAtEpochMillis),
            ZoneId.systemDefault(),
        )
        val fileName = AutoBackupPolicy.formatAutoBackupFileName(localTimestamp)

        when (
            val writeOutcome = safTreeStore.writeAndRotate(
                treeUri = treeUri,
                fileName = fileName,
                utf8JsonPayload = encoded,
                retentionCount = retentionCount,
            )
        ) {
            is SafTreeWriteResult.Success -> {
                autoBackupRepository.recordAutoBackupOutcome(
                    status = AutoBackupStatus.SUCCESS,
                    epochMillis = snapshot.exportedAtEpochMillis,
                )
                AutoBackupExecutionResult.Success(
                    fileName = writeOutcome.fileName,
                    summary = buildSummary(snapshot),
                    prunedCount = writeOutcome.prunedCount,
                )
            }
            is SafTreeWriteResult.PermissionRevoked -> {
                autoBackupRepository.recordAutoBackupOutcome(
                    status = AutoBackupStatus.PERMISSION_REVOKED,
                    epochMillis = snapshot.exportedAtEpochMillis,
                    errorDetail = writeOutcome.reason,
                )
                AutoBackupExecutionResult.PermissionRevoked(writeOutcome.reason)
            }
            is SafTreeWriteResult.WriteError -> {
                autoBackupRepository.recordAutoBackupOutcome(
                    status = AutoBackupStatus.WRITE_ERROR,
                    epochMillis = snapshot.exportedAtEpochMillis,
                    errorDetail = writeOutcome.reason,
                )
                AutoBackupExecutionResult.WriteError(writeOutcome.reason)
            }
        }
    }

    private fun buildSummary(snapshot: MeterPulseBackupV1): BackupSummary = BackupSummary(
        schemaVersion = snapshot.schemaVersion,
        exportedAtEpochMillis = snapshot.exportedAtEpochMillis,
        appVersionName = snapshot.appVersionName,
        supplyPointCount = snapshot.supplyPoints.size,
        meterCount = snapshot.meters.size,
        registerCount = snapshot.meterRegisters.size,
        readingCount = snapshot.readings.size,
        replacementCount = snapshot.meterReplacements.size,
        contractCount = snapshot.contracts.size,
        tariffPeriodCount = snapshot.tariffPeriods.size,
        photoReferenceCount = snapshot.readings.count { it.photoFileName != null },
    )

    suspend fun inspectBackupFromUri(uri: Uri): BackupInspectResult = withContext(Dispatchers.IO) {
        when (val readResult = safIo.readUtf8Bounded(uri = uri, maxBytes = BackupLimits.MAX_BACKUP_BYTES)) {
            is SafReadTextResult.TooLarge -> BackupInspectResult.FileTooLarge(readResult.maxBytes)
            SafReadTextResult.Empty -> BackupInspectResult.EmptyFile
            is SafReadTextResult.Error -> BackupInspectResult.ReadError(readResult.message)
            is SafReadTextResult.Success -> {
                when (val decoded = BackupSerializer.decode(readResult.text)) {
                    is BackupDecodeResult.UnsupportedSchemaVersion ->
                        BackupInspectResult.UnsupportedSchemaVersion(decoded.foundVersion)

                    is BackupDecodeResult.MalformedJson ->
                        BackupInspectResult.MalformedJson(decoded.reason)

                    is BackupDecodeResult.Success -> {
                        when (val validation = BackupValidator.validate(decoded.backup)) {
                            is BackupValidationResult.Invalid ->
                                BackupInspectResult.ValidationFailed(validation.issues)

                            is BackupValidationResult.Valid -> {
                                val missingPhotos = decoded.backup.readings.count { reading ->
                                    val name = reading.photoFileName
                                    name != null && photoStorage.resolveExistingCommittedPhotoPath(name) == null
                                }
                                BackupInspectResult.Ready(
                                    backup = decoded.backup,
                                    summary = validation.summary,
                                    missingLocalPhotoCount = missingPhotos,
                                    displayName = readResult.displayName,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    suspend fun restoreBackup(backup: MeterPulseBackupV1): BackupRestoreResult = withContext(Dispatchers.IO) {
        val validation = BackupValidator.validate(backup)
        if (validation !is BackupValidationResult.Valid) {
            return@withContext BackupRestoreResult.Failure("Backup failed integrity validation")
        }

        runCatching {
            val supplyPoints = backup.supplyPoints.map { sp ->
                SupplyPointEntity(
                    id = sp.id,
                    name = sp.name,
                    primaryMedium = UtilityMedium.valueOf(sp.primaryMedium),
                    createdAtEpochMillis = sp.createdAtEpochMillis,
                )
            }
            val meters = backup.meters.map { m ->
                MeterEntity(
                    id = m.id,
                    supplyPointId = m.supplyPointId,
                    name = m.name,
                    meterType = MeterType.valueOf(m.meterType),
                    meterNumber = m.meterNumber,
                    location = m.location,
                    rolloverDigits = m.rolloverDigits,
                    installedOn = m.installedOn?.let(LocalDate::parse),
                    removedOn = m.removedOn?.let(LocalDate::parse),
                    isActive = m.isActive,
                    createdAtEpochMillis = m.createdAtEpochMillis,
                )
            }
            val registers = backup.meterRegisters.map { r ->
                MeterRegisterEntity(
                    id = r.id,
                    meterId = r.meterId,
                    role = RegisterRole.valueOf(r.role),
                    obisCode = r.obisCode,
                    medium = UtilityMedium.valueOf(r.medium),
                    unit = MeasurementUnit.valueOf(r.unit),
                    rolloverDigits = r.rolloverDigits,
                    sortOrder = r.sortOrder,
                )
            }

            var clearedPhotos = 0
            val readings = backup.readings.map { rd ->
                val resolvedPhoto = if (rd.photoFileName != null) {
                    val existing = photoStorage.resolveExistingCommittedPhotoPath(rd.photoFileName)
                    if (existing == null) clearedPhotos++
                    existing
                } else {
                    null
                }
                ReadingEntity(
                    id = rd.id,
                    registerId = rd.registerId,
                    readingDate = LocalDate.parse(rd.readingDate),
                    recordedAtEpochMillis = rd.recordedAtEpochMillis,
                    value = BigDecimal(rd.value),
                    readingKind = ReadingKind.valueOf(rd.readingKind),
                    isRollover = rd.isRollover,
                    note = rd.note,
                    reportedToProvider = rd.reportedToProvider,
                    photoPath = resolvedPhoto,
                )
            }

            val replacements = backup.meterReplacements.map { rep ->
                MeterReplacementEntity(
                    id = rep.id,
                    supplyPointId = rep.supplyPointId,
                    oldMeterId = rep.oldMeterId,
                    newMeterId = rep.newMeterId,
                    removedOn = LocalDate.parse(rep.removedOn),
                    installedOn = LocalDate.parse(rep.installedOn),
                    note = rep.note,
                )
            }
            val replacementRegisters = backup.meterReplacementRegisters.map { link ->
                MeterReplacementRegisterEntity(
                    id = link.id,
                    replacementId = link.replacementId,
                    oldRegisterId = link.oldRegisterId,
                    oldClosingReadingId = link.oldClosingReadingId,
                    oldClosingValue = link.oldClosingValue?.let(::BigDecimal),
                    newRegisterId = link.newRegisterId,
                    newOpeningReadingId = link.newOpeningReadingId,
                    newOpeningValue = link.newOpeningValue?.let(::BigDecimal),
                )
            }
            val contracts = backup.contracts.map { c ->
                ContractEntity(
                    id = c.id,
                    supplyPointId = c.supplyPointId,
                    providerName = c.providerName,
                    tariffName = c.tariffName,
                    contractNumber = c.contractNumber,
                    billingCycleStartMonth = c.billingCycleStartMonth,
                    billingCycleStartDay = c.billingCycleStartDay,
                    prepaymentMonthsPerYear = c.prepaymentMonthsPerYear,
                    isActive = c.isActive,
                    notes = c.notes,
                    createdAtEpochMillis = c.createdAtEpochMillis,
                )
            }
            val tariffPeriods = backup.tariffPeriods.map { p ->
                TariffPeriodEntity(
                    id = p.id,
                    contractId = p.contractId,
                    validFrom = LocalDate.parse(p.validFrom),
                    validUntil = p.validUntil?.let(LocalDate::parse),
                    basePriceEurPerMonth = BigDecimal(p.basePriceEurPerMonth),
                    monthlyPrepaymentEur = BigDecimal(p.monthlyPrepaymentEur),
                    annualBonusEur = BigDecimal(p.annualBonusEur),
                    workPriceCtPerKwh = p.workPriceCtPerKwh?.let(::BigDecimal),
                    workPriceHtCtPerKwh = p.workPriceHtCtPerKwh?.let(::BigDecimal),
                    workPriceNtCtPerKwh = p.workPriceNtCtPerKwh?.let(::BigDecimal),
                    feedInTariffCtPerKwh = p.feedInTariffCtPerKwh?.let(::BigDecimal),
                    gasZFactor = p.gasZFactor?.let(::BigDecimal),
                    gasCalorificValueHs = p.gasCalorificValueHs?.let(::BigDecimal),
                    waterPriceEurPerM3 = p.waterPriceEurPerM3?.let(::BigDecimal),
                    wastewaterPriceEurPerM3 = p.wastewaterPriceEurPerM3?.let(::BigDecimal),
                    excludeWastewater = p.excludeWastewater,
                )
            }

            backupDao.replaceAllData(
                supplyPoints = supplyPoints,
                meters = meters,
                meterRegisters = registers,
                readings = readings,
                meterReplacements = replacements,
                meterReplacementRegisters = replacementRegisters,
                contracts = contracts,
                tariffPeriods = tariffPeriods,
            )
            widgetRefresher.requestRefresh()

            BackupRestoreResult.Success(
                summary = validation.summary,
                clearedPhotoReferenceCount = clearedPhotos,
            )
        }.getOrElse { error ->
            BackupRestoreResult.Failure(error.message)
        }
    }

    private suspend fun createSnapshot(): MeterPulseBackupV1 {
        val supplyPoints = backupDao.getAllSupplyPoints().map { sp ->
            BackupSupplyPoint(
                id = sp.id,
                name = sp.name,
                primaryMedium = sp.primaryMedium.name,
                createdAtEpochMillis = sp.createdAtEpochMillis,
            )
        }
        val meters = backupDao.getAllMeters().map { m ->
            BackupMeter(
                id = m.id,
                supplyPointId = m.supplyPointId,
                name = m.name,
                meterType = m.meterType.name,
                meterNumber = m.meterNumber,
                location = m.location,
                rolloverDigits = m.rolloverDigits,
                installedOn = m.installedOn?.toString(),
                removedOn = m.removedOn?.toString(),
                isActive = m.isActive,
                createdAtEpochMillis = m.createdAtEpochMillis,
            )
        }
        val registers = backupDao.getAllMeterRegisters().map { r ->
            BackupMeterRegister(
                id = r.id,
                meterId = r.meterId,
                role = r.role.name,
                obisCode = r.obisCode,
                medium = r.medium.name,
                unit = r.unit.name,
                rolloverDigits = r.rolloverDigits,
                sortOrder = r.sortOrder,
            )
        }
        val readings = backupDao.getAllReadings().map { rd ->
            BackupReading(
                id = rd.id,
                registerId = rd.registerId,
                readingDate = rd.readingDate.toString(),
                recordedAtEpochMillis = rd.recordedAtEpochMillis,
                value = rd.value.toPlainString(),
                readingKind = rd.readingKind.name,
                isRollover = rd.isRollover,
                note = rd.note,
                reportedToProvider = rd.reportedToProvider,
                photoFileName = photoStorage.extractSafeCommittedFileName(rd.photoPath),
            )
        }
        val replacements = backupDao.getAllMeterReplacements().map { rep ->
            BackupMeterReplacement(
                id = rep.id,
                supplyPointId = rep.supplyPointId,
                oldMeterId = rep.oldMeterId,
                newMeterId = rep.newMeterId,
                removedOn = rep.removedOn.toString(),
                installedOn = rep.installedOn.toString(),
                note = rep.note,
            )
        }
        val replacementRegisters = backupDao.getAllMeterReplacementRegisters().map { link ->
            BackupMeterReplacementRegister(
                id = link.id,
                replacementId = link.replacementId,
                oldRegisterId = link.oldRegisterId,
                oldClosingReadingId = link.oldClosingReadingId,
                oldClosingValue = link.oldClosingValue?.toPlainString(),
                newRegisterId = link.newRegisterId,
                newOpeningReadingId = link.newOpeningReadingId,
                newOpeningValue = link.newOpeningValue?.toPlainString(),
            )
        }
        val contracts = backupDao.getAllContracts().map { c ->
            BackupContract(
                id = c.id,
                supplyPointId = c.supplyPointId,
                providerName = c.providerName,
                tariffName = c.tariffName,
                contractNumber = c.contractNumber,
                billingCycleStartMonth = c.billingCycleStartMonth,
                billingCycleStartDay = c.billingCycleStartDay,
                prepaymentMonthsPerYear = c.prepaymentMonthsPerYear,
                isActive = c.isActive,
                notes = c.notes,
                createdAtEpochMillis = c.createdAtEpochMillis,
            )
        }
        val tariffPeriods = backupDao.getAllTariffPeriods().map { p ->
            BackupTariffPeriod(
                id = p.id,
                contractId = p.contractId,
                validFrom = p.validFrom.toString(),
                validUntil = p.validUntil?.toString(),
                basePriceEurPerMonth = p.basePriceEurPerMonth.toPlainString(),
                monthlyPrepaymentEur = p.monthlyPrepaymentEur.toPlainString(),
                annualBonusEur = p.annualBonusEur.toPlainString(),
                workPriceCtPerKwh = p.workPriceCtPerKwh?.toPlainString(),
                workPriceHtCtPerKwh = p.workPriceHtCtPerKwh?.toPlainString(),
                workPriceNtCtPerKwh = p.workPriceNtCtPerKwh?.toPlainString(),
                feedInTariffCtPerKwh = p.feedInTariffCtPerKwh?.toPlainString(),
                gasZFactor = p.gasZFactor?.toPlainString(),
                gasCalorificValueHs = p.gasCalorificValueHs?.toPlainString(),
                waterPriceEurPerM3 = p.waterPriceEurPerM3?.toPlainString(),
                wastewaterPriceEurPerM3 = p.wastewaterPriceEurPerM3?.toPlainString(),
                excludeWastewater = p.excludeWastewater,
            )
        }

        return MeterPulseBackupV1(
            schemaVersion = BackupLimits.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMillis = timeProvider.nowEpochMillis(),
            appVersionName = BuildConfig.VERSION_NAME,
            supplyPoints = supplyPoints,
            meters = meters,
            meterRegisters = registers,
            readings = readings,
            meterReplacements = replacements,
            meterReplacementRegisters = replacementRegisters,
            contracts = contracts,
            tariffPeriods = tariffPeriods,
        )
    }
}
