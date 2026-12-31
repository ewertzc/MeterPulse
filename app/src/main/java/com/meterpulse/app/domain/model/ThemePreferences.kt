package com.meterpulse.app.domain.model

enum class ThemeMode(val displayNameDe: String) {
    SYSTEM("System"),
    LIGHT("Hell"),
    DARK("Dunkel"),
    ;

    companion object {
        /**
         * Resolves a persisted preference string into a [ThemeMode], preserving full backward
         * compatibility with legacy `"DAYLIGHT"` and `"AMOLED_DARK"` values.
         */
        fun fromPersistedValue(raw: String?): ThemeMode = when (raw?.trim()?.uppercase()) {
            "LIGHT", "DAYLIGHT" -> LIGHT
            "DARK", "AMOLED_DARK" -> DARK
            "SYSTEM" -> SYSTEM
            else -> SYSTEM
        }
    }
}

data class ThemePreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
)
