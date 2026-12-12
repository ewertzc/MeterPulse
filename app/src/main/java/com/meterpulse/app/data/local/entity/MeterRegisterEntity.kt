package com.meterpulse.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium

@Entity(
    tableName = "meter_registers",
    foreignKeys = [
        ForeignKey(
            entity = MeterEntity::class,
            parentColumns = ["id"],
            childColumns = ["meter_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["meter_id"]),
        Index(value = ["meter_id", "role"], unique = true),
    ],
)
data class MeterRegisterEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "meter_id")
    val meterId: Long,
    @ColumnInfo(name = "role")
    val role: RegisterRole,
    @ColumnInfo(name = "obis_code")
    val obisCode: String? = null,
    @ColumnInfo(name = "medium")
    val medium: UtilityMedium,
    @ColumnInfo(name = "unit")
    val unit: MeasurementUnit,
    @ColumnInfo(name = "rollover_digits")
    val rolloverDigits: Int? = null,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0,
)
