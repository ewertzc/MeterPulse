package com.meterpulse.app.domain.csv

import java.io.Reader
import java.io.StringReader

/**
 * Defensive, streaming RFC-4180 CSV parser in pure Kotlin.
 *
 * - Strips leading UTF-8 BOM (`\uFEFF`)
 * - Never throws on malformed quotes or broken rows (captures them as structured [CsvStructuralError])
 * - Enforces hard bounds on row count, column count, and per-field length
 * - Auto-detects delimiter (`,`, `;`, `\t`), header presence, and default column mapping
 */
object CsvStreamParser {

    private val KNOWN_HEADER_KEYWORDS = setOf(
        "date", "datum", "ablesedatum", "zeitpunkt", "timestamp", "time", "tag",
        "value", "wert", "stand", "reading", "zaehlerstand", "zählerstand", "messwert",
        "meter", "meter_name", "zaehler", "zähler", "zaehlername", "zählername", "geraet", "gerät",
        "meter_number", "meternumber", "zaehlernummer", "zählernummer", "nummer", "serial",
        "obis", "obis_code", "obiscode", "register", "register_role", "rolle", "tarif",
        "unit", "einheit",
        "note", "notes", "notiz", "notizen", "bemerkung", "kommentar", "comment",
        "reported", "reported_to_provider", "gemeldet", "versorger",
    )

    fun detectDelimiter(sampleText: String): CsvDelimiter {
        val clean = if (sampleText.startsWith(CsvLimits.UTF8_BOM)) {
            sampleText.substring(1)
        } else {
            sampleText
        }
        val sampleLines = clean
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(20)
            .toList()

        if (sampleLines.isEmpty()) return CsvDelimiter.SEMICOLON

        var bestDelimiter = CsvDelimiter.SEMICOLON
        var bestScore = -1

        for (candidate in CsvDelimiter.entries) {
            val counts = sampleLines.map { line -> countDelimiterOutsideQuotes(line, candidate.char) }
            val nonZero = counts.filter { it > 0 }
            if (nonZero.isEmpty()) continue

            val modeCount = nonZero.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 0
            val consistentLines = nonZero.count { it == modeCount }
            // Prefer consistent column counts across lines, tie-break with higher column count
            val score = consistentLines * 100 + nonZero.sum()
            if (score > bestScore) {
                bestScore = score
                bestDelimiter = candidate
            }
        }

        return bestDelimiter
    }

    fun parse(
        text: String,
        delimiterOverride: CsvDelimiter? = null,
        hasHeaderOverride: Boolean? = null,
        maxRows: Int = CsvLimits.MAX_ROWS,
        maxFieldLength: Int = CsvLimits.MAX_FIELD_LENGTH,
        maxColumns: Int = CsvLimits.MAX_COLUMNS,
    ): CsvParsedDocument {
        val delimiter = delimiterOverride ?: detectDelimiter(text.take(16_384))
        return parse(
            reader = StringReader(text),
            delimiter = delimiter,
            hasHeaderOverride = hasHeaderOverride,
            maxRows = maxRows,
            maxFieldLength = maxFieldLength,
            maxColumns = maxColumns,
        )
    }

