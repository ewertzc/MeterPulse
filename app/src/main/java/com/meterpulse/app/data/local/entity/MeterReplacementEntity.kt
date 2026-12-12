package com.meterpulse.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

@Entity(
    tableName = "meter_replacements",
    foreignKeys = [
        ForeignKey(
            entity = SupplyPointEntity::class,
            parentColumns = ["id"],
            childColumns = ["supply_point_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MeterEntity::class,
            parentColumns = ["id"],
            childColumns = ["old_meter_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MeterEntity::class,
            parentColumns = ["id"],
            childColumns = ["new_meter_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["supply_point_id"]),
        Index(value = ["old_meter_id"]),
        Index(value = ["new_meter_id"]),
    ],
)
data class MeterReplacementEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "supply_point_id")
    val supplyPointId: Long,
    @ColumnInfo(name = "old_meter_id")
    val oldMeterId: Long,
    @ColumnInfo(name = "new_meter_id")
    val newMeterId: Long,
    @ColumnInfo(name = "removed_on")
    val removedOn: LocalDate,
    @ColumnInfo(name = "installed_on")
    val installedOn: LocalDate,
    @ColumnInfo(name = "note")
    val note: String? = null,
)
