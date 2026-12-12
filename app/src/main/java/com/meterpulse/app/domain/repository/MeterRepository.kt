package com.meterpulse.app.domain.repository

import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterReplacement
import com.meterpulse.app.domain.model.MeterReplacementRequest
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.SupplyPoint
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

interface MeterRepository {
    fun observeActiveMetersWithRegisters(): Flow<List<MeterWithRegisters>>

    fun observeAllMetersWithRegisters(): Flow<List<MeterWithRegisters>>

    fun observeMetersForSupplyPoint(supplyPointId: Long): Flow<List<MeterWithRegisters>>

    fun observeReplacementsForSupplyPoint(supplyPointId: Long): Flow<List<MeterReplacement>>

    fun observeAllReplacements(): Flow<List<MeterReplacement>>

    suspend fun getSupplyPoint(supplyPointId: Long): SupplyPoint?

    suspend fun getMeterWithRegisters(meterId: Long): MeterWithRegisters?

    suspend fun createMeterWithDefaultRegisters(
        name: String,
        meterType: MeterType,
        meterNumber: String,
        location: String? = null,
        rolloverDigits: Int? = null,
        installedOn: LocalDate? = null,
        createdAtEpochMillis: Long,
    ): MeterWithRegisters

    suspend fun updateMeter(meter: Meter)

    suspend fun archiveMeter(meterId: Long, removedOn: LocalDate?)

    suspend fun replaceMeter(request: MeterReplacementRequest): MeterReplacement

    suspend fun deleteArchivedMeter(meterId: Long): List<String>

    suspend fun deleteSupplyPoint(supplyPointId: Long)
}
