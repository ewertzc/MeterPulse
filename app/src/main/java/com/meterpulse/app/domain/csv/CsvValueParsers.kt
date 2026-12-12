package com.meterpulse.app.domain.csv

import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/**
 * Pure Kotlin, linear-time scalar parsers for untrusted CSV cells.
 * Avoids complex/backtracking regexes (ReDoS-safe) and rejects malformed dates/numbers strictly.
 */
object CsvValueParsers {

    private val ISO_DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd")
        .withResolverStyle(ResolverStyle.STRICT)
    private val DE_DATE = DateTimeFormatter.ofPattern("d.M.uuuu")
        .withResolverStyle(ResolverStyle.STRICT)
    private val SLASH_DATE = DateTimeFormatter.ofPattern("d/M/uuuu")
        .withResolverStyle(ResolverStyle.STRICT)

    fun parseDate(raw: String): LocalDate? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 40) return null

        // Split optional time suffix (e.g. "2026-03-15 14:30", "2026-03-15T14:30:00Z", "15.03.2026 08:00")
        val separatorIndex = trimmed.indexOfFirst { it == ' ' || it == 'T' || it == 't' }
        val datePart: String
        if (separatorIndex > 0) {
            datePart = trimmed.substring(0, separatorIndex)
            val timePart = trimmed.substring(separatorIndex + 1).trim()
            if (!isPlausibleTimeSuffix(timePart)) return null
        } else {
            datePart = trimmed
        }

        return when {
            datePart.contains('-') -> parseWithFormatter(datePart, ISO_DATE)
            datePart.contains('.') -> parseWithFormatter(datePart, DE_DATE)
            datePart.contains('/') -> parseWithFormatter(datePart, SLASH_DATE)
            else -> null
        }
    }

    /**
     * Parses German (`12.345,6`, `12345,67`) and International (`12,345.6`, `12345.67`, `12345`) decimals.
     * Single `.` or single `,` is treated as decimal separator; grouped separators are validated strictly.
     */
    fun parseDecimal(raw: String): BigDecimal? {
        val cleaned = raw.trim()
            .replace("\u00A0", "")
            .replace("\u202F", "")
            .replace(" ", "")
        if (cleaned.isEmpty() || cleaned.length > 32) return null

        var startIdx = 0
        var sign = ""
        when (cleaned[0]) {
            '+' -> startIdx = 1
            '-' -> {
                sign = "-"
                startIdx = 1
            }
        }
        val body = cleaned.substring(startIdx)
        if (body.isEmpty()) return null

        var dotCount = 0
        var commaCount = 0
        var lastDot = -1
        var lastComma = -1
        for (i in body.indices) {
            when (val ch = body[i]) {
                in '0'..'9' -> Unit
                '.' -> {
                    dotCount++
                    lastDot = i
                }
                ',' -> {
                    commaCount++
                    lastComma = i
                }
                else -> return null
            }
        }

        val normalizedBody = when {
            dotCount == 0 && commaCount == 0 -> body

            dotCount > 0 && commaCount > 0 -> {
                if (lastComma > lastDot) {
                    // German format: 12.345,67
                    if (commaCount != 1) return null
                    val intPart = body.substring(0, lastComma)
                    val fracPart = body.substring(lastComma + 1)
                    if (!isValidGroupedInteger(intPart, '.') || fracPart.isEmpty()) return null
                    "${intPart.replace(".", "")}.$fracPart"
                } else {
                    // International format: 12,345.67
                    if (dotCount != 1) return null
                    val intPart = body.substring(0, lastDot)
                    val fracPart = body.substring(lastDot + 1)
                    if (!isValidGroupedInteger(intPart, ',') || fracPart.isEmpty()) return null
                    "${intPart.replace(",", "")}.$fracPart"
                }
            }

            commaCount == 1 -> {
                val intPart = body.substring(0, lastComma)
                val fracPart = body.substring(lastComma + 1)
                if (intPart.isEmpty() || fracPart.isEmpty()) return null
                "$intPart.$fracPart"
            }

            commaCount > 1 -> {
                if (!isValidGroupedInteger(body, ',')) return null
                body.replace(",", "")
            }

            dotCount == 1 -> {
                val intPart = body.substring(0, lastDot)
                val fracPart = body.substring(lastDot + 1)
                if (intPart.isEmpty() || fracPart.isEmpty()) return null
                "$intPart.$fracPart"
            }

            else -> {
                // Multiple dots -> German thousands separator without decimals (e.g. 1.234.567)
                if (!isValidGroupedInteger(body, '.')) return null
                body.replace(".", "")
            }
        }

        return runCatching { BigDecimal("$sign$normalizedBody") }.getOrNull()
    }

    fun parseBoolean(raw: String): Boolean? {
        val normalized = raw.trim().lowercase()
        return when (normalized) {
            "" -> false
            "true", "1", "yes", "y", "ja", "j", "x", "wahr" -> true
            "false", "0", "no", "n", "nein", "falsch", "-" -> false
            else -> null
        }
    }

    private fun parseWithFormatter(value: String, formatter: DateTimeFormatter): LocalDate? =
        runCatching { LocalDate.parse(value, formatter) }.getOrNull()

    private fun isPlausibleTimeSuffix(timePart: String): Boolean {
        if (timePart.length < 4 || timePart.length > 20) return false
        // Accept HH:mm, HH:mm:ss, HH:mm:ss.SSS, optional Z or ±HH:mm
        val colonIndex = timePart.indexOf(':')
        if (colonIndex !in 1..2) return false
        val hour = timePart.substring(0, colonIndex).toIntOrNull() ?: return false
        if (hour !in 0..23) return false
        val afterColon = timePart.substring(colonIndex + 1)
        if (afterColon.length < 2) return false
        val minute = afterColon.substring(0, 2).toIntOrNull() ?: return false
        if (minute !in 0..59) return false
        return afterColon.all {
            it in '0'..'9' || it == ':' || it == '.' || it == 'Z' || it == 'z' || it == '+' || it == '-'
        }
    }

    private fun isValidGroupedInteger(text: String, sep: Char): Boolean {
        if (text.isEmpty()) return false
        val groups = text.split(sep)
        if (groups.size < 2) return false
        val first = groups.first()
        if (first.isEmpty() || first.length > 3 || !first.all { it in '0'..'9' }) return false
        for (i in 1 until groups.size) {
            val group = groups[i]
            if (group.length != 3 || !group.all { it in '0'..'9' }) return false
        }
        return true
    }
}
