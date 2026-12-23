package com.meterpulse.app.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.meterpulse.app.R
import kotlinx.serialization.Serializable

sealed interface MeterPulseDestination {
    @Serializable
    data object Overview : MeterPulseDestination

    @Serializable
    data object Analytics : MeterPulseDestination

    @Serializable
    data object Contracts : MeterPulseDestination

    @Serializable
    data object Settings : MeterPulseDestination

    @Serializable
    data class MeterDetail(val meterId: Long) : MeterPulseDestination

    @Serializable
    data class OcrScanner(
        val meterId: Long,
        val initialRegisterId: Long? = null,
        val forMeterRound: Boolean = false,
    ) : MeterPulseDestination

    @Serializable
    data object CsvImport : MeterPulseDestination

    @Serializable
    data object HomeAssistant : MeterPulseDestination

    @Serializable
    data object SettingsReminders : MeterPulseDestination

    @Serializable
    data object SettingsBackup : MeterPulseDestination

    @Serializable
    data object ProviderReport : MeterPulseDestination

    @Serializable
    data class TariffSimulator(val contractId: Long) : MeterPulseDestination

    @Serializable
    data class BillChecker(val contractId: Long) : MeterPulseDestination

    @Serializable
    data object MeterRound : MeterPulseDestination

    @Serializable
    data object QrScanner : MeterPulseDestination
}

data class TopLevelTab(
    val destination: MeterPulseDestination,
    @param:StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

val MeterPulseTopLevelTabs = listOf(
    TopLevelTab(
        destination = MeterPulseDestination.Overview,
        labelRes = R.string.tab_overview,
        selectedIcon = Icons.Rounded.Home,
        unselectedIcon = Icons.Outlined.Home,
    ),
    TopLevelTab(
        destination = MeterPulseDestination.Analytics,
        labelRes = R.string.tab_analytics,
        selectedIcon = Icons.Rounded.Insights,
        unselectedIcon = Icons.Outlined.Insights,
    ),
    TopLevelTab(
        destination = MeterPulseDestination.Contracts,
        labelRes = R.string.tab_contracts,
        selectedIcon = Icons.Rounded.Description,
        unselectedIcon = Icons.Outlined.Description,
    ),
    TopLevelTab(
        destination = MeterPulseDestination.Settings,
        labelRes = R.string.tab_settings,
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
    ),
)
