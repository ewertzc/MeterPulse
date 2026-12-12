package com.meterpulse.app.domain.repository

import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.TariffPeriod
import kotlinx.coroutines.flow.Flow

interface ContractRepository {
    fun observeAllContractsWithPeriods(): Flow<List<ContractWithPeriods>>

    fun observeContractsForSupplyPoint(supplyPointId: Long): Flow<List<ContractWithPeriods>>

    suspend fun getContractsForSupplyPoint(supplyPointId: Long): List<ContractWithPeriods>

    suspend fun getContractWithPeriods(contractId: Long): ContractWithPeriods?

    suspend fun upsertContract(contract: Contract): Long

    suspend fun upsertTariffPeriod(tariffPeriod: TariffPeriod): Long

    suspend fun saveContractWithPeriods(
        contract: Contract,
        tariffPeriods: List<TariffPeriod>,
    ): Long

    suspend fun deleteTariffPeriod(tariffPeriodId: Long)

    suspend fun deleteContract(contractId: Long)
}
