package com.meterpulse.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.meterpulse.app.domain.model.UtilityMedium

@Entity(
    tableName = "supply_points",
    indices = [
        Index(value = ["primary_medium"]),
    ],
)
data class SupplyPointEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "primary_medium")
    val primaryMedium: UtilityMedium,
    @ColumnInfo(name = "created_at_epoch_millis")
    val createdAtEpochMillis: Long,
)
