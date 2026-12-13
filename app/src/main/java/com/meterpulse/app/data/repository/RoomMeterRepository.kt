package com.meterpulse.app.data.repository

import androidx.room.withTransaction
import com.meterpulse.app.data.local.MeterPulseDatabase
import com.meterpulse.app.data.local.dao.MeterDao
import com.meterpulse.app.data.local.dao.ReadingDao
import com.meterpulse.app.data.local.entity.MeterEntity
import com.meterpulse.app.data.local.entity.MeterRegisterEntity
import com.meterpulse.app.data.local.entity.MeterReplacementEntity
import com.meterpulse.app.data.local.entity.MeterReplacementRegisterEntity
import com.meterpulse.app.data.local.entity.ReadingEntity
import com.meterpulse.app.data.local.entity.SupplyPointEntity
import com.meterpulse.app.data.mapper.toDomain
import com.meterpulse.app.data.mapper.toEntity
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterReplacement
import com.meterpulse.app.domain.model.MeterReplacementRegisterLink
import com.meterpulse.app.domain.model.MeterReplacementRequest
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.SupplyPoint
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.widget.WidgetRefresher
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class RoomMeterRepository @Inject constructor(
    private val database: MeterPulseDatabase,
    private val meterDao: MeterDao,
    private val readingDao: ReadingDao,
    private val widgetRefresher: WidgetRefresher,
) : MeterRepository {

    override fun observeActiveMetersWithRegisters(): Flow<List<MeterWithRegisters>> =
        meterDao.observeActiveMetersWithRegisters().map { list -> list.map { it.toDomain() } }

    override fun observeAllMetersWithRegisters(): Flow<List<MeterWithRegisters>> =
        meterDao.observeAllMetersWithRegisters().map { list -> list.map { it.toDomain() } }

    override fun observeMetersForSupplyPoint(supplyPointId: Long): Flow<List<MeterWithRegisters>> =
        meterDao.observeMetersForSupplyPoint(supplyPointId).map { list -> list.map { it.toDomain() } }

    override fun observeReplacementsForSupplyPoint(supplyPointId: Long): Flow<List<MeterReplacement>> =
        meterDao.observeReplacementsForSupplyPoint(supplyPointId).map { list -> list.map { it.toDomain() } }

    override fun observeAllReplacements(): Flow<List<MeterReplacement>> =
        meterDao.observeAllReplacements().map { list -> list.map { it.toDomain() } }

    override suspend fun getSupplyPoint(supplyPointId: Long): SupplyPoint? =
        meterDao.getSupplyPointById(supplyPointId)?.toDomain()

    override suspend fun getMeterWithRegisters(meterId: Long): MeterWithRegisters? =
        meterDao.getMeterWithRegistersById(meterId)?.toDomain()

    override suspend fun createMeterWithDefaultRegisters(
        name: String,
        meterType: MeterType,
        meterNumber: String,
        location: String?,
        rolloverDigits: Int?,
        installedOn: LocalDate?,
        createdAtEpochMillis: Long,
    ): MeterWithRegisters = database.withTransaction {
        val supplyPointId = meterDao.insertSupplyPoint(
            SupplyPointEntity(
                name = name,
                primaryMedium = meterType.primaryMedium,
                createdAtEpochMillis = createdAtEpochMillis,
            ),
        )
        val meterEntity = MeterEntity(
            supplyPointId = supplyPointId,
            name = name,
            meterType = meterType,
            meterNumber = meterNumber,
            location = location,
            rolloverDigits = rolloverDigits,
            installedOn = installedOn,
            removedOn = null,
            isActive = true,
            createdAtEpochMillis = createdAtEpochMillis,
        )
        val meterId = meterDao.insertMeter(meterEntity)
        val registerEntities = meterType.defaultRegisterRoles.mapIndexed { index, role ->
            MeterRegisterEntity(
                meterId = meterId,
                role = role,
                obisCode = role.defaultObisCode,
                medium = role.medium,
                unit = role.unit,
                rolloverDigits = rolloverDigits,
                sortOrder = index,
            )
        }
        val registerIds = meterDao.insertRegisters(registerEntities)
        val savedRegisters = registerEntities.zip(registerIds) { entity, id ->
            entity.copy(id = id).toDomain()
        }
        MeterWithRegisters(
            meter = meterEntity.copy(id = meterId).toDomain(),
            registers = savedRegisters,
        )
    }.also { widgetRefresher.requestRefresh() }

    override suspend fun updateMeter(meter: Meter) {
        meterDao.updateMeter(meter.toEntity())
        widgetRefresher.requestRefresh()
    }

    override suspend fun archiveMeter(meterId: Long, removedOn: LocalDate?) {
        meterDao.archiveMeter(meterId = meterId, removedOn = removedOn)
        widgetRefresher.requestRefresh()
    }

    override suspend fun replaceMeter(request: MeterReplacementRequest): MeterReplacement =
        database.withTransaction {
            val oldMeter = requireNotNull(meterDao.getMeterById(request.oldMeterId)) {
                "Cannot replace meter: meterId=${request.oldMeterId} not found."
            }

            meterDao.updateMeter(
                oldMeter.copy(
                    isActive = false,
                    removedOn = request.removedOn,
                ),
            )

            val newMeterEntity = MeterEntity(
                supplyPointId = oldMeter.supplyPointId,
                name = request.newMeterName,
                meterType = request.newMeterType,
                meterNumber = request.newMeterNumber,
                location = request.newLocation ?: oldMeter.location,
                rolloverDigits = request.newRolloverDigits,
                installedOn = request.installedOn,
                removedOn = null,
                isActive = true,
                createdAtEpochMillis = request.recordedAtEpochMillis,
            )
            val newMeterId = meterDao.insertMeter(newMeterEntity)

            val transferByNewRole = request.registerTransfers
                .filter { it.newRole != null }
                .associateBy { it.newRole!! }
            val orderedRoles: List<RegisterRole> =
                (request.newMeterType.defaultRegisterRoles + request.registerTransfers.mapNotNull { it.newRole })
                    .distinct()

            val newRegisterEntities = orderedRoles.mapIndexed { index, role ->
                val spec = transferByNewRole[role]
                MeterRegisterEntity(
                    meterId = newMeterId,
                    role = role,
                    obisCode = spec?.newObisCode ?: role.defaultObisCode,
                    medium = role.medium,
                    unit = role.unit,
                    rolloverDigits = spec?.newRolloverDigits ?: request.newRolloverDigits,
                    sortOrder = index,
                )
            }
            val newRegisterIds = meterDao.insertRegisters(newRegisterEntities)
            val roleToNewRegisterId = orderedRoles.zip(newRegisterIds).toMap()

            val replacementEntity = MeterReplacementEntity(
                supplyPointId = oldMeter.supplyPointId,
                oldMeterId = oldMeter.id,
                newMeterId = newMeterId,
                removedOn = request.removedOn,
                installedOn = request.installedOn,
                note = request.note,
            )
            val replacementId = meterDao.insertReplacement(replacementEntity)

            val linkEntities = request.registerTransfers.map { transfer ->
                val oldClosingReadingId = if (transfer.oldRegisterId != null && transfer.oldClosingValue != null) {
                    readingDao.upsertReading(
                        ReadingEntity(
                            registerId = transfer.oldRegisterId,
                            readingDate = request.removedOn,
                            recordedAtEpochMillis = request.recordedAtEpochMillis,
                            value = transfer.oldClosingValue,
                            readingKind = ReadingKind.REPLACEMENT_CLOSING,
                            isRollover = false,
                            note = request.note,
                            reportedToProvider = transfer.reportedToProvider,
                            photoPath = null,
                        ),
                    )
                } else {
                    null
                }

                val newRegisterId = transfer.newRole?.let { roleToNewRegisterId[it] }
                val newOpeningReadingId = if (newRegisterId != null && transfer.newOpeningValue != null) {
                    readingDao.upsertReading(
                        ReadingEntity(
                            registerId = newRegisterId,
                            readingDate = request.installedOn,
                            recordedAtEpochMillis = request.recordedAtEpochMillis,
                            value = transfer.newOpeningValue,
                            readingKind = ReadingKind.REPLACEMENT_OPENING,
                            isRollover = false,
                            note = request.note,
                            reportedToProvider = transfer.reportedToProvider,
                            photoPath = null,
                        ),
                    )
                } else {
                    null
                }

                MeterReplacementRegisterEntity(
                    replacementId = replacementId,
                    oldRegisterId = transfer.oldRegisterId,
                    oldClosingReadingId = oldClosingReadingId,
                    oldClosingValue = transfer.oldClosingValue,
                    newRegisterId = newRegisterId,
                    newOpeningReadingId = newOpeningReadingId,
                    newOpeningValue = transfer.newOpeningValue,
                )
            }

            val linkIds = meterDao.insertReplacementRegisters(linkEntities)
            val domainLinks: List<MeterReplacementRegisterLink> =
                linkEntities.zip(linkIds) { entity, id -> entity.copy(id = id).toDomain() }

            MeterReplacement(
                id = replacementId,
                supplyPointId = oldMeter.supplyPointId,
                oldMeterId = oldMeter.id,
                newMeterId = newMeterId,
                removedOn = request.removedOn,
                installedOn = request.installedOn,
                note = request.note,
                registerLinks = domainLinks,
            )
        }.also { widgetRefresher.requestRefresh() }

    override suspend fun deleteArchivedMeter(meterId: Long): List<String> =
        database.withTransaction {
            val meter = meterDao.getMeterById(meterId) ?: return@withTransaction emptyList()
            require(!meter.isActive) {
                "Cannot permanently delete active meter: meterId=$meterId."
            }
            val candidatePhotoPaths = readingDao.getDistinctPhotoPathsForMeter(meterId)
            val remainingCount = meterDao.countMetersForSupplyPoint(meter.supplyPointId)
            if (remainingCount <= 1) {
                meterDao.deleteSupplyPointById(meter.supplyPointId)
            } else {
                meterDao.deleteMeterById(meterId)
            }
            candidatePhotoPaths
        }.also { widgetRefresher.requestRefresh() }

    override suspend fun deleteSupplyPoint(supplyPointId: Long) {
        meterDao.deleteSupplyPointById(supplyPointId)
        widgetRefresher.requestRefresh()
    }
}
