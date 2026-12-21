package com.meterpulse.app.domain.report

import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildHandoverProtocolUseCaseTest {

    private val generatedOn = LocalDate.of(2026, 6, 15)

    private fun electricitySingleMeter(
        id: Long = 1L,
        name: String = "Hausstrom",
        number: String = "EL-1001",
        location: String? = "Keller",
        isActive: Boolean = true,
        removedOn: LocalDate? = null,
    ) = MeterWithRegisters(
        meter = Meter(
            id = id,
            supplyPointId = 10L,
            name = name,
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = number,
            location = location,
            isActive = isActive,
            installedOn = LocalDate.of(2022, 1, 1),
            removedOn = removedOn,
            createdAtEpochMillis = 1L,
        ),
        registers = listOf(
            MeterRegister(
                id = id * 100 + 1,
                meterId = id,
                role = RegisterRole.SINGLE_TARIFF,
                obisCode = "1.8.0",
                sortOrder = 0,
            ),
        ),
    )

    private fun electricityDualMeter(id: Long = 2L) = MeterWithRegisters(
        meter = Meter(
            id = id,
            supplyPointId = 20L,
            name = "Wärmepumpe HT/NT",
            meterType = MeterType.ELECTRICITY_DUAL_HT_NT,
            meterNumber = "WP-2002",
            location = "Technikraum",
            createdAtEpochMillis = 2L,
        ),
        registers = listOf(
            MeterRegister(id = 201L, meterId = id, role = RegisterRole.HIGH_TARIFF_HT, obisCode = "1.8.1", sortOrder = 0),
            MeterRegister(id = 202L, meterId = id, role = RegisterRole.LOW_TARIFF_NT, obisCode = "1.8.2", sortOrder = 1),
        ),
    )

    private fun pvBidirectionalMeter(id: Long = 3L) = MeterWithRegisters(
        meter = Meter(
            id = id,
            supplyPointId = 30L,
            name = "Zweirichtungszähler PV",
            meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            meterNumber = "PV-3003",
            createdAtEpochMillis = 3L,
        ),
        registers = listOf(
            MeterRegister(id = 301L, meterId = id, role = RegisterRole.GRID_IMPORT, obisCode = "1.8.0", sortOrder = 0),
            MeterRegister(id = 302L, meterId = id, role = RegisterRole.PV_FEED_IN, obisCode = "2.8.0", sortOrder = 1),
        ),
    )

    private fun gasMeter(id: Long = 4L) = MeterWithRegisters(
        meter = Meter(
            id = id,
            supplyPointId = 40L,
            name = "Gasheizung",
            meterType = MeterType.GAS,
            meterNumber = "GAS-4004",
            createdAtEpochMillis = 4L,
        ),
        registers = listOf(
            MeterRegister(id = 401L, meterId = id, role = RegisterRole.GAS_VOLUME, obisCode = null, sortOrder = 0),
        ),
    )

    @Test
    fun `builds standard, HT-NT, PV bidirectional, and gas meters register-separated`() {
        val meters = listOf(gasMeter(), pvBidirectionalMeter(), electricityDualMeter(), electricitySingleMeter())
        val readings = listOf(
            Reading(1L, 101L, LocalDate.of(2026, 6, 10), 10L, BigDecimal("12450.5")),
            Reading(2L, 201L, LocalDate.of(2026, 6, 12), 20L, BigDecimal("8120")),
            Reading(3L, 202L, LocalDate.of(2026, 6, 12), 21L, BigDecimal("4310")),
            Reading(4L, 301L, LocalDate.of(2026, 6, 14), 30L, BigDecimal("3500")),
            Reading(5L, 302L, LocalDate.of(2026, 6, 14), 31L, BigDecimal("9200")),
            Reading(6L, 401L, LocalDate.of(2026, 6, 15), 40L, BigDecimal("5432.125")),
        )

        val result = BuildHandoverProtocolUseCase.build(
            allMeters = meters,
            allReadings = readings,
            request = HandoverProtocolRequest(
                reason = HandoverReason.MOVE_OUT,
                handoverDate = LocalDate.of(2026, 6, 15),
                selectedMeterIds = setOf(1L, 2L, 3L, 4L),
                includePhotos = false,
                propertyAddress = "  Musterstraße 12, 2. OG  ",
                handoverFromName = "Max Mustermann",
                handoverToName = "Erika Musterfrau",
                notes = "3 Wohnungsschlüssel übergeben.\r\n2 Briefkastenschlüssel.",
            ),
            generatedOn = generatedOn,
        )

        assertEquals(HandoverReason.MOVE_OUT, result.reason)
        assertEquals(LocalDate.of(2026, 6, 15), result.handoverDate)
        assertEquals(generatedOn, result.generatedOn)
        assertEquals("MeterPulse-Handover-2026-06-15.pdf", result.suggestedFileName)
        assertEquals("Musterstraße 12, 2. OG", result.propertyAddress)
        assertEquals("Max Mustermann", result.handoverFromName)
        assertEquals("Erika Musterfrau", result.handoverToName)
        assertEquals("3 Wohnungsschlüssel übergeben.\n2 Briefkastenschlüssel.", result.notes)
        assertEquals(4, result.meters.size)

        // Sorted by medium (Electricity before Gas)
        assertEquals(UtilityMedium.ELECTRICITY, result.meters[0].primaryMedium)
        assertEquals(UtilityMedium.GAS, result.meters[3].primaryMedium)

        val dualEntry = result.meters.first { it.meterId == 2L }
        assertEquals(2, dualEntry.registers.size)
        assertEquals(RegisterRole.HIGH_TARIFF_HT, dualEntry.registers[0].role)
        assertEquals(BigDecimal("8120"), dualEntry.registers[0].value)
        assertEquals(RegisterRole.LOW_TARIFF_NT, dualEntry.registers[1].role)
        assertEquals(BigDecimal("4310"), dualEntry.registers[1].value)

        val pvEntry = result.meters.first { it.meterId == 3L }
        assertEquals(2, pvEntry.registers.size)
        assertEquals(RegisterRole.GRID_IMPORT, pvEntry.registers[0].role)
        assertEquals("1.8.0", pvEntry.registers[0].obisCode)
        assertEquals(RegisterRole.PV_FEED_IN, pvEntry.registers[1].role)
        assertEquals("2.8.0", pvEntry.registers[1].obisCode)
        assertEquals(BigDecimal("9200"), pvEntry.registers[1].value)

        val gasEntry = result.meters.first { it.meterId == 4L }
        assertEquals(MeasurementUnit.CUBIC_METER, gasEntry.registers[0].unit)
        assertEquals(BigDecimal("5432.125"), gasEntry.registers[0].value)
    }

    @Test
    fun `selects latest reading on or before handoverDate with tie-breaking, and falls back when only later readings exist`() {
        val meterA = electricitySingleMeter(id = 1L, name = "A-Zähler")
        val meterB = electricitySingleMeter(id = 2L, name = "B-Zähler")
        val handoverDate = LocalDate.of(2026, 6, 10)

        val readings = listOf(
            // Meter A: readings before, twice on handoverDate (tie-break by recordedAtEpochMillis), and one after
            Reading(1L, 101L, LocalDate.of(2026, 5, 1), 100L, BigDecimal("1000")),
            Reading(2L, 101L, LocalDate.of(2026, 6, 10), 200L, BigDecimal("1100")),
            Reading(3L, 101L, LocalDate.of(2026, 6, 10), 300L, BigDecimal("1105")),
            Reading(4L, 101L, LocalDate.of(2026, 6, 20), 400L, BigDecimal("1200")),
            // Meter B: only readings AFTER handoverDate -> fallback to latest available
            Reading(5L, 201L, LocalDate.of(2026, 6, 12), 500L, BigDecimal("2100")),
            Reading(6L, 201L, LocalDate.of(2026, 6, 18), 600L, BigDecimal("2250")),
        )

        val result = BuildHandoverProtocolUseCase.build(
            allMeters = listOf(meterA, meterB),
            allReadings = readings,
            request = HandoverProtocolRequest(
                reason = HandoverReason.MOVE_IN,
                handoverDate = handoverDate,
                selectedMeterIds = setOf(1L, 2L),
            ),
            generatedOn = generatedOn,
        )

        val regA = result.meters.first { it.meterId == 1L }.registers.single()
        assertTrue(regA.hasReading)
        assertEquals(BigDecimal("1105"), regA.value)
        assertEquals(LocalDate.of(2026, 6, 10), regA.readingDate)
        assertFalse(regA.isFallbackAfterHandoverDate)

        val regB = result.meters.first { it.meterId == 2L }.registers.single()
        assertTrue(regB.hasReading)
        assertEquals(BigDecimal("2250"), regB.value)
        assertEquals(LocalDate.of(2026, 6, 18), regB.readingDate)
        assertTrue(regB.isFallbackAfterHandoverDate)
    }

    @Test
    fun `handles meter without readings cleanly as empty writable entry`() {
        val meter = electricitySingleMeter(id = 1L)
        val result = BuildHandoverProtocolUseCase.build(
            allMeters = listOf(meter),
            allReadings = emptyList(),
            request = HandoverProtocolRequest(
                reason = HandoverReason.GENERAL,
                handoverDate = LocalDate.of(2026, 6, 15),
                selectedMeterIds = setOf(1L),
                propertyAddress = "   ",
                notes = "\n  \t  ",
            ),
            generatedOn = generatedOn,
        )

        assertNull(result.propertyAddress)
        assertNull(result.handoverFromName)
        assertNull(result.handoverToName)
        assertNull(result.notes)

        val reg = result.meters.single().registers.single()
        assertFalse(reg.hasReading)
        assertNull(reg.value)
        assertNull(reg.readingDate)
        assertNull(reg.photoPath)
        assertFalse(reg.isFallbackAfterHandoverDate)
    }

    @Test
    fun `includes archived meters for meter replacement and sorts active before archived within same medium`() {
        val oldMeter = electricitySingleMeter(
            id = 1L,
            name = "Alt-Zähler",
            number = "OLD-99",
            isActive = false,
            removedOn = LocalDate.of(2026, 6, 14),
        )
        val newMeter = electricitySingleMeter(
            id = 2L,
            name = "Neu-Zähler",
            number = "NEW-01",
            isActive = true,
        )
        val readings = listOf(
            Reading(1L, 101L, LocalDate.of(2026, 6, 14), 10L, BigDecimal("49876"), kind = ReadingKind.REPLACEMENT_CLOSING),
            Reading(2L, 201L, LocalDate.of(2026, 6, 14), 20L, BigDecimal("0"), kind = ReadingKind.REPLACEMENT_OPENING),
        )

        val result = BuildHandoverProtocolUseCase.build(
            allMeters = listOf(oldMeter, newMeter),
            allReadings = readings,
            request = HandoverProtocolRequest(
                reason = HandoverReason.METER_REPLACEMENT,
                handoverDate = LocalDate.of(2026, 6, 15),
                selectedMeterIds = setOf(1L, 2L),
            ),
            generatedOn = generatedOn,
        )

        assertEquals(2, result.meters.size)
        assertTrue(result.meters[0].isActive)
        assertEquals(2L, result.meters[0].meterId)
        assertEquals(ReadingKind.REPLACEMENT_OPENING, result.meters[0].registers.single().readingKind)

        assertFalse(result.meters[1].isActive)
        assertEquals(1L, result.meters[1].meterId)
        assertEquals(LocalDate.of(2026, 6, 14), result.meters[1].removedOn)
        assertEquals(ReadingKind.REPLACEMENT_CLOSING, result.meters[1].registers.single().readingKind)
    }

    @Test
    fun `passes through and deduplicates shared photoPath per meter when includePhotos is true, strips when false`() {
        val dualMeter = electricityDualMeter(id = 2L)
        val sharedPhoto = "/data/user/0/com.meterpulse.app/files/reading_photos/reading_shared.jpg"
        val readings = listOf(
            Reading(1L, 201L, LocalDate.of(2026, 6, 10), 10L, BigDecimal("5000"), photoPath = sharedPhoto),
            Reading(2L, 202L, LocalDate.of(2026, 6, 10), 11L, BigDecimal("2500"), photoPath = sharedPhoto),
        )

        val withPhotos = BuildHandoverProtocolUseCase.build(
            allMeters = listOf(dualMeter),
            allReadings = readings,
            request = HandoverProtocolRequest(
                reason = HandoverReason.MOVE_OUT,
                handoverDate = LocalDate.of(2026, 6, 15),
                selectedMeterIds = setOf(2L),
                includePhotos = true,
            ),
            generatedOn = generatedOn,
        )

        val entryWith = withPhotos.meters.single()
        assertEquals(sharedPhoto, entryWith.registers[0].photoPath)
        assertEquals(sharedPhoto, entryWith.registers[1].photoPath)
        // Deduplicated to 1 photo carrying both register roles
        assertEquals(1, entryWith.distinctPhotos.size)
        assertEquals(sharedPhoto, entryWith.distinctPhotos[0].photoPath)
        assertEquals(
            listOf(RegisterRole.HIGH_TARIFF_HT, RegisterRole.LOW_TARIFF_NT),
            entryWith.distinctPhotos[0].registerRoles,
        )

        val withoutPhotos = BuildHandoverProtocolUseCase.build(
            allMeters = listOf(dualMeter),
            allReadings = readings,
            request = HandoverProtocolRequest(
                reason = HandoverReason.MOVE_OUT,
                handoverDate = LocalDate.of(2026, 6, 15),
                selectedMeterIds = setOf(2L),
                includePhotos = false,
            ),
            generatedOn = generatedOn,
        )

        val entryWithout = withoutPhotos.meters.single()
        assertNull(entryWithout.registers[0].photoPath)
        assertNull(entryWithout.registers[1].photoPath)
        assertTrue(entryWithout.distinctPhotos.isEmpty())
    }

    @Test
    fun `collectCandidatePhotoPaths respects handoverDate cutoff`() {
        val meter = electricitySingleMeter(id = 1L)
        val readings = listOf(
            Reading(1L, 101L, LocalDate.of(2026, 5, 1), 10L, BigDecimal("1000"), photoPath = "reading_old.jpg"),
            Reading(2L, 101L, LocalDate.of(2026, 6, 1), 20L, BigDecimal("1200"), photoPath = null),
            Reading(3L, 101L, LocalDate.of(2026, 6, 20), 30L, BigDecimal("1400"), photoPath = "reading_future.jpg"),
        )

        // On June 15, chosen reading is June 1 (no photo), so candidate set must be empty.
        val pathsJune15 = BuildHandoverProtocolUseCase.collectCandidatePhotoPaths(
            allMeters = listOf(meter),
            allReadings = readings,
            selectedMeterIds = setOf(1L),
            handoverDate = LocalDate.of(2026, 6, 15),
        )
        assertTrue(pathsJune15.isEmpty())

        // On May 15, chosen reading is May 1 (has reading_old.jpg).
        val pathsMay15 = BuildHandoverProtocolUseCase.collectCandidatePhotoPaths(
            allMeters = listOf(meter),
            allReadings = readings,
            selectedMeterIds = setOf(1L),
            handoverDate = LocalDate.of(2026, 5, 15),
        )
        assertEquals(setOf("reading_old.jpg"), pathsMay15)
    }

    @Test
    fun `sanitizes filename strictly to ASCII and contains zero Home Assistant credentials or URLs`() {
        assertEquals(
            "MeterPulse-Handover-2026-12-31.pdf",
            BuildHandoverProtocolUseCase.buildSuggestedFileName(LocalDate.of(2026, 12, 31)),
        )
        assertEquals(
            "2026-06-15",
            BuildHandoverProtocolUseCase.sanitizeAsciiSegment("../2026-06-15\u0000äöü!"),
        )

        val meter = electricitySingleMeter(id = 1L)
        val protocol = BuildHandoverProtocolUseCase.build(
            allMeters = listOf(meter),
            allReadings = listOf(Reading(1L, 101L, LocalDate.of(2026, 6, 10), 1L, BigDecimal("100"))),
            request = HandoverProtocolRequest(
                reason = HandoverReason.MOVE_IN,
                handoverDate = LocalDate.of(2026, 6, 15),
                selectedMeterIds = setOf(1L),
                propertyAddress = "Line1\nLine2\tExtra",
            ),
            generatedOn = generatedOn,
        )

        assertEquals("Line1 Line2 Extra", protocol.propertyAddress)
        val serialized = protocol.toString().lowercase()
        assertFalse(serialized.contains("homeassistant"))
        assertFalse(serialized.contains("bearer"))
        assertFalse(serialized.contains("http://"))
        assertFalse(serialized.contains("https://"))
    }
}
