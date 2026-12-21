package com.meterpulse.app.domain.report

import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate

enum class HandoverReason {
    MOVE_IN,
    MOVE_OUT,
    METER_REPLACEMENT,
    GENERAL,
}

data class HandoverProtocolRequest(
    val reason: HandoverReason = HandoverReason.MOVE_OUT,
    val handoverDate: LocalDate,
    val selectedMeterIds: Set<Long>,
    val includePhotos: Boolean = true,
    val propertyAddress: String? = null,
    val handoverFromName: String? = null,
    val handoverToName: String? = null,
    val notes: String? = null,
)

data class HandoverRegisterReading(
    val registerId: Long,
    val role: RegisterRole,
    val obisCode: String?,
    val unit: MeasurementUnit,
    val readingDate: LocalDate?,
    val value: BigDecimal?,
    val readingKind: ReadingKind?,
    val isFallbackAfterHandoverDate: Boolean = false,
    val photoPath: String? = null,
) {
    val hasReading: Boolean
        get() = value != null && readingDate != null
}

/**
 * Deduplicated proof photo attached to a meter entry (e.g. when HT and NT registers share the same
 * photo file, it is represented once with all matching registers).
 */
data class HandoverMeterPhoto(
    val photoPath: String,
    val registerRoles: List<RegisterRole>,
    val obisCodes: List<String?>,
    val readingDate: LocalDate?,
)

data class HandoverMeterEntry(
    val meterId: Long,
    val meterName: String,
    val meterType: MeterType,
    val primaryMedium: UtilityMedium,
    val meterNumber: String,
    val location: String?,
    val isActive: Boolean,
    val installedOn: LocalDate?,
    val removedOn: LocalDate?,
    val registers: List<HandoverRegisterReading>,
    val distinctPhotos: List<HandoverMeterPhoto> = emptyList(),
)

data class HandoverProtocolData(
    val reason: HandoverReason,
    val handoverDate: LocalDate,
    val generatedOn: LocalDate,
    val propertyAddress: String?,
    val handoverFromName: String?,
    val handoverToName: String?,
    val notes: String?,
    val includePhotos: Boolean,
    val meters: List<HandoverMeterEntry>,
    val suggestedFileName: String,
)
