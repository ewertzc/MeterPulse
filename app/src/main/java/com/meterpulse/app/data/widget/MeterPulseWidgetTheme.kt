package com.meterpulse.app.data.widget

import android.annotation.SuppressLint
import androidx.compose.ui.graphics.Color
import androidx.glance.color.ColorProvider as DayNightColorProvider
import androidx.glance.unit.ColorProvider
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.ui.theme.AmoledBackground
import com.meterpulse.app.ui.theme.AmoledOnSurface
import com.meterpulse.app.ui.theme.AmoledOnSurfaceVariant
import com.meterpulse.app.ui.theme.AmoledOutlineVariant
import com.meterpulse.app.ui.theme.AmoledSurfaceContainer
import com.meterpulse.app.ui.theme.AmoledSurfaceContainerHigh
import com.meterpulse.app.ui.theme.DarkSemanticColors
import com.meterpulse.app.ui.theme.DaylightOnPrimary
import com.meterpulse.app.ui.theme.DaylightOnSurface
import com.meterpulse.app.ui.theme.DaylightOnSurfaceVariant
import com.meterpulse.app.ui.theme.DaylightOutlineVariant
import com.meterpulse.app.ui.theme.DaylightPrimary
import com.meterpulse.app.ui.theme.DaylightSurface
import com.meterpulse.app.ui.theme.DaylightSurfaceContainer
import com.meterpulse.app.ui.theme.LightSemanticColors

/**
 * Resolves Modern Daylight & AMOLED Dark tokens for Jetpack Glance while honoring the user's
 * explicit in-app [ThemeMode] preference (SYSTEM follows launcher day/night, LIGHT and DARK pin
 * the exact palette).
 */
internal data class WidgetPalette(
    val themeMode: ThemeMode,
) {
    val surface: ColorProvider = resolve(DaylightSurface, AmoledBackground)
    val surfaceBorder: ColorProvider = resolve(DaylightOutlineVariant, AmoledOutlineVariant)
    val rowSurface: ColorProvider = resolve(DaylightSurfaceContainer, AmoledSurfaceContainer)
    val onSurface: ColorProvider = resolve(DaylightOnSurface, AmoledOnSurface)
    val onSurfaceVariant: ColorProvider = resolve(DaylightOnSurfaceVariant, AmoledOnSurfaceVariant)
    val ctaContainer: ColorProvider = resolve(DaylightPrimary, AmoledSurfaceContainerHigh)
    val ctaContent: ColorProvider = resolve(DaylightOnPrimary, AmoledOnSurface)

    val creditText: ColorProvider = resolve(Color(0xFF047857), DarkSemanticColors.balanceCredit)
    val creditContainer: ColorProvider = resolve(
        LightSemanticColors.balanceCreditContainer,
        DarkSemanticColors.balanceCreditContainer,
    )
    val onTrackText: ColorProvider = resolve(Color(0xFFB45309), DarkSemanticColors.balanceOnTrack)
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
    val neutralContainer: ColorProvider = resolve(DaylightSurfaceContainer, AmoledSurfaceContainer)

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
        val light = LightSemanticColors.forMedium(medium).accent
        val dark = DarkSemanticColors.forMedium(medium).accent
        return resolve(light, dark)
    }

    @SuppressLint("RestrictedApi")
    private fun resolve(light: Color, dark: Color): ColorProvider = when (themeMode) {
        ThemeMode.DAYLIGHT -> ColorProvider(light)
        ThemeMode.AMOLED_DARK -> ColorProvider(dark)
        ThemeMode.SYSTEM -> DayNightColorProvider(day = light, night = dark)
    }
}
