package com.meterpulse.app.domain.model

enum class MeterType(
    val displayNameDe: String,
    val primaryMedium: UtilityMedium,
    val defaultRegisterRoles: List<RegisterRole>,
    val excludeWastewaterByDefault: Boolean = false,
) {
    ELECTRICITY_SINGLE(
        displayNameDe = "Strom Eintarif",
        primaryMedium = UtilityMedium.ELECTRICITY,
        defaultRegisterRoles = listOf(RegisterRole.SINGLE_TARIFF),
    ),
    ELECTRICITY_DUAL_HT_NT(
        displayNameDe = "Strom Zweitarif (HT/NT)",
        primaryMedium = UtilityMedium.ELECTRICITY,
        defaultRegisterRoles = listOf(RegisterRole.HIGH_TARIFF_HT, RegisterRole.LOW_TARIFF_NT),
    ),
    ELECTRICITY_BIDIRECTIONAL_PV(
        displayNameDe = "Strom Zweirichtung / PV",
        primaryMedium = UtilityMedium.ELECTRICITY,
        defaultRegisterRoles = listOf(RegisterRole.GRID_IMPORT, RegisterRole.PV_FEED_IN),
    ),
    PV_FEED_IN_ONLY(
        displayNameDe = "PV-Einspeisezähler",
        primaryMedium = UtilityMedium.PV_FEED_IN,
        defaultRegisterRoles = listOf(RegisterRole.PV_FEED_IN),
    ),
    BALCONY_SOLAR(
        displayNameDe = "Balkonkraftwerk",
        primaryMedium = UtilityMedium.PV_FEED_IN,
        defaultRegisterRoles = listOf(RegisterRole.SOLAR_GENERATION),
    ),
    GAS(
        displayNameDe = "Gas",
        primaryMedium = UtilityMedium.GAS,
        defaultRegisterRoles = listOf(RegisterRole.GAS_VOLUME),
    ),
    HEAT_KWH(
        displayNameDe = "Wärmezähler",
        primaryMedium = UtilityMedium.HEAT,
        defaultRegisterRoles = listOf(RegisterRole.HEAT_ENERGY),
    ),
    WATER_COLD(
        displayNameDe = "Kaltwasser",
        primaryMedium = UtilityMedium.WATER,
        defaultRegisterRoles = listOf(RegisterRole.WATER_VOLUME),
    ),
    WATER_HOT(
        displayNameDe = "Warmwasser",
        primaryMedium = UtilityMedium.WATER,
        defaultRegisterRoles = listOf(RegisterRole.WATER_VOLUME),
    ),
    WATER_GARDEN(
        displayNameDe = "Gartenwasser",
        primaryMedium = UtilityMedium.WATER,
        defaultRegisterRoles = listOf(RegisterRole.WATER_VOLUME),
        excludeWastewaterByDefault = true,
    ),
    ;

    val isWater: Boolean
        get() = primaryMedium == UtilityMedium.WATER

    val isBalconySolar: Boolean
        get() = this == BALCONY_SOLAR
}
