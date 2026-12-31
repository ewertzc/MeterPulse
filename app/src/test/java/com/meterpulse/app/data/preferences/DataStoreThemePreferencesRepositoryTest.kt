package com.meterpulse.app.data.preferences

import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.model.ThemePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DataStoreThemePreferencesRepositoryTest {

    @Test
    fun `default theme preferences use SYSTEM and enable dynamic color`() {
        val defaults = ThemePreferences()
        assertEquals(ThemeMode.SYSTEM, defaults.themeMode)
        assertTrue(defaults.dynamicColor)
    }

    @Test
    fun `resolveThemeMode maps current symmetric enum names cleanly`() {
        assertEquals(ThemeMode.SYSTEM, DataStoreThemePreferencesRepository.resolveThemeMode("SYSTEM"))
        assertEquals(ThemeMode.LIGHT, DataStoreThemePreferencesRepository.resolveThemeMode("LIGHT"))
        assertEquals(ThemeMode.DARK, DataStoreThemePreferencesRepository.resolveThemeMode("DARK"))
    }

    @Test
    fun `resolveThemeMode preserves legacy AMOLED_DARK and DAYLIGHT values on in-place upgrade`() {
        assertEquals(ThemeMode.DARK, DataStoreThemePreferencesRepository.resolveThemeMode("AMOLED_DARK"))
        assertEquals(ThemeMode.LIGHT, DataStoreThemePreferencesRepository.resolveThemeMode("DAYLIGHT"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromPersistedValue(" amoled_dark "))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromPersistedValue("daylight"))
    }

    @Test
    fun `resolveThemeMode falls back to SYSTEM for null, blank, or unknown strings`() {
        assertEquals(ThemeMode.SYSTEM, DataStoreThemePreferencesRepository.resolveThemeMode(null))
        assertEquals(ThemeMode.SYSTEM, DataStoreThemePreferencesRepository.resolveThemeMode(""))
        assertEquals(ThemeMode.SYSTEM, DataStoreThemePreferencesRepository.resolveThemeMode("   "))
        assertEquals(ThemeMode.SYSTEM, DataStoreThemePreferencesRepository.resolveThemeMode("UNKNOWN_MODE"))
    }
}
