package com.meterpulse.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.math.BigDecimal

@Entity(
    tableName = "meter_replacement_registers",
    foreignKeys = [
        ForeignKey(
            entity = MeterReplacementEntity::class,
            parentColumns = ["id"],
            childColumns = ["replacement_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MeterRegisterEntity::class,
            parentColumns = ["id"],
            childColumns = ["old_register_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = ReadingEntity::class,
            parentColumns = ["id"],
            childColumns = ["old_closing_reading_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = MeterRegisterEntity::class,
            parentColumns = ["id"],
            childColumns = ["new_register_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = ReadingEntity::class,
            parentColumns = ["id"],
            childColumns = ["new_opening_reading_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["replacement_id"]),
        Index(value = ["old_register_id"]),
        Index(value = ["old_closing_reading_id"]),
        Index(value = ["new_register_id"]),
        Index(value = ["new_opening_reading_id"]),
    ],
)
data class MeterReplacementRegisterEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "replacement_id")
    val replacementId: Long,
    @ColumnInfo(name = "old_register_id")
    val oldRegisterId: Long? = null,
    @ColumnInfo(name = "old_closing_reading_id")
    val oldClosingReadingId: Long? = null,
    @ColumnInfo(name = "old_closing_value")
    val oldClosingValue: BigDecimal? = null,
    @ColumnInfo(name = "new_register_id")
    val newRegisterId: Long? = null,
    @ColumnInfo(name = "new_opening_reading_id")
    val newOpeningReadingId: Long? = null,
    @ColumnInfo(name = "new_opening_value")
    val newOpeningValue: BigDecimal? = null,
)
