package com.meterpulse.app.domain.repository

import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.model.ThemePreferences
import kotlinx.coroutines.flow.Flow

interface ThemePreferencesRepository {
    fun observeThemePreferences(): Flow<ThemePreferences>

    suspend fun setThemeMode(mode: ThemeMode)

    suspend fun setDynamicColor(enabled: Boolean)
}
