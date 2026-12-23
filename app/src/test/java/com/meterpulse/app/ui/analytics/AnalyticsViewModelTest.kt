package com.meterpulse.app.ui.analytics

import com.meterpulse.app.domain.analytics.AnalyticsGranularity
import com.meterpulse.app.domain.analytics.AnalyticsMetric
import com.meterpulse.app.domain.analytics.AnalyticsScope
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterReplacement
import com.meterpulse.app.domain.model.MeterReplacementRequest
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.SupplyPoint
import com.meterpulse.app.domain.model.TariffPeriod
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val fixedTime = object : TimeProvider {
        override fun today(): LocalDate = LocalDate.of(2026, 12, 9)
        override fun nowEpochMillis(): Long = 1_796_822_400_000L
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `ViewModel reactively updates scope, granularity, metric, and overlay toggles`() = runTest(testDispatcher) {
        val strom = MeterWithRegisters(
            meter = Meter(
                id = 1L,
                supplyPointId = 100L,
                name = "Hausstrom PV",
                meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
                meterNumber = "1ISK-01",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 11L, meterId = 1L, role = RegisterRole.GRID_IMPORT, sortOrder = 0),
                MeterRegister(id = 12L, meterId = 1L, role = RegisterRole.PV_FEED_IN, sortOrder = 1),
            ),
        )
        val gas = MeterWithRegisters(
            meter = Meter(
                id = 2L,
                supplyPointId = 200L,
                name = "Gasheizung",
                meterType = MeterType.GAS,
                meterNumber = "GAS-01",
                createdAtEpochMillis = 2L,
            ),
            registers = listOf(
                MeterRegister(id = 21L, meterId = 2L, role = RegisterRole.GAS_VOLUME, sortOrder = 0),
            ),
        )

        val meterRepo = InMemoryMeterRepo(listOf(strom, gas))
        val readingRepo = InMemoryReadingRepo(
            listOf(
                Reading(id = 1L, registerId = 11L, readingDate = LocalDate.of(2026, 10, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
                Reading(id = 2L, registerId = 11L, readingDate = LocalDate.of(2026, 11, 1), recordedAtEpochMillis = 2L, value = BigDecimal("1250")),
                Reading(id = 3L, registerId = 12L, readingDate = LocalDate.of(2026, 10, 1), recordedAtEpochMillis = 1L, value = BigDecimal("3000")),
                Reading(id = 4L, registerId = 12L, readingDate = LocalDate.of(2026, 11, 1), recordedAtEpochMillis = 2L, value = BigDecimal("3400")),
                Reading(id = 5L, registerId = 21L, readingDate = LocalDate.of(2026, 10, 1), recordedAtEpochMillis = 1L, value = BigDecimal("500")),
                Reading(id = 6L, registerId = 21L, readingDate = LocalDate.of(2026, 11, 1), recordedAtEpochMillis = 2L, value = BigDecimal("600")),
            ),
        )
        val contractRepo = InMemoryContractRepo(
            listOf(
                ContractWithPeriods(
                    contract = Contract(id = 1L, supplyPointId = 100L, providerName = "Öko", tariffName = "PV", createdAtEpochMillis = 1L),
                    tariffPeriods = listOf(
                        TariffPeriod(
                            id = 1L,
                            contractId = 1L,
                            validFrom = LocalDate.of(2026, 1, 1),
                            basePriceEurPerMonth = BigDecimal("14.00"),
                            workPriceCtPerKwh = BigDecimal("30.00"),
                            feedInTariffCtPerKwh = BigDecimal("8.00"),
                        ),
                    ),
                ),
            ),
        )

        val vm = AnalyticsViewModel(meterRepo, readingRepo, contractRepo, fixedTime)
        val job = launch { vm.uiState.collect {} }

        // Initial state: first meter (Hausstrom PV), MONTHLY, CONSUMPTION, PV balance present
        val initial = vm.uiState.value
        assertFalse(initial.isLoading)
        assertEquals(AnalyticsScope.SupplyPoint(100L), initial.snapshot.selectedScope)
        assertEquals(AnalyticsGranularity.MONTHLY, initial.snapshot.granularity)
        assertEquals(AnalyticsMetric.CONSUMPTION, initial.snapshot.effectiveMetric)
        assertEquals(3, initial.snapshot.filterOptions.size) // Hausstrom PV, Gasheizung, Gesamt (€)
        assertNotNull(initial.snapshot.pvBalance)

        // Toggle overlay to DAILY_AVERAGE and back off
        vm.toggleOverlay(AnalyticsOverlayMode.DAILY_AVERAGE)
        assertEquals(AnalyticsOverlayMode.DAILY_AVERAGE, vm.uiState.value.overlayMode)
        vm.toggleOverlay(AnalyticsOverlayMode.DAILY_AVERAGE)
        assertEquals(AnalyticsOverlayMode.NONE, vm.uiState.value.overlayMode)

        // Switch to AllTotalCosts -> forces COST metric
        vm.selectScope(AnalyticsScope.AllTotalCosts)
        assertTrue(vm.uiState.value.snapshot.isCostOnlyScope)
        assertEquals(AnalyticsMetric.COST, vm.uiState.value.snapshot.effectiveMetric)
        assertEquals(1, vm.uiState.value.snapshot.includedSupplyPointsInTotalCosts)
        assertEquals(listOf("Gasheizung"), vm.uiState.value.snapshot.missingContractSupplyPointNames)

        // Tap CONSUMPTION while in AllTotalCosts -> returns cleanly to first supply point
        vm.selectMetric(AnalyticsMetric.CONSUMPTION)
        assertEquals(AnalyticsScope.SupplyPoint(100L), vm.uiState.value.snapshot.selectedScope)
        assertEquals(AnalyticsMetric.CONSUMPTION, vm.uiState.value.snapshot.effectiveMetric)

        // Switch granularity to QUARTERLY & YEARLY
        vm.selectGranularity(AnalyticsGranularity.QUARTERLY)
        assertEquals(AnalyticsGranularity.QUARTERLY, vm.uiState.value.snapshot.granularity)

        // Enabling PRIOR_YEAR in QUARTERLY and switching to YEARLY must reset overlay to NONE
        vm.toggleOverlay(AnalyticsOverlayMode.PRIOR_YEAR)
        assertEquals(AnalyticsOverlayMode.PRIOR_YEAR, vm.uiState.value.overlayMode)
        vm.selectGranularity(AnalyticsGranularity.YEARLY)
        assertEquals(AnalyticsGranularity.YEARLY, vm.uiState.value.snapshot.granularity)
        assertEquals(AnalyticsOverlayMode.NONE, vm.uiState.value.overlayMode)

        // Trying to enable PRIOR_YEAR while in YEARLY is ignored, while DAILY_AVERAGE still works
        vm.toggleOverlay(AnalyticsOverlayMode.PRIOR_YEAR)
        assertEquals(AnalyticsOverlayMode.NONE, vm.uiState.value.overlayMode)
        vm.toggleOverlay(AnalyticsOverlayMode.DAILY_AVERAGE)
        assertEquals(AnalyticsOverlayMode.DAILY_AVERAGE, vm.uiState.value.overlayMode)

        // Hero tap -> openTotalCosts() selects AllTotalCosts + COST when >= 2 meters exist
        vm.openTotalCosts()
        assertEquals(AnalyticsScope.AllTotalCosts, vm.uiState.value.snapshot.selectedScope)
        assertEquals(AnalyticsMetric.COST, vm.uiState.value.snapshot.effectiveMetric)

        job.cancel()
    }

    @Test
    fun `openTotalCosts falls back cleanly to single active meter in COST mode when only 1 meter exists`() = runTest(testDispatcher) {
        val singleMeter = MeterWithRegisters(
            meter = Meter(
                id = 1L,
                supplyPointId = 100L,
                name = "Hausstrom",
                meterType = MeterType.ELECTRICITY_SINGLE,
                meterNumber = "1ISK-SINGLE",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 11L, meterId = 1L, role = RegisterRole.SINGLE_TARIFF, sortOrder = 0),
            ),
        )
        val meterRepo = InMemoryMeterRepo(listOf(singleMeter))
        val readingRepo = InMemoryReadingRepo(
            listOf(
                Reading(id = 1L, registerId = 11L, readingDate = LocalDate.of(2026, 10, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
                Reading(id = 2L, registerId = 11L, readingDate = LocalDate.of(2026, 11, 1), recordedAtEpochMillis = 2L, value = BigDecimal("1250")),
            ),
        )
        val contractRepo = InMemoryContractRepo(
            listOf(
                ContractWithPeriods(
                    contract = Contract(id = 1L, supplyPointId = 100L, providerName = "EWR", tariffName = "Basis", createdAtEpochMillis = 1L),
                    tariffPeriods = listOf(
                        TariffPeriod(
                            id = 1L,
                            contractId = 1L,
                            validFrom = LocalDate.of(2026, 1, 1),
                            basePriceEurPerMonth = BigDecimal("12.00"),
                            workPriceCtPerKwh = BigDecimal("30.00"),
                        ),
                    ),
                ),
            ),
        )

        val vm = AnalyticsViewModel(meterRepo, readingRepo, contractRepo, fixedTime)
        val job = launch { vm.uiState.collect {} }

        vm.openTotalCosts()
        val state = vm.uiState.value
        assertEquals(1, state.snapshot.filterOptions.size)
        assertEquals(AnalyticsScope.SupplyPoint(100L), state.snapshot.selectedScope)
        assertEquals(AnalyticsMetric.COST, state.snapshot.effectiveMetric)
        assertFalse(state.snapshot.isCostOnlyScope)

        job.cancel()
    }

    @Test
    fun `openForSupplyPoint prefilters HT-NT, Gas, and Balcony Solar in CONSUMPTION mode even after AllTotalCosts`() = runTest(testDispatcher) {
        val htNt = MeterWithRegisters(
            meter = Meter(
                id = 1L,
                supplyPointId = 100L,
                name = "Wärmepumpe HT/NT",
                meterType = MeterType.ELECTRICITY_DUAL_HT_NT,
                meterNumber = "HTNT-1",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 11L, meterId = 1L, role = RegisterRole.HIGH_TARIFF_HT, obisCode = "1.8.1", sortOrder = 0),
                MeterRegister(id = 12L, meterId = 1L, role = RegisterRole.LOW_TARIFF_NT, obisCode = "1.8.2", sortOrder = 1),
            ),
        )
        val gas = MeterWithRegisters(
            meter = Meter(
                id = 2L,
                supplyPointId = 200L,
                name = "Gasheizung",
                meterType = MeterType.GAS,
                meterNumber = "GAS-1",
                createdAtEpochMillis = 2L,
            ),
            registers = listOf(
                MeterRegister(id = 21L, meterId = 2L, role = RegisterRole.GAS_VOLUME, sortOrder = 0),
            ),
        )
        val solar = MeterWithRegisters(
            meter = Meter(
                id = 3L,
                supplyPointId = 300L,
                name = "Balkonkraftwerk",
                meterType = MeterType.BALCONY_SOLAR,
                meterNumber = "BKW-1",
                createdAtEpochMillis = 3L,
            ),
            registers = listOf(
                MeterRegister(id = 31L, meterId = 3L, role = RegisterRole.SOLAR_GENERATION, sortOrder = 0),
            ),
        )

        val meterRepo = InMemoryMeterRepo(listOf(htNt, gas, solar))
        val readingRepo = InMemoryReadingRepo(
            listOf(
                Reading(id = 1L, registerId = 11L, readingDate = LocalDate.of(2026, 10, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
                Reading(id = 2L, registerId = 11L, readingDate = LocalDate.of(2026, 11, 1), recordedAtEpochMillis = 2L, value = BigDecimal("1200")),
                Reading(id = 3L, registerId = 12L, readingDate = LocalDate.of(2026, 10, 1), recordedAtEpochMillis = 1L, value = BigDecimal("500")),
                Reading(id = 4L, registerId = 12L, readingDate = LocalDate.of(2026, 11, 1), recordedAtEpochMillis = 2L, value = BigDecimal("650")),
                Reading(id = 5L, registerId = 21L, readingDate = LocalDate.of(2026, 10, 1), recordedAtEpochMillis = 1L, value = BigDecimal("300")),
                Reading(id = 6L, registerId = 21L, readingDate = LocalDate.of(2026, 11, 1), recordedAtEpochMillis = 2L, value = BigDecimal("420")),
                Reading(id = 7L, registerId = 31L, readingDate = LocalDate.of(2026, 10, 1), recordedAtEpochMillis = 1L, value = BigDecimal("100")),
                Reading(id = 8L, registerId = 31L, readingDate = LocalDate.of(2026, 11, 1), recordedAtEpochMillis = 2L, value = BigDecimal("145")),
            ),
        )
        val contractRepo = InMemoryContractRepo(emptyList())

        val vm = AnalyticsViewModel(meterRepo, readingRepo, contractRepo, fixedTime)
        val job = launch { vm.uiState.collect {} }

        // Start in AllTotalCosts + COST, then jump to each meter type cleanly
        vm.openTotalCosts()
        assertEquals(AnalyticsScope.AllTotalCosts, vm.uiState.value.snapshot.selectedScope)

        vm.openForSupplyPoint(100L)
        assertEquals(AnalyticsScope.SupplyPoint(100L), vm.uiState.value.snapshot.selectedScope)
        assertEquals(AnalyticsMetric.CONSUMPTION, vm.uiState.value.snapshot.effectiveMetric)
        assertTrue(vm.uiState.value.snapshot.isDualTariffSplit)

        vm.openForSupplyPoint(200L)
        assertEquals(AnalyticsScope.SupplyPoint(200L), vm.uiState.value.snapshot.selectedScope)
        assertEquals(AnalyticsMetric.CONSUMPTION, vm.uiState.value.snapshot.effectiveMetric)
        assertEquals(MeterType.GAS, vm.uiState.value.snapshot.selectedMeterType)

        vm.openForSupplyPoint(300L)
        assertEquals(AnalyticsScope.SupplyPoint(300L), vm.uiState.value.snapshot.selectedScope)
        assertEquals(AnalyticsMetric.CONSUMPTION, vm.uiState.value.snapshot.effectiveMetric)
        assertTrue(vm.uiState.value.snapshot.isBalconySolarScope)

        job.cancel()
    }
}

private class InMemoryMeterRepo(initial: List<MeterWithRegisters>) : MeterRepository {
    private val meters = MutableStateFlow(initial)
    private val replacements = MutableStateFlow<List<MeterReplacement>>(emptyList())

    override fun observeActiveMetersWithRegisters(): Flow<List<MeterWithRegisters>> =
        meters.map { list -> list.filter { it.meter.isActive } }

    override fun observeAllMetersWithRegisters(): Flow<List<MeterWithRegisters>> = meters

    override fun observeMetersForSupplyPoint(supplyPointId: Long): Flow<List<MeterWithRegisters>> =
        meters.map { list -> list.filter { it.meter.supplyPointId == supplyPointId } }

    override fun observeReplacementsForSupplyPoint(supplyPointId: Long): Flow<List<MeterReplacement>> =
        replacements.map { list -> list.filter { it.supplyPointId == supplyPointId } }

    override fun observeAllReplacements(): Flow<List<MeterReplacement>> = replacements

    override suspend fun getSupplyPoint(supplyPointId: Long): SupplyPoint? = null
    override suspend fun getMeterWithRegisters(meterId: Long): MeterWithRegisters? = null
    override suspend fun createMeterWithDefaultRegisters(
        name: String,
        meterType: MeterType,
        meterNumber: String,
        location: String?,
        rolloverDigits: Int?,
        installedOn: LocalDate?,
        createdAtEpochMillis: Long,
    ): MeterWithRegisters = error("unused")
    override suspend fun updateMeter(meter: Meter) {}
    override suspend fun archiveMeter(meterId: Long, removedOn: LocalDate?) {}
    override suspend fun replaceMeter(request: MeterReplacementRequest): MeterReplacement = error("unused")
    override suspend fun deleteArchivedMeter(meterId: Long): List<String> = emptyList()
    override suspend fun deleteSupplyPoint(supplyPointId: Long) {}
}

private class InMemoryReadingRepo(initial: List<Reading>) : ReadingRepository {
    private val readings = MutableStateFlow(initial)
    override fun observeAllReadings(): Flow<List<Reading>> = readings
    override fun observeReadingsForRegister(registerId: Long): Flow<List<Reading>> = readings
    override fun observeReadingsForMeter(meterId: Long): Flow<List<Reading>> = readings
    override fun observeReadingsForSupplyPoint(supplyPointId: Long): Flow<List<Reading>> = readings
    override fun observeLatestReading(registerId: Long): Flow<Reading?> = MutableStateFlow(null)
    override suspend fun getReadingsForRegister(registerId: Long): List<Reading> = emptyList()
    override suspend fun getReadingsForSupplyPoint(supplyPointId: Long): List<Reading> = emptyList()
    override suspend fun upsertReading(reading: Reading): Long = 0L
    override suspend fun upsertReadings(readings: List<Reading>): List<Long> = emptyList()
    override suspend fun deleteReading(readingId: Long) {}
    override suspend fun countReadingsWithPhotoPath(photoPath: String): Int = 0
}

private class InMemoryContractRepo(initial: List<ContractWithPeriods>) : ContractRepository {
    private val contracts = MutableStateFlow(initial)
    override fun observeAllContractsWithPeriods(): Flow<List<ContractWithPeriods>> = contracts
    override fun observeContractsForSupplyPoint(supplyPointId: Long): Flow<List<ContractWithPeriods>> = contracts
    override suspend fun getContractsForSupplyPoint(supplyPointId: Long): List<ContractWithPeriods> = emptyList()
    override suspend fun getContractWithPeriods(contractId: Long): ContractWithPeriods? = null
    override suspend fun upsertContract(contract: Contract): Long = 0L
    override suspend fun upsertTariffPeriod(tariffPeriod: TariffPeriod): Long = 0L
    override suspend fun saveContractWithPeriods(contract: Contract, tariffPeriods: List<TariffPeriod>): Long = 0L
    override suspend fun deleteTariffPeriod(tariffPeriodId: Long) {}
    override suspend fun deleteContract(contractId: Long) {}
}
