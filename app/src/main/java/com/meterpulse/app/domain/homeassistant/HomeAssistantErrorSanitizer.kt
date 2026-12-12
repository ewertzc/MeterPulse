package com.meterpulse.app.domain.homeassistant

object HomeAssistantErrorSanitizer {

    private val BEARER_PATTERN = Regex("(?i)Bearer\\s+[^\\s,;\"']+")
    private val AUTH_HEADER_PATTERN = Regex("(?i)Authorization\\s*[:=]\\s*[^\\r\\n]+")
    private val URL_CREDENTIALS_PATTERN = Regex("(https?://)[^/@\\s]+@")
    private val TOKEN_QUERY_PATTERN = Regex("(?i)(token|access_token|auth)=[^&\\s]+")
    private val WHITESPACE_RUN_PATTERN = Regex("\\s+")

    fun sanitize(rawMessage: String?, secretToken: String? = null): String {
        if (rawMessage.isNullOrBlank()) return ""
        var cleaned = rawMessage
        val token = secretToken?.trim()
        if (!token.isNullOrEmpty() && token.length >= 4) {
            cleaned = cleaned.replace(token, "[REDACTED]")
        }
        cleaned = BEARER_PATTERN.replace(cleaned, "Bearer [REDACTED]")
        cleaned = AUTH_HEADER_PATTERN.replace(cleaned, "Authorization: [REDACTED]")
        cleaned = URL_CREDENTIALS_PATTERN.replace(cleaned, "$1[REDACTED]@")
        cleaned = TOKEN_QUERY_PATTERN.replace(cleaned, "$1=[REDACTED]")
        cleaned = cleaned
            .map { ch -> if (ch.isISOControl()) ' ' else ch }
            .joinToString("")
            .let { WHITESPACE_RUN_PATTERN.replace(it, " ") }
            .trim()

        return if (cleaned.length > HomeAssistantLimits.MAX_ERROR_DETAIL_LENGTH) {
            cleaned.take(HomeAssistantLimits.MAX_ERROR_DETAIL_LENGTH - 1) + "…"
        } else {
            cleaned
        }
    }
}
