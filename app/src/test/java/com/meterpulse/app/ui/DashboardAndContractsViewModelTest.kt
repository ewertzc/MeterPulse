package com.meterpulse.app.ui

import androidx.lifecycle.SavedStateHandle
import com.meterpulse.app.domain.math.PlausibilityFinding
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
import com.meterpulse.app.domain.ocr.ReadingPhotoStore
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.ui.contracts.ContractsViewModel
import com.meterpulse.app.ui.dashboard.DashboardEvent
import com.meterpulse.app.ui.dashboard.DashboardViewModel
import com.meterpulse.app.ui.meter.MeterDetailViewModel
import com.meterpulse.app.ui.ocr.OcrScanTransferResult
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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
class DashboardAndContractsViewModelTest {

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

    @Test
    fun `QuickReading allows saving a single register on a multi-register PV meter and emits delta snackbar`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()

        val created = meterRepo.createMeterWithDefaultRegisters(
            name = "PV Zweirichtung",
            meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            meterNumber = "1ISK-PV",
            rolloverDigits = 6,
            installedOn = LocalDate.of(2026, 6, 1),
            createdAtEpochMillis = 1L,
        )
        val importRegId = created.registers.first { it.role == RegisterRole.GRID_IMPORT }.id
        readingRepo.upsertReading(
            Reading(
                registerId = importRegId,
                readingDate = LocalDate.of(2026, 6, 5),
                recordedAtEpochMillis = 1L,
                value = BigDecimal("1000"),
            ),
        )

        val photoStore = FakeReadingPhotoStore()
        val vm = DashboardViewModel(meterRepo, readingRepo, contractRepo, photoStore, fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        val events = mutableListOf<DashboardEvent>()
        val eventJob = launch { vm.events.collect { events.add(it) } }

        vm.openQuickReadingSheet()
        val sheet = vm.uiState.value.quickReadingSheet
        assertNotNull(sheet)
        assertEquals(2, sheet!!.registerInputs.size)
        assertFalse(sheet.canSave)

        // Fill ONLY the import register, leaving PV feed-in empty
        vm.updateQuickReadingValue(importRegId, "1.100,5")
        val updatedSheet = vm.uiState.value.quickReadingSheet!!
        assertTrue(updatedSheet.canSave)

        vm.saveQuickReading()
        assertNull(vm.uiState.value.quickReadingSheet)
        assertEquals(2, readingRepo.allReadings().size)
        assertTrue(events.any { it is DashboardEvent.ShowSnackbar && it.message.contains("+100,5 kWh") })

        collectJob.cancel()
        eventJob.cancel()
    }

    @Test
    fun `QuickReading detects likely rollover and enables 1-tap confirmation`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()

        val created = meterRepo.createMeterWithDefaultRegisters(
            name = "Hausstrom",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "STR-5",
            rolloverDigits = 5,
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )
        val regId = created.registers.first().id
        readingRepo.upsertReading(
            Reading(
                registerId = regId,
                readingDate = LocalDate.of(2026, 6, 1),
                recordedAtEpochMillis = 1L,
                value = BigDecimal("99900"),
            ),
        )

        val photoStore = FakeReadingPhotoStore()
        val vm = DashboardViewModel(meterRepo, readingRepo, contractRepo, photoStore, fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        vm.openQuickReadingSheet(created.meter.id)
        vm.updateQuickReadingValue(regId, "50")

        val reportBefore = vm.uiState.value.quickReadingSheet!!.registerInputs.first().plausibilityReport!!
        assertTrue(reportBefore.findings.any { it is PlausibilityFinding.LikelyRolloverDetected })

        // 1-Tap rollover confirmation
        vm.toggleQuickReadingRollover(regId, true)
        val inputAfter = vm.uiState.value.quickReadingSheet!!.registerInputs.first()
        assertTrue(inputAfter.isRollover)
        assertEquals(0, BigDecimal("150").compareTo(inputAfter.plausibilityReport!!.estimatedDelta))

        collectJob.cancel()
    }

    @Test
    fun `OCR hand-off preserves draft fields, never auto-commits, and commits proof photo on explicit Save`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()
        val photoStore = FakeReadingPhotoStore()

