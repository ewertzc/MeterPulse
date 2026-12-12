package com.meterpulse.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.meterpulse.app.data.local.entity.ContractEntity
import com.meterpulse.app.data.local.entity.MeterEntity
import com.meterpulse.app.data.local.entity.MeterRegisterEntity
import com.meterpulse.app.data.local.entity.MeterReplacementEntity
import com.meterpulse.app.data.local.entity.MeterReplacementRegisterEntity
import com.meterpulse.app.data.local.entity.ReadingEntity
import com.meterpulse.app.data.local.entity.SupplyPointEntity
import com.meterpulse.app.data.local.entity.TariffPeriodEntity

@Dao
interface BackupDao {

    @Query("SELECT * FROM supply_points ORDER BY id ASC")
    suspend fun getAllSupplyPoints(): List<SupplyPointEntity>

    @Query("SELECT * FROM meters ORDER BY id ASC")
    suspend fun getAllMeters(): List<MeterEntity>

    @Query("SELECT * FROM meter_registers ORDER BY id ASC")
    suspend fun getAllMeterRegisters(): List<MeterRegisterEntity>

    @Query("SELECT * FROM readings ORDER BY reading_date ASC, recorded_at_epoch_millis ASC, id ASC")
    suspend fun getAllReadings(): List<ReadingEntity>

    @Query("SELECT * FROM meter_replacements ORDER BY id ASC")
    suspend fun getAllMeterReplacements(): List<MeterReplacementEntity>

    @Query("SELECT * FROM meter_replacement_registers ORDER BY id ASC")
    suspend fun getAllMeterReplacementRegisters(): List<MeterReplacementRegisterEntity>

    @Query("SELECT * FROM contracts ORDER BY id ASC")
    suspend fun getAllContracts(): List<ContractEntity>

    @Query("SELECT * FROM tariff_periods ORDER BY id ASC")
    suspend fun getAllTariffPeriods(): List<TariffPeriodEntity>

    @Query("DELETE FROM tariff_periods")
    suspend fun deleteAllTariffPeriods()

    @Query("DELETE FROM contracts")
    suspend fun deleteAllContracts()

    @Query("DELETE FROM meter_replacement_registers")
    suspend fun deleteAllMeterReplacementRegisters()

    @Query("DELETE FROM meter_replacements")
    suspend fun deleteAllMeterReplacements()

    @Query("DELETE FROM readings")
    suspend fun deleteAllReadings()

    @Query("DELETE FROM meter_registers")
    suspend fun deleteAllMeterRegisters()

    @Query("DELETE FROM meters")
    suspend fun deleteAllMeters()

    @Query("DELETE FROM supply_points")
    suspend fun deleteAllSupplyPoints()

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSupplyPoints(entities: List<SupplyPointEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMeters(entities: List<MeterEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMeterRegisters(entities: List<MeterRegisterEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertReadings(entities: List<ReadingEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMeterReplacements(entities: List<MeterReplacementEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMeterReplacementRegisters(entities: List<MeterReplacementRegisterEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertContracts(entities: List<ContractEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTariffPeriods(entities: List<TariffPeriodEntity>)

    /**
     * Atomically replaces all 8 Room tables inside a single SQLite transaction:
     * 1. Deletes strictly Child -> Parent to respect every FK constraint.
     * 2. Inserts strictly Parent -> Child (including valid backups with 0 readings or empty child tables).
     */
    @Transaction
    suspend fun replaceAllData(
        supplyPoints: List<SupplyPointEntity>,
        meters: List<MeterEntity>,
        meterRegisters: List<MeterRegisterEntity>,
        readings: List<ReadingEntity>,
        meterReplacements: List<MeterReplacementEntity>,
        meterReplacementRegisters: List<MeterReplacementRegisterEntity>,
        contracts: List<ContractEntity>,
        tariffPeriods: List<TariffPeriodEntity>,
    ) {
        // Child -> Parent deletion
        deleteAllTariffPeriods()
        deleteAllContracts()
        deleteAllMeterReplacementRegisters()
        deleteAllMeterReplacements()
        deleteAllReadings()
        deleteAllMeterRegisters()
        deleteAllMeters()
        deleteAllSupplyPoints()

        // Parent -> Child insertion
        if (supplyPoints.isNotEmpty()) insertSupplyPoints(supplyPoints)
        if (meters.isNotEmpty()) insertMeters(meters)
        if (meterRegisters.isNotEmpty()) insertMeterRegisters(meterRegisters)
        if (readings.isNotEmpty()) insertReadings(readings)
        if (meterReplacements.isNotEmpty()) insertMeterReplacements(meterReplacements)
        if (meterReplacementRegisters.isNotEmpty()) insertMeterReplacementRegisters(meterReplacementRegisters)
        if (contracts.isNotEmpty()) insertContracts(contracts)
        if (tariffPeriods.isNotEmpty()) insertTariffPeriods(tariffPeriods)
    }

    /**
     * Atomically inserts confirmed CSV readings inside a single Room transaction.
     */
    @Transaction
    suspend fun insertImportedReadings(entities: List<ReadingEntity>) {
        if (entities.isNotEmpty()) {
            insertReadings(entities)
        }
    }
}