    fun parse(
        reader: Reader,
        delimiter: CsvDelimiter,
        hasHeaderOverride: Boolean? = null,
        maxRows: Int = CsvLimits.MAX_ROWS,
        maxFieldLength: Int = CsvLimits.MAX_FIELD_LENGTH,
        maxColumns: Int = CsvLimits.MAX_COLUMNS,
    ): CsvParsedDocument {
        val rows = mutableListOf<CsvParsedRow>()
        var truncatedByRowLimit = false

        var physicalLine = 1
        var isFirstChar = true
        var pendingChar: Int? = null

        fun readNextChar(): Int {
            val ch = pendingChar?.also { pendingChar = null } ?: reader.read()
            if (isFirstChar) {
                isFirstChar = false
                if (ch == CsvLimits.UTF8_BOM.code) {
                    return reader.read()
                }
            }
            return ch
        }

        while (true) {
            val firstChar = readNextChar()
            if (firstChar == -1) break

            // Skip completely empty lines (CRLF or LF or CR)
            if (firstChar == '\n'.code) {
                physicalLine++
                continue
            }
            if (firstChar == '\r'.code) {
                val peek = readNextChar()
                if (peek != '\n'.code && peek != -1) {
                    pendingChar = peek
                }
                physicalLine++
                continue
            }

            if (rows.size >= maxRows) {
                truncatedByRowLimit = true
                break
            }

            val recordStartLine = physicalLine
            val fields = mutableListOf<String>()
            var recordError: CsvStructuralError? = null
            var currentChar = firstChar

            while (true) {
                val fieldBuilder = StringBuilder()
                var fieldTooLong = false

                if (currentChar == '"'.code) {
                    // Quoted RFC-4180 field
                    var closed = false
                    while (true) {
                        val next = readNextChar()
                        if (next == -1) {
                            if (recordError == null) recordError = CsvStructuralError.UNCLOSED_QUOTE
                            currentChar = -1
                            break
                        }
                        if (next == '"'.code) {
                            val afterQuote = readNextChar()
                            if (afterQuote == '"'.code) {
                                // Escaped double quote ""
                                if (fieldBuilder.length < maxFieldLength) {
                                    fieldBuilder.append('"')
                                } else {
                                    fieldTooLong = true
                                }
                            } else {
                                closed = true
                                currentChar = afterQuote
                                // Consume trailing whitespace after closing quote if any before delimiter/newline
                                while (currentChar == ' '.code && delimiter != CsvDelimiter.TAB) {
                                    val peekWs = readNextChar()
                                    if (peekWs == delimiter.char.code || peekWs == '\n'.code || peekWs == '\r'.code || peekWs == -1) {
                                        currentChar = peekWs
                                        break
                                    } else {
                                        if (recordError == null) {
                                            recordError = CsvStructuralError.UNEXPECTED_QUOTE_IN_FIELD
                                        }
                                        currentChar = peekWs
                                        break
                                    }
                                }
                                if (
                                    currentChar != -1 &&
                                    currentChar != delimiter.char.code &&
                                    currentChar != '\n'.code &&
                                    currentChar != '\r'.code
                                ) {
                                    if (recordError == null) {
                                        recordError = CsvStructuralError.UNEXPECTED_QUOTE_IN_FIELD
                                    }
                                    // Consume until delimiter or newline to stay aligned
                                    while (
                                        currentChar != -1 &&
                                        currentChar != delimiter.char.code &&
                                        currentChar != '\n'.code &&
                                        currentChar != '\r'.code
                                    ) {
                                        currentChar = readNextChar()
                                    }
                                }
                                break
                            }
                        } else {
                            if (next == '\n'.code) {
                                physicalLine++
                            } else if (next == '\r'.code) {
                                val peekLf = readNextChar()
                                if (peekLf == '\n'.code) {
                                    physicalLine++
                                    if (fieldBuilder.length < maxFieldLength) {
                                        fieldBuilder.append('\n')
                                    } else {
                                        fieldTooLong = true
                                    }
                                    continue
                                } else {
                                    pendingChar = peekLf
                                    physicalLine++
                                }
                            }
                            if (fieldBuilder.length < maxFieldLength) {
                                fieldBuilder.append(next.toChar())
                            } else {
                                fieldTooLong = true
                            }
                        }
                    }
                    if (!closed && recordError == null) {
                        recordError = CsvStructuralError.UNCLOSED_QUOTE
                    }
                } else {
                    // Unquoted field
                    while (
                        currentChar != -1 &&
                        currentChar != delimiter.char.code &&
                        currentChar != '\n'.code &&
                        currentChar != '\r'.code
                    ) {
                        if (currentChar == '"'.code && recordError == null) {
                            recordError = CsvStructuralError.UNEXPECTED_QUOTE_IN_FIELD
                        }
                        if (fieldBuilder.length < maxFieldLength) {
                            fieldBuilder.append(currentChar.toChar())
                        } else {
                            fieldTooLong = true
                        }
                        currentChar = readNextChar()
                    }
                }

                if (fieldTooLong && recordError == null) {
                    recordError = CsvStructuralError.FIELD_TOO_LONG
                }

                if (fields.size < maxColumns) {
                    fields.add(fieldBuilder.toString())
                } else if (recordError == null) {
                    recordError = CsvStructuralError.TOO_MANY_COLUMNS
                }

                if (currentChar == delimiter.char.code) {
                    val nextFieldStart = readNextChar()
                    if (nextFieldStart == -1 || nextFieldStart == '\n'.code || nextFieldStart == '\r'.code) {
                        // Trailing empty field after delimiter
                        if (fields.size < maxColumns) {
                            fields.add("")
                        } else if (recordError == null) {
                            recordError = CsvStructuralError.TOO_MANY_COLUMNS
                        }
                        if (nextFieldStart == '\r'.code) {
                            val peekLf = readNextChar()
                            if (peekLf != '\n'.code && peekLf != -1) pendingChar = peekLf
                            physicalLine++
                        } else if (nextFieldStart == '\n'.code) {
                            physicalLine++
                        }
                        break
                    } else {
                        currentChar = nextFieldStart
                    }
                } else {
                    if (currentChar == '\r'.code) {
                        val peekLf = readNextChar()
                        if (peekLf != '\n'.code && peekLf != -1) pendingChar = peekLf
                        physicalLine++
                    } else if (currentChar == '\n'.code) {
                        physicalLine++
                    }
                    break
                }
            }

            // Skip whitespace-only lines that had no errors
            val isBlankRow = recordError == null && fields.all { it.isBlank() }
            if (!isBlankRow) {
                rows.add(
                    CsvParsedRow(
                        lineNumber = recordStartLine,
                        fields = fields,
                        structuralError = recordError,
                    ),
                )
            }
        }

        val detectedHasHeader = hasHeaderOverride ?: detectHasHeader(rows)
        val headerColumns = if (detectedHasHeader && rows.isNotEmpty()) {
            rows.first().fields.map { it.trim() }
        } else {
            val colCount = rows.maxOfOrNull { it.fields.size } ?: 0
            List(colCount) { idx -> "Column ${idx + 1}" }
        }

        val dataRows = if (detectedHasHeader && rows.isNotEmpty()) rows.drop(1) else rows
        return CsvParsedDocument(
            delimiter = delimiter,
            hasHeaderRow = detectedHasHeader,
            headerColumns = headerColumns,
            rows = dataRows,
            truncatedByRowLimit = truncatedByRowLimit,
            totalDataRows = dataRows.size,
        )
    }