        val created = meterRepo.createMeterWithDefaultRegisters(
            name = "PV Zweirichtung",
            meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            meterNumber = "1ISK-PV",
            rolloverDigits = 6,
            installedOn = LocalDate.of(2026, 6, 1),
            createdAtEpochMillis = 1L,
        )
        val importRegId = created.registers.first { it.role == RegisterRole.GRID_IMPORT }.id
        val feedInRegId = created.registers.first { it.role == RegisterRole.PV_FEED_IN }.id
        readingRepo.upsertReading(
            Reading(
                registerId = importRegId,
                readingDate = LocalDate.of(2026, 6, 5),
                recordedAtEpochMillis = 1L,
                value = BigDecimal("1000"),
            ),
        )

        val vm = DashboardViewModel(meterRepo, readingRepo, contractRepo, photoStore, fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        // User starts draft in QuickReadingBottomSheet: custom date, note, reported flag, manual feed-in value
        vm.openQuickReadingSheet(created.meter.id)
        val customDate = LocalDate.of(2026, 6, 14)
        vm.updateQuickReadingDate(customDate)
        vm.updateQuickReadingNote("Kellerablesung")
        vm.updateQuickReadingReported(true)
        vm.updateQuickReadingValue(feedInRegId, "350,2")

        // Apply OCR result for import register + staged pending proof photo
        vm.applyOcrScanResult(
            OcrScanTransferResult(
                meterId = created.meter.id,
                valuesByRegisterId = mapOf(importRegId to "1120,5"),
                pendingPhotoPath = "/cache/ocr_pending/pending_1.jpg",
            ),
        )

        // Verify ZERO writes to Room before explicit Save, draft preserved, OCR flag + plausibility set
        assertEquals(1, readingRepo.allReadings().size)
        val sheet = vm.uiState.value.quickReadingSheet!!
        assertEquals(customDate, sheet.readingDate)
        assertEquals("Kellerablesung", sheet.note)
        assertTrue(sheet.reportedToProvider)
        assertEquals("/cache/ocr_pending/pending_1.jpg", sheet.pendingPhotoPath)

        val importInput = sheet.registerInputs.first { it.registerId == importRegId }
        val feedInInput = sheet.registerInputs.first { it.registerId == feedInRegId }
        assertEquals("1120,5", importInput.valueText)
        assertTrue(importInput.isOcrPrefilled)
        assertNotNull(importInput.plausibilityReport)
        assertEquals("350,2", feedInInput.valueText)
        assertFalse(feedInInput.isOcrPrefilled)

        // Explicit Save commits pending photo and persists photoPath on saved readings
        vm.saveQuickReading()
        assertEquals(listOf("/files/reading_photos/pending_1.jpg"), photoStore.committedPaths)
        val savedReadings = readingRepo.allReadings().filter { it.readingDate == customDate }
        assertEquals(2, savedReadings.size)
        assertTrue(savedReadings.all { it.photoPath == "/files/reading_photos/pending_1.jpg" })

        // Ref-counted deletion via MeterDetailViewModel: deleting first reading preserves shared photo,
        // deleting second reading removes file from app-private storage.
        val detailVm = MeterDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("meterId" to created.meter.id)),
            meterRepository = meterRepo,
            readingRepository = readingRepo,
            readingPhotoStore = photoStore,
            timeProvider = fixedTime,
        )
        val detailJob = launch { detailVm.uiState.collect {} }
        val historyWithPhoto = detailVm.uiState.value.history.filter { it.reading.photoPath != null }
        assertEquals(2, historyWithPhoto.size)

        detailVm.requestDeleteReading(historyWithPhoto[0])
        detailVm.confirmDeleteReading()
        assertTrue("Shared proof photo must stay while second reading references it", photoStore.deletedCommitted.isEmpty())

        detailVm.requestDeleteReading(historyWithPhoto[1])
        detailVm.confirmDeleteReading()
        assertEquals(listOf("/files/reading_photos/pending_1.jpg"), photoStore.deletedCommitted)

        detailJob.cancel()
        collectJob.cancel()
    }

    @Test
    fun `dismissing QuickReadingSheet discards uncommitted pending proof photo`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()
        val photoStore = FakeReadingPhotoStore()

        val created = meterRepo.createMeterWithDefaultRegisters(
            name = "Wasser",
            meterType = MeterType.WATER_COLD,
            meterNumber = "W-1",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )
        val regId = created.registers.first().id
        val vm = DashboardViewModel(meterRepo, readingRepo, contractRepo, photoStore, fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        vm.openQuickReadingSheet(created.meter.id)
        vm.applyOcrScanResult(
            OcrScanTransferResult(
                meterId = created.meter.id,
                valuesByRegisterId = mapOf(regId to "123,456"),
                pendingPhotoPath = "/cache/ocr_pending/discard_me.jpg",
            ),
        )
        vm.dismissQuickReadingSheet()

        assertEquals(listOf("/cache/ocr_pending/discard_me.jpg"), photoStore.discardedPending)
        assertTrue(photoStore.committedPaths.isEmpty())
        collectJob.cancel()
    }

    @Test
    fun `ContractsViewModel pre-populates excludeWastewater for WATER_GARDEN and rejects overlapping tariff periods`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val contractRepo = FakeContractRepository()

        val gardenMeter = meterRepo.createMeterWithDefaultRegisters(
            name = "Gartenwasser",
            meterType = MeterType.WATER_GARDEN,
            meterNumber = "GW-1",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )

        val vm = ContractsViewModel(meterRepo, contractRepo, fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        // Create contract -> immediately opens first tariff period form with excludeWastewater = true
        vm.openCreateContract(gardenMeter.meter.supplyPointId)
        vm.updateContractForm { it.copy(providerName = "Wasserwerk", tariffName = "Garten") }
        vm.saveContract()

        val periodForm = vm.uiState.value.tariffPeriodForm
        assertNotNull(periodForm)
        assertTrue("Expected excludeWastewater pre-populated true for WATER_GARDEN", periodForm!!.excludeWastewater)

        // Save first open-ended tariff period from 2026-01-01
        vm.updateTariffPeriodForm {
            it.copy(
                validFrom = LocalDate.of(2026, 1, 1),
                validUntil = null,
                waterPriceEurPerM3Text = "2,10",
                basePriceEurPerMonthText = "5,00",
                monthlyPrepaymentEurText = "15,00",
            )
        }
        vm.saveTariffPeriod()
        assertNull(vm.uiState.value.tariffPeriodForm)

        // Attempt to add an overlapping second period starting 2026-06-01 -> must fail inline without crash
        val savedContract = contractRepo.observeAllContractsWithPeriods().first().first().contract
        vm.openCreateTariffPeriod(savedContract, MeterType.WATER_GARDEN)
        vm.updateTariffPeriodForm {
            it.copy(
                validFrom = LocalDate.of(2026, 6, 1),
                waterPriceEurPerM3Text = "2,30",
            )
        }
        vm.saveTariffPeriod()

        val erroredForm = vm.uiState.value.tariffPeriodForm
        assertNotNull(erroredForm)
        assertNotNull(erroredForm!!.errorMessage)
        assertTrue(erroredForm.errorMessage!!.contains("überschneidet"))

        collectJob.cancel()
    }

    @Test
    fun `ContractsViewModel hides archived meters without contracts and moves archived meters with contracts to collapsed archive`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val contractRepo = FakeContractRepository()

        val activeElectricity = meterRepo.createMeterWithDefaultRegisters(
            name = "Strom Aktiv",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "E-1",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )
        val archivedEmptyDummy = meterRepo.createMeterWithDefaultRegisters(
            name = "Hausstrom PV",
            meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            meterNumber = "PV-OLD",
            installedOn = LocalDate.of(2025, 1, 1),
            createdAtEpochMillis = 2L,
        )
        val archivedWithContract = meterRepo.createMeterWithDefaultRegisters(
            name = "Gasheizung Alt",
            meterType = MeterType.GAS,
            meterNumber = "GAS-OLD",
            installedOn = LocalDate.of(2025, 1, 1),
            createdAtEpochMillis = 3L,
        )

        meterRepo.archiveMeter(archivedEmptyDummy.meter.id, LocalDate.of(2026, 5, 1))
        meterRepo.archiveMeter(archivedWithContract.meter.id, LocalDate.of(2026, 5, 1))
        contractRepo.upsertContract(
            Contract(
                supplyPointId = archivedWithContract.meter.supplyPointId,
                providerName = "AltGas GmbH",
                tariffName = "Klassik",
                isActive = false,
                createdAtEpochMillis = 10L,
            ),
        )

        val vm = ContractsViewModel(meterRepo, contractRepo, fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        val state = vm.uiState.value
        assertEquals(listOf(activeElectricity.meter.supplyPointId), state.groups.map { it.supplyPointId })
        assertEquals(listOf(archivedWithContract.meter.supplyPointId), state.archivedGroups.map { it.supplyPointId })
        assertFalse(state.archivedExpanded)
        assertTrue(
            "Archived meter without contract must not appear anywhere in ContractsUiState",
            (state.groups + state.archivedGroups).none { it.supplyPointId == archivedEmptyDummy.meter.supplyPointId },
        )

        vm.toggleArchivedExpanded()
        assertTrue(vm.uiState.value.archivedExpanded)

        collectJob.cancel()
    }

    @Test
    fun `DashboardViewModel permanently deletes archived meter after confirmation and cleans up orphaned photos post-commit`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()
        val photoStore = FakeReadingPhotoStore()

        val activeMeter = meterRepo.createMeterWithDefaultRegisters(
            name = "Strom Aktiv",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "E-1",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )
        val dummyMeter = meterRepo.createMeterWithDefaultRegisters(
            name = "Gasheizung",
            meterType = MeterType.GAS,
            meterNumber = "G-DUMMY",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 2L,
        )
        readingRepo.upsertReading(
            Reading(
                registerId = dummyMeter.registers.first().id,
                readingDate = LocalDate.of(2026, 2, 1),
                recordedAtEpochMillis = 1L,
                value = BigDecimal("100"),
                photoPath = "/files/reading_photos/orphan.jpg",
            ),
        )
        meterRepo.archiveMeter(dummyMeter.meter.id, LocalDate.of(2026, 6, 1))
        meterRepo.onDeleteMeterReadings = { meterId ->
            val regIds = dummyMeter.registers.filter { it.meterId == meterId }.map { it.id }.toSet()
            val photos = readingRepo.allReadings()
                .filter { it.registerId in regIds }
                .mapNotNull { it.photoPath }
                .distinct()
            readingRepo.allReadings().filter { it.registerId in regIds }.forEach { readingRepo.deleteReading(it.id) }
            photos
        }

        val vm = DashboardViewModel(meterRepo, readingRepo, contractRepo, photoStore, fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        assertEquals(1, vm.uiState.value.snapshot.activeMeters.size)
        assertEquals(1, vm.uiState.value.snapshot.archivedMeters.size)
        val archivedSummary = vm.uiState.value.snapshot.archivedMeters.first()
        assertEquals(dummyMeter.meter.id, archivedSummary.meterWithRegisters.meter.id)
        assertEquals(1, archivedSummary.readingCount)

        vm.requestDeleteArchivedMeter(archivedSummary)
        assertNotNull(vm.uiState.value.pendingDeleteArchivedMeter)

        vm.confirmDeleteArchivedMeter()
        assertNull(vm.uiState.value.pendingDeleteArchivedMeter)
        assertTrue(vm.uiState.value.snapshot.archivedMeters.isEmpty())
        assertEquals(listOf(activeMeter.meter.id), vm.uiState.value.snapshot.activeMeters.map { it.meterWithRegisters.meter.id })
        assertEquals(listOf("/files/reading_photos/orphan.jpg"), photoStore.deletedCommitted)

        collectJob.cancel()
    }

    @Test
    fun `fresh empty database renders clean empty states in DashboardViewModel and ContractsViewModel`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()
        val photoStore = FakeReadingPhotoStore()

        val dashboardVm = DashboardViewModel(meterRepo, readingRepo, contractRepo, photoStore, fixedTime)
        val contractsVm = ContractsViewModel(meterRepo, contractRepo, fixedTime)

        val dashJob = launch { dashboardVm.uiState.collect {} }
        val contractsJob = launch { contractsVm.uiState.collect {} }

        val dashState = dashboardVm.uiState.value
        assertFalse(dashState.isLoading)
        assertTrue(dashState.snapshot.activeMeters.isEmpty())
        assertTrue(dashState.snapshot.archivedMeters.isEmpty())
        assertNull(dashState.snapshot.ampelSummary.projectedBalanceEur)
        assertNull(dashState.snapshot.ampelSummary.projectedNetCostEur)
        assertTrue(dashState.snapshot.ampelSummary.costMixSegments.isEmpty())

        // Opening quick reading when zero meters exist cleanly redirects to meter creation sheet
        dashboardVm.openQuickReadingSheet()
        assertNull(dashboardVm.uiState.value.quickReadingSheet)
        assertNotNull(dashboardVm.uiState.value.meterFormSheet)
        dashboardVm.dismissMeterFormSheet()

        val contractsState = contractsVm.uiState.value
        assertFalse(contractsState.isLoading)
        assertTrue(contractsState.groups.isEmpty())
        assertTrue(contractsState.archivedGroups.isEmpty())

        dashJob.cancel()
        contractsJob.cancel()
    }
}

