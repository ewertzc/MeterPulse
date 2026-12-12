package com.meterpulse.app.domain.model

import java.time.LocalDate

data class SupplyPoint(
    val id: Long = 0L,
    val name: String,
    val primaryMedium: UtilityMedium,
    val createdAtEpochMillis: Long,
)

data class Meter(
    val id: Long = 0L,
    val supplyPointId: Long,
    val name: String,
    val meterType: MeterType,
    val meterNumber: String,
    val location: String? = null,
    val rolloverDigits: Int? = null,
    val installedOn: LocalDate? = null,
    val removedOn: LocalDate? = null,
    val isActive: Boolean = true,
    val createdAtEpochMillis: Long,
) {
    init {
        if (rolloverDigits != null) {
            require(rolloverDigits in 1..12) {
                "rolloverDigits must be between 1 and 12, got $rolloverDigits."
            }
        }
        if (installedOn != null && removedOn != null) {
            require(!removedOn.isBefore(installedOn)) {
                "removedOn ($removedOn) must not be before installedOn ($installedOn)."
            }
        }
    }
}

data class MeterRegister(
    val id: Long = 0L,
    val meterId: Long,
    val role: RegisterRole,
    val obisCode: String? = role.defaultObisCode,
    val medium: UtilityMedium = role.medium,
    val unit: MeasurementUnit = role.unit,
    val rolloverDigits: Int? = null,
    val sortOrder: Int = 0,
) {
    init {
        if (rolloverDigits != null) {
            require(rolloverDigits in 1..12) {
                "rolloverDigits must be between 1 and 12, got $rolloverDigits."
            }
        }
    }

    fun effectiveRolloverDigits(meterRolloverDigits: Int?): Int? = rolloverDigits ?: meterRolloverDigits
}

data class MeterWithRegisters(
    val meter: Meter,
    val registers: List<MeterRegister>,
)
