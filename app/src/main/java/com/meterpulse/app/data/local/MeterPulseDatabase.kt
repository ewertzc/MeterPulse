package com.meterpulse.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.meterpulse.app.data.local.converter.RoomTypeConverters
import com.meterpulse.app.data.local.dao.BackupDao
import com.meterpulse.app.data.local.dao.ContractDao
import com.meterpulse.app.data.local.dao.MeterDao
import com.meterpulse.app.data.local.dao.ReadingDao
import com.meterpulse.app.data.local.entity.ContractEntity
import com.meterpulse.app.data.local.entity.MeterEntity
import com.meterpulse.app.data.local.entity.MeterRegisterEntity
import com.meterpulse.app.data.local.entity.MeterReplacementEntity
import com.meterpulse.app.data.local.entity.MeterReplacementRegisterEntity
import com.meterpulse.app.data.local.entity.ReadingEntity
import com.meterpulse.app.data.local.entity.SupplyPointEntity
import com.meterpulse.app.data.local.entity.TariffPeriodEntity

@Database(
    entities = [
        SupplyPointEntity::class,
        MeterEntity::class,
        MeterRegisterEntity::class,
        ReadingEntity::class,
        MeterReplacementEntity::class,
        MeterReplacementRegisterEntity::class,
        ContractEntity::class,
        TariffPeriodEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(RoomTypeConverters::class)
abstract class MeterPulseDatabase : RoomDatabase() {
    abstract fun meterDao(): MeterDao
    abstract fun readingDao(): ReadingDao
    abstract fun contractDao(): ContractDao
    abstract fun backupDao(): BackupDao

    companion object {
        const val DATABASE_NAME: String = "meterpulse.db"
    }
}