private class FakeMeterRepository : MeterRepository {
    private val meters = MutableStateFlow<List<MeterWithRegisters>>(emptyList())
    private var nextId = 1L
    var onDeleteMeterReadings: (suspend (Long) -> List<String>)? = null

    override fun observeActiveMetersWithRegisters(): Flow<List<MeterWithRegisters>> =
        meters.map { list -> list.filter { it.meter.isActive } }

    override fun observeAllMetersWithRegisters(): Flow<List<MeterWithRegisters>> = meters

    override fun observeMetersForSupplyPoint(supplyPointId: Long): Flow<List<MeterWithRegisters>> =
        meters.map { list -> list.filter { it.meter.supplyPointId == supplyPointId } }

    override fun observeReplacementsForSupplyPoint(supplyPointId: Long): Flow<List<MeterReplacement>> =
        MutableStateFlow(emptyList())

    override fun observeAllReplacements(): Flow<List<MeterReplacement>> =
        MutableStateFlow(emptyList())

    override suspend fun getSupplyPoint(supplyPointId: Long): SupplyPoint? = null

    override suspend fun getMeterWithRegisters(meterId: Long): MeterWithRegisters? =
        meters.value.firstOrNull { it.meter.id == meterId }

    override suspend fun createMeterWithDefaultRegisters(
        name: String,
        meterType: MeterType,
        meterNumber: String,
        location: String?,
        rolloverDigits: Int?,
        installedOn: LocalDate?,
        createdAtEpochMillis: Long,
    ): MeterWithRegisters {
        val spId = nextId++
        val meterId = nextId++
        val meter = Meter(
            id = meterId,
            supplyPointId = spId,
            name = name,
            meterType = meterType,
            meterNumber = meterNumber,
            location = location,
            rolloverDigits = rolloverDigits,
            installedOn = installedOn,
            createdAtEpochMillis = createdAtEpochMillis,
        )
        val registers = meterType.defaultRegisterRoles.mapIndexed { idx, role ->
            MeterRegister(
                id = nextId++,
                meterId = meterId,
                role = role,
                rolloverDigits = rolloverDigits,
                sortOrder = idx,
            )
        }
        val created = MeterWithRegisters(meter, registers)
        meters.value = meters.value + created
        return created
    }

