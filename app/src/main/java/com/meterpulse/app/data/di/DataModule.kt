package com.meterpulse.app.data.di

import com.meterpulse.app.data.backup.DataStoreAutoBackupRepository
import com.meterpulse.app.data.ocr.MlKitContractDocumentScanner
import com.meterpulse.app.data.ocr.ReadingPhotoStorage
import com.meterpulse.app.data.preferences.DataStoreSimulatorPreferencesRepository
import com.meterpulse.app.data.preferences.DataStoreThemePreferencesRepository
import com.meterpulse.app.data.reminder.DataStoreReminderRepository
import com.meterpulse.app.data.report.AnnualReportExportRepository
import com.meterpulse.app.data.report.AnnualReportPdfExporter
import com.meterpulse.app.data.report.HandoverProtocolExportRepository
import com.meterpulse.app.data.report.HandoverProtocolPdfExporter
import com.meterpulse.app.data.repository.RoomContractRepository
import com.meterpulse.app.data.repository.RoomMeterRepository
import com.meterpulse.app.data.repository.RoomReadingRepository
import com.meterpulse.app.data.widget.GlanceWidgetRefresher
import com.meterpulse.app.domain.ocr.ContractDocumentScanner
import com.meterpulse.app.domain.ocr.ReadingPhotoStore
import com.meterpulse.app.domain.repository.AutoBackupRepository
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.repository.ReminderRepository
import com.meterpulse.app.domain.repository.SimulatorPreferencesRepository
import com.meterpulse.app.domain.repository.ThemePreferencesRepository
import com.meterpulse.app.domain.time.SystemTimeProvider
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.domain.widget.WidgetRefresher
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
    abstract fun bindSimulatorPreferencesRepository(
        impl: DataStoreSimulatorPreferencesRepository,
    ): SimulatorPreferencesRepository

    @Binds
    @Singleton
    abstract fun bindReminderRepository(
        impl: DataStoreReminderRepository,
    ): ReminderRepository

    @Binds
    @Singleton
    abstract fun bindAutoBackupRepository(
        impl: DataStoreAutoBackupRepository,
    ): AutoBackupRepository

    @Binds
    @Singleton
    abstract fun bindReadingPhotoStore(
        impl: ReadingPhotoStorage,
    ): ReadingPhotoStore

    @Binds
    @Singleton
    abstract fun bindContractDocumentScanner(
        impl: MlKitContractDocumentScanner,
    ): ContractDocumentScanner

    @Binds
    @Singleton
    abstract fun bindWidgetRefresher(
        impl: GlanceWidgetRefresher,
    ): WidgetRefresher

    @Binds
    @Singleton
    abstract fun bindAnnualReportPdfExporter(
        impl: AnnualReportExportRepository,
    ): AnnualReportPdfExporter

    @Binds
    @Singleton
    abstract fun bindHandoverProtocolPdfExporter(
        impl: HandoverProtocolExportRepository,
    ): HandoverProtocolPdfExporter

    companion object {
        @Provides
        @Singleton
        fun provideTimeProvider(): TimeProvider = SystemTimeProvider
    }
}
