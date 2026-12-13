package com.meterpulse.app.data.repository

import com.meterpulse.app.data.backup.AutoBackupWorkScheduler
import com.meterpulse.app.data.local.dao.ReadingDao
import com.meterpulse.app.data.mapper.toDomain
import com.meterpulse.app.data.mapper.toEntity
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.widget.WidgetRefresher
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class RoomReadingRepository @Inject constructor(
    private val readingDao: ReadingDao,
    private val autoBackupWorkScheduler: AutoBackupWorkScheduler,
    private val widgetRefresher: WidgetRefresher,
) : ReadingRepository {

    override fun observeAllReadings(): Flow<List<Reading>> =
        readingDao.observeAllReadings().map { list -> list.map { it.toDomain() } }

    override fun observeReadingsForRegister(registerId: Long): Flow<List<Reading>> =
        readingDao.observeReadingsForRegister(registerId).map { list -> list.map { it.toDomain() } }

    override fun observeReadingsForMeter(meterId: Long): Flow<List<Reading>> =
        readingDao.observeReadingsForMeter(meterId).map { list -> list.map { it.toDomain() } }

    override fun observeReadingsForSupplyPoint(supplyPointId: Long): Flow<List<Reading>> =
        readingDao.observeReadingsForSupplyPoint(supplyPointId).map { list -> list.map { it.toDomain() } }

    override fun observeLatestReading(registerId: Long): Flow<Reading?> =
        readingDao.observeLatestReading(registerId).map { it?.toDomain() }

    override suspend fun getReadingsForRegister(registerId: Long): List<Reading> =
        readingDao.getReadingsForRegister(registerId).map { it.toDomain() }

    override suspend fun getReadingsForSupplyPoint(supplyPointId: Long): List<Reading> =
        readingDao.getReadingsForSupplyPoint(supplyPointId).map { it.toDomain() }

    override suspend fun upsertReading(reading: Reading): Long {
        val result = readingDao.upsertReading(reading.toEntity())
        autoBackupWorkScheduler.scheduleDebouncedAfterReadingIfEnabled()
        widgetRefresher.requestRefresh()
        return if (result == -1L) reading.id else result
    }

    override suspend fun upsertReadings(readings: List<Reading>): List<Long> {
        val results = readingDao.upsertReadings(readings.map { it.toEntity() })
        if (readings.isNotEmpty()) {
            autoBackupWorkScheduler.scheduleDebouncedAfterReadingIfEnabled()
            widgetRefresher.requestRefresh()
        }
        return results.zip(readings) { id, reading -> if (id == -1L) reading.id else id }
    }

    override suspend fun updateReportedStatus(readings: List<Reading>, reported: Boolean) {
        if (readings.isEmpty()) return
        readingDao.upsertReadings(
            readings.map { it.copy(reportedToProvider = reported).toEntity() },
        )
        widgetRefresher.requestRefresh()
    }

    override suspend fun deleteReading(readingId: Long) {
        readingDao.deleteReadingById(readingId)
        widgetRefresher.requestRefresh()
    }

    override suspend fun countReadingsWithPhotoPath(photoPath: String): Int =
        readingDao.countReadingsWithPhotoPath(photoPath)
}
