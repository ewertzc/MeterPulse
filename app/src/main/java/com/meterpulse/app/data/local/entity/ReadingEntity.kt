package com.meterpulse.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.meterpulse.app.domain.model.ReadingKind
import java.math.BigDecimal
import java.time.LocalDate

@Entity(
    tableName = "readings",
    foreignKeys = [
        ForeignKey(
            entity = MeterRegisterEntity::class,
            parentColumns = ["id"],
            childColumns = ["register_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["register_id"]),
        Index(value = ["register_id", "reading_date", "recorded_at_epoch_millis"]),
    ],
)
data class ReadingEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "register_id")
    val registerId: Long,
    @ColumnInfo(name = "reading_date")
    val readingDate: LocalDate,
    @ColumnInfo(name = "recorded_at_epoch_millis")
    val recordedAtEpochMillis: Long,
    @ColumnInfo(name = "value")
    val value: BigDecimal,
    @ColumnInfo(name = "reading_kind")
    val readingKind: ReadingKind = ReadingKind.REGULAR,
    @ColumnInfo(name = "is_rollover")
    val isRollover: Boolean = false,
    @ColumnInfo(name = "note")
    val note: String? = null,
    @ColumnInfo(name = "reported_to_provider")
    val reportedToProvider: Boolean = false,
    @ColumnInfo(name = "photo_path")
    val photoPath: String? = null,
)