    override suspend fun updateMeter(meter: Meter) {
        meters.value = meters.value.map { if (it.meter.id == meter.id) it.copy(meter = meter) else it }
    }

    override suspend fun archiveMeter(meterId: Long, removedOn: LocalDate?) {
        meters.value = meters.value.map {
            if (it.meter.id == meterId) it.copy(meter = it.meter.copy(isActive = false, removedOn = removedOn)) else it
        }
    }

    override suspend fun replaceMeter(request: MeterReplacementRequest): MeterReplacement {
        error("Not needed in this test")
    }

    override suspend fun deleteArchivedMeter(meterId: Long): List<String> {
        val target = meters.value.firstOrNull { it.meter.id == meterId } ?: return emptyList()
        require(!target.meter.isActive) { "Cannot delete active meter" }
        val photos = onDeleteMeterReadings?.invoke(meterId).orEmpty()
        meters.value = meters.value.filterNot { it.meter.id == meterId }
        return photos
    }

    override suspend fun deleteSupplyPoint(supplyPointId: Long) {
        meters.value = meters.value.filterNot { it.meter.supplyPointId == supplyPointId }
    }
}

private class FakeReadingRepository : ReadingRepository {
    private val readings = MutableStateFlow<List<Reading>>(emptyList())
    private var nextId = 1L

