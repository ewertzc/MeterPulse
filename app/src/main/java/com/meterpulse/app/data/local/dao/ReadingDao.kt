package com.meterpulse.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.meterpulse.app.data.local.entity.ReadingEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReadingDao {
    @Query(
        """
        SELECT * FROM readings
        ORDER BY reading_date ASC, recorded_at_epoch_millis ASC, id ASC
        """,
    )
    fun observeAllReadings(): Flow<List<ReadingEntity>>

    @Query(
        """
        SELECT * FROM readings
        WHERE register_id = :registerId
        ORDER BY reading_date ASC, recorded_at_epoch_millis ASC, id ASC
        """,
    )
    fun observeReadingsForRegister(registerId: Long): Flow<List<ReadingEntity>>

    @Query(
        """
        SELECT * FROM readings
        WHERE register_id = :registerId
        ORDER BY reading_date ASC, recorded_at_epoch_millis ASC, id ASC
        """,
    )
    suspend fun getReadingsForRegister(registerId: Long): List<ReadingEntity>

    @Query(
        """
        SELECT r.* FROM readings r
        INNER JOIN meter_registers mr ON r.register_id = mr.id
        WHERE mr.meter_id = :meterId
        ORDER BY r.reading_date ASC, r.recorded_at_epoch_millis ASC, r.id ASC
        """,
    )
    fun observeReadingsForMeter(meterId: Long): Flow<List<ReadingEntity>>

    @Query(
        """
        SELECT r.* FROM readings r
        INNER JOIN meter_registers mr ON r.register_id = mr.id
        INNER JOIN meters m ON mr.meter_id = m.id
        WHERE m.supply_point_id = :supplyPointId
        ORDER BY r.reading_date ASC, r.recorded_at_epoch_millis ASC, r.id ASC
        """,
    )
    fun observeReadingsForSupplyPoint(supplyPointId: Long): Flow<List<ReadingEntity>>

    @Query(
        """
        SELECT r.* FROM readings r
        INNER JOIN meter_registers mr ON r.register_id = mr.id
        INNER JOIN meters m ON mr.meter_id = m.id
        WHERE m.supply_point_id = :supplyPointId
        ORDER BY r.reading_date ASC, r.recorded_at_epoch_millis ASC, r.id ASC
        """,
    )
    suspend fun getReadingsForSupplyPoint(supplyPointId: Long): List<ReadingEntity>

    @Query(
        """
        SELECT * FROM readings
        WHERE register_id = :registerId
        ORDER BY reading_date DESC, recorded_at_epoch_millis DESC, id DESC
        LIMIT 1
        """,
    )
    fun observeLatestReading(registerId: Long): Flow<ReadingEntity?>

    @Upsert
    suspend fun upsertReading(entity: ReadingEntity): Long

    @Upsert
    suspend fun upsertReadings(entities: List<ReadingEntity>): List<Long>

    @Query("DELETE FROM readings WHERE id = :readingId")
    suspend fun deleteReadingById(readingId: Long)

    @Query("SELECT COUNT(*) FROM readings WHERE photo_path = :photoPath")
    suspend fun countReadingsWithPhotoPath(photoPath: String): Int

    @Query(
        """
        SELECT DISTINCT r.photo_path FROM readings r
        INNER JOIN meter_registers mr ON r.register_id = mr.id
        WHERE mr.meter_id = :meterId AND r.photo_path IS NOT NULL
        """,
    )
    suspend fun getDistinctPhotoPathsForMeter(meterId: Long): List<String>
}
