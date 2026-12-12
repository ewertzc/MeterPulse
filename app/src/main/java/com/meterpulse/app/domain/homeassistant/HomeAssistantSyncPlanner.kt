package com.meterpulse.app.domain.homeassistant

import com.meterpulse.app.domain.math.PlausibilityConfig
import com.meterpulse.app.domain.math.PlausibilityFinding
import com.meterpulse.app.domain.math.ReadingPlausibilityChecker
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.UtilityMedium
import java.time.LocalDate
import java.util.Locale

object HomeAssistantSyncPlanner {

    fun compatibleSensorsFor(
        register: MeterRegister,
        sensors: List<HaSensorCandidate>,
    ): List<HaSensorCandidate> {
        val preferredDeviceClasses = preferredDeviceClassesFor(register.role.medium)
        return sensors
            .filter { it.unit == register.unit }
            .sortedWith(
                compareByDescending<HaSensorCandidate> { sensor ->
                    sensor.deviceClass != null && sensor.deviceClass in preferredDeviceClasses
                }.thenBy { it.friendlyName.lowercase(Locale.ROOT) }
                    .thenBy { it.entityId.lowercase(Locale.ROOT) },
            )
    }

    fun planSync(
        activeMeters: List<MeterWithRegisters>,
        sensorMappings: Map<Long, String>,
        fetchedSensors: List<HaSensorCandidate>,
        existingReadingsByRegister: Map<Long, List<Reading>>,
        syncDate: LocalDate,
        syncTimestampEpochMillis: Long,
        plausibilityConfig: PlausibilityConfig = PlausibilityConfig(),
    ): HaSyncPlan {
        if (sensorMappings.isEmpty()) {
            return HaSyncPlan(readingsToInsert = emptyList(), skipped = emptyList())
        }

        val sensorsById = fetchedSensors.associateBy { it.entityId }
        val readingsToInsert = mutableListOf<Reading>()
        val skipped = mutableListOf<HaSyncSkipDetail>()

        for (meterWithRegisters in activeMeters) {
            if (!meterWithRegisters.meter.isActive) continue
            for (register in meterWithRegisters.registers) {
                val mappedEntityId = sensorMappings[register.id]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: continue

                val sensor = sensorsById[mappedEntityId]
                if (sensor == null) {
                    skipped.add(
                        HaSyncSkipDetail(
                            registerId = register.id,
                            entityId = mappedEntityId,
                            reason = HaSkippedReason.SENSOR_NOT_FOUND,
                        ),
                    )
                    continue
                }

                if (sensor.unit != register.unit) {
                    skipped.add(
                        HaSyncSkipDetail(
                            registerId = register.id,
                            entityId = mappedEntityId,
                            reason = HaSkippedReason.UNIT_MISMATCH,
                        ),
                    )
                    continue
                }

                val candidateValue = when (val state = sensor.stateValue) {
                    is HaSensorStateValue.Valid -> state.value
                    HaSensorStateValue.Unavailable -> {
                        skipped.add(HaSyncSkipDetail(register.id, mappedEntityId, HaSkippedReason.UNAVAILABLE))
                        continue
                    }
                    HaSensorStateValue.Unknown -> {
                        skipped.add(HaSyncSkipDetail(register.id, mappedEntityId, HaSkippedReason.UNKNOWN))
                        continue
                    }
                    is HaSensorStateValue.InvalidNumeric -> {
                        skipped.add(HaSyncSkipDetail(register.id, mappedEntityId, HaSkippedReason.INVALID_NUMERIC))
                        continue
                    }
                    is HaSensorStateValue.Negative -> {
                        skipped.add(HaSyncSkipDetail(register.id, mappedEntityId, HaSkippedReason.NEGATIVE_VALUE))
                        continue
                    }
                }

                val existingReadings = existingReadingsByRegister[register.id].orEmpty()

                // Strict guard: never overwrite or duplicate any reading already recorded on the same date
                // (especially manual, OCR, or CSV readings).
                if (existingReadings.any { it.readingDate == syncDate }) {
                    skipped.add(
                        HaSyncSkipDetail(
                            registerId = register.id,
                            entityId = mappedEntityId,
                            reason = HaSkippedReason.DUPLICATE_OR_EXISTING_DATE,
                        ),
                    )
                    continue
                }

                val report = ReadingPlausibilityChecker.check(
                    candidateDate = syncDate,
                    candidateValue = candidateValue,
                    isRolloverMarked = false,
                    existingReadings = existingReadings,
                    registerRole = register.role,
                    rolloverDigits = meterWithRegisters.meter.rolloverDigits,
                    asOfDate = syncDate,
                    config = plausibilityConfig,
                )

                if (report.hasErrors || report.hasWarnings) {
                    val primaryReason = mapPlausibilityToSkippedReason(report.findings)
                    skipped.add(
                        HaSyncSkipDetail(
                            registerId = register.id,
                            entityId = mappedEntityId,
                            reason = primaryReason,
                        ),
                    )
                    continue
                }

                readingsToInsert.add(
                    Reading(
                        registerId = register.id,
                        readingDate = syncDate,
                        recordedAtEpochMillis = syncTimestampEpochMillis,
                        value = candidateValue,
                        kind = ReadingKind.REGULAR,
                        isRollover = false,
                        note = "${HomeAssistantLimits.SYNC_NOTE_PREFIX} (${sensor.entityId})",
                        reportedToProvider = false,
                        photoPath = null,
                    ),
                )
            }
        }

        return HaSyncPlan(
            readingsToInsert = readingsToInsert,
            skipped = skipped,
        )
    }

    private fun preferredDeviceClassesFor(medium: UtilityMedium): Set<String> = when (medium) {
        UtilityMedium.ELECTRICITY, UtilityMedium.PV_FEED_IN, UtilityMedium.HEAT -> setOf("energy")
        UtilityMedium.GAS -> setOf("gas")
        UtilityMedium.WATER -> setOf("water")
    }

    private fun mapPlausibilityToSkippedReason(findings: List<PlausibilityFinding>): HaSkippedReason {
        for (finding in findings) {
            when (finding) {
                is PlausibilityFinding.NegativeValue -> return HaSkippedReason.NEGATIVE_VALUE
                is PlausibilityFinding.ExceedsRolloverCapacity -> return HaSkippedReason.EXCEEDS_ROLLOVER
                is PlausibilityFinding.DuplicateDate -> return HaSkippedReason.DUPLICATE_OR_EXISTING_DATE
                is PlausibilityFinding.FutureDate -> return HaSkippedReason.FUTURE_DATE
                is PlausibilityFinding.BackwardsReading,
                is PlausibilityFinding.LikelyRolloverDetected,
                -> return HaSkippedReason.BACKWARDS_READING
                is PlausibilityFinding.ImplausibleJump -> return HaSkippedReason.IMPLAUSIBLE_JUMP
                is PlausibilityFinding.ExceedsNextReading -> return HaSkippedReason.EXCEEDS_NEXT_READING
                PlausibilityFinding.MissingRolloverDigits,
                is PlausibilityFinding.RolloverFlagWithoutWrap,
                is PlausibilityFinding.ZeroConsumption,
                -> Unit
            }
        }
        return HaSkippedReason.PLAUSIBILITY_BLOCKED
    }
}
