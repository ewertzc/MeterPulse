package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterReplacement
import com.meterpulse.app.domain.model.Reading
import java.time.LocalDate

sealed interface InstallationDateError {
    data class FutureDate(val asOfDate: LocalDate) : InstallationDateError
    data class AfterRemovalDate(val removedOn: LocalDate) : InstallationDateError
}

data class InstallationDateValidationResult(
    val error: InstallationDateError? = null,
    val earliestReadingBeforeInstalledOn: LocalDate? = null,
    val predecessorRemovedOnConflict: LocalDate? = null,
) {
    val isValid: Boolean
        get() = error == null
}

/**
 * Pure-Kotlin validator for meter installation dates (`Meter.installedOn`).
 *
 * Enforces hard invariants (`installedOn <= asOfDate`, `installedOn <= removedOn` for archived
 * meters) and surfaces non-blocking UX hints when readings predate the installation date or when
 * a replacement meter's installation date precedes its predecessor's removal date.
 */
object MeterInstallationDateValidator {

    fun findEarliestReadingDate(
        meterRegisterIds: Set<Long>,
        allReadings: List<Reading>,
    ): LocalDate? = allReadings
        .asSequence()
        .filter { it.registerId in meterRegisterIds }
        .map { it.readingDate }
        .minOrNull()

    fun findPredecessorRemovedOn(
        meterId: Long,
        replacements: List<MeterReplacement>,
    ): LocalDate? = replacements
        .asSequence()
        .filter { it.newMeterId == meterId }
        .map { it.removedOn }
        .maxOrNull()

    fun resolveMaxSelectableDate(
        asOfDate: LocalDate,
        removedOn: LocalDate?,
    ): LocalDate = if (removedOn != null && removedOn.isBefore(asOfDate)) {
        removedOn
    } else {
        asOfDate
    }

    fun resolveInitialPickerDate(
        currentInstalledOn: LocalDate?,
        earliestReadingDate: LocalDate?,
        asOfDate: LocalDate,
        removedOn: LocalDate?,
    ): LocalDate {
        val maxDate = resolveMaxSelectableDate(asOfDate = asOfDate, removedOn = removedOn)
        val preferred = currentInstalledOn ?: earliestReadingDate ?: asOfDate
        return if (preferred.isAfter(maxDate)) maxDate else preferred
    }

    fun validate(
        candidateInstalledOn: LocalDate?,
        asOfDate: LocalDate,
        removedOn: LocalDate? = null,
        earliestReadingDate: LocalDate? = null,
        predecessorRemovedOn: LocalDate? = null,
    ): InstallationDateValidationResult {
        if (candidateInstalledOn == null) {
            return InstallationDateValidationResult()
        }

        val error = when {
            candidateInstalledOn.isAfter(asOfDate) ->
                InstallationDateError.FutureDate(asOfDate = asOfDate)
            removedOn != null && candidateInstalledOn.isAfter(removedOn) ->
                InstallationDateError.AfterRemovalDate(removedOn = removedOn)
            else -> null
        }

        val readingHint = if (earliestReadingDate != null && earliestReadingDate.isBefore(candidateInstalledOn)) {
            earliestReadingDate
        } else {
            null
        }

        val predecessorConflict = if (
            predecessorRemovedOn != null && candidateInstalledOn.isBefore(predecessorRemovedOn)
        ) {
            predecessorRemovedOn
        } else {
            null
        }

        return InstallationDateValidationResult(
            error = error,
            earliestReadingBeforeInstalledOn = readingHint,
            predecessorRemovedOnConflict = predecessorConflict,
        )
    }

    /**
     * Convenience helper validating a meter update directly against its domain entity & context.
     */
    fun validateForMeter(
        meter: Meter,
        candidateInstalledOn: LocalDate?,
        meterRegisterIds: Set<Long>,
        readings: List<Reading>,
        replacements: List<MeterReplacement>,
        asOfDate: LocalDate,
    ): InstallationDateValidationResult = validate(
        candidateInstalledOn = candidateInstalledOn,
        asOfDate = asOfDate,
        removedOn = meter.removedOn,
        earliestReadingDate = findEarliestReadingDate(meterRegisterIds, readings),
        predecessorRemovedOn = findPredecessorRemovedOn(meter.id, replacements),
    )
}
