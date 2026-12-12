package com.meterpulse.app.data.local.relation

import androidx.room.Embedded
import androidx.room.Relation
import com.meterpulse.app.data.local.entity.ContractEntity
import com.meterpulse.app.data.local.entity.MeterEntity
import com.meterpulse.app.data.local.entity.MeterRegisterEntity
import com.meterpulse.app.data.local.entity.MeterReplacementEntity
import com.meterpulse.app.data.local.entity.MeterReplacementRegisterEntity
import com.meterpulse.app.data.local.entity.TariffPeriodEntity

data class MeterWithRegistersRelation(
    @Embedded val meter: MeterEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "meter_id",
    )
    val registers: List<MeterRegisterEntity>,
)

data class MeterReplacementWithRegistersRelation(
    @Embedded val replacement: MeterReplacementEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "replacement_id",
    )
    val registerLinks: List<MeterReplacementRegisterEntity>,
)

data class ContractWithPeriodsRelation(
    @Embedded val contract: ContractEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "contract_id",
    )
    val tariffPeriods: List<TariffPeriodEntity>,
)
