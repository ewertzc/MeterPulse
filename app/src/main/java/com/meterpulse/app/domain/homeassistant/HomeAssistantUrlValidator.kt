package com.meterpulse.app.domain.homeassistant

import java.net.URI
import java.util.Locale

enum class HaUrlTransportKind {
    HTTPS,
    LOCAL_MDNS_HTTP,
    LOCAL_IP_HTTP,
}

enum class HaUrlValidationError {
    EMPTY,
    TOO_LONG,
    UNSUPPORTED_SCHEME,
    INVALID_SYNTAX,
    CREDENTIALS_NOT_ALLOWED,
    QUERY_OR_FRAGMENT_NOT_ALLOWED,
    MISSING_HOST,
    INVALID_PORT,
    PUBLIC_HTTP_NOT_ALLOWED,
}

sealed interface HaUrlValidationResult {
    data class Valid(
        val normalizedBaseUrl: String,
        val host: String,
        val transportKind: HaUrlTransportKind,
    ) : HaUrlValidationResult

    data class Invalid(val error: HaUrlValidationError) : HaUrlValidationResult
}

enum class HaTokenValidationError {
    EMPTY,
    TOO_SHORT,
    TOO_LONG,
    CONTAINS_WHITESPACE_OR_CONTROL,
}

sealed interface HaTokenValidationResult {
    data class Valid(val token: String) : HaTokenValidationResult
    data class Invalid(val error: HaTokenValidationError) : HaTokenValidationResult
}

object HomeAssistantUrlValidator {

    private val LOCAL_MDNS_SUFFIXES = listOf(
        ".local",
        ".lan",
        ".fritz.box",
        ".home.arpa",
    )

    private val LOCAL_MDNS_EXACT_HOSTS = setOf(
        "localhost",
        "127.0.0.1",
        "::1",
        "fritz.box",
    )

    fun validateUrl(rawUrl: String): HaUrlValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return HaUrlValidationResult.Invalid(HaUrlValidationError.EMPTY)
        }
        if (trimmed.length > HomeAssistantLimits.MAX_URL_LENGTH) {
            return HaUrlValidationResult.Invalid(HaUrlValidationError.TOO_LONG)
        }
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) {
            return HaUrlValidationResult.Invalid(HaUrlValidationError.INVALID_SYNTAX)
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return HaUrlValidationResult.Invalid(HaUrlValidationError.INVALID_SYNTAX)
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "https" && scheme != "http") {
            return HaUrlValidationResult.Invalid(HaUrlValidationError.UNSUPPORTED_SCHEME)
        }
        if (!uri.rawUserInfo.isNullOrEmpty()) {
            return HaUrlValidationResult.Invalid(HaUrlValidationError.CREDENTIALS_NOT_ALLOWED)
        }
        if (uri.rawQuery != null || uri.rawFragment != null) {
            return HaUrlValidationResult.Invalid(HaUrlValidationError.QUERY_OR_FRAGMENT_NOT_ALLOWED)
        }

        val rawHost = uri.host?.trim()?.lowercase(Locale.ROOT)
        if (rawHost.isNullOrEmpty()) {
            return HaUrlValidationResult.Invalid(HaUrlValidationError.MISSING_HOST)
        }

        val port = uri.port
        if (port != -1 && (port < 1 || port > 65535)) {
            return HaUrlValidationResult.Invalid(HaUrlValidationError.INVALID_PORT)
        }

        val hostWithoutBrackets = rawHost.removePrefix("[").removeSuffix("]")
        val transportKind = when (scheme) {
            "https" -> HaUrlTransportKind.HTTPS
            "http" -> classifyLocalHttpHost(hostWithoutBrackets)
                ?: return HaUrlValidationResult.Invalid(HaUrlValidationError.PUBLIC_HTTP_NOT_ALLOWED)
            else -> return HaUrlValidationResult.Invalid(HaUrlValidationError.UNSUPPORTED_SCHEME)
        }

        val cleanedPath = (uri.rawPath ?: "").trimEnd('/')
        val portSegment = if (port != -1) ":$port" else ""
        val formattedHost = if (hostWithoutBrackets.contains(':')) {
            "[$hostWithoutBrackets]"
        } else {
            hostWithoutBrackets
        }
        val normalized = "$scheme://$formattedHost$portSegment$cleanedPath"

        return HaUrlValidationResult.Valid(
            normalizedBaseUrl = normalized,
            host = hostWithoutBrackets,
            transportKind = transportKind,
        )
    }

    fun validateToken(rawToken: String): HaTokenValidationResult {
        val trimmed = rawToken.trim()
        if (trimmed.isEmpty()) {
            return HaTokenValidationResult.Invalid(HaTokenValidationError.EMPTY)
        }
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) {
            return HaTokenValidationResult.Invalid(HaTokenValidationError.CONTAINS_WHITESPACE_OR_CONTROL)
        }
        if (trimmed.length < HomeAssistantLimits.MIN_TOKEN_LENGTH) {
            return HaTokenValidationResult.Invalid(HaTokenValidationError.TOO_SHORT)
        }
        if (trimmed.length > HomeAssistantLimits.MAX_TOKEN_LENGTH) {
            return HaTokenValidationResult.Invalid(HaTokenValidationError.TOO_LONG)
        }
        return HaTokenValidationResult.Valid(trimmed)
    }

    private fun classifyLocalHttpHost(host: String): HaUrlTransportKind? {
        if (host in LOCAL_MDNS_EXACT_HOSTS) {
            return HaUrlTransportKind.LOCAL_MDNS_HTTP
        }
        if (LOCAL_MDNS_SUFFIXES.any { suffix -> host.endsWith(suffix) && host.length > suffix.length }) {
            return HaUrlTransportKind.LOCAL_MDNS_HTTP
        }
        if (isPrivateIpv4(host) || isPrivateIpv6(host)) {
            return HaUrlTransportKind.LOCAL_IP_HTTP
        }
        return null
    }

    private fun isPrivateIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { part ->
            if (part.isEmpty() || part.length > 3 || part.any { !it.isDigit() }) return false
            val num = part.toIntOrNull() ?: return false
            if (num !in 0..255) return false
            num
        }
        val a = octets[0]
        val b = octets[1]
        return when {
            a == 10 -> true
            a == 172 && b in 16..31 -> true
            a == 192 && b == 168 -> true
            a == 169 && b == 254 -> true
            a == 127 -> true
            else -> false
        }
    }

    private fun isPrivateIpv6(host: String): Boolean {
        if (!host.contains(':')) return false
        val lower = host.lowercase(Locale.ROOT)
        return lower == "::1" ||
            lower.startsWith("fc") ||
            lower.startsWith("fd") ||
            lower.startsWith("fe80:")
    }
}
