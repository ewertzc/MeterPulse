package com.meterpulse.app.domain.csv

import com.meterpulse.app.domain.math.PlausibilityFinding
import com.meterpulse.app.domain.math.PlausibilitySeverity
import com.meterpulse.app.domain.math.ReadingPlausibilityChecker
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import java.math.BigDecimal
import java.time.LocalDate

/**
 * Pure Kotlin import planner producing the mandatory pre-commit preview:
 * - Target register resolution (fixed register or column-based auto-match)
 * - Exact duplicate detection on `(registerId, readingDate, value)` against DB & within file
 * - Chronological plausibility checks via [ReadingPlausibilityChecker]
 */
object CsvImportPlanner {

    private data class RegisterDescriptor(
        val meter: Meter,
        val register: MeterRegister,
    )

    private data class DuplicateKey(
        val registerId: Long,
        val readingDate: LocalDate,
        val canonicalValue: String,
    )

    fun buildPreview(
        document: CsvParsedDocument,
        mapping: CsvColumnMapping,
        targetMode: CsvTargetMode,
        metersWithRegisters: List<MeterWithRegisters>,
        existingReadings: List<Reading>,
        asOfDate: LocalDate,
    ): CsvImportPreview {
        val descriptors = metersWithRegisters.flatMap { mwr ->
            mwr.registers.map { register -> RegisterDescriptor(mwr.meter, register) }
        }
        val descriptorByRegisterId = descriptors.associateBy { it.register.id }

        val existingKeys = existingReadings.mapTo(HashSet(existingReadings.size)) { reading ->
            DuplicateKey(
                registerId = reading.registerId,
                readingDate = reading.readingDate,
                canonicalValue = canonicalNumericKey(reading.value),
            )
        }
        val seenInFileKeys = HashSet<DuplicateKey>()

        val validCandidates = mutableListOf<CsvPlannedReading>()
        val issues = mutableListOf<CsvRowIssue>()
        var invalidCount = 0
        var duplicateDbCount = 0
        var duplicateInFileCount = 0

        fun recordInvalid(lineNumber: Int, code: CsvRowIssueCode, detail: String? = null) {
            invalidCount++
            if (issues.size < CsvLimits.MAX_PREVIEW_ISSUES) {
                issues.add(CsvRowIssue(lineNumber = lineNumber, code = code, rawDetail = detail))
            }
        }

        for (row in document.rows) {
            if (row.structuralError != null) {
                val issueCode = if (row.structuralError == CsvStructuralError.FIELD_TOO_LONG) {
                    CsvRowIssueCode.FIELD_TOO_LONG
                } else {
                    CsvRowIssueCode.MALFORMED_CSV_ROW
                }
                recordInvalid(row.lineNumber, issueCode, row.structuralError.name)
                continue
            }

            val dateCol = mapping.dateColumn
            val valueCol = mapping.valueColumn
            val rawDate = if (dateCol != null) row.fields.getOrNull(dateCol).orEmpty().trim() else ""
            if (rawDate.isEmpty()) {
                recordInvalid(row.lineNumber, CsvRowIssueCode.MISSING_DATE)
                continue
            }
            val parsedDate = CsvValueParsers.parseDate(rawDate)
            if (parsedDate == null) {
                recordInvalid(row.lineNumber, CsvRowIssueCode.INVALID_DATE, rawDate.take(40))
                continue
            }

            val rawValue = if (valueCol != null) row.fields.getOrNull(valueCol).orEmpty().trim() else ""
            if (rawValue.isEmpty()) {
                recordInvalid(row.lineNumber, CsvRowIssueCode.MISSING_VALUE)
                continue
            }
            val parsedValue = CsvValueParsers.parseDecimal(rawValue)
            if (parsedValue == null) {
                recordInvalid(row.lineNumber, CsvRowIssueCode.INVALID_VALUE, rawValue.take(40))
                continue
            }
            if (parsedValue < BigDecimal.ZERO) {
                recordInvalid(row.lineNumber, CsvRowIssueCode.NEGATIVE_VALUE, rawValue.take(40))
                continue
            }

            val targetResolution = resolveTargetRegister(
                row = row,
                mapping = mapping,
                targetMode = targetMode,
                descriptorByRegisterId = descriptorByRegisterId,
                allDescriptors = descriptors,
            )
            val descriptor = when (targetResolution) {
                is TargetResolution.Matched -> targetResolution.descriptor
                is TargetResolution.NotFound -> {
                    recordInvalid(
                        row.lineNumber,
                        CsvRowIssueCode.TARGET_REGISTER_NOT_FOUND,
                        targetResolution.hint,
                    )
                    continue
                }
                is TargetResolution.Ambiguous -> {
                    recordInvalid(
                        row.lineNumber,
                        CsvRowIssueCode.AMBIGUOUS_TARGET_REGISTER,
                        targetResolution.hint,
                    )
                    continue
                }
            }

            val effectiveRollover = descriptor.register.effectiveRolloverDigits(descriptor.meter.rolloverDigits)
            if (effectiveRollover != null) {
                val capacity = BigDecimal.TEN.pow(effectiveRollover)
                if (parsedValue >= capacity) {
                    recordInvalid(
                        row.lineNumber,
                        CsvRowIssueCode.EXCEEDS_ROLLOVER_CAPACITY,
                        rawValue.take(40),
                    )
                    continue
                }
            }

            val dupKey = DuplicateKey(
                registerId = descriptor.register.id,
                readingDate = parsedDate,
                canonicalValue = canonicalNumericKey(parsedValue),
            )
            if (dupKey in existingKeys) {
                duplicateDbCount++
                continue
            }
            if (!seenInFileKeys.add(dupKey)) {
                duplicateInFileCount++
                continue
            }

            val rawNote = mapping.noteColumn
                ?.let { row.fields.getOrNull(it) }
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.take(CsvLimits.MAX_FIELD_LENGTH)

            val rawReported = mapping.reportedColumn
                ?.let { row.fields.getOrNull(it) }
                .orEmpty()
            val reported = CsvValueParsers.parseBoolean(rawReported) ?: false

            validCandidates.add(
                CsvPlannedReading(
                    lineNumber = row.lineNumber,
                    registerId = descriptor.register.id,
                    meterName = descriptor.meter.name,
                    registerRole = descriptor.register.role,
                    readingDate = parsedDate,
                    value = parsedValue,
                    note = rawNote,
                    reportedToProvider = reported,
                ),
            )
        }

        // Run chronological plausibility checks per register (existing DB readings + accepted CSV rows)
        val existingByRegister = existingReadings.groupBy { it.registerId }
        val notices = mutableListOf<CsvPlausibilityNotice>()
        var warningCount = 0

        validCandidates.groupBy { it.registerId }.forEach { (registerId, plannedForRegister) ->
            val descriptor = descriptorByRegisterId[registerId] ?: return@forEach
            val effectiveRollover = descriptor.register.effectiveRolloverDigits(descriptor.meter.rolloverDigits)
            val cumulative = existingByRegister[registerId].orEmpty().toMutableList()
            val sortedPlanned = plannedForRegister.sortedWith(
                compareBy<CsvPlannedReading>({ it.readingDate }, { it.lineNumber }),
            )

            for (planned in sortedPlanned) {
                val report = ReadingPlausibilityChecker.check(
                    candidateDate = planned.readingDate,
                    candidateValue = planned.value,
                    isRolloverMarked = false,
                    existingReadings = cumulative,
                    registerRole = descriptor.register.role,
                    rolloverDigits = effectiveRollover,
                    asOfDate = asOfDate,
                )
                val significantFindings = report.findings.filter {
                    it.severity == PlausibilitySeverity.WARNING || it.severity == PlausibilitySeverity.ERROR
                }
                if (significantFindings.isNotEmpty()) {
                    warningCount++
                    if (notices.size < CsvLimits.MAX_PREVIEW_ISSUES) {
                        notices.add(
                            CsvPlausibilityNotice(
                                lineNumber = planned.lineNumber,
                                meterName = planned.meterName,
                                registerRole = planned.registerRole,
                                readingDate = planned.readingDate,
                                value = planned.value,
                                findings = significantFindings,
                            ),
                        )
                    }
                }
                cumulative.add(
                    Reading(
                        id = -planned.lineNumber.toLong(),
                        registerId = registerId,
                        readingDate = planned.readingDate,
                        recordedAtEpochMillis = planned.lineNumber.toLong(),
                        value = planned.value,
                        note = planned.note,
                        reportedToProvider = planned.reportedToProvider,
                    ),
                )
            }
        }

        return CsvImportPreview(
            totalDataRows = document.totalDataRows,
            validReadings = validCandidates,
            duplicateDbCount = duplicateDbCount,
            duplicateInFileCount = duplicateInFileCount,
            invalidCount = invalidCount,
            invalidRows = issues,
            plausibilityWarningCount = warningCount,
            plausibilityNotices = notices.sortedBy { it.lineNumber },
            truncatedByRowLimit = document.truncatedByRowLimit,
        )
    }

