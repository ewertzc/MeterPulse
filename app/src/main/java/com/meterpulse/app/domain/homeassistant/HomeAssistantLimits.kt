package com.meterpulse.app.domain.homeassistant

object HomeAssistantLimits {
    const val CONNECT_TIMEOUT_MS: Int = 5_000
    const val READ_TIMEOUT_MS: Int = 10_000
    const val MAX_API_PING_BYTES: Long = 64L * 1024L
    const val MAX_STATES_RESPONSE_BYTES: Long = 2L * 1024L * 1024L
    const val MAX_ENTITY_COUNT: Int = 5_000
    const val MAX_URL_LENGTH: Int = 256
    const val MIN_TOKEN_LENGTH: Int = 16
    const val MAX_TOKEN_LENGTH: Int = 1_024
    const val DEFAULT_SYNC_INTERVAL_HOURS: Long = 12L
    const val MAX_ERROR_DETAIL_LENGTH: Int = 160
    const val SYNC_NOTE_PREFIX: String = "Home Assistant"
}
