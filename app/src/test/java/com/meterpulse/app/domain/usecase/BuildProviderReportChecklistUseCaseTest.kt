package com.meterpulse.app.domain.usecase

import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildProviderReportChecklistUseCaseTest {

    @Test
    fun `multi-register meter requires all register latest readings to be reported and disables toggle without readings`() {
        val htNtMeter = MeterWithRegisters(
            meter = Meter(
                id = 1L,
                supplyPointId = 10L,
                name = "Hausstrom HT/NT",
                meterType = MeterType.ELECTRICITY_DUAL_HT_NT,
                meterNumber = "1ISK-HTNT-01",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 101L, meterId = 1L, role = RegisterRole.HIGH_TARIFF_HT, sortOrder = 0),
                MeterRegister(id = 102L, meterId = 1L, role = RegisterRole.LOW_TARIFF_NT, sortOrder = 1),
            ),
        )
        val gasMeter = MeterWithRegisters(
            meter = Meter(
                id = 2L,
                supplyPointId = 20L,
                name = "Gasheizung",
                meterType = MeterType.GAS,
                meterNumber = "GAS-99",
                createdAtEpochMillis = 2L,
            ),
            registers = listOf(
                MeterRegister(id = 201L, meterId = 2L, role = RegisterRole.GAS_VOLUME, sortOrder = 0),
            ),
        )
        val emptyWaterMeter = MeterWithRegisters(
            meter = Meter(
                id = 3L,
                supplyPointId = 30L,
                name = "Kaltwasser",
                meterType = MeterType.WATER_COLD,
                meterNumber = "W-003",
                createdAtEpochMillis = 3L,
            ),
            registers = listOf(
                MeterRegister(id = 301L, meterId = 3L, role = RegisterRole.WATER_VOLUME, sortOrder = 0),
            ),
        )
        val archivedMeter = MeterWithRegisters(
            meter = Meter(
                id = 4L,
                supplyPointId = 40L,
                name = "Alter Zähler",
                meterType = MeterType.GAS,
                meterNumber = "OLD-1",
                isActive = false,
                createdAtEpochMillis = 4L,
            ),
            registers = listOf(
                MeterRegister(id = 401L, meterId = 4L, role = RegisterRole.GAS_VOLUME, sortOrder = 0),
            ),
        )

        val contracts = listOf(
            ContractWithPeriods(
                contract = Contract(
                    id = 1L,
                    supplyPointId = 10L,
                    providerName = "EWR",
                    tariffName = "Ökostrom",
                    contractNumber = "KD-123456",
                    createdAtEpochMillis = 1L,
                ),
                tariffPeriods = emptyList(),
            ),
        )

        val asOf = LocalDate.of(2026, 12, 13)

        // HT reported, NT NOT reported -> multi-register meter must be reported = false!
        val partialReadings = listOf(
            Reading(
                id = 1L,
                registerId = 101L,
                readingDate = LocalDate.of(2026, 12, 10),
                recordedAtEpochMillis = 1L,
                value = BigDecimal("4200.5"),
                reportedToProvider = true,
            ),
            Reading(
                id = 2L,
                registerId = 102L,
                readingDate = LocalDate.of(2026, 12, 10),
                recordedAtEpochMillis = 2L,
                value = BigDecimal("1850.0"),
                reportedToProvider = false,
            ),
            // Gas reading is 8 days old -> stale (> 7 days) and reported = true
            Reading(
                id = 3L,
                registerId = 201L,
                readingDate = LocalDate.of(2026, 12, 5),
                recordedAtEpochMillis = 3L,
                value = BigDecimal("990.2"),
                reportedToProvider = true,
            ),
        )

        val snapshot = BuildProviderReportChecklistUseCase.build(
            allMeters = listOf(htNtMeter, gasMeter, emptyWaterMeter, archivedMeter),
            allReadings = partialReadings,
            allContracts = contracts,
            asOfDate = asOf,
        )

        assertEquals(3, snapshot.totalCount)
        assertEquals(1, snapshot.reportedCount)

        val electricityItem = snapshot.items.first { it.meterId == 1L }
        assertEquals("KD-123456", electricityItem.contractNumber)
        assertEquals(2, electricityItem.registerEntries.size)
        assertTrue(electricityItem.canToggleReported)
        assertFalse("HT reported + NT unreported must yield isReported=false", electricityItem.isReported)
        assertFalse("3 days old is fresh (<= 7 days)", electricityItem.isStaleOrMissing)

        val gasItem = snapshot.items.first { it.meterId == 2L }
        assertTrue(gasItem.isReported)
        assertTrue("8 days old must be flagged stale", gasItem.isStaleOrMissing)
        assertNull(gasItem.contractNumber)

        val waterItem = snapshot.items.first { it.meterId == 3L }
        assertFalse("Meter without reading cannot toggle reported", waterItem.canToggleReported)
        assertFalse(waterItem.isReported)
        assertTrue("Missing reading must be flagged staleOrMissing", waterItem.isStaleOrMissing)

        // Now mark NT reported too -> multi-register meter flips to reported = true (2 / 3)
        val allMultiReported = partialReadings.map {
            if (it.id == 2L) it.copy(reportedToProvider = true) else it
        }
        val updated = BuildProviderReportChecklistUseCase.build(
            allMeters = listOf(htNtMeter, gasMeter, emptyWaterMeter, archivedMeter),
            allReadings = allMultiReported,
            allContracts = contracts,
            asOfDate = asOf,
        )
        assertEquals(2, updated.reportedCount)
        assertTrue(updated.items.first { it.meterId == 1L }.isReported)
    }
}
