package com.meterpulse.app.data.widget

import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.repository.ThemePreferencesRepository
import com.meterpulse.app.domain.time.TimeProvider
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface MeterPulseWidgetEntryPoint {
    fun meterRepository(): MeterRepository
    fun readingRepository(): ReadingRepository
    fun contractRepository(): ContractRepository
    fun themePreferencesRepository(): ThemePreferencesRepository
    fun timeProvider(): TimeProvider
}
