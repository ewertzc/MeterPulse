package com.meterpulse.app.domain.homeassistant

import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Reading
import java.math.BigDecimal

enum class HomeAssistantSyncStatus {
    IDLE,
    SUCCESS,
    PARTIAL,
    ERROR,
}

enum class HaSyncErrorCode {
    NONE,
    NOT_ENABLED,
    INVALID_URL,
    TOKEN_MISSING,
    TOKEN_CORRUPTED,
    UNAUTHORIZED,
    FORBIDDEN,
    NOT_FOUND,
    HTTP_ERROR,
    TIMEOUT,
    UNREACHABLE,
    CLEARTEXT_BLOCKED,
    TLS_ERROR,
    RESPONSE_TOO_LARGE,
    INVALID_PAYLOAD,
    NO_MAPPINGS,
    UNKNOWN,
}

data class HomeAssistantConfig(
    val enabled: Boolean = false,
    val baseUrl: String = "",
    val backgroundSyncEnabled: Boolean = false,
    val syncIntervalHours: Long = HomeAssistantLimits.DEFAULT_SYNC_INTERVAL_HOURS,
    val sensorMappings: Map<Long, String> = emptyMap(),
    val lastSyncEpochMillis: Long? = null,
    val lastSyncImportedCount: Int = 0,
    val lastSyncSkippedCount: Int = 0,
    val lastSyncStatus: HomeAssistantSyncStatus = HomeAssistantSyncStatus.IDLE,
    val lastSyncErrorCode: HaSyncErrorCode = HaSyncErrorCode.NONE,
    val lastSyncErrorDetail: String? = null,
)

sealed interface HaSensorStateValue {
    data class Valid(val value: BigDecimal) : HaSensorStateValue
    data object Unavailable : HaSensorStateValue
    data object Unknown : HaSensorStateValue
    data class InvalidNumeric(val raw: String) : HaSensorStateValue
    data class Negative(val value: BigDecimal) : HaSensorStateValue
}

data class HaSensorCandidate(
    val entityId: String,
    val friendlyName: String,
    val unit: MeasurementUnit,
    val rawUnit: String,
    val stateClass: String,
    val deviceClass: String?,
    val stateValue: HaSensorStateValue,
    val lastUpdatedIso: String? = null,
)

enum class HaSkippedReason {
    SENSOR_NOT_FOUND,
    UNAVAILABLE,
    UNKNOWN,
    INVALID_NUMERIC,
    NEGATIVE_VALUE,
    UNIT_MISMATCH,
    DUPLICATE_OR_EXISTING_DATE,
    FUTURE_DATE,
    BACKWARDS_READING,
    EXCEEDS_ROLLOVER,
    IMPLAUSIBLE_JUMP,
    EXCEEDS_NEXT_READING,
    PLAUSIBILITY_BLOCKED,
}

data class HaSyncSkipDetail(
    val registerId: Long,
    val entityId: String,
    val reason: HaSkippedReason,
)

data class HaSyncPlan(
    val readingsToInsert: List<Reading>,
    val skipped: List<HaSyncSkipDetail>,
)
