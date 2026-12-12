package com.meterpulse.app.domain.csv

import com.meterpulse.app.domain.math.PlausibilityFinding
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate

enum class CsvDelimiter(
    val char: Char,
    val token: String,
) {
    SEMICOLON(';', ";"),
    COMMA(',', ","),
    TAB('\t', "TAB"),
}

enum class CsvStructuralError {
    UNCLOSED_QUOTE,
    UNEXPECTED_QUOTE_IN_FIELD,
    FIELD_TOO_LONG,
    TOO_MANY_COLUMNS,
}

data class CsvParsedRow(
    val lineNumber: Int,
    val fields: List<String>,
    val structuralError: CsvStructuralError? = null,
)

data class CsvParsedDocument(
    val delimiter: CsvDelimiter,
    val hasHeaderRow: Boolean,
    val headerColumns: List<String>,
    val rows: List<CsvParsedRow>,
    val truncatedByRowLimit: Boolean,
    val totalDataRows: Int,
)

sealed interface CsvTargetMode {
    data class SingleRegister(val registerId: Long) : CsvTargetMode
    data object AutoMatchFromColumns : CsvTargetMode
}

data class CsvColumnMapping(
    val dateColumn: Int? = null,
    val valueColumn: Int? = null,
    val meterNameColumn: Int? = null,
    val meterNumberColumn: Int? = null,
    val obisOrRoleColumn: Int? = null,
    val noteColumn: Int? = null,
    val reportedColumn: Int? = null,
) {
    val hasRequiredColumns: Boolean
        get() = dateColumn != null && valueColumn != null
}

enum class CsvRowIssueCode {
    MALFORMED_CSV_ROW,
    FIELD_TOO_LONG,
    MISSING_DATE,
    INVALID_DATE,
    MISSING_VALUE,
    INVALID_VALUE,
    NEGATIVE_VALUE,
    EXCEEDS_ROLLOVER_CAPACITY,
    TARGET_REGISTER_NOT_FOUND,
    AMBIGUOUS_TARGET_REGISTER,
    DUPLICATE_IN_DATABASE,
    DUPLICATE_IN_FILE,
}

data class CsvRowIssue(
    val lineNumber: Int,
    val code: CsvRowIssueCode,
    val rawDetail: String? = null,
)

data class CsvPlausibilityNotice(
    val lineNumber: Int,
    val meterName: String,
    val registerRole: RegisterRole,
    val readingDate: LocalDate,
    val value: BigDecimal,
    val findings: List<PlausibilityFinding>,
)

data class CsvPlannedReading(
    val lineNumber: Int,
    val registerId: Long,
    val meterName: String,
    val registerRole: RegisterRole,
    val readingDate: LocalDate,
    val value: BigDecimal,
    val note: String?,
    val reportedToProvider: Boolean,
)

data class CsvImportPreview(
    val totalDataRows: Int,
    val validReadings: List<CsvPlannedReading>,
    val duplicateDbCount: Int,
    val duplicateInFileCount: Int,
    val invalidCount: Int,
    val invalidRows: List<CsvRowIssue>,
    val plausibilityWarningCount: Int,
    val plausibilityNotices: List<CsvPlausibilityNotice>,
    val truncatedByRowLimit: Boolean = false,
) {
    val duplicateTotalCount: Int
        get() = duplicateDbCount + duplicateInFileCount

    val canCommit: Boolean
        get() = validReadings.isNotEmpty()
}

data class CsvExportOptions(
    val supplyPointId: Long? = null,
    val delimiter: CsvDelimiter = CsvDelimiter.SEMICOLON,
    val includeUtf8Bom: Boolean = true,
)

data class CsvExportRow(
    val readingDate: LocalDate,
    val meterName: String,
    val meterNumber: String,
    val obisCode: String?,
    val registerRole: RegisterRole,
    val value: BigDecimal,
    val unit: MeasurementUnit,
    val note: String?,
    val reportedToProvider: Boolean,
)
