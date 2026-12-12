package com.meterpulse.app.data.di

import com.meterpulse.app.data.ocr.ReadingPhotoStorage
import com.meterpulse.app.data.preferences.DataStoreThemePreferencesRepository
import com.meterpulse.app.data.repository.RoomContractRepository
import com.meterpulse.app.data.repository.RoomMeterRepository
import com.meterpulse.app.data.repository.RoomReadingRepository
import com.meterpulse.app.domain.ocr.ReadingPhotoStore
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.repository.ThemePreferencesRepository
import com.meterpulse.app.domain.time.SystemTimeProvider
import com.meterpulse.app.domain.time.TimeProvider
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {

    @Binds
    @Singleton
    abstract fun bindMeterRepository(impl: RoomMeterRepository): MeterRepository

    @Binds
    @Singleton
    abstract fun bindReadingRepository(impl: RoomReadingRepository): ReadingRepository

    @Binds
    @Singleton
    abstract fun bindContractRepository(impl: RoomContractRepository): ContractRepository

    @Binds
    @Singleton
    abstract fun bindThemePreferencesRepository(
        impl: DataStoreThemePreferencesRepository,
    ): ThemePreferencesRepository

    @Binds
    @Singleton
    abstract fun bindReadingPhotoStore(
        impl: ReadingPhotoStorage,
    ): ReadingPhotoStore

    companion object {
        @Provides
        @Singleton
        fun provideTimeProvider(): TimeProvider = SystemTimeProvider
    }
}
