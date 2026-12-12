package com.meterpulse.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.meterpulse.app.data.local.entity.MeterEntity
import com.meterpulse.app.data.local.entity.MeterRegisterEntity
import com.meterpulse.app.data.local.entity.MeterReplacementEntity
import com.meterpulse.app.data.local.entity.MeterReplacementRegisterEntity
import com.meterpulse.app.data.local.entity.SupplyPointEntity
import com.meterpulse.app.data.local.relation.MeterReplacementWithRegistersRelation
import com.meterpulse.app.data.local.relation.MeterWithRegistersRelation
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

@Dao
interface MeterDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSupplyPoint(entity: SupplyPointEntity): Long

    @Query("SELECT * FROM supply_points WHERE id = :supplyPointId")
    suspend fun getSupplyPointById(supplyPointId: Long): SupplyPointEntity?

    @Query("DELETE FROM supply_points WHERE id = :supplyPointId")
    suspend fun deleteSupplyPointById(supplyPointId: Long)

    @Query("SELECT COUNT(*) FROM meters WHERE supply_point_id = :supplyPointId")
    suspend fun countMetersForSupplyPoint(supplyPointId: Long): Int

    @Query("DELETE FROM meters WHERE id = :meterId")
    suspend fun deleteMeterById(meterId: Long)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMeter(entity: MeterEntity): Long

    @Update
    suspend fun updateMeter(entity: MeterEntity)

    @Query("SELECT * FROM meters WHERE id = :meterId")
    suspend fun getMeterById(meterId: Long): MeterEntity?

    @Query("UPDATE meters SET is_active = 0, removed_on = :removedOn WHERE id = :meterId")
    suspend fun archiveMeter(meterId: Long, removedOn: LocalDate?)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRegister(entity: MeterRegisterEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRegisters(entities: List<MeterRegisterEntity>): List<Long>

    @Transaction
    @Query("SELECT * FROM meters WHERE is_active = 1 ORDER BY created_at_epoch_millis ASC, id ASC")
    fun observeActiveMetersWithRegisters(): Flow<List<MeterWithRegistersRelation>>

    @Transaction
    @Query("SELECT * FROM meters ORDER BY is_active DESC, created_at_epoch_millis ASC, id ASC")
    fun observeAllMetersWithRegisters(): Flow<List<MeterWithRegistersRelation>>

    @Transaction
    @Query("SELECT * FROM meters WHERE supply_point_id = :supplyPointId ORDER BY installed_on ASC, created_at_epoch_millis ASC, id ASC")
    fun observeMetersForSupplyPoint(supplyPointId: Long): Flow<List<MeterWithRegistersRelation>>

    @Transaction
    @Query("SELECT * FROM meters WHERE id = :meterId")
    suspend fun getMeterWithRegistersById(meterId: Long): MeterWithRegistersRelation?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertReplacement(entity: MeterReplacementEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertReplacementRegisters(entities: List<MeterReplacementRegisterEntity>): List<Long>

    @Transaction
    @Query("SELECT * FROM meter_replacements WHERE supply_point_id = :supplyPointId ORDER BY removed_on ASC, id ASC")
    fun observeReplacementsForSupplyPoint(supplyPointId: Long): Flow<List<MeterReplacementWithRegistersRelation>>

    @Transaction
    @Query("SELECT * FROM meter_replacements ORDER BY removed_on ASC, id ASC")
    fun observeAllReplacements(): Flow<List<MeterReplacementWithRegistersRelation>>
}
