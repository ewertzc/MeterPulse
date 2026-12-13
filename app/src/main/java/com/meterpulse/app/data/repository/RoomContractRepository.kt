package com.meterpulse.app.data.repository

import androidx.room.withTransaction
import com.meterpulse.app.data.local.MeterPulseDatabase
import com.meterpulse.app.data.local.dao.ContractDao
import com.meterpulse.app.data.mapper.toDomain
import com.meterpulse.app.data.mapper.toEntity
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.TariffPeriod
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.widget.WidgetRefresher
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class RoomContractRepository @Inject constructor(
    private val database: MeterPulseDatabase,
    private val contractDao: ContractDao,
    private val widgetRefresher: WidgetRefresher,
) : ContractRepository {

    override fun observeAllContractsWithPeriods(): Flow<List<ContractWithPeriods>> =
        contractDao.observeAllContractsWithPeriods().map { list -> list.map { it.toDomain() } }

    override fun observeContractsForSupplyPoint(supplyPointId: Long): Flow<List<ContractWithPeriods>> =
        contractDao.observeContractsForSupplyPoint(supplyPointId).map { list -> list.map { it.toDomain() } }

    override suspend fun getContractsForSupplyPoint(supplyPointId: Long): List<ContractWithPeriods> =
        contractDao.getContractsForSupplyPoint(supplyPointId).map { it.toDomain() }

    override suspend fun getContractWithPeriods(contractId: Long): ContractWithPeriods? =
        contractDao.getContractWithPeriodsById(contractId)?.toDomain()

    override suspend fun upsertContract(contract: Contract): Long {
        val result = contractDao.upsertContract(contract.toEntity())
        widgetRefresher.requestRefresh()
        return if (result == -1L) contract.id else result
    }

    override suspend fun upsertTariffPeriod(tariffPeriod: TariffPeriod): Long {
        val result = contractDao.upsertTariffPeriod(tariffPeriod.toEntity())
        widgetRefresher.requestRefresh()
        return if (result == -1L) tariffPeriod.id else result
    }

    override suspend fun saveContractWithPeriods(
        contract: Contract,
        tariffPeriods: List<TariffPeriod>,
    ): Long = database.withTransaction {
        val upsertedId = contractDao.upsertContract(contract.toEntity())
        val resolvedContractId = if (upsertedId == -1L) contract.id else upsertedId
        contractDao.deleteTariffPeriodsForContract(resolvedContractId)
        if (tariffPeriods.isNotEmpty()) {
            contractDao.upsertTariffPeriods(
                tariffPeriods.map { it.copy(contractId = resolvedContractId).toEntity() },
            )
        }
        resolvedContractId
    }.also { widgetRefresher.requestRefresh() }

    override suspend fun deleteTariffPeriod(tariffPeriodId: Long) {
        contractDao.deleteTariffPeriodById(tariffPeriodId)
        widgetRefresher.requestRefresh()
    }

    override suspend fun deleteContract(contractId: Long) {
        contractDao.deleteContractById(contractId)
        widgetRefresher.requestRefresh()
    }
}
