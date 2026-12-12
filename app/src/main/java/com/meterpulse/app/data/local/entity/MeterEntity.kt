package com.meterpulse.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.meterpulse.app.domain.model.MeterType
import java.time.LocalDate

@Entity(
    tableName = "meters",
    foreignKeys = [
        ForeignKey(
            entity = SupplyPointEntity::class,
            parentColumns = ["id"],
            childColumns = ["supply_point_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["supply_point_id"]),
        Index(value = ["is_active"]),
        Index(value = ["meter_type"]),
    ],
)
data class MeterEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "supply_point_id")
    val supplyPointId: Long,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "meter_type")
    val meterType: MeterType,
    @ColumnInfo(name = "meter_number")
    val meterNumber: String,
    @ColumnInfo(name = "location")
    val location: String? = null,
    @ColumnInfo(name = "rollover_digits")
    val rolloverDigits: Int? = null,
    @ColumnInfo(name = "installed_on")
    val installedOn: LocalDate? = null,
    @ColumnInfo(name = "removed_on")
    val removedOn: LocalDate? = null,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = true,
    @ColumnInfo(name = "created_at_epoch_millis")
    val createdAtEpochMillis: Long,
)
