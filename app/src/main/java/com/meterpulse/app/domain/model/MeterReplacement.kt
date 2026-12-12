package com.meterpulse.app.domain.model

import java.math.BigDecimal
import java.time.LocalDate

data class MeterReplacement(
    val id: Long = 0L,
    val supplyPointId: Long,
    val oldMeterId: Long,
    val newMeterId: Long,
    val removedOn: LocalDate,
    val installedOn: LocalDate,
    val note: String? = null,
    val registerLinks: List<MeterReplacementRegisterLink> = emptyList(),
) {
    init {
        require(!installedOn.isBefore(removedOn)) {
            "installedOn ($installedOn) must be on or after removedOn ($removedOn)."
        }
    }
}

data class MeterReplacementRegisterLink(
    val id: Long = 0L,
    val replacementId: Long = 0L,
    val oldRegisterId: Long? = null,
    val oldClosingReadingId: Long? = null,
    val oldClosingValue: BigDecimal? = null,
    val newRegisterId: Long? = null,
    val newOpeningReadingId: Long? = null,
    val newOpeningValue: BigDecimal? = null,
)

/**
 * Input specification for transferring registers atomically during a meter replacement.
 */
data class ReplacementRegisterSpec(
    val oldRegisterId: Long? = null,
    val oldClosingValue: BigDecimal? = null,
    val newRole: RegisterRole? = null,
    val newObisCode: String? = newRole?.defaultObisCode,
    val newOpeningValue: BigDecimal? = null,
    val newRolloverDigits: Int? = null,
    val reportedToProvider: Boolean = false,
)

data class MeterReplacementRequest(
    val oldMeterId: Long,
    val newMeterName: String,
    val newMeterType: MeterType,
    val newMeterNumber: String,
    val newLocation: String? = null,
    val newRolloverDigits: Int? = null,
    val removedOn: LocalDate,
    val installedOn: LocalDate,
    val note: String? = null,
    val recordedAtEpochMillis: Long,
    val registerTransfers: List<ReplacementRegisterSpec>,
) {
    init {
        require(!installedOn.isBefore(removedOn)) {
            "installedOn ($installedOn) must be on or after removedOn ($removedOn)."
        }
    }
}
