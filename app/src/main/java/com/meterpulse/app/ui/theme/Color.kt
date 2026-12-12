package com.meterpulse.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.meterpulse.app.domain.model.UtilityMedium

// Modern Daylight (Light) Surface Tokens — DESIGN.md
val DaylightBackground = Color(0xFFF7F8FA)
val DaylightSurface = Color(0xFFFFFFFF)
val DaylightSurfaceContainer = Color(0xFFEEF1F5)
val DaylightSurfaceContainerHigh = Color(0xFFE5E9F0)
val DaylightOutlineVariant = Color(0xFFDCE1E8)
val DaylightOnSurface = Color(0xFF111827)
val DaylightOnSurfaceVariant = Color(0xFF4B5563)

// AMOLED Dark Surface Tokens — DESIGN.md
val AmoledBackground = Color(0xFF000000)
val AmoledSurface = Color(0xFF0A0B0E)
val AmoledSurfaceContainer = Color(0xFF14171D)
val AmoledSurfaceContainerHigh = Color(0xFF1C2029)
val AmoledOutlineVariant = Color(0xFF262B35)
val AmoledOnSurface = Color(0xFFF3F4F6)
val AmoledOnSurfaceVariant = Color(0xFF9CA3AF)

// Fallback Neutral Primary Accents (when Dynamic Color is disabled / API < 31)
val DaylightPrimary = Color(0xFF0F172A)
val DaylightOnPrimary = Color(0xFFFFFFFF)
val DaylightPrimaryContainer = Color(0xFFE2E8F0)
val DaylightOnPrimaryContainer = Color(0xFF0F172A)

val AmoledPrimary = Color(0xFFE2E8F0)
val AmoledOnPrimary = Color(0xFF0A0B0E)
val AmoledPrimaryContainer = Color(0xFF1E293B)
val AmoledOnPrimaryContainer = Color(0xFFF8FAFC)

@Immutable
data class MediumColorPair(
    val accent: Color,
    val container: Color,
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
    electricity = MediumColorPair(accent = Color(0xFFD97706), container = Color(0xFFFEF3C7)),
    pvFeedIn = MediumColorPair(accent = Color(0xFF059669), container = Color(0xFFD1FAE5)),
    gas = MediumColorPair(accent = Color(0xFFEA580C), container = Color(0xFFFFEDD5)),
    heat = MediumColorPair(accent = Color(0xFFBE123C), container = Color(0xFFFFE4E6)),
    water = MediumColorPair(accent = Color(0xFF0284C7), container = Color(0xFFE0F2FE)),
    balanceCredit = Color(0xFF10B981),
    balanceCreditContainer = Color(0xFFD1FAE5),
    balanceOnTrack = Color(0xFFF59E0B),
    balanceOnTrackContainer = Color(0xFFFEF3C7),
    balanceDeficit = Color(0xFFDC2626),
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
