package com.meterpulse.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.meterpulse.app.data.local.entity.ContractEntity
import com.meterpulse.app.data.local.entity.TariffPeriodEntity
import com.meterpulse.app.data.local.relation.ContractWithPeriodsRelation
import kotlinx.coroutines.flow.Flow

@Dao
interface ContractDao {
    @Transaction
    @Query("SELECT * FROM contracts ORDER BY is_active DESC, created_at_epoch_millis ASC, id ASC")
    fun observeAllContractsWithPeriods(): Flow<List<ContractWithPeriodsRelation>>

    @Transaction
    @Query("SELECT * FROM contracts WHERE supply_point_id = :supplyPointId ORDER BY created_at_epoch_millis ASC, id ASC")
    fun observeContractsForSupplyPoint(supplyPointId: Long): Flow<List<ContractWithPeriodsRelation>>

    @Transaction
    @Query("SELECT * FROM contracts WHERE supply_point_id = :supplyPointId ORDER BY created_at_epoch_millis ASC, id ASC")
    suspend fun getContractsForSupplyPoint(supplyPointId: Long): List<ContractWithPeriodsRelation>

    @Transaction
    @Query("SELECT * FROM contracts WHERE id = :contractId")
    suspend fun getContractWithPeriodsById(contractId: Long): ContractWithPeriodsRelation?

    @Upsert
    suspend fun upsertContract(entity: ContractEntity): Long

    @Upsert
    suspend fun upsertTariffPeriod(entity: TariffPeriodEntity): Long

    @Upsert
    suspend fun upsertTariffPeriods(entities: List<TariffPeriodEntity>): List<Long>

    @Query("DELETE FROM tariff_periods WHERE contract_id = :contractId")
    suspend fun deleteTariffPeriodsForContract(contractId: Long)

    @Query("DELETE FROM tariff_periods WHERE id = :tariffPeriodId")
    suspend fun deleteTariffPeriodById(tariffPeriodId: Long)

    @Query("DELETE FROM contracts WHERE id = :contractId")
    suspend fun deleteContractById(contractId: Long)
}
