package com.meterpulse.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import com.meterpulse.app.domain.model.ThemeMode

private val PolishedLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceContainer,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
)

private val GraphiteDarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceContainer,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
)

val LocalMeterPulseSemanticColors = staticCompositionLocalOf { LightSemanticColors }

object MeterPulseThemeTokens {
    val semanticColors: MeterPulseSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalMeterPulseSemanticColors.current
}

/**
 * Shared Material 3 [Switch] colors aligned to the Graphite Dark and Polished Light sibling
 * palettes. Guarantees calm, glare-free tracks and thumbs even when Android Dynamic Color is
 * active on a monochrome wallpaper (where system `primary` collapses to `#000000` / `#FFFFFF`),
 * while gently honoring genuinely chromatic Material You wallpapers when enabled.
 */
object MeterPulseSwitchDefaults {

    private const val CHROMATIC_THRESHOLD = 0.08f

    @Composable
    fun colors(
        darkTheme: Boolean = MaterialTheme.colorScheme.background.luminance() < 0.25f,
    ): SwitchColors {
        val scheme = MaterialTheme.colorScheme
        val hasChromaticDynamicPrimary = scheme.primary.isChromatic()

        return if (darkTheme) {
            val checkedTrack = if (hasChromaticDynamicPrimary) scheme.primary else DarkSwitchCheckedTrack
            val checkedThumb = if (hasChromaticDynamicPrimary) scheme.onPrimary else DarkSwitchCheckedThumb
            SwitchDefaults.colors(
                checkedThumbColor = checkedThumb,
                checkedTrackColor = checkedTrack,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = DarkSwitchUncheckedThumb,
                uncheckedTrackColor = DarkSurfaceContainer,
                uncheckedBorderColor = DarkOutline,
                disabledCheckedThumbColor = checkedThumb.copy(alpha = 0.38f),
                disabledCheckedTrackColor = checkedTrack.copy(alpha = 0.38f),
                disabledCheckedBorderColor = Color.Transparent,
                disabledUncheckedThumbColor = DarkSwitchUncheckedThumb.copy(alpha = 0.38f),
                disabledUncheckedTrackColor = DarkSurfaceContainer.copy(alpha = 0.38f),
                disabledUncheckedBorderColor = DarkOutline.copy(alpha = 0.24f),
            )
        } else {
            val checkedTrack = if (hasChromaticDynamicPrimary) scheme.primary else LightSwitchCheckedTrack
            val checkedThumb = if (hasChromaticDynamicPrimary) scheme.onPrimary else LightSurface
            SwitchDefaults.colors(
                checkedThumbColor = checkedThumb,
                checkedTrackColor = checkedTrack,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = LightOnSurfaceVariant,
                uncheckedTrackColor = LightSurfaceContainerHighest,
                uncheckedBorderColor = LightSwitchUncheckedBorder,
                disabledCheckedThumbColor = checkedThumb.copy(alpha = 0.72f),
                disabledCheckedTrackColor = checkedTrack.copy(alpha = 0.38f),
                disabledCheckedBorderColor = Color.Transparent,
                disabledUncheckedThumbColor = LightOnSurfaceVariant.copy(alpha = 0.38f),
                disabledUncheckedTrackColor = LightSurfaceContainerHighest.copy(alpha = 0.38f),
                disabledUncheckedBorderColor = LightSwitchUncheckedBorder.copy(alpha = 0.24f),
            )
        }
    }

    private fun Color.isChromatic(): Boolean {
        val maxChannel = maxOf(red, green, blue)
        val minChannel = minOf(red, green, blue)
        return (maxChannel - minChannel) >= CHROMATIC_THRESHOLD
    }
}

@Composable
fun resolveDarkTheme(themeMode: ThemeMode): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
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
                    background = DarkBackground,
                    onBackground = DarkOnSurface,
                    surface = DarkSurface,
                    onSurface = DarkOnSurface,
                    surfaceVariant = DarkSurfaceContainer,
                    onSurfaceVariant = DarkOnSurfaceVariant,
                    surfaceContainerLowest = DarkBackground,
                    surfaceContainerLow = DarkSurface,
                    surfaceContainer = DarkSurfaceContainer,
                    surfaceContainerHigh = DarkSurfaceContainerHigh,
                    surfaceContainerHighest = DarkSurfaceContainerHighest,
                    outline = DarkOutline,
                    outlineVariant = DarkOutlineVariant,
                )
            } else {
                dynamicLightColorScheme(context).copy(
                    background = LightBackground,
                    onBackground = LightOnSurface,
                    surface = LightSurface,
                    onSurface = LightOnSurface,
                    surfaceVariant = LightSurfaceContainer,
                    onSurfaceVariant = LightOnSurfaceVariant,
                    surfaceContainerLowest = LightSurface,
                    surfaceContainerLow = LightSurface,
                    surfaceContainer = LightSurfaceContainer,
                    surfaceContainerHigh = LightSurfaceContainerHigh,
                    surfaceContainerHighest = LightSurfaceContainerHighest,
                    outline = LightOutline,
                    outlineVariant = LightOutlineVariant,
                )
            }
        }
        darkTheme -> GraphiteDarkColorScheme
        else -> PolishedLightColorScheme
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
