package com.meterpulse.app.domain.report

import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Pure-Kotlin builder for offline meter handover protocol PDFs (move-in, move-out,
 * meter replacement, general handover).
 *
 * Guarantees:
 * - Zero `android.*` dependencies and zero Home Assistant URLs, tokens, or credentials.
 * - Register-separated latest reading selection on or before [HandoverProtocolRequest.handoverDate],
 *   with transparent fallback to the latest available reading when all readings post-date handover,
 *   or an empty writable entry when a register has no readings yet.
 * - Deduplicates identical `photoPath` values per meter while preserving register attribution.
 */
object BuildHandoverProtocolUseCase {

    const val MAX_SINGLE_LINE_CHARS: Int = 160
    const val MAX_NOTES_CHARS: Int = 600

    private val READING_RECENCY_COMPARATOR: Comparator<Reading> = compareBy<Reading>(
        { it.readingDate },
        { it.recordedAtEpochMillis },
        { it.id },
    )

    private val METER_ORDER_COMPARATOR: Comparator<MeterWithRegisters> = compareBy<MeterWithRegisters>(
        { it.meter.meterType.primaryMedium.ordinal },
        { !it.meter.isActive },
        { it.meter.name.lowercase(Locale.ROOT) },
        { it.meter.id },
    )

    fun build(
        allMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
        request: HandoverProtocolRequest,
        generatedOn: LocalDate,
    ): HandoverProtocolData {
        val readingsByRegister = allReadings.groupBy { it.registerId }

        val selectedMeters = allMeters
            .filter { it.meter.id in request.selectedMeterIds }
            .sortedWith(METER_ORDER_COMPARATOR)

        val entries = selectedMeters.map { meterWithRegisters ->
            val meter = meterWithRegisters.meter
            val sortedRegisters = meterWithRegisters.registers.sortedWith(
                compareBy({ it.sortOrder }, { it.id }),
            )
            val registerReadings = sortedRegisters.map { register ->
                val resolved = resolveReadingForDate(
                    readings = readingsByRegister[register.id].orEmpty(),
                    handoverDate = request.handoverDate,
                )
                val photoPath = if (request.includePhotos) {
                    resolved?.reading?.photoPath?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                HandoverRegisterReading(
                    registerId = register.id,
                    role = register.role,
                    obisCode = register.obisCode,
                    unit = register.unit,
                    readingDate = resolved?.reading?.readingDate,
                    value = resolved?.reading?.value,
                    readingKind = resolved?.reading?.kind,
                    isFallbackAfterHandoverDate = resolved?.isFallbackAfterHandoverDate ?: false,
                    photoPath = photoPath,
                )
            }

            val distinctPhotos = deduplicateMeterPhotos(registerReadings)

            HandoverMeterEntry(
                meterId = meter.id,
                meterName = meter.name.trim(),
                meterType = meter.meterType,
                primaryMedium = meter.meterType.primaryMedium,
                meterNumber = meter.meterNumber.trim(),
                location = meter.location?.trim()?.takeIf { it.isNotEmpty() },
                isActive = meter.isActive,
                installedOn = meter.installedOn,
                removedOn = meter.removedOn,
                registers = registerReadings,
                distinctPhotos = distinctPhotos,
            )
        }

        return HandoverProtocolData(
            reason = request.reason,
            handoverDate = request.handoverDate,
            generatedOn = generatedOn,
            propertyAddress = sanitizeSingleLine(request.propertyAddress),
            handoverFromName = sanitizeSingleLine(request.handoverFromName),
            handoverToName = sanitizeSingleLine(request.handoverToName),
            notes = sanitizeMultiLine(request.notes),
            includePhotos = request.includePhotos,
            meters = entries,
            suggestedFileName = buildSuggestedFileName(request.handoverDate),
        )
    }

    /**
     * Returns the candidate `photoPath` values from the resolved handover readings of
     * [selectedMeterIds] on [handoverDate] so the UI can check real on-disk existence before
     * displaying the proof-photo toggle.
     */
    fun collectCandidatePhotoPaths(
        allMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
        selectedMeterIds: Set<Long>,
        handoverDate: LocalDate,
    ): Set<String> {
        if (selectedMeterIds.isEmpty()) return emptySet()
        val readingsByRegister = allReadings.groupBy { it.registerId }
        val paths = LinkedHashSet<String>()
        allMeters.asSequence()
            .filter { it.meter.id in selectedMeterIds }
            .forEach { meterWithRegisters ->
                meterWithRegisters.registers.forEach { register ->
                    val resolved = resolveReadingForDate(
                        readings = readingsByRegister[register.id].orEmpty(),
                        handoverDate = handoverDate,
                    )
                    val path = resolved?.reading?.photoPath?.trim()
                    if (!path.isNullOrEmpty()) {
                        paths.add(path)
                    }
                }
            }
        return paths
    }

    fun buildSuggestedFileName(handoverDate: LocalDate): String {
        val rawDate = handoverDate.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val safeDate = sanitizeAsciiSegment(rawDate).ifEmpty { "0000-00-00" }
        return "MeterPulse-Handover-$safeDate.pdf"
    }

    internal fun sanitizeAsciiSegment(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            if ((ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') || ch == '-') {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private data class ResolvedReading(
        val reading: Reading,
        val isFallbackAfterHandoverDate: Boolean,
    )

    private fun resolveReadingForDate(
        readings: List<Reading>,
        handoverDate: LocalDate,
    ): ResolvedReading? {
        if (readings.isEmpty()) return null
        val onOrBefore = readings
            .asSequence()
            .filter { !it.readingDate.isAfter(handoverDate) }
            .maxWithOrNull(READING_RECENCY_COMPARATOR)
        if (onOrBefore != null) {
            return ResolvedReading(
                reading = onOrBefore,
                isFallbackAfterHandoverDate = false,
            )
        }
        val latestFallback = readings.maxWithOrNull(READING_RECENCY_COMPARATOR) ?: return null
        return ResolvedReading(
            reading = latestFallback,
            isFallbackAfterHandoverDate = true,
        )
    }

    private fun deduplicateMeterPhotos(
        registerReadings: List<HandoverRegisterReading>,
    ): List<HandoverMeterPhoto> {
        val grouped = LinkedHashMap<String, MutableList<HandoverRegisterReading>>()
        for (reading in registerReadings) {
            val path = reading.photoPath ?: continue
            grouped.getOrPut(path) { mutableListOf() }.add(reading)
        }
        return grouped.map { (path, regs) ->
            HandoverMeterPhoto(
                photoPath = path,
                registerRoles = regs.map { it.role },
                obisCodes = regs.map { it.obisCode },
                readingDate = regs.firstOrNull()?.readingDate,
            )
        }
    }

    private fun sanitizeSingleLine(raw: String?): String? {
        if (raw == null) return null
        val cleaned = buildString(raw.length) {
            var lastWasSpace = true
            for (ch in raw) {
                val mapped = if (ch.code < 0x20 || ch == '\u007F') ' ' else ch
                if (mapped.isWhitespace()) {
                    if (!lastWasSpace) {
                        append(' ')
                        lastWasSpace = true
                    }
                } else {
                    append(mapped)
                    lastWasSpace = false
                }
            }
        }.trim()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length <= MAX_SINGLE_LINE_CHARS) {
            cleaned
        } else {
            cleaned.substring(0, MAX_SINGLE_LINE_CHARS).trimEnd()
        }
    }

    private fun sanitizeMultiLine(raw: String?): String? {
        if (raw == null) return null
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
        val cleaned = buildString(normalized.length) {
            for (ch in normalized) {
                when {
                    ch == '\n' -> append('\n')
                    ch == '\t' -> append(' ')
                    ch.code < 0x20 || ch == '\u007F' -> Unit
                    else -> append(ch)
                }
            }
        }.trim()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length <= MAX_NOTES_CHARS) {
            cleaned
        } else {
            cleaned.substring(0, MAX_NOTES_CHARS).trimEnd()
        }
    }
}
