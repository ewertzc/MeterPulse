package com.meterpulse.app.data.csv

import android.net.Uri
import com.meterpulse.app.data.backup.AutoBackupWorkScheduler
import com.meterpulse.app.data.local.dao.BackupDao
import com.meterpulse.app.data.local.entity.ReadingEntity
import com.meterpulse.app.data.mapper.toDomain
import com.meterpulse.app.domain.csv.CsvExportOptions
import com.meterpulse.app.domain.csv.CsvExportRow
import com.meterpulse.app.domain.csv.CsvExporter
import com.meterpulse.app.domain.csv.CsvLimits
import com.meterpulse.app.domain.csv.CsvPlannedReading
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.domain.widget.WidgetRefresher
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CsvImportContextSnapshot(
    val metersWithRegisters: List<MeterWithRegisters>,
    val existingReadings: List<Reading>,
)

sealed interface CsvExportResult {
    data class Success(val exportedRowCount: Int) : CsvExportResult
    data class Failure(val reason: String?) : CsvExportResult
}

@Singleton
class CsvPortabilityRepository @Inject constructor(
    private val backupDao: BackupDao,
    private val safIo: SafBoundedIo,
    private val autoBackupWorkScheduler: AutoBackupWorkScheduler,
    private val timeProvider: TimeProvider,
    private val widgetRefresher: WidgetRefresher,
) {

    suspend fun readCsvDocumentText(uri: Uri): SafReadTextResult =
        safIo.readUtf8Bounded(uri = uri, maxBytes = CsvLimits.MAX_FILE_BYTES)

    suspend fun loadImportContext(): CsvImportContextSnapshot = withContext(Dispatchers.IO) {
        val meters = backupDao.getAllMeters().map { it.toDomain() }
        val registersByMeterId = backupDao.getAllMeterRegisters()
            .map { it.toDomain() }
            .groupBy { it.meterId }
        val metersWithRegisters = meters.map { meter ->
            MeterWithRegisters(
                meter = meter,
                registers = registersByMeterId[meter.id].orEmpty().sortedBy { it.sortOrder },
            )
        }
        val existingReadings = backupDao.getAllReadings().map { it.toDomain() }
        CsvImportContextSnapshot(
            metersWithRegisters = metersWithRegisters,
            existingReadings = existingReadings,
        )
    }

    suspend fun commitImportedReadings(plannedReadings: List<CsvPlannedReading>): Int =
        withContext(Dispatchers.IO) {
            if (plannedReadings.isEmpty()) return@withContext 0
            val baseTimestamp = timeProvider.nowEpochMillis()
            val entities = plannedReadings.mapIndexed { index, planned ->
                ReadingEntity(
                    id = 0L,
                    registerId = planned.registerId,
                    readingDate = planned.readingDate,
                    recordedAtEpochMillis = baseTimestamp + index,
                    value = planned.value,
                    readingKind = ReadingKind.REGULAR,
                    isRollover = false,
                    note = planned.note,
                    reportedToProvider = planned.reportedToProvider,
                    photoPath = null,
                )
            }
            backupDao.insertImportedReadings(entities)
            autoBackupWorkScheduler.scheduleDebouncedAfterReadingIfEnabled()
            widgetRefresher.requestRefresh()
            entities.size
        }

    suspend fun exportCsvToUri(
        uri: Uri,
        options: CsvExportOptions,
    ): CsvExportResult = withContext(Dispatchers.IO) {
        val meters = backupDao.getAllMeters().associateBy { it.id }
        val registers = backupDao.getAllMeterRegisters().associateBy { it.id }
        val readings = backupDao.getAllReadings()

        val exportRows = readings.mapNotNull { reading ->
            val register = registers[reading.registerId] ?: return@mapNotNull null
            val meter = meters[register.meterId] ?: return@mapNotNull null
            if (options.supplyPointId != null && meter.supplyPointId != options.supplyPointId) {
                return@mapNotNull null
            }
            CsvExportRow(
                readingDate = reading.readingDate,
                meterName = meter.name,
                meterNumber = meter.meterNumber,
                obisCode = register.obisCode,
                registerRole = register.role,
                value = reading.value,
                unit = register.unit,
                note = reading.note,
                reportedToProvider = reading.reportedToProvider,
            )
        }

        safIo.writeUtf8(uri) { writer ->
            CsvExporter.export(
                rows = exportRows,
                options = options,
                writer = writer,
            )
        }.fold(
            onSuccess = { CsvExportResult.Success(exportedRowCount = exportRows.size) },
            onFailure = { error -> CsvExportResult.Failure(reason = error.message) },
        )
    }
}
