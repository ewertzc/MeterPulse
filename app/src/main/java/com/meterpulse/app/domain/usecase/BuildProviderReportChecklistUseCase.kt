package com.meterpulse.app.domain.usecase

import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.UtilityMedium
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class ProviderReportRegisterItem(
    val register: MeterRegister,
    val latestReading: Reading?,
)

data class ProviderReportMeterItem(
    val meterId: Long,
    val meterName: String,
    val medium: UtilityMedium,
    val meterType: MeterType,
    val meterNumber: String,
    val providerName: String?,
    val tariffName: String?,
    val contractNumber: String?,
    val registerEntries: List<ProviderReportRegisterItem>,
    val latestReadingDate: LocalDate?,
    val daysSinceLatestReading: Long?,
    val isStaleOrMissing: Boolean,
    val isReported: Boolean,
    val canToggleReported: Boolean,
) {
    val latestReadings: List<Reading>
        get() = registerEntries.mapNotNull { it.latestReading }
}

data class ProviderReportChecklistSnapshot(
    val items: List<ProviderReportMeterItem>,
    val reportedCount: Int,
    val totalCount: Int,
    val asOfDate: LocalDate,
)

/**
 * Pure-Kotlin builder for the "Provider Reporting Checklist" ("Anbieter-Meldung").
 *
 * Rules:
 * - Includes only active meters, ordered by utility medium then name.
 * - Exposes each register's latest reading separately (e.g. HT/NT or PV import/feed-in) for 1-tap copy.
 * - `isReported` is true ONLY when at least one latest reading exists AND every register with a latest
 *   reading has `reportedToProvider == true`.
 * - `canToggleReported` is false when a meter has zero readings yet.
 * - `isStaleOrMissing` is true when no reading exists or the latest reading is older than
 *   [staleThresholdDays] (default 7 days).
 */
object BuildProviderReportChecklistUseCase {

    const val DEFAULT_STALE_THRESHOLD_DAYS = 7L

    fun build(
        allMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
        allContracts: List<ContractWithPeriods>,
        asOfDate: LocalDate,
        staleThresholdDays: Long = DEFAULT_STALE_THRESHOLD_DAYS,
    ): ProviderReportChecklistSnapshot {
        val readingsByRegisterId = allReadings.groupBy { it.registerId }
        val contractsBySupplyPoint = allContracts.groupBy { it.contract.supplyPointId }

        val activeMeters = allMeters
            .filter { it.meter.isActive && !it.meter.meterType.isBalconySolar }
            .sortedWith(
                compareBy<MeterWithRegisters>(
                    { it.meter.meterType.primaryMedium.ordinal },
                    { it.meter.name.lowercase() },
                    { it.meter.id },
                ),
            )

        val items = activeMeters.map { mwr ->
            val registerEntries = mwr.registers
                .sortedBy { it.sortOrder }
                .map { register ->
                    val latest = readingsByRegisterId[register.id]
                        .orEmpty()
                        .sortedWith(
                            compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }),
                        )
                        .lastOrNull()
                    ProviderReportRegisterItem(
                        register = register,
                        latestReading = latest,
                    )
                }

            val latestReadings = registerEntries.mapNotNull { it.latestReading }
            val latestDate = latestReadings.maxOfOrNull { it.readingDate }
            val daysSince = latestDate?.let { ChronoUnit.DAYS.between(it, asOfDate) }
            val isStaleOrMissing = latestDate == null ||
                (daysSince != null && daysSince > staleThresholdDays.coerceAtLeast(0L))

            val canToggleReported = latestReadings.isNotEmpty()
            val isReported = canToggleReported && latestReadings.all { it.reportedToProvider }

            val supplyContracts = contractsBySupplyPoint[mwr.meter.supplyPointId].orEmpty()
            val primaryContract = supplyContracts.firstOrNull { it.contract.isActive }?.contract
                ?: supplyContracts.firstOrNull()?.contract

            ProviderReportMeterItem(
                meterId = mwr.meter.id,
                meterName = mwr.meter.name,
                medium = mwr.meter.meterType.primaryMedium,
                meterType = mwr.meter.meterType,
                meterNumber = mwr.meter.meterNumber,
                providerName = primaryContract?.providerName,
                tariffName = primaryContract?.tariffName,
                contractNumber = primaryContract?.contractNumber?.takeIf { it.isNotBlank() },
                registerEntries = registerEntries,
                latestReadingDate = latestDate,
                daysSinceLatestReading = daysSince,
                isStaleOrMissing = isStaleOrMissing,
                isReported = isReported,
                canToggleReported = canToggleReported,
            )
        }

        return ProviderReportChecklistSnapshot(
            items = items,
            reportedCount = items.count { it.isReported },
            totalCount = items.size,
            asOfDate = asOfDate,
        )
    }
}
