package com.meterpulse.app.ui.common

import com.meterpulse.app.domain.analytics.AnalyticsBucketKey
import com.meterpulse.app.domain.math.YearQuarter
import com.meterpulse.app.domain.model.MeasurementUnit
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

object GermanNumberFormat {

    private val germanSymbols: DecimalFormatSymbols
        get() = DecimalFormatSymbols(Locale.GERMANY)

    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY)
    private val shortDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yy", Locale.GERMANY)
    private val dayMonthFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMANY)

    private val groupedDotsPattern = Regex("""^\d{1,3}(\.\d{3})+$""")
    private val groupedCommasPattern = Regex("""^\d{1,3}(,\d{3})+$""")
    private val plainDigitsPattern = Regex("""^\d+$""")

    /**
     * Parses German and international decimal strings unambiguously into [BigDecimal]:
     * - When both `.` and `,` appear, the **last** separator is the decimal separator (`1.234,56` -> `1234.56`, `1,234.56` -> `1234.56`).
     * - A single `,` or a single `.` (e.g. Android `KeyboardType.Decimal` for `123.456` m³) is always treated as a decimal separator.
     * - Multiple `.` (without `,`) or multiple `,` (without `.`) are treated as thousand separators (`1.234.567` -> `1234567`).
     * - Returns `null` on blank or malformed inputs.
     */
    fun parseDecimal(raw: String): BigDecimal? {
        val cleaned = raw
            .replace("\u00A0", "")
            .replace(" ", "")
            .trim()
        if (cleaned.isEmpty()) return null

        val sign: String
        val unsigned: String
        when {
            cleaned.startsWith('-') -> {
                sign = "-"
                unsigned = cleaned.substring(1)
            }
            cleaned.startsWith('+') -> {
                sign = ""
                unsigned = cleaned.substring(1)
            }
            else -> {
                sign = ""
                unsigned = cleaned
            }
        }
        if (unsigned.isEmpty()) return null
        if (unsigned.any { it !in '0'..'9' && it != '.' && it != ',' }) return null

        val dotCount = unsigned.count { it == '.' }
        val commaCount = unsigned.count { it == ',' }

        val normalizedUnsigned: String = when {
            dotCount == 0 && commaCount == 0 -> unsigned

            dotCount > 0 && commaCount > 0 -> {
                val lastDot = unsigned.lastIndexOf('.')
                val lastComma = unsigned.lastIndexOf(',')
                val decimalSep = if (lastComma > lastDot) ',' else '.'
                val thousandSep = if (decimalSep == ',') '.' else ','
                val decimalIndex = maxOf(lastDot, lastComma)

                val intPart = unsigned.substring(0, decimalIndex)
                val fracPart = unsigned.substring(decimalIndex + 1)
                if (intPart.isEmpty() || fracPart.isEmpty()) return null
                if (intPart.contains(decimalSep) || fracPart.contains('.') || fracPart.contains(',')) return null

                val validGrouping = if (thousandSep == '.') {
                    groupedDotsPattern.matches(intPart)
                } else {
                    groupedCommasPattern.matches(intPart)
                }
                if (!validGrouping) return null

                val cleanInt = intPart.replace(thousandSep.toString(), "")
                "$cleanInt.$fracPart"
            }

            dotCount == 1 && commaCount == 0 -> {
                val idx = unsigned.indexOf('.')
                val intPart = unsigned.substring(0, idx)
                val fracPart = unsigned.substring(idx + 1)
                if (fracPart.isEmpty()) return null
                if (intPart.isEmpty()) "0.$fracPart" else "$intPart.$fracPart"
            }

            commaCount == 1 && dotCount == 0 -> {
                val idx = unsigned.indexOf(',')
                val intPart = unsigned.substring(0, idx)
                val fracPart = unsigned.substring(idx + 1)
                if (fracPart.isEmpty()) return null
                if (intPart.isEmpty()) "0.$fracPart" else "$intPart.$fracPart"
            }

            dotCount > 1 && commaCount == 0 -> {
                if (!groupedDotsPattern.matches(unsigned)) return null
                unsigned.replace(".", "")
            }

            commaCount > 1 && dotCount == 0 -> {
                if (!groupedCommasPattern.matches(unsigned)) return null
                unsigned.replace(",", "")
            }

            else -> return null
        }

        if (normalizedUnsigned.isEmpty()) return null
        val dotIndex = normalizedUnsigned.indexOf('.')
        val validNormalized = if (dotIndex < 0) {
            plainDigitsPattern.matches(normalizedUnsigned)
        } else {
            val left = normalizedUnsigned.substring(0, dotIndex)
            val right = normalizedUnsigned.substring(dotIndex + 1)
            plainDigitsPattern.matches(left) && plainDigitsPattern.matches(right)
        }
        if (!validNormalized) return null

        return runCatching { BigDecimal(sign + normalizedUnsigned) }.getOrNull()
    }

    fun parsePositiveInt(raw: String): Int? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || !plainDigitsPattern.matches(trimmed)) return null
        return trimmed.toIntOrNull()
    }

    fun formatReading(
        value: BigDecimal,
        unit: MeasurementUnit? = null,
        maxFractionDigits: Int = 3,
    ): String {
        val formatter = DecimalFormat("#,##0", germanSymbols).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = maxFractionDigits
            roundingMode = RoundingMode.HALF_UP
        }
        val formatted = formatter.format(value)
        return if (unit != null) "$formatted ${unit.symbol}" else formatted
    }

    fun formatDelta(
        value: BigDecimal,
        unit: MeasurementUnit,
        signed: Boolean = true,
    ): String {
        val signPrefix = when {
            !signed -> ""
            value > BigDecimal.ZERO -> "+"
            value < BigDecimal.ZERO -> "−"
            else -> "±"
        }
        val absFormatted = formatReading(value.abs(), unit = null, maxFractionDigits = 2)
        return "$signPrefix$absFormatted ${unit.symbol}"
    }

    fun defaultPerDaySuffix(locale: Locale = Locale.getDefault()): String =
        if (locale.language.equals("de", ignoreCase = true)) "/Tag" else "/d"

    fun formatDailyAverage(
        value: BigDecimal,
        unit: MeasurementUnit,
        perDaySuffix: String = defaultPerDaySuffix(),
    ): String {
        val formatted = formatReading(value, unit = null, maxFractionDigits = 2)
        return "Ø $formatted ${unit.symbol}$perDaySuffix"
    }

    fun formatCurrency(
        value: BigDecimal,
        signed: Boolean = false,
    ): String {
        val formatter = DecimalFormat("#,##0.00", germanSymbols).apply {
            roundingMode = RoundingMode.HALF_UP
        }
        val rounded = value.setScale(2, RoundingMode.HALF_UP)
        val absFormatted = formatter.format(rounded.abs())
        val prefix = when {
            rounded < BigDecimal.ZERO -> "−"
            signed && rounded > BigDecimal.ZERO -> "+"
            else -> ""
        }
        return "$prefix$absFormatted €"
    }

    /**
     * Formats Euro amounts compactly: omits `,00` for whole Euros (e.g. `138 €`, `+38 €`, `−15 €`)
     * while preserving cents when present (e.g. `+38,50 €`).
     */
    fun formatCompactEuro(
        value: BigDecimal,
        signed: Boolean = false,
    ): String {
        val rounded = value.setScale(2, RoundingMode.HALF_UP)
        val isWhole = rounded.stripTrailingZeros().scale() <= 0
        val pattern = if (isWhole) "#,##0" else "#,##0.00"
        val formatter = DecimalFormat(pattern, germanSymbols).apply {
            roundingMode = RoundingMode.HALF_UP
        }
        val absFormatted = formatter.format(rounded.abs())
        val prefix = when {
            rounded < BigDecimal.ZERO -> "−"
            signed && rounded > BigDecimal.ZERO -> "+"
            else -> ""
        }
        return "$prefix$absFormatted €"
    }

    fun formatCtPerKwh(value: BigDecimal): String {
        val formatter = DecimalFormat("#,##0.##", germanSymbols).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 3
            roundingMode = RoundingMode.HALF_UP
        }
        return "${formatter.format(value)} ct/kWh"
    }

    fun formatEurPerM3(value: BigDecimal): String {
        val formatter = DecimalFormat("#,##0.##", germanSymbols).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 3
            roundingMode = RoundingMode.HALF_UP
        }
        return "${formatter.format(value)} €/m³"
    }

    fun formatInputDecimal(value: BigDecimal): String {
        val plain = value.stripTrailingZeros().toPlainString()
        return plain.replace('.', ',')
    }

    /**
     * Formats a plain editable reading number with zero thousands separators and zero unit suffix
     * (e.g. `1574` or `1234,5` in German / `1234.5` in English) for fast 1-digit corrections.
     */
    fun formatEditableDecimal(
        value: BigDecimal,
        locale: Locale = Locale.getDefault(),
    ): String {
        val plain = value.stripTrailingZeros().toPlainString()
        return if (locale.language.equals("de", ignoreCase = true)) {
            plain.replace('.', ',')
        } else {
            plain
        }
    }

    fun formatDate(date: LocalDate): String = date.format(dateFormatter)

    fun formatShortDate(date: LocalDate): String = date.format(shortDateFormatter)

    fun formatDayMonth(month: Int, day: Int): String {
        val safeDate = LocalDate.of(2024, month.coerceIn(1, 12), day.coerceIn(1, 28))
        return if (day <= 28) {
            safeDate.format(dayMonthFormatter)
        } else {
            "%02d.%02d.".format(Locale.GERMANY, day, month)
        }
    }

    private fun shortMonthLabel(yearMonth: YearMonth, locale: Locale): String {
        val cleaned = yearMonth.month
            .getDisplayName(TextStyle.SHORT_STANDALONE, locale)
            .trim()
            .trimEnd('.')
        return cleaned.ifBlank { "%02d".format(Locale.US, yearMonth.monthValue) }
    }

    private fun fullMonthLabel(yearMonth: YearMonth, locale: Locale): String {
        val cleaned = yearMonth.month
            .getDisplayName(TextStyle.FULL_STANDALONE, locale)
            .trim()
        return cleaned.ifBlank { "%02d".format(Locale.US, yearMonth.monthValue) }
    }

    fun formatBucketAxisLabel(
        key: AnalyticsBucketKey,
        locale: Locale = Locale.getDefault(),
    ): String = when (key) {
        is AnalyticsBucketKey.Month -> shortMonthLabel(key.yearMonth, locale)
        is AnalyticsBucketKey.Quarter -> "Q${key.yearQuarter.quarter} ${key.yearQuarter.year % 100}"
        is AnalyticsBucketKey.Year -> key.year.toString()
    }

    fun formatBucketShortLabel(
        key: AnalyticsBucketKey,
        locale: Locale = Locale.getDefault(),
    ): String = when (key) {
        is AnalyticsBucketKey.Month -> "${shortMonthLabel(key.yearMonth, locale)} ${key.yearMonth.year % 100}"
        is AnalyticsBucketKey.Quarter -> "Q${key.yearQuarter.quarter} ${key.yearQuarter.year}"
        is AnalyticsBucketKey.Year -> key.year.toString()
    }

    fun formatBucketFullLabel(
        key: AnalyticsBucketKey,
        locale: Locale = Locale.getDefault(),
    ): String = when (key) {
        is AnalyticsBucketKey.Month -> "${fullMonthLabel(key.yearMonth, locale)} ${key.yearMonth.year}"
        is AnalyticsBucketKey.Quarter -> "Q${key.yearQuarter.quarter} ${key.yearQuarter.year}"
        is AnalyticsBucketKey.Year -> key.year.toString()
    }

    fun formatSignedPercent(value: BigDecimal): String {
        val rounded = value.setScale(1, RoundingMode.HALF_UP)
        val formatter = DecimalFormat("#,##0.0", germanSymbols).apply {
            roundingMode = RoundingMode.HALF_UP
        }
        val absFormatted = formatter.format(rounded.abs())
        val prefix = when {
            rounded > BigDecimal.ZERO -> "+"
            rounded < BigDecimal.ZERO -> "−"
            else -> ""
        }
        return "$prefix$absFormatted %"
    }

    fun formatCompactAxisValue(
        value: Double,
        isCurrency: Boolean = false,
    ): String {
        val absValue = abs(value)
        val sign = if (value < -1e-9) "−" else ""
        val numberStr = when {
            absValue >= 10_000.0 -> {
                val k = absValue / 1_000.0
                val fmt = DecimalFormat("#,##0", germanSymbols).apply { roundingMode = RoundingMode.HALF_UP }
                "${fmt.format(k)}k"
            }
            absValue >= 1_000.0 -> {
                val k = absValue / 1_000.0
                val fmt = DecimalFormat("#,##0.#", germanSymbols).apply { roundingMode = RoundingMode.HALF_UP }
                "${fmt.format(k)}k"
            }
            absValue >= 100.0 -> {
                val fmt = DecimalFormat("#,##0", germanSymbols).apply { roundingMode = RoundingMode.HALF_UP }
                fmt.format(absValue)
            }
            absValue >= 10.0 -> {
                val fmt = DecimalFormat("#,##0.#", germanSymbols).apply { roundingMode = RoundingMode.HALF_UP }
                fmt.format(absValue)
            }
            absValue > 0.0 -> {
                val fmt = DecimalFormat("#,##0.##", germanSymbols).apply { roundingMode = RoundingMode.HALF_UP }
                fmt.format(absValue)
            }
            else -> "0"
        }
        return if (isCurrency) "$sign$numberStr €" else "$sign$numberStr"
    }

    fun formatYearMonthShort(
        yearMonth: YearMonth,
        locale: Locale = Locale.getDefault(),
    ): String = "${shortMonthLabel(yearMonth, locale)} ${yearMonth.year % 100}"

    fun formatYearMonthFull(
        yearMonth: YearMonth,
        locale: Locale = Locale.getDefault(),
    ): String = "${fullMonthLabel(yearMonth, locale)} ${yearMonth.year}"

    fun formatMonthShort(
        yearMonth: YearMonth,
        locale: Locale = Locale.getDefault(),
    ): String = shortMonthLabel(yearMonth, locale)

    fun formatNarrowMonth(
        yearMonth: YearMonth,
        locale: Locale = Locale.getDefault(),
    ): String {
        val narrow = yearMonth.month
            .getDisplayName(TextStyle.NARROW_STANDALONE, locale)
            .trim()
            .trimEnd('.')
        return if (narrow.isNotBlank()) {
            narrow.uppercase(locale)
        } else {
            shortMonthLabel(yearMonth, locale).take(1).uppercase(locale)
        }
    }

    fun formatMonthSpan(
        firstMonth: YearMonth,
        lastMonth: YearMonth,
        locale: Locale = Locale.getDefault(),
    ): String = if (firstMonth.year == lastMonth.year) {
        "${shortMonthLabel(firstMonth, locale)} – ${shortMonthLabel(lastMonth, locale)}"
    } else {
        "${formatYearMonthShort(firstMonth, locale)} – ${formatYearMonthShort(lastMonth, locale)}"
    }

    fun formatQuarterShort(quarter: YearQuarter): String =
        "Q${quarter.quarter} ${quarter.year % 100}"
}
