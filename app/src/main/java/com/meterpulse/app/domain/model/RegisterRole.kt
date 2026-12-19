package com.meterpulse.app.domain.model

enum class RegisterRole(
    val displayNameDe: String,
    val defaultObisCode: String?,
    val medium: UtilityMedium,
    val unit: MeasurementUnit,
) {
    SINGLE_TARIFF(
        displayNameDe = "Eintarif (Bezug)",
        defaultObisCode = "1.8.0",
        medium = UtilityMedium.ELECTRICITY,
        unit = MeasurementUnit.KWH,
    ),
    HIGH_TARIFF_HT(
        displayNameDe = "Hochtarif (HT)",
        defaultObisCode = "1.8.1",
        medium = UtilityMedium.ELECTRICITY,
        unit = MeasurementUnit.KWH,
    ),
    LOW_TARIFF_NT(
        displayNameDe = "Niedertarif (NT)",
        defaultObisCode = "1.8.2",
        medium = UtilityMedium.ELECTRICITY,
        unit = MeasurementUnit.KWH,
    ),
    GRID_IMPORT(
        displayNameDe = "Strombezug",
        defaultObisCode = "1.8.0",
        medium = UtilityMedium.ELECTRICITY,
        unit = MeasurementUnit.KWH,
    ),
    PV_FEED_IN(
        displayNameDe = "PV-Einspeisung",
        defaultObisCode = "2.8.0",
        medium = UtilityMedium.PV_FEED_IN,
        unit = MeasurementUnit.KWH,
    ),
    SOLAR_GENERATION(
        displayNameDe = "Solarerzeugung",
        defaultObisCode = null,
        medium = UtilityMedium.PV_FEED_IN,
        unit = MeasurementUnit.KWH,
    ),
    GAS_VOLUME(
        displayNameDe = "Gasvolumen",
        defaultObisCode = null,
        medium = UtilityMedium.GAS,
        unit = MeasurementUnit.CUBIC_METER,
    ),
    HEAT_ENERGY(
        displayNameDe = "Wärmemenge",
        defaultObisCode = null,
        medium = UtilityMedium.HEAT,
        unit = MeasurementUnit.KWH,
    ),
    WATER_VOLUME(
        displayNameDe = "Wasservolumen",
        defaultObisCode = null,
        medium = UtilityMedium.WATER,
        unit = MeasurementUnit.CUBIC_METER,
    ),
    ;

    val isElectricitySingleOrImport: Boolean
        get() = this == SINGLE_TARIFF || this == GRID_IMPORT
}