    fun autoDetectColumnMapping(document: CsvParsedDocument): CsvColumnMapping {
        var dateCol: Int? = null
        var valueCol: Int? = null
        var meterNameCol: Int? = null
        var meterNumberCol: Int? = null
        var obisOrRoleCol: Int? = null
        var noteCol: Int? = null
        var reportedCol: Int? = null

        if (document.hasHeaderRow) {
            document.headerColumns.forEachIndexed { idx, rawHeader ->
                val key = normalizeHeader(rawHeader)
                when {
                    dateCol == null && key in DATE_HEADERS -> dateCol = idx
                    valueCol == null && key in VALUE_HEADERS -> valueCol = idx
                    meterNameCol == null && key in METER_NAME_HEADERS -> meterNameCol = idx
                    meterNumberCol == null && key in METER_NUMBER_HEADERS -> meterNumberCol = idx
                    key in REGISTER_ROLE_HEADERS -> obisOrRoleCol = idx
                    obisOrRoleCol == null && key in OBIS_HEADERS -> obisOrRoleCol = idx
                    noteCol == null && key in NOTE_HEADERS -> noteCol = idx
                    reportedCol == null && key in REPORTED_HEADERS -> reportedCol = idx
                }
            }
        }

        // Fallback heuristic from sample data rows if date or value not yet mapped
        val sampleRows = document.rows
            .asSequence()
            .filter { it.structuralError == null }
            .take(15)
            .toList()

        if (sampleRows.isNotEmpty() && (dateCol == null || valueCol == null)) {
            val maxCols = sampleRows.maxOf { it.fields.size }
            if (dateCol == null) {
                dateCol = (0 until maxCols).maxByOrNull { col ->
                    sampleRows.count { row ->
                        val cell = row.fields.getOrNull(col).orEmpty()
                        CsvValueParsers.parseDate(cell) != null
                    }
                }?.takeIf { col ->
                    sampleRows.any { CsvValueParsers.parseDate(it.fields.getOrNull(col).orEmpty()) != null }
                }
            }
            if (valueCol == null) {
                valueCol = (0 until maxCols)
                    .filter { it != dateCol && it != meterNumberCol }
                    .maxByOrNull { col ->
                        sampleRows.count { row ->
                            val cell = row.fields.getOrNull(col).orEmpty()
                            CsvValueParsers.parseDecimal(cell) != null && CsvValueParsers.parseDate(cell) == null
                        }
                    }?.takeIf { col ->
                        sampleRows.any { row ->
                            val cell = row.fields.getOrNull(col).orEmpty()
                            CsvValueParsers.parseDecimal(cell) != null && CsvValueParsers.parseDate(cell) == null
                        }
                    }
            }
        }

        return CsvColumnMapping(
            dateColumn = dateCol,
            valueColumn = valueCol,
            meterNameColumn = meterNameCol,
            meterNumberColumn = meterNumberCol,
            obisOrRoleColumn = obisOrRoleCol,
            noteColumn = noteCol,
            reportedColumn = reportedCol,
        )
    }