    fun allReadings(): List<Reading> = readings.value

    override fun observeAllReadings(): Flow<List<Reading>> = readings

    override fun observeReadingsForRegister(registerId: Long): Flow<List<Reading>> =
        readings.map { list -> list.filter { it.registerId == registerId } }

    override fun observeReadingsForMeter(meterId: Long): Flow<List<Reading>> = readings

    override fun observeReadingsForSupplyPoint(supplyPointId: Long): Flow<List<Reading>> = readings

    override fun observeLatestReading(registerId: Long): Flow<Reading?> =
        readings.map { list -> list.filter { it.registerId == registerId }.maxByOrNull { it.readingDate } }

    override suspend fun getReadingsForRegister(registerId: Long): List<Reading> =
        readings.value.filter { it.registerId == registerId }

    override suspend fun getReadingsForSupplyPoint(supplyPointId: Long): List<Reading> = readings.value

    override suspend fun upsertReading(reading: Reading): Long {
        val assigned = if (reading.id == 0L) reading.copy(id = nextId++) else reading
        readings.value = readings.value.filterNot { it.id == assigned.id } + assigned
        return assigned.id
    }

    override suspend fun upsertReadings(readings: List<Reading>): List<Long> =
        readings.map { upsertReading(it) }

    override suspend fun deleteReading(readingId: Long) {
        readings.value = readings.value.filterNot { it.id == readingId }
    }

