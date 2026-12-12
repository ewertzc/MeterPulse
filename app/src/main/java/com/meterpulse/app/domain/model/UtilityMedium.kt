package com.meterpulse.app.domain.model

enum class UtilityMedium(
    val displayNameDe: String,
    val defaultUnit: String,
    val defaultObisCode: String? = null,
) {
    ELECTRICITY(
        displayNameDe = "Strom",
        defaultUnit = "kWh",
        defaultObisCode = "1.8.0",
    ),
    PV_FEED_IN(
        displayNameDe = "PV-Einspeisung",
        defaultUnit = "kWh",
        defaultObisCode = "2.8.0",
    ),
    GAS(
        displayNameDe = "Gas",
        defaultUnit = "m³",
    ),
    HEAT(
        displayNameDe = "Wärme",
        defaultUnit = "kWh",
    ),
    WATER(
        displayNameDe = "Wasser",
        defaultUnit = "m³",
    ),
}
