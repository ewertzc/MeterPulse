package com.meterpulse.app.domain.repository

import com.meterpulse.app.domain.model.Reading
import kotlinx.coroutines.flow.Flow

interface ReadingRepository {
    fun observeAllReadings(): Flow<List<Reading>>

    fun observeReadingsForRegister(registerId: Long): Flow<List<Reading>>

    fun observeReadingsForMeter(meterId: Long): Flow<List<Reading>>

    fun observeReadingsForSupplyPoint(supplyPointId: Long): Flow<List<Reading>>

    fun observeLatestReading(registerId: Long): Flow<Reading?>

    suspend fun getReadingsForRegister(registerId: Long): List<Reading>

    suspend fun getReadingsForSupplyPoint(supplyPointId: Long): List<Reading>

    suspend fun upsertReading(reading: Reading): Long

    suspend fun upsertReadings(readings: List<Reading>): List<Long>

    /**
     * Updates the `reportedToProvider` flag on existing readings (e.g. from the Provider Report
     * checklist) without re-triggering auto-backup loops.
     */
    suspend fun updateReportedStatus(readings: List<Reading>, reported: Boolean) {
        if (readings.isEmpty()) return
        upsertReadings(readings.map { it.copy(reportedToProvider = reported) })
    }

    suspend fun deleteReading(readingId: Long)

    suspend fun countReadingsWithPhotoPath(photoPath: String): Int
}
