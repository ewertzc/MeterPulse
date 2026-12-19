package com.meterpulse.app.domain.qr

import com.meterpulse.app.domain.model.MeterType
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Pure-Kotlin, zero-PII QR payload encoder/validator for MeterPulse meter stickers.
 *
 * Security & privacy guarantees:
 * - Encodes strictly `meterpulse://meter/<positiveLongId>` — never embeds meter names,
 *   serial numbers, addresses, contracts, or user data in the QR payload.
 * - Uses a linear-time, non-backtracking regex (`^meterpulse://meter/[1-9][0-9]{0,18}$`)
 *   and rejects any foreign scheme, query parameter, fragment, extra path segment,
 *   leading/trailing whitespace, zero/negative ID, or `Long` overflow.
 */
object MeterQrPayload {

    const val SCHEME: String = "meterpulse"
    const val HOST: String = "meter"
    const val PREFIX: String = "$SCHEME://$HOST/"

    private val strictPayloadRegex = Regex("""^meterpulse://meter/[1-9][0-9]{0,18}$""")

    fun encode(meterId: Long): String {
        require(meterId > 0L) { "meterId must be positive, got $meterId." }
        return "$PREFIX$meterId"
    }

    /**
     * Parses a raw QR string or Android Intent URI string and returns the positive meter ID,
     * or `null` if the payload is malformed, untrusted, or out of range.
     */
    fun parseMeterId(raw: String?): Long? {
        if (raw == null || raw.length <= PREFIX.length || raw.length > PREFIX.length + 19) {
            return null
        }
        if (!strictPayloadRegex.matches(raw)) return null
        val idPart = raw.substring(PREFIX.length)
        return idPart.toLongOrNull()?.takeIf { it > 0L }
    }
}

/**
 * Print metadata for a single meter label on an A4 QR sticker sheet.
 * Only [meterId] is encoded in the QR code; human-readable fields are printed on paper only.
 */
data class MeterQrLabelItem(
    val meterId: Long,
    val meterName: String,
    val meterType: MeterType,
    val meterNumber: String,
    val location: String?,
) {
    init {
        require(meterId > 0L) { "meterId must be positive, got $meterId." }
    }

    val qrPayload: String
        get() = MeterQrPayload.encode(meterId)
}

/**
 * Deterministic routing verdict when opening a scanned `meterpulse://meter/{id}` link.
 */
sealed interface QrMeterRouteDecision {
    data class OpenScanner(val meterId: Long) : QrMeterRouteDecision
    data object NotFoundOrArchived : QrMeterRouteDecision
}

/**
 * Pure-Kotlin A4 2×4 sticker-sheet geometry & routing helpers (0 `android.*` imports).
 */
object MeterQrLabelSpec {
    const val PAGE_WIDTH_PT: Int = 595
    const val PAGE_HEIGHT_PT: Int = 842
    const val COLUMNS: Int = 2
    const val ROWS: Int = 4
    const val LABELS_PER_PAGE: Int = COLUMNS * ROWS
    const val QUIET_ZONE_MODULES: Int = 4

    fun pageCountFor(labelCount: Int): Int {
        if (labelCount <= 0) return 0
        return (labelCount + LABELS_PER_PAGE - 1) / LABELS_PER_PAGE
    }

    fun resolveRoute(
        meterId: Long,
        activeMeterIds: Set<Long>,
    ): QrMeterRouteDecision = if (meterId > 0L && meterId in activeMeterIds) {
        QrMeterRouteDecision.OpenScanner(meterId)
    } else {
        QrMeterRouteDecision.NotFoundOrArchived
    }

    fun buildSuggestedFileName(
        singleMeterName: String?,
        asOfDate: LocalDate,
    ): String {
        val dateStamp = asOfDate.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val sanitized = singleMeterName
            ?.trim()
            ?.replace(Regex("""[^A-Za-z0-9_-]+"""), "-")
            ?.trim('-')
            ?.take(28)
            ?.takeIf { it.isNotBlank() }
        return if (sanitized != null) {
            "MeterPulse-QR-$sanitized-$dateStamp.pdf"
        } else {
            "MeterPulse-QR-Labels-$dateStamp.pdf"
        }
    }
}
