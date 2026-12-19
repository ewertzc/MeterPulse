package com.meterpulse.app.domain.usecase

import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeterRoundQueueTest {

    @Test
    fun `empty or archived-only meters yield completed empty session`() {
        val empty = MeterRoundQueue.buildSession(emptyList())
        assertEquals(0, empty.totalCount)
        assertTrue(empty.isCompleted)
        assertNull(empty.currentEntry)
        assertEquals(1f, empty.progressFraction, 0.0001f)

        val archivedOnly = MeterRoundQueue.buildSession(
            listOf(testMeter(id = 1L, name = "Alt", type = MeterType.GAS, isActive = false)),
        )
        assertEquals(0, archivedOnly.totalCount)
        assertTrue(archivedOnly.isCompleted)
    }

    @Test
    fun `groups meters stably by location then Overview order (medium, name, id)`() {
        val meters = listOf(
            testMeter(id = 1L, name = "Gartenwasser", type = MeterType.WATER_GARDEN, location = null),
            testMeter(id = 2L, name = "Gas", type = MeterType.GAS, location = "Keller"),
            testMeter(id = 3L, name = "Strom", type = MeterType.ELECTRICITY_SINGLE, location = "Keller"),
            testMeter(id = 4L, name = "Warmwasser", type = MeterType.WATER_HOT, location = "Bad"),
            testMeter(id = 5L, name = "Archiviert", type = MeterType.ELECTRICITY_SINGLE, location = "Keller", isActive = false),
        )

        val session = MeterRoundQueue.buildSession(meters)

        assertEquals(4, session.totalCount)
        // Expected order: Bad (4) -> Keller: Strom (3), Gas (2) -> no location: Gartenwasser (1)
        assertEquals(listOf(4L, 3L, 2L, 1L), session.entries.map { it.meterId })
        assertEquals(1, session.currentStepNumber)
        assertFalse(session.isCompleted)
        assertEquals(0f, session.progressFraction, 0.0001f)
    }

    @Test
    fun `tracks saved and skipped counts, progress, and safe completion`() {
        var session = MeterRoundQueue.buildSession(
            listOf(
                testMeter(id = 1L, name = "Strom", type = MeterType.ELECTRICITY_SINGLE),
                testMeter(id = 2L, name = "Gas", type = MeterType.GAS),
                testMeter(id = 3L, name = "Wasser", type = MeterType.WATER_COLD),
            ),
        )

        assertEquals(1L, session.currentEntry?.meterId)
        assertEquals(1, session.currentStepNumber)

        session = session.markCurrentSaved()
        assertEquals(1, session.savedCount)
        assertEquals(0, session.skippedCount)
        assertEquals(2L, session.currentEntry?.meterId)
        assertEquals(2, session.currentStepNumber)
        assertEquals(1f / 3f, session.progressFraction, 0.001f)

        session = session.markCurrentSkipped()
        assertEquals(1, session.savedCount)
        assertEquals(1, session.skippedCount)
        assertEquals(3L, session.currentEntry?.meterId)
        assertEquals(3, session.currentStepNumber)

        session = session.markCurrentSaved()
        assertTrue(session.isCompleted)
        assertNull(session.currentEntry)
        assertEquals(2, session.savedCount)
        assertEquals(1, session.skippedCount)
        assertEquals(1f, session.progressFraction, 0.0001f)

        // Calling mark again after completion is a safe no-op
        val afterNoOp = session.markCurrentSkipped()
        assertEquals(session, afterNoOp)
        assertEquals(
            listOf(
                MeterRoundEntryStatus.SAVED,
                MeterRoundEntryStatus.SKIPPED,
                MeterRoundEntryStatus.SAVED,
            ),
            afterNoOp.entries.map { it.status },
        )
    }

    private fun testMeter(
        id: Long,
        name: String,
        type: MeterType,
        location: String? = null,
        isActive: Boolean = true,
    ): MeterWithRegisters = MeterWithRegisters(
        meter = Meter(
            id = id,
            supplyPointId = id,
            name = name,
            meterType = type,
            meterNumber = "M-$id",
            location = location,
            installedOn = LocalDate.of(2025, 1, 1),
            isActive = isActive,
            createdAtEpochMillis = id,
        ),
        registers = emptyList(),
    )
}
