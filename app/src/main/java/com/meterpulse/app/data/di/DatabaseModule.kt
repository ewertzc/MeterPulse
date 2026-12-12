package com.meterpulse.app.data.di

import android.content.Context
import androidx.room.Room
import com.meterpulse.app.data.local.MeterPulseDatabase
import com.meterpulse.app.data.local.dao.BackupDao
import com.meterpulse.app.data.local.dao.ContractDao
import com.meterpulse.app.data.local.dao.MeterDao
import com.meterpulse.app.data.local.dao.ReadingDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideMeterPulseDatabase(
        @ApplicationContext context: Context,
    ): MeterPulseDatabase = Room.databaseBuilder(
        context,
        MeterPulseDatabase::class.java,
        MeterPulseDatabase.DATABASE_NAME,
    ).build()

    @Provides
    fun provideMeterDao(database: MeterPulseDatabase): MeterDao = database.meterDao()

    @Provides
    fun provideReadingDao(database: MeterPulseDatabase): ReadingDao = database.readingDao()

    @Provides
    fun provideContractDao(database: MeterPulseDatabase): ContractDao = database.contractDao()

    @Provides
    fun provideBackupDao(database: MeterPulseDatabase): BackupDao = database.backupDao()
}
