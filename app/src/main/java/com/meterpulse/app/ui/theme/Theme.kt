package com.meterpulse.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.meterpulse.app.domain.model.ThemeMode

private val ModernDaylightColorScheme = lightColorScheme(
    primary = DaylightPrimary,
    onPrimary = DaylightOnPrimary,
    primaryContainer = DaylightPrimaryContainer,
    onPrimaryContainer = DaylightOnPrimaryContainer,
    background = DaylightBackground,
    onBackground = DaylightOnSurface,
    surface = DaylightSurface,
    onSurface = DaylightOnSurface,
    surfaceVariant = DaylightSurfaceContainer,
    onSurfaceVariant = DaylightOnSurfaceVariant,
    surfaceContainerLowest = DaylightSurface,
    surfaceContainerLow = DaylightSurface,
    surfaceContainer = DaylightSurfaceContainer,
    surfaceContainerHigh = DaylightSurfaceContainerHigh,
    surfaceContainerHighest = DaylightSurfaceContainerHigh,
    outlineVariant = DaylightOutlineVariant,
)

private val AmoledDarkColorScheme = darkColorScheme(
    primary = AmoledPrimary,
    onPrimary = AmoledOnPrimary,
    primaryContainer = AmoledPrimaryContainer,
    onPrimaryContainer = AmoledOnPrimaryContainer,
    background = AmoledBackground,
    onBackground = AmoledOnSurface,
    surface = AmoledSurface,
    onSurface = AmoledOnSurface,
    surfaceVariant = AmoledSurfaceContainer,
    onSurfaceVariant = AmoledOnSurfaceVariant,
    surfaceContainerLowest = AmoledBackground,
    surfaceContainerLow = AmoledSurface,
    surfaceContainer = AmoledSurfaceContainer,
    surfaceContainerHigh = AmoledSurfaceContainerHigh,
    surfaceContainerHighest = AmoledSurfaceContainerHigh,
    outlineVariant = AmoledOutlineVariant,
)

val LocalMeterPulseSemanticColors = staticCompositionLocalOf { LightSemanticColors }

object MeterPulseThemeTokens {
    val semanticColors: MeterPulseSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalMeterPulseSemanticColors.current
}

@Composable
fun resolveDarkTheme(themeMode: ThemeMode): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.DAYLIGHT -> false
    ThemeMode.AMOLED_DARK -> true
}

@Composable
fun MeterPulseTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val baseScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) {
                dynamicDarkColorScheme(context).copy(
                    background = AmoledBackground,
                    surface = AmoledSurface,
                    surfaceContainerLowest = AmoledBackground,
                    surfaceContainerLow = AmoledSurface,
                    surfaceContainer = AmoledSurfaceContainer,
                    surfaceContainerHigh = AmoledSurfaceContainerHigh,
                    surfaceContainerHighest = AmoledSurfaceContainerHigh,
                    outlineVariant = AmoledOutlineVariant,
                )
            } else {
                dynamicLightColorScheme(context).copy(
                    background = DaylightBackground,
                    surface = DaylightSurface,
                    surfaceContainerLowest = DaylightSurface,
                    surfaceContainerLow = DaylightSurface,
                    surfaceContainer = DaylightSurfaceContainer,
                    surfaceContainerHigh = DaylightSurfaceContainerHigh,
                    surfaceContainerHighest = DaylightSurfaceContainerHigh,
                    outlineVariant = DaylightOutlineVariant,
                )
            }
        }
        darkTheme -> AmoledDarkColorScheme
        else -> ModernDaylightColorScheme
    }

    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalMeterPulseSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = baseScheme,
            typography = MeterPulseTypography,
            content = content,
        )
    }
}
