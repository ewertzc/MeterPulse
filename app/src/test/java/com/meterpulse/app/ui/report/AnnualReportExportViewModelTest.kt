package com.meterpulse.app.ui.report

import android.net.Uri
import com.meterpulse.app.data.report.AnnualReportPdfExporter
import com.meterpulse.app.data.report.PdfExportResult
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
import com.meterpulse.app.domain.report.AnnualReportData
import com.meterpulse.app.domain.report.ReportComparisonSpec
import com.meterpulse.app.domain.report.ReportPeriodSpec
import com.meterpulse.app.domain.report.ReportScope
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnnualReportExportViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val fixedTime = object : TimeProvider {
        override fun today(): LocalDate = LocalDate.of(2026, 6, 15)
        override fun nowEpochMillis(): Long = 1_781_520_000_000L
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleMeter() = MeterWithRegisters(
        meter = Meter(
            id = 1L,
            supplyPointId = 10L,
            name = "Hausstrom",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "EL-01",
            createdAtEpochMillis = 1L,
        ),
        registers = listOf(
            MeterRegister(id = 101L, meterId = 1L, role = RegisterRole.SINGLE_TARIFF, sortOrder = 0),
        ),
    )

    private fun sampleContract() = ContractWithPeriods(
        contract = Contract(
            id = 1L,
            supplyPointId = 10L,
            providerName = "Stadtwerke",
            tariffName = "Basis",
            billingCycleStartMonth = 1,
            billingCycleStartDay = 1,
            createdAtEpochMillis = 1L,
        ),
        tariffPeriods = listOf(
            TariffPeriod(
                id = 11L,
                contractId = 1L,
                validFrom = LocalDate.of(2024, 1, 1),
                basePriceEurPerMonth = BigDecimal("10.00"),
                workPriceCtPerKwh = BigDecimal("30.00"),
            ),
        ),
    )

    @Test
    fun `openSheet applies smart default primaryYear minus 1 and toggleAll updates suggested filename dynamically`() =
        runTest(testDispatcher) {
            val readings = listOf(
                Reading(1L, 101L, LocalDate.of(2024, 1, 1), 1L, BigDecimal("1000")),
                Reading(2L, 101L, LocalDate.of(2025, 1, 1), 2L, BigDecimal("3000")),
                Reading(3L, 101L, LocalDate.of(2026, 1, 1), 3L, BigDecimal("5000")),
                Reading(4L, 101L, LocalDate.of(2026, 6, 1), 4L, BigDecimal("6000")),
            )
            val vm = AnnualReportExportViewModel(
                meterRepository = FakeMeterRepo(listOf(sampleMeter())),
                readingRepository = FakeReadingRepo(readings),
                contractRepository = FakeContractRepo(listOf(sampleContract())),
                exportRepository = NoOpPdfExporter,
                timeProvider = fixedTime,
            )
            val job = launch { vm.uiState.collect {} }

            vm.openSheet()
            val initial = vm.uiState.value
            assertTrue(initial.isVisible)
            assertEquals(ReportPeriodSpec.CalendarYear(2026), initial.selectedPeriod)
            assertEquals(listOf(2025, 2024), initial.availableComparisonYears)
            assertEquals(setOf(2025), initial.selectedComparisonYears)
            assertFalse(initial.allComparisonYearsSelected)
            assertEquals("MeterPulse-Report-2026-vs-2025.pdf", initial.suggestedFileName)

            // Toggle All -> selects 2025 & 2024 -> 3-year range filename
            vm.toggleAllComparisonYears()
            val allSelected = vm.uiState.value
            assertEquals(setOf(2025, 2024), allSelected.selectedComparisonYears)
            assertTrue(allSelected.allComparisonYearsSelected)
            assertEquals("MeterPulse-Report-2024-2026.pdf", allSelected.suggestedFileName)

            // Toggle All again -> clears all (None) -> single-year filename
            vm.toggleAllComparisonYears()
            val noneSelected = vm.uiState.value
            assertEquals(emptySet<Int>(), noneSelected.selectedComparisonYears)
            assertEquals(ReportComparisonSpec.None, noneSelected.effectiveComparisonSpec)
            assertEquals("MeterPulse-Report-2026.pdf", noneSelected.suggestedFileName)

            // Select skipped year 2024 -> 2-year vs filename
            vm.toggleComparisonYear(2024)
            assertEquals("MeterPulse-Report-2026-vs-2024.pdf", vm.uiState.value.suggestedFileName)

            // Switch to CurrentBillingCycle -> smart default enabled when prior cycle has data
            vm.selectPeriod(ReportPeriodSpec.CurrentBillingCycle)
            val cycleState = vm.uiState.value
            assertTrue(cycleState.hasPreviousCycleData)
            assertTrue(cycleState.comparePreviousCycle)
            assertEquals(ReportComparisonSpec.PreviousBillingCycle, cycleState.effectiveComparisonSpec)
            assertEquals("MeterPulse-Report-Cycle-2026-vs-2025.pdf", cycleState.suggestedFileName)

            // Disable previous cycle toggle -> unchanged single cycle filename
            vm.setComparePreviousCycle(false)
            assertEquals(ReportComparisonSpec.None, vm.uiState.value.effectiveComparisonSpec)
            assertEquals("MeterPulse-Report-Cycle-2026.pdf", vm.uiState.value.suggestedFileName)

            // Switch to CalendarYear(2025) -> fresh smart default picks 2024
            vm.selectPeriod(ReportPeriodSpec.CalendarYear(2025))
            assertEquals(setOf(2024), vm.uiState.value.selectedComparisonYears)
            assertEquals("MeterPulse-Report-2025-vs-2024.pdf", vm.uiState.value.suggestedFileName)

            job.cancel()
        }

    @Test
    fun `smart default remains empty when prior year has no measured data`() = runTest(testDispatcher) {
        val readings = listOf(
            Reading(1L, 101L, LocalDate.of(2026, 1, 1), 1L, BigDecimal("5000")),
            Reading(2L, 101L, LocalDate.of(2026, 6, 1), 2L, BigDecimal("6000")),
        )
        val vm = AnnualReportExportViewModel(
            meterRepository = FakeMeterRepo(listOf(sampleMeter())),
            readingRepository = FakeReadingRepo(readings),
            contractRepository = FakeContractRepo(listOf(sampleContract())),
            exportRepository = NoOpPdfExporter,
            timeProvider = fixedTime,
        )
        val job = launch { vm.uiState.collect {} }

        vm.openSheet(preselectedMeterId = 1L)
        val state = vm.uiState.value
        assertEquals(ReportScope.SingleMeter(1L), state.selectedScope)
        assertTrue(state.availableComparisonYears.isEmpty())
        assertTrue(state.selectedComparisonYears.isEmpty())
        assertEquals(ReportComparisonSpec.None, state.effectiveComparisonSpec)
        assertEquals("MeterPulse-Report-2026-Hausstrom.pdf", state.suggestedFileName)

        vm.selectPeriod(ReportPeriodSpec.CurrentBillingCycle)
        assertFalse(vm.uiState.value.hasPreviousCycleData)
        assertFalse(vm.uiState.value.comparePreviousCycle)
        assertEquals("MeterPulse-Report-Cycle-2026-Hausstrom.pdf", vm.uiState.value.suggestedFileName)

        job.cancel()
    }
}

private object NoOpPdfExporter : AnnualReportPdfExporter {
    override suspend fun exportToSafUri(destinationUri: Uri, report: AnnualReportData): PdfExportResult =
        PdfExportResult.SavedToSaf(report.suggestedFileName)

    override suspend fun prepareShareablePdf(report: AnnualReportData): PdfExportResult =
        PdfExportResult.Failure("Not used in ViewModel unit test")
}

private class FakeMeterRepo(initial: List<MeterWithRegisters>) : MeterRepository {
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

private class FakeReadingRepo(initial: List<Reading>) : ReadingRepository {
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

private class FakeContractRepo(initial: List<ContractWithPeriods>) : ContractRepository {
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
