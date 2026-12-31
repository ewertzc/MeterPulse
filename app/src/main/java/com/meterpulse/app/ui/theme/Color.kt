package com.meterpulse.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.meterpulse.app.domain.model.UtilityMedium

// Polished Light (Daylight) Surface & Ink Tokens — DESIGN.md
val LightBackground = Color(0xFFF2F4F8)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceContainer = Color(0xFFEDF0F5)
val LightSurfaceContainerHigh = Color(0xFFEDF0F5)
val LightSurfaceContainerHighest = Color(0xFFE2E7F0)
val LightOutlineVariant = Color(0xFFDCE2EB)
val LightOutline = Color(0xFFB6C0D0)
val LightOnSurface = Color(0xFF151820)
val LightOnSurfaceVariant = Color(0xFF586274)

// Graphite Dark Surface & Ink Tokens — DESIGN.md
val DarkBackground = Color(0xFF121418)
val DarkSurface = Color(0xFF1B1E24)
val DarkSurfaceContainer = Color(0xFF242830)
val DarkSurfaceContainerHigh = Color(0xFF242830)
val DarkSurfaceContainerHighest = Color(0xFF2C313C)
val DarkOutlineVariant = Color(0xFF303540)
val DarkOutline = Color(0xFF485060)
val DarkOnSurface = Color(0xFFEEF0F4)
val DarkOnSurfaceVariant = Color(0xFFA5AEBE)

// Fallback Neutral Primary Accents (when Dynamic Color is disabled / API < 31)
val LightPrimary = Color(0xFF151820)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFFE2E7F0)
val LightOnPrimaryContainer = Color(0xFF151820)

val DarkPrimary = Color(0xFFEEF0F4)
val DarkOnPrimary = Color(0xFF121418)
val DarkPrimaryContainer = Color(0xFF2C313C)
val DarkOnPrimaryContainer = Color(0xFFEEF0F4)

// Refined Graphite Control Tokens (Switches & Light Primary FAB — immune to monochrome #000000/#FFFFFF extremes)
val DarkSwitchCheckedTrack = Color(0xFF8E97A8)
val DarkSwitchCheckedThumb = Color(0xFF151820)
val DarkSwitchUncheckedThumb = Color(0xFF8E97A8)

val LightSwitchCheckedTrack = Color(0xFF474F5E)
val LightSwitchUncheckedBorder = Color(0xFF9AA4B4)

val LightFabContainer = Color(0xFF333945)
val LightFabContent = Color(0xFFF5F7FA)

/**
 * Semantic utility medium color tokens.
 * - [accent]: WCAG AA (`>= 4.5:1`) foreground color for text, delta figures, links, and small icons.
 * - [container]: Soft tinted pill / badge container surface paired with [accent].
 * - [chartAccent]: Vivid stroke / bar / sparkline / gauge arc color (defaults to [accent]).
 */
@Immutable
data class MediumColorPair(
    val accent: Color,
    val container: Color,
    val chartAccent: Color = accent,
)

@Immutable
data class MeterPulseSemanticColors(
    val electricity: MediumColorPair,
    val pvFeedIn: MediumColorPair,
    val gas: MediumColorPair,
    val heat: MediumColorPair,
    val water: MediumColorPair,
    val balanceCredit: Color,
    val balanceCreditContainer: Color,
    val balanceOnTrack: Color,
    val balanceOnTrackContainer: Color,
    val balanceDeficit: Color,
    val balanceDeficitContainer: Color,
) {
    fun forMedium(medium: UtilityMedium): MediumColorPair = when (medium) {
        UtilityMedium.ELECTRICITY -> electricity
        UtilityMedium.PV_FEED_IN -> pvFeedIn
        UtilityMedium.GAS -> gas
        UtilityMedium.HEAT -> heat
        UtilityMedium.WATER -> water
    }
}

val LightSemanticColors = MeterPulseSemanticColors(
    electricity = MediumColorPair(
        accent = Color(0xFFB45309),
        container = Color(0xFFFEF3C7),
        chartAccent = Color(0xFFD97706),
    ),
    pvFeedIn = MediumColorPair(
        accent = Color(0xFF047857),
        container = Color(0xFFD1FAE5),
        chartAccent = Color(0xFF059669),
    ),
    gas = MediumColorPair(
        accent = Color(0xFFC2410C),
        container = Color(0xFFFFEDD5),
        chartAccent = Color(0xFFEA580C),
    ),
    heat = MediumColorPair(
        accent = Color(0xFFBE123C),
        container = Color(0xFFFFE4E6),
        chartAccent = Color(0xFFBE123C),
    ),
    water = MediumColorPair(
        accent = Color(0xFF0369A1),
        container = Color(0xFFE0F2FE),
        chartAccent = Color(0xFF0284C7),
    ),
    balanceCredit = Color(0xFF047857),
    balanceCreditContainer = Color(0xFFD1FAE5),
    balanceOnTrack = Color(0xFFB45309),
    balanceOnTrackContainer = Color(0xFFFEF3C7),
    balanceDeficit = Color(0xFFB91C1C),
    balanceDeficitContainer = Color(0xFFFEE2E2),
)

val DarkSemanticColors = MeterPulseSemanticColors(
    electricity = MediumColorPair(accent = Color(0xFFFBBF24), container = Color(0xFF3B2804)),
    pvFeedIn = MediumColorPair(accent = Color(0xFF34D399), container = Color(0xFF052E22)),
    gas = MediumColorPair(accent = Color(0xFFFB923C), container = Color(0xFF3D1A08)),
    heat = MediumColorPair(accent = Color(0xFFFB7185), container = Color(0xFF3F0D1B)),
    water = MediumColorPair(accent = Color(0xFF38BDF8), container = Color(0xFF072A3E)),
    balanceCredit = Color(0xFF34D399),
    balanceCreditContainer = Color(0xFF052E22),
    balanceOnTrack = Color(0xFFFBBF24),
    balanceOnTrackContainer = Color(0xFF3B2804),
    balanceDeficit = Color(0xFFF87171),
    balanceDeficitContainer = Color(0xFF3F1215),
)
