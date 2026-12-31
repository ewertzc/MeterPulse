package com.meterpulse.app.data.widget

import android.annotation.SuppressLint
import androidx.compose.ui.graphics.Color
import androidx.glance.color.ColorProvider as DayNightColorProvider
import androidx.glance.unit.ColorProvider
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.ui.theme.DarkBackground
import com.meterpulse.app.ui.theme.DarkOnSurface
import com.meterpulse.app.ui.theme.DarkOnSurfaceVariant
import com.meterpulse.app.ui.theme.DarkOutlineVariant
import com.meterpulse.app.ui.theme.DarkSemanticColors
import com.meterpulse.app.ui.theme.DarkSurface
import com.meterpulse.app.ui.theme.DarkSurfaceContainer
import com.meterpulse.app.ui.theme.DarkSurfaceContainerHighest
import com.meterpulse.app.ui.theme.LightBackground
import com.meterpulse.app.ui.theme.LightOnPrimary
import com.meterpulse.app.ui.theme.LightOnSurface
import com.meterpulse.app.ui.theme.LightOnSurfaceVariant
import com.meterpulse.app.ui.theme.LightOutlineVariant
import com.meterpulse.app.ui.theme.LightPrimary
import com.meterpulse.app.ui.theme.LightSemanticColors
import com.meterpulse.app.ui.theme.LightSurface
import com.meterpulse.app.ui.theme.LightSurfaceContainer

/**
 * Resolves Polished Light & Graphite Dark sibling tokens for Jetpack Glance while honoring the
 * user's explicit in-app [ThemeMode] preference (SYSTEM follows launcher day/night, LIGHT and
 * DARK pin the exact palette).
 */
internal data class WidgetPalette(
    val themeMode: ThemeMode,
) {
    val surface: ColorProvider = resolve(LightSurface, DarkBackground)
    val surfaceBorder: ColorProvider = resolve(LightOutlineVariant, DarkOutlineVariant)
    val rowSurface: ColorProvider = resolve(LightBackground, DarkSurface)
    val onSurface: ColorProvider = resolve(LightOnSurface, DarkOnSurface)
    val onSurfaceVariant: ColorProvider = resolve(LightOnSurfaceVariant, DarkOnSurfaceVariant)
    val ctaContainer: ColorProvider = resolve(LightPrimary, DarkSurfaceContainerHighest)
    val ctaContent: ColorProvider = resolve(LightOnPrimary, DarkOnSurface)

    val creditText: ColorProvider = resolve(
        LightSemanticColors.balanceCredit,
        DarkSemanticColors.balanceCredit,
    )
    val creditContainer: ColorProvider = resolve(
        LightSemanticColors.balanceCreditContainer,
        DarkSemanticColors.balanceCreditContainer,
    )
    val onTrackText: ColorProvider = resolve(
        LightSemanticColors.balanceOnTrack,
        DarkSemanticColors.balanceOnTrack,
    )
    val onTrackContainer: ColorProvider = resolve(
        LightSemanticColors.balanceOnTrackContainer,
        DarkSemanticColors.balanceOnTrackContainer,
    )
    val deficitText: ColorProvider = resolve(
        LightSemanticColors.balanceDeficit,
        DarkSemanticColors.balanceDeficit,
    )
    val deficitContainer: ColorProvider = resolve(
        LightSemanticColors.balanceDeficitContainer,
        DarkSemanticColors.balanceDeficitContainer,
    )
    val neutralContainer: ColorProvider = resolve(LightSurfaceContainer, DarkSurfaceContainer)

    fun statusAccent(status: PrepaymentTrafficLight): ColorProvider = when (status) {
        PrepaymentTrafficLight.CREDIT -> creditText
        PrepaymentTrafficLight.ON_TRACK -> onTrackText
        PrepaymentTrafficLight.DEFICIT -> deficitText
        PrepaymentTrafficLight.INSUFFICIENT_DATA,
        PrepaymentTrafficLight.NO_CONTRACT_DATA,
        PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA,
        -> onSurfaceVariant
    }

    fun statusContainer(status: PrepaymentTrafficLight): ColorProvider = when (status) {
        PrepaymentTrafficLight.CREDIT -> creditContainer
        PrepaymentTrafficLight.ON_TRACK -> onTrackContainer
        PrepaymentTrafficLight.DEFICIT -> deficitContainer
        PrepaymentTrafficLight.INSUFFICIENT_DATA,
        PrepaymentTrafficLight.NO_CONTRACT_DATA,
        PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA,
        -> neutralContainer
    }

    fun mediumAccent(medium: UtilityMedium): ColorProvider {
        val light = LightSemanticColors.forMedium(medium).chartAccent
        val dark = DarkSemanticColors.forMedium(medium).chartAccent
        return resolve(light, dark)
    }

    @SuppressLint("RestrictedApi")
    private fun resolve(light: Color, dark: Color): ColorProvider = when (themeMode) {
        ThemeMode.LIGHT -> ColorProvider(light)
        ThemeMode.DARK -> ColorProvider(dark)
        ThemeMode.SYSTEM -> DayNightColorProvider(day = light, night = dark)
    }
}
