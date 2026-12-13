package com.meterpulse.app.domain.widget

import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildWidgetSnapshotUseCaseTest {

    private val asOfDate = LocalDate.of(2026, 7, 1)

    @Test
    fun `empty database yields clean empty widget snapshot`() {
        val snapshot = BuildWidgetSnapshotUseCase.build(
            allMeters = emptyList(),
            allReadings = emptyList(),
            allContracts = emptyList(),
            asOfDate = asOfDate,
        )

        assertFalse(snapshot.hasMeters)
        assertEquals(0, snapshot.activeMeterCount)
        assertFalse(snapshot.hasProjectedContracts)
        assertEquals(PrepaymentTrafficLight.NO_CONTRACT_DATA, snapshot.status)
        assertNull(snapshot.projectedBalanceEur)
        assertNull(snapshot.projectedNetCostEur)
        assertNull(snapshot.projectedPrepaymentTotalEur)
        assertNull(snapshot.latestReadingDate)
        assertTrue(snapshot.meterRows.isEmpty())
        assertEquals(0, snapshot.remainingMeterCount)
    }

    @Test
    fun `active meter without contract shows insufficient data and latest reading`() {
        val meter = singleMeter(id = 1L, name = "Strom", type = MeterType.ELECTRICITY_SINGLE)
        val readings = listOf(
            reading(id = 1L, registerId = 101L, date = LocalDate.of(2026, 6, 15), value = "12450.5"),
        )

        val snapshot = BuildWidgetSnapshotUseCase.build(
            allMeters = listOf(meter),
            allReadings = readings,
            allContracts = emptyList(),
            asOfDate = asOfDate,
        )

        assertTrue(snapshot.hasMeters)
        assertEquals(1, snapshot.activeMeterCount)
        assertFalse(snapshot.hasProjectedContracts)
        assertEquals(PrepaymentTrafficLight.NO_CONTRACT_DATA, snapshot.status)
        assertNull(snapshot.projectedBalanceEur)
        assertEquals(LocalDate.of(2026, 6, 15), snapshot.latestReadingDate)
        assertEquals(1, snapshot.meterRows.size)
        assertEquals(BigDecimal("12450.5"), snapshot.meterRows.first().latestReadingValue)
        assertEquals(MeasurementUnit.KWH, snapshot.meterRows.first().unit)
        assertNull(snapshot.meterRows.first().projectedBalanceEur)
    }

    @Test
    fun `projected credit and deficit aggregate cleanly across active contracts`() {
        val elecMeter = singleMeter(id = 1L, name = "Strom", type = MeterType.ELECTRICITY_SINGLE)
        val readings = listOf(
            reading(id = 1L, registerId = 101L, date = LocalDate.of(2026, 1, 1), value = "1000"),
            reading(id = 2L, registerId = 101L, date = LocalDate.of(2026, 7, 1), value = "2000"),
        )
        // ~2000 kWh/yr * 0.30 EUR = 600 EUR + 12*10 EUR base = 720 EUR net vs 12*100 = 1200 EUR prepayments -> CREDIT
        val creditContract = electricityContract(
            id = 10L,
            supplyPointId = 1L,
            monthlyPrepaymentEur = "100.00",
        )

        val creditSnapshot = BuildWidgetSnapshotUseCase.build(
            allMeters = listOf(elecMeter),
            allReadings = readings,
            allContracts = listOf(creditContract),
            asOfDate = asOfDate,
        )

        assertTrue(creditSnapshot.hasProjectedContracts)
        assertEquals(PrepaymentTrafficLight.CREDIT, creditSnapshot.status)
        assertNotNull(creditSnapshot.projectedBalanceEur)
        assertTrue(creditSnapshot.projectedBalanceEur!! > BigDecimal.ZERO)
        assertEquals(BigDecimal("1200.00"), creditSnapshot.projectedPrepaymentTotalEur)
        assertEquals(LocalDate.of(2026, 7, 1), creditSnapshot.latestReadingDate)
        assertEquals(PrepaymentTrafficLight.CREDIT, creditSnapshot.meterRows.first().trafficLight)

        // Low prepayment -> DEFICIT
        val deficitContract = electricityContract(
            id = 11L,
            supplyPointId = 1L,
            monthlyPrepaymentEur = "30.00",
        )
        val deficitSnapshot = BuildWidgetSnapshotUseCase.build(
            allMeters = listOf(elecMeter),
            allReadings = readings,
            allContracts = listOf(deficitContract),
            asOfDate = asOfDate,
        )

        assertTrue(deficitSnapshot.hasProjectedContracts)
        assertEquals(PrepaymentTrafficLight.DEFICIT, deficitSnapshot.status)
        assertNotNull(deficitSnapshot.projectedBalanceEur)
        assertTrue(deficitSnapshot.projectedBalanceEur!! < BigDecimal.ZERO)
    }

    @Test
    fun `caps meter rows at three and prioritizes meters with projected contracts`() {
        val m1 = singleMeter(id = 1L, name = "A-OhneVertrag", type = MeterType.ELECTRICITY_SINGLE)
        val m2 = singleMeter(id = 2L, name = "Gas", type = MeterType.GAS)
        val m3 = singleMeter(id = 3L, name = "Wasser", type = MeterType.WATER_COLD)
        val m4 = singleMeter(id = 4L, name = "Wärme", type = MeterType.HEAT_KWH)
        val m5 = singleMeter(id = 5L, name = "Z-OhneStand", type = MeterType.WATER_GARDEN)

        val readings = listOf(
            // m1 has readings but no contract
            reading(id = 1L, registerId = 101L, date = LocalDate.of(2026, 1, 1), value = "100"),
            reading(id = 2L, registerId = 101L, date = LocalDate.of(2026, 7, 1), value = "200"),
            // m2 & m4 have readings + contracts
            reading(id = 3L, registerId = 102L, date = LocalDate.of(2026, 1, 1), value = "500"),
            reading(id = 4L, registerId = 102L, date = LocalDate.of(2026, 7, 1), value = "800"),
            reading(id = 5L, registerId = 104L, date = LocalDate.of(2026, 1, 1), value = "1000"),
            reading(id = 6L, registerId = 104L, date = LocalDate.of(2026, 7, 1), value = "1500"),
            // m3 has a single reading
            reading(id = 7L, registerId = 103L, date = LocalDate.of(2026, 6, 20), value = "42"),
        )
        val contracts = listOf(
            gasContract(id = 20L, supplyPointId = 2L),
            electricityContract(id = 40L, supplyPointId = 4L, monthlyPrepaymentEur = "90.00"),
        )

        val snapshot = BuildWidgetSnapshotUseCase.build(
            allMeters = listOf(m1, m2, m3, m4, m5),
            allReadings = readings,
            allContracts = contracts,
            asOfDate = asOfDate,
        )

        assertEquals(5, snapshot.activeMeterCount)
        assertEquals(3, snapshot.meterRows.size)
        assertEquals(2, snapshot.remainingMeterCount)
        // First two must be the meters with projected contracts (m2 Gas & m4 Wärme)
        val firstTwoIds = snapshot.meterRows.take(2).map { it.meterId }.toSet()
        assertEquals(setOf(2L, 4L), firstTwoIds)
        // Third row is one with readings (not m5 which has no readings)
        assertTrue(snapshot.meterRows[2].meterId in setOf(1L, 3L))
    }

    @Test
    fun `two-tariff meter selects HT as primary register reading for widget row`() {
        val meter = MeterWithRegisters(
            meter = Meter(
                id = 9L,
                supplyPointId = 9L,
                name = "Strom HT/NT",
                meterType = MeterType.ELECTRICITY_DUAL_HT_NT,
                meterNumber = "E-900",
                location = "Keller",
                rolloverDigits = 6,
                installedOn = LocalDate.of(2025, 1, 1),
                removedOn = null,
                isActive = true,
                createdAtEpochMillis = 0L,
            ),
            registers = listOf(
                MeterRegister(
                    id = 901L,
                    meterId = 9L,
                    role = RegisterRole.LOW_TARIFF_NT,
                    obisCode = "1.8.2",
                    medium = UtilityMedium.ELECTRICITY,
                    unit = MeasurementUnit.KWH,
                    rolloverDigits = 6,
                    sortOrder = 1,
                ),
                MeterRegister(
                    id = 902L,
                    meterId = 9L,
                    role = RegisterRole.HIGH_TARIFF_HT,
                    obisCode = "1.8.1",
                    medium = UtilityMedium.ELECTRICITY,
                    unit = MeasurementUnit.KWH,
                    rolloverDigits = 6,
                    sortOrder = 0,
                ),
            ),
        )
        val readings = listOf(
            reading(id = 1L, registerId = 901L, date = LocalDate.of(2026, 6, 1), value = "3333"),
            reading(id = 2L, registerId = 902L, date = LocalDate.of(2026, 6, 1), value = "7777"),
        )

        val snapshot = BuildWidgetSnapshotUseCase.build(
            allMeters = listOf(meter),
            allReadings = readings,
            allContracts = emptyList(),
            asOfDate = asOfDate,
        )

        assertEquals(1, snapshot.meterRows.size)
        assertEquals(BigDecimal("7777"), snapshot.meterRows.first().latestReadingValue)
    }

    private fun singleMeter(id: Long, name: String, type: MeterType): MeterWithRegisters {
        val role = type.defaultRegisterRoles.first()
        return MeterWithRegisters(
            meter = Meter(
                id = id,
                supplyPointId = id,
                name = name,
                meterType = type,
                meterNumber = "M-$id",
                location = null,
                rolloverDigits = 6,
                installedOn = LocalDate.of(2025, 1, 1),
                removedOn = null,
                isActive = true,
                createdAtEpochMillis = 0L,
            ),
            registers = listOf(
                MeterRegister(
                    id = 100L + id,
                    meterId = id,
                    role = role,
                    obisCode = role.defaultObisCode,
                    medium = role.medium,
                    unit = role.unit,
                    rolloverDigits = 6,
                    sortOrder = 0,
                ),
            ),
        )
    }

    private fun reading(
        id: Long,
        registerId: Long,
        date: LocalDate,
        value: String,
    ): Reading = Reading(
        id = id,
        registerId = registerId,
        readingDate = date,
        recordedAtEpochMillis = id * 1000L,
        value = BigDecimal(value),
    )

    private fun electricityContract(
        id: Long,
        supplyPointId: Long,
        monthlyPrepaymentEur: String,
    ): ContractWithPeriods = ContractWithPeriods(
        contract = Contract(
            id = id,
            supplyPointId = supplyPointId,
            providerName = "TestStrom",
            tariffName = "Basis",
            billingCycleStartMonth = 1,
            billingCycleStartDay = 1,
            prepaymentMonthsPerYear = 12,
            isActive = true,
            createdAtEpochMillis = 0L,
        ),
        tariffPeriods = listOf(
            TariffPeriod(
                id = id * 10L,
                contractId = id,
                validFrom = LocalDate.of(2025, 1, 1),
                validUntil = null,
                basePriceEurPerMonth = BigDecimal("10.00"),
                monthlyPrepaymentEur = BigDecimal(monthlyPrepaymentEur),
                workPriceCtPerKwh = BigDecimal("30.00"),
            ),
        ),
    )

    private fun gasContract(
        id: Long,
        supplyPointId: Long,
    ): ContractWithPeriods = ContractWithPeriods(
        contract = Contract(
            id = id,
            supplyPointId = supplyPointId,
            providerName = "TestGas",
            tariffName = "Komfort",
            billingCycleStartMonth = 1,
            billingCycleStartDay = 1,
            prepaymentMonthsPerYear = 12,
            isActive = true,
            createdAtEpochMillis = 0L,
        ),
        tariffPeriods = listOf(
            TariffPeriod(
                id = id * 10L,
                contractId = id,
                validFrom = LocalDate.of(2025, 1, 1),
                validUntil = null,
                basePriceEurPerMonth = BigDecimal("12.00"),
                monthlyPrepaymentEur = BigDecimal("120.00"),
                workPriceCtPerKwh = BigDecimal("10.00"),
                gasZFactor = BigDecimal("0.95"),
                gasCalorificValueHs = BigDecimal("11.2"),
            ),
        ),
    )
}
