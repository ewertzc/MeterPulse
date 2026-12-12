package com.meterpulse.app.domain.csv

import java.io.StringWriter
import java.io.Writer
import java.math.BigDecimal

/**
 * Pure Kotlin, RFC-4180 compliant and CSV-Formula-Injection-safe exporter.
 *
 * Canonical lossless re-import columns:
 * `date`, `meter_name`, `meter_number`, `obis_code`, `register_role`, `value`, `unit`, `note`, `reported_to_provider`
 */
object CsvExporter {

    private val FORMULA_PREFIX_CHARS = setOf('=', '+', '-', '@', '\t', '\r')

    /**
     * Neutralizes free-text cells that start with formula-injection characters (`=`, `+`, `-`, `@`, `\t`, `\r`),
     * checking BOTH the raw first character AND the first character after `trimStart()` (so `" =SUM(A1)"` is also neutralized).
     */
    fun neutralizeFormulaInjection(raw: String): String {
        if (raw.isEmpty()) return raw
        val rawFirst = raw[0]
        val trimmedFirst = raw.trimStart().firstOrNull()
        val isDangerous = rawFirst in FORMULA_PREFIX_CHARS ||
            (trimmedFirst != null && trimmedFirst in FORMULA_PREFIX_CHARS)
        return if (isDangerous) "'$raw" else raw
    }

    fun formatRfc4180Field(value: String, delimiter: Char): String {
        val needsQuoting = value.any {
            it == delimiter || it == '"' || it == '\n' || it == '\r'
        }
        if (!needsQuoting) return value
        val escaped = value.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    fun exportToString(
        rows: List<CsvExportRow>,
        options: CsvExportOptions = CsvExportOptions(),
    ): String {
        val writer = StringWriter()
        export(rows = rows, options = options, writer = writer)
        return writer.toString()
    }

    fun export(
        rows: List<CsvExportRow>,
        options: CsvExportOptions = CsvExportOptions(),
        writer: Writer,
    ) {
        val delim = options.delimiter.char
        if (options.includeUtf8Bom) {
            writer.write(CsvLimits.UTF8_BOM.code)
        }

        // Canonical header row
        writer.write(CsvLimits.CANONICAL_EXPORT_HEADERS.joinToString(delim.toString()))
        writer.write("\r\n")

        for (row in rows) {
            val fields = listOf(
                row.readingDate.toString(), // ISO YYYY-MM-DD
                formatTextCell(row.meterName, delim),
                formatTextCell(row.meterNumber, delim),
                formatTextCell(row.obisCode.orEmpty(), delim),
                row.registerRole.name,
                formatNumericValue(row.value), // Numeric column stays untouched
                formatTextCell(row.unit.symbol, delim),
                formatTextCell(row.note.orEmpty(), delim),
                row.reportedToProvider.toString(),
            )
            writer.write(fields.joinToString(delim.toString()))
            writer.write("\r\n")
        }
        writer.flush()
    }

    private fun formatTextCell(raw: String, delimiter: Char): String {
        val safe = neutralizeFormulaInjection(raw)
        return formatRfc4180Field(safe, delimiter)
    }

    private fun formatNumericValue(value: BigDecimal): String {
        if (value.compareTo(BigDecimal.ZERO) == 0) return "0"
        return value.stripTrailingZeros().toPlainString()
    }
}
