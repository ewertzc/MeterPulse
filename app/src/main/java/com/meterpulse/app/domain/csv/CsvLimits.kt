package com.meterpulse.app.domain.csv

/**
 * Hard defensive bounds for untrusted external CSV files
 * (aligned with `.agents/rules/untrusted-input-security.md`).
 */
object CsvLimits {
    const val MAX_FILE_BYTES: Long = 10L * 1024L * 1024L // 10 MB
    const val MAX_ROWS: Int = 50_000
    const val MAX_FIELD_LENGTH: Int = 512
    const val MAX_COLUMNS: Int = 64
    const val MAX_PREVIEW_ISSUES: Int = 200
    const val MAX_SAMPLE_ROWS: Int = 5
    const val UTF8_BOM: Char = '\uFEFF'

    val CANONICAL_EXPORT_HEADERS: List<String> = listOf(
        "date",
        "meter_name",
        "meter_number",
        "obis_code",
        "register_role",
        "value",
        "unit",
        "note",
        "reported_to_provider",
    )
}
