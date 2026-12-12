package com.meterpulse.app.domain.model

enum class ThemeMode(val displayNameDe: String) {
    SYSTEM("System"),
    DAYLIGHT("Modern Daylight"),
    AMOLED_DARK("AMOLED Dark"),
}

data class ThemePreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
)