    private fun detectHasHeader(rows: List<CsvParsedRow>): Boolean {
        val firstRow = rows.firstOrNull() ?: return false
        if (firstRow.structuralError != null) return false

        val normalizedCells = firstRow.fields.map { normalizeHeader(it) }
        val keywordMatches = normalizedCells.count { it in KNOWN_HEADER_KEYWORDS }
        if (keywordMatches >= 2) return true

        val firstHasDate = firstRow.fields.any { CsvValueParsers.parseDate(it) != null }
        val firstHasNumber = firstRow.fields.any { CsvValueParsers.parseDecimal(it) != null }
        if (firstHasDate && firstHasNumber) return false

        return keywordMatches >= 1 || (!firstHasDate && !firstHasNumber)
    }

    private fun countDelimiterOutsideQuotes(line: String, delimiter: Char): Int {
        var inQuotes = false
        var count = 0
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                    i += 2
                    continue
                }
                inQuotes = !inQuotes
            } else if (ch == delimiter && !inQuotes) {
                count++
            }
            i++
        }
        return count
    }

    private fun normalizeHeader(raw: String): String =
        raw.trim()
            .lowercase()
            .replace("ä", "ae")
            .replace("ö", "oe")
            .replace("ü", "ue")
            .replace("ß", "ss")
            .replace('-', '_')
            .replace(' ', '_')

    private val DATE_HEADERS = setOf(
        "date", "datum", "ablesedatum", "reading_date", "zeitpunkt", "timestamp", "tag",
    )
    private val VALUE_HEADERS = setOf(
        "value", "wert", "stand", "reading", "zaehlerstand", "messwert", "meter_value",
    )
    private val METER_NAME_HEADERS = setOf(
        "meter_name", "meter", "zaehler", "zaehlername", "geraet", "name",
    )
    private val METER_NUMBER_HEADERS = setOf(
        "meter_number", "meternumber", "zaehlernummer", "nummer", "serial", "serial_number",
    )
    private val REGISTER_ROLE_HEADERS = setOf(
        "register_role", "register", "rolle", "tarif",
    )
    private val OBIS_HEADERS = setOf(
        "obis_code", "obis", "obiscode",
    )
    private val NOTE_HEADERS = setOf(
        "note", "notes", "notiz", "notizen", "bemerkung", "kommentar", "comment",
    )
    private val REPORTED_HEADERS = setOf(
        "reported_to_provider", "reported", "gemeldet", "an_versorger_gemeldet", "versorger",
    )
}
