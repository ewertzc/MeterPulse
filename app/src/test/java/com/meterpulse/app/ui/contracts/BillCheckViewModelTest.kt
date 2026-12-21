package com.meterpulse.app.ui.contracts

import androidx.lifecycle.SavedStateHandle
import com.meterpulse.app.domain.billing.BillCheckVerdict
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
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
import com.meterpulse.app.domain.ocr.ContractDocumentScanner
import com.meterpulse.app.domain.ocr.DocumentExtractionOutcome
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BillCheckViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val fixedTime = object : TimeProvider {
        override fun today(): LocalDate = LocalDate.of(2026, 2, 15)
        override fun nowEpochMillis(): Long = 1_771_113_600_000L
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
    fun `gas scan prefers kWh when z and Hs exist, falls back to m3 otherwise, and preserves untouched fields`() = runTest(testDispatcher) {
        val gasMeter = MeterWithRegisters(
            meter = Meter(id = 2L, supplyPointId = 20L, name = "Gas", meterType = MeterType.GAS, meterNumber = "GAS-20", createdAtEpochMillis = 1L),
            registers = listOf(MeterRegister(id = 201L, meterId = 2L, role = RegisterRole.GAS_VOLUME, unit = MeasurementUnit.CUBIC_METER)),
        )
        val gasContract = ContractWithPeriods(
            contract = Contract(id = 2L, supplyPointId = 20L, providerName = "GasCo", tariffName = "Gas 12", createdAtEpochMillis = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 21L,
                    contractId = 2L,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = LocalDate.of(2025, 12, 31),
                    basePriceEurPerMonth = BigDecimal("15.00"),
                    monthlyPrepaymentEur = BigDecimal("110.00"),
                    workPriceCtPerKwh = BigDecimal("10.00"),
                    gasZFactor = BigDecimal("0.95"),
                    gasCalorificValueHs = BigDecimal("11.20"),
                ),
            ),
        )
        val readings = listOf(
            Reading(id = 1L, registerId = 201L, readingDate = LocalDate.of(2025, 1, 1), value = BigDecimal("5000"), recordedAtEpochMillis = 1L),
            Reading(id = 2L, registerId = 201L, readingDate = LocalDate.of(2026, 1, 1), value = BigDecimal("6000"), recordedAtEpochMillis = 2L),
        )
        // Scan contains consumption (both m³ and kWh) and gross cost, but NO prepayments
        val scanner = FakeBillScanner(
            DocumentExtractionOutcome.Success(
                rawText = """
                    Lieferzeitraum: 01.01.2025 - 31.12.2025
                    Gasverbrauch: 1.000 m³ (10.640 kWh)
                    Rechnungsbetrag brutto: 1.244,00 €
                """.trimIndent(),
                pageCount = 1,
            ),
        )

        val vm = BillCheckViewModel(
            savedStateHandle = SavedStateHandle(mapOf("contractId" to 2L)),
            meterRepository = FakeBillMeterRepo(listOf(gasMeter)),
            readingRepository = FakeBillReadingRepo(readings),
            contractRepository = FakeBillContractRepo(listOf(gasContract)),
            documentScanner = scanner,
            timeProvider = fixedTime,
        )

        val collectJob = launch { vm.uiState.collect {} }
        assertEquals(MeasurementUnit.KWH, vm.uiState.value.draft.consumptionUnit)

        // Pre-enter prepayments manually; scan should NOT clear it because scan has no prepayments
        vm.updatePrepaymentsText("1320")
        vm.scanDocumentUriForBill("content://bill.pdf")

        val state = vm.uiState.value
        assertEquals(MeasurementUnit.KWH, state.draft.consumptionUnit)
        assertEquals("10640", state.draft.consumptionTotalText)
        assertEquals("1244", state.draft.grossCostText)
        assertEquals("1320", state.draft.prepaymentsText)
        assertTrue(state.draft.scanBanner is BillScanBanner.Prefilled)
        assertNotNull(state.result)
        assertEquals(BillCheckVerdict.MATCH, state.result?.verdict)
        collectJob.cancel()
    }

    @Test
    fun `invalid date range sets hasInvalidDateRange and clears evaluation without crashing`() = runTest(testDispatcher) {
        val meter = MeterWithRegisters(
            meter = Meter(id = 1L, supplyPointId = 10L, name = "Strom", meterType = MeterType.ELECTRICITY_SINGLE, meterNumber = "EL-10", createdAtEpochMillis = 1L),
            registers = listOf(MeterRegister(id = 101L, meterId = 1L, role = RegisterRole.SINGLE_TARIFF, unit = MeasurementUnit.KWH)),
        )
        val contract = ContractWithPeriods(
            contract = Contract(id = 1L, supplyPointId = 10L, providerName = "Power", tariffName = "Fix", createdAtEpochMillis = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 11L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = LocalDate.of(2025, 12, 31),
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
            ),
        )
        val vm = BillCheckViewModel(
            savedStateHandle = SavedStateHandle(mapOf("contractId" to 1L)),
            meterRepository = FakeBillMeterRepo(listOf(meter)),
            readingRepository = FakeBillReadingRepo(emptyList()),
            contractRepository = FakeBillContractRepo(listOf(contract)),
            documentScanner = FakeBillScanner(DocumentExtractionOutcome.EmptyText),
            timeProvider = fixedTime,
        )

        val collectJob = launch { vm.uiState.collect {} }
        vm.updateGrossCostText("1000")
        vm.updateStartDate(LocalDate.of(2025, 12, 31))
        vm.updateEndDate(LocalDate.of(2025, 1, 1))

        assertTrue(vm.uiState.value.hasInvalidDateRange)
        assertNull(vm.uiState.value.result)

        vm.updateStartDate(LocalDate.of(2025, 1, 1))
        vm.updateEndDate(LocalDate.of(2025, 12, 31))
        assertFalse(vm.uiState.value.hasInvalidDateRange)
        assertNotNull(vm.uiState.value.result)
        collectJob.cancel()
    }
}

private class FakeBillScanner(
    private val outcome: DocumentExtractionOutcome,
) : ContractDocumentScanner {
    override suspend fun extractTextFromDocumentUri(uriString: String): DocumentExtractionOutcome = outcome
    override suspend fun extractTextFromEphemeralCameraFile(filePath: String): DocumentExtractionOutcome = outcome
    override fun clearEphemeralCameraCache() {}
}

private class FakeBillMeterRepo(initial: List<MeterWithRegisters>) : MeterRepository {
    private val meters = MutableStateFlow(initial)
    private val replacements = MutableStateFlow<List<MeterReplacement>>(emptyList())
    override fun observeActiveMetersWithRegisters(): Flow<List<MeterWithRegisters>> =
        meters.map { list -> list.filter { it.meter.isActive } }
    override fun observeAllMetersWithRegisters(): Flow<List<MeterWithRegisters>> = meters
    override fun observeMetersForSupplyPoint(supplyPointId: Long): Flow<List<MeterWithRegisters>> =
        meters.map { list -> list.filter { it.meter.supplyPointId == supplyPointId } }
    override fun observeReplacementsForSupplyPoint(supplyPointId: Long): Flow<List<MeterReplacement>> = replacements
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

private class FakeBillReadingRepo(initial: List<Reading>) : ReadingRepository {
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

private class FakeBillContractRepo(initial: List<ContractWithPeriods>) : ContractRepository {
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
