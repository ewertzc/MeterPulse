package com.meterpulse.app.domain.usecase

import com.meterpulse.app.domain.model.MeterWithRegisters

enum class MeterRoundEntryStatus {
    PENDING,
    SAVED,
    SKIPPED,
}

data class MeterRoundEntry(
    val meterId: Long,
    val meterName: String,
    val location: String?,
    val status: MeterRoundEntryStatus = MeterRoundEntryStatus.PENDING,
)

/**
 * Immutable, deterministic queue state for a guided multi-meter reading round ("Keller-Runde").
 */
data class MeterRoundSession(
    val entries: List<MeterRoundEntry>,
    val currentIndex: Int = 0,
) {
    val totalCount: Int
        get() = entries.size

    val isCompleted: Boolean
        get() = entries.isEmpty() || currentIndex >= entries.size

    val currentEntry: MeterRoundEntry?
        get() = entries.getOrNull(currentIndex)

    val currentStepNumber: Int
        get() = if (isCompleted) totalCount else (currentIndex + 1)

    val savedCount: Int
        get() = entries.count { it.status == MeterRoundEntryStatus.SAVED }

    val skippedCount: Int
        get() = entries.count { it.status == MeterRoundEntryStatus.SKIPPED }

    val processedCount: Int
        get() = savedCount + skippedCount

    val progressFraction: Float
        get() = if (totalCount == 0) {
            1f
        } else {
            (processedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
        }

    fun markCurrentSaved(): MeterRoundSession = advanceWith(MeterRoundEntryStatus.SAVED)

    fun markCurrentSkipped(): MeterRoundSession = advanceWith(MeterRoundEntryStatus.SKIPPED)

    private fun advanceWith(newStatus: MeterRoundEntryStatus): MeterRoundSession {
        if (isCompleted) return this
        val updated = entries.mapIndexed { idx, entry ->
            if (idx == currentIndex) entry.copy(status = newStatus) else entry
        }
        return copy(
            entries = updated,
            currentIndex = (currentIndex + 1).coerceAtMost(entries.size),
        )
    }
}

/**
 * Pure-Kotlin queue builder for the guided multi-meter reading round ("Keller-Runde").
 *
 * Sorts active meters stably by location (grouping meters in the same room together) and then
 * by the familiar Overview order (`primaryMedium`, `name`, `id`), so users always walk the same
 * predictable path without meters jumping around between months.
 */
object MeterRoundQueue {

    const val MIN_METERS_FOR_ROUND: Int = 2

    fun buildSession(activeMeters: List<MeterWithRegisters>): MeterRoundSession {
        val sorted = activeMeters
            .filter { it.meter.isActive }
            .sortedWith(
                compareBy<MeterWithRegisters>(
                    { it.meter.location?.trim().isNullOrEmpty() },
                    { it.meter.location?.trim()?.lowercase().orEmpty() },
                    { it.meter.meterType.primaryMedium.ordinal },
                    { it.meter.name.lowercase() },
                    { it.meter.id },
                ),
            )
        return MeterRoundSession(
            entries = sorted.map { mwr ->
                MeterRoundEntry(
                    meterId = mwr.meter.id,
                    meterName = mwr.meter.name,
                    location = mwr.meter.location?.trim()?.ifBlank { null },
                )
            },
            currentIndex = 0,
        )
    }
}
