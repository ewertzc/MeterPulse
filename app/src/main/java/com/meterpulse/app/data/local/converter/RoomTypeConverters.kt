package com.meterpulse.app.data.local.converter

import androidx.room.TypeConverter
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate

class RoomTypeConverters {
    @TypeConverter
    fun fromBigDecimal(value: BigDecimal?): String? = value?.toPlainString()

    @TypeConverter
    fun toBigDecimal(raw: String?): BigDecimal? = raw?.let { BigDecimal(it) }

    @TypeConverter
    fun fromLocalDate(value: LocalDate?): String? = value?.toString()

    @TypeConverter
    fun toLocalDate(raw: String?): LocalDate? = raw?.let { LocalDate.parse(it) }

    @TypeConverter
    fun fromUtilityMedium(value: UtilityMedium?): String? = value?.name

    @TypeConverter
    fun toUtilityMedium(raw: String?): UtilityMedium? = raw?.let { UtilityMedium.valueOf(it) }

    @TypeConverter
    fun fromMeterType(value: MeterType?): String? = value?.name

    @TypeConverter
    fun toMeterType(raw: String?): MeterType? = raw?.let { MeterType.valueOf(it) }

    @TypeConverter
    fun fromRegisterRole(value: RegisterRole?): String? = value?.name

    @TypeConverter
    fun toRegisterRole(raw: String?): RegisterRole? = raw?.let { RegisterRole.valueOf(it) }

    @TypeConverter
    fun fromMeasurementUnit(value: MeasurementUnit?): String? = value?.name

    @TypeConverter
    fun toMeasurementUnit(raw: String?): MeasurementUnit? = raw?.let { MeasurementUnit.valueOf(it) }

    @TypeConverter
    fun fromReadingKind(value: ReadingKind?): String? = value?.name

    @TypeConverter
    fun toReadingKind(raw: String?): ReadingKind? = raw?.let { ReadingKind.valueOf(it) }
}