    private sealed interface TargetResolution {
        data class Matched(val descriptor: RegisterDescriptor) : TargetResolution
        data class NotFound(val hint: String?) : TargetResolution
        data class Ambiguous(val hint: String?) : TargetResolution
    }

    private fun resolveTargetRegister(
        row: CsvParsedRow,
        mapping: CsvColumnMapping,
        targetMode: CsvTargetMode,
        descriptorByRegisterId: Map<Long, RegisterDescriptor>,
        allDescriptors: List<RegisterDescriptor>,
    ): TargetResolution {
        return when (targetMode) {
            is CsvTargetMode.SingleRegister -> {
                val found = descriptorByRegisterId[targetMode.registerId]
                if (found != null) TargetResolution.Matched(found)
                else TargetResolution.NotFound(targetMode.registerId.toString())
            }

            CsvTargetMode.AutoMatchFromColumns -> {
                val meterNumberCell = mapping.meterNumberColumn
                    ?.let { row.fields.getOrNull(it) }
                    ?.trim()
                    .orEmpty()
                val meterNameCell = mapping.meterNameColumn
                    ?.let { row.fields.getOrNull(it) }
                    ?.trim()
                    .orEmpty()
                val obisOrRoleCell = mapping.obisOrRoleColumn
                    ?.let { row.fields.getOrNull(it) }
                    ?.trim()
                    .orEmpty()

                var candidates = allDescriptors

                if (meterNumberCell.isNotEmpty()) {
                    val byNumber = candidates.filter {
                        it.meter.meterNumber.trim().equals(meterNumberCell, ignoreCase = true)
                    }
                    if (byNumber.isNotEmpty()) {
                        candidates = byNumber
                    } else if (meterNameCell.isEmpty()) {
                        return TargetResolution.NotFound(meterNumberCell.take(40))
                    }
                }

                if (meterNameCell.isNotEmpty()) {
                    val byName = candidates.filter {
                        it.meter.name.trim().equals(meterNameCell, ignoreCase = true)
                    }
                    if (byName.isNotEmpty()) {
                        candidates = byName
                    } else if (meterNumberCell.isEmpty()) {
                        // Also allow meter name column to contain meterNumber in single-column CSVs
                        val byFallbackNumber = candidates.filter {
                            it.meter.meterNumber.trim().equals(meterNameCell, ignoreCase = true)
                        }
                        if (byFallbackNumber.isNotEmpty()) {
                            candidates = byFallbackNumber
                        } else {
                            return TargetResolution.NotFound(meterNameCell.take(40))
                        }
                    }
                }

                if (obisOrRoleCell.isNotEmpty()) {
                    val byRoleOrObis = candidates.filter { desc ->
                        matchesObisOrRole(desc.register, obisOrRoleCell)
                    }
                    if (byRoleOrObis.isNotEmpty()) {
                        candidates = byRoleOrObis
                    } else {
                        return TargetResolution.NotFound(obisOrRoleCell.take(40))
                    }
                }

                // Prefer active meters when an archived & active meter share identical name/number
                if (candidates.size > 1) {
                    val activeOnly = candidates.filter { it.meter.isActive }
                    if (activeOnly.size == 1) {
                        candidates = activeOnly
                    }
                }

                val hint = listOf(meterNameCell, meterNumberCell, obisOrRoleCell)
                    .filter { it.isNotEmpty() }
                    .joinToString(" / ")
                    .take(60)
                    .ifEmpty { null }

                when (candidates.size) {
                    0 -> TargetResolution.NotFound(hint)
                    1 -> TargetResolution.Matched(candidates.first())
                    else -> TargetResolution.Ambiguous(hint)
                }
            }
        }
    }

    private fun matchesObisOrRole(register: MeterRegister, token: String): Boolean {
        val norm = token.trim()
        if (norm.isEmpty()) return false
        if (register.obisCode?.trim()?.equals(norm, ignoreCase = true) == true) return true
        if (register.role.name.equals(norm, ignoreCase = true)) return true
        if (register.role.displayNameDe.equals(norm, ignoreCase = true)) return true
        if (register.role == com.meterpulse.app.domain.model.RegisterRole.SOLAR_GENERATION &&
            norm.equals("Solar Generation", ignoreCase = true)
        ) {
            return true
        }
        if (register.role.defaultObisCode?.equals(norm, ignoreCase = true) == true) return true
        return false
    }

    internal fun canonicalNumericKey(value: BigDecimal): String {
        if (value.compareTo(BigDecimal.ZERO) == 0) return "0"
        return value.stripTrailingZeros().toPlainString()
    }
}