    override suspend fun countReadingsWithPhotoPath(photoPath: String): Int =
        readings.value.count { it.photoPath == photoPath }
}

private class FakeReadingPhotoStore : ReadingPhotoStore {
    val committedPaths = mutableListOf<String>()
    val discardedPending = mutableListOf<String>()
    val deletedCommitted = mutableListOf<String>()

    override suspend fun commitPendingPhoto(pendingPhotoPath: String): String {
        val committed = pendingPhotoPath.replace("/cache/ocr_pending/", "/files/reading_photos/")
        committedPaths.add(committed)
        return committed
    }

    override suspend fun discardPendingPhoto(pendingPhotoPath: String) {
        discardedPending.add(pendingPhotoPath)
    }

    override suspend fun deleteCommittedPhoto(photoPath: String) {
        deletedCommitted.add(photoPath)
    }

    override suspend fun pruneStalePendingPhotos(maxAgeMillis: Long) {}
}

private class FakeContractRepository : ContractRepository {
    private val contracts = MutableStateFlow<List<ContractWithPeriods>>(emptyList())
    private var nextId = 1L

    override fun observeAllContractsWithPeriods(): Flow<List<ContractWithPeriods>> = contracts

    override fun observeContractsForSupplyPoint(supplyPointId: Long): Flow<List<ContractWithPeriods>> =
        contracts.map { list -> list.filter { it.contract.supplyPointId == supplyPointId } }

    override suspend fun getContractsForSupplyPoint(supplyPointId: Long): List<ContractWithPeriods> =
        contracts.value.filter { it.contract.supplyPointId == supplyPointId }

    override suspend fun getContractWithPeriods(contractId: Long): ContractWithPeriods? =
        contracts.value.firstOrNull { it.contract.id == contractId }

    override suspend fun upsertContract(contract: Contract): Long {
        val assigned = if (contract.id == 0L) contract.copy(id = nextId++) else contract
        val existing = contracts.value.firstOrNull { it.contract.id == assigned.id }
        val updated = ContractWithPeriods(assigned, existing?.tariffPeriods.orEmpty())
        contracts.value = contracts.value.filterNot { it.contract.id == assigned.id } + updated
        return assigned.id
    }

    override suspend fun upsertTariffPeriod(tariffPeriod: TariffPeriod): Long {
        val assigned = if (tariffPeriod.id == 0L) tariffPeriod.copy(id = nextId++) else tariffPeriod
        contracts.value = contracts.value.map { cwp ->
            if (cwp.contract.id == assigned.contractId) {
                val periods = cwp.tariffPeriods.filterNot { it.id == assigned.id } + assigned
                cwp.copy(tariffPeriods = periods)
            } else {
                cwp
            }
        }
        return assigned.id
    }

    override suspend fun saveContractWithPeriods(contract: Contract, tariffPeriods: List<TariffPeriod>): Long {
        val id = upsertContract(contract)
        tariffPeriods.forEach { upsertTariffPeriod(it.copy(contractId = id)) }
        return id
    }

    override suspend fun deleteTariffPeriod(tariffPeriodId: Long) {
        contracts.value = contracts.value.map { cwp ->
            cwp.copy(tariffPeriods = cwp.tariffPeriods.filterNot { it.id == tariffPeriodId })
        }
    }

    override suspend fun deleteContract(contractId: Long) {
        contracts.value = contracts.value.filterNot { it.contract.id == contractId }
    }
}
