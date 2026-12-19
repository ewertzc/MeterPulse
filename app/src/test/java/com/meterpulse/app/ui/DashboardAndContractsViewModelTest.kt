package com.meterpulse.app.ui

import androidx.lifecycle.SavedStateHandle
import com.meterpulse.app.domain.math.PlausibilityFinding
import com.meterpulse.app.domain.math.RecommendationAction
import com.meterpulse.app.domain.math.SavingsRateSource
import com.meterpulse.app.domain.math.UsageSummaryLanguage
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
import com.meterpulse.app.domain.ocr.ContractDocumentScanner
import com.meterpulse.app.domain.ocr.DocumentExtractionOutcome
import com.meterpulse.app.domain.ocr.ReadingPhotoStore
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.repository.SimulatorPreferencesRepository
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.ui.contracts.ContractsViewModel
import com.meterpulse.app.ui.contracts.DocumentScanBanner
import com.meterpulse.app.ui.contracts.DocumentScanTarget
import com.meterpulse.app.ui.contracts.SimulatorSavingsTone
import com.meterpulse.app.ui.contracts.TariffSimulatorViewModel
import com.meterpulse.app.ui.contracts.classifySimulatorSavingsTone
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
            contractRepository = contractRepo,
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
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()

        val gardenMeter = meterRepo.createMeterWithDefaultRegisters(
            name = "Gartenwasser",
            meterType = MeterType.WATER_GARDEN,
            meterNumber = "GW-1",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )

        val vm = ContractsViewModel(meterRepo, readingRepo, contractRepo, FakeContractDocumentScanner(), fixedTime)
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

        val vm = ContractsViewModel(meterRepo, FakeReadingRepository(), contractRepo, FakeContractDocumentScanner(), fixedTime)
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
        val contractsVm = ContractsViewModel(meterRepo, readingRepo, contractRepo, FakeContractDocumentScanner(), fixedTime)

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

    @Test
    fun `TariffSimulatorViewModel persists and clears postal code and formats privacy-safe usage summary`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()
        val simPrefsRepo = FakeSimulatorPreferencesRepository()

        val created = meterRepo.createMeterWithDefaultRegisters(
            name = "Strom Keller",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "1ISK-SECRET-999",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )
        val regId = created.registers.first().id
        readingRepo.upsertReading(
            Reading(registerId = regId, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
        )
        readingRepo.upsertReading(
            Reading(registerId = regId, readingDate = LocalDate.of(2026, 6, 1), recordedAtEpochMillis = 2L, value = BigDecimal("2510")),
        )
        val contractId = contractRepo.saveContractWithPeriods(
            contract = Contract(
                supplyPointId = created.meter.supplyPointId,
                providerName = "GeheimStadtwerke",
                tariffName = "Tarif X",
                contractNumber = "VK-SECRET-42",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    contractId = 0L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("12.00"),
                    monthlyPrepaymentEur = BigDecimal("80.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
            ),
        )

        val simVm = TariffSimulatorViewModel(
            savedStateHandle = SavedStateHandle(mapOf("contractId" to contractId)),
            meterRepository = meterRepo,
            readingRepository = readingRepo,
            contractRepository = contractRepo,
            simulatorPreferencesRepository = simPrefsRepo,
            timeProvider = fixedTime,
        )
        val collectJob = launch { simVm.uiState.collect {} }

        // Save postal code -> sanitized to max 5 digits & persisted
        simVm.updatePostalCode("D-101159")
        assertEquals("10115", simVm.uiState.value.postalCode)
        assertEquals("10115", simPrefsRepo.storedPostalCode)

        val summaryWithPlz = simVm.buildUsageSummaryText(UsageSummaryLanguage.DE)!!
        assertTrue(summaryWithPlz.contains("PLZ: 10115"))
        assertFalse(summaryWithPlz.contains("1ISK-SECRET-999"))
        assertFalse(summaryWithPlz.contains("VK-SECRET-42"))
        assertFalse(summaryWithPlz.contains("GeheimStadtwerke"))

        // Clear postal code -> removed from store and omitted from summary
        simVm.updatePostalCode("")
        assertEquals("", simVm.uiState.value.postalCode)
        assertNull(simPrefsRepo.storedPostalCode)
        val summaryWithoutPlz = simVm.buildUsageSummaryText(UsageSummaryLanguage.DE)!!
        assertFalse(summaryWithoutPlz.contains("PLZ:"))

        // Verify MeterDetailViewModel and ContractsViewModel both expose the prepayment recommendation
        val detailVm = MeterDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("meterId" to created.meter.id)),
            meterRepository = meterRepo,
            readingRepository = readingRepo,
            contractRepository = contractRepo,
            readingPhotoStore = FakeReadingPhotoStore(),
            timeProvider = fixedTime,
        )
        val contractsVm = ContractsViewModel(meterRepo, readingRepo, contractRepo, FakeContractDocumentScanner(), fixedTime)
        val detailJob = launch { detailVm.uiState.collect {} }
        val contractsJob = launch { contractsVm.uiState.collect {} }

        assertEquals(RecommendationAction.INCREASE, detailVm.uiState.value.prepaymentRecommendation?.action)
        assertEquals(
            RecommendationAction.INCREASE,
            contractsVm.uiState.value.groups.first().prepaymentRecommendation?.action,
        )

        detailJob.cancel()
        contractsJob.cancel()
        collectJob.cancel()
    }

    @Test
    fun `ContractsViewModel document prefill preserves existing manual fields, handles password PDF, and isolates ephemeral handoff`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()
        val fakeScanner = FakeContractDocumentScanner()

        val gasMeter = meterRepo.createMeterWithDefaultRegisters(
            name = "Gasheizung",
            meterType = MeterType.GAS,
            meterNumber = "G-100",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )
        val elecMeter = meterRepo.createMeterWithDefaultRegisters(
            name = "Strom",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "E-100",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 2L,
        )

        val vm = ContractsViewModel(meterRepo, readingRepo, contractRepo, fakeScanner, fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        // 1. Password-protected PDF yields explicit PasswordProtected banner without modifying fields
        vm.openCreateContract(gasMeter.meter.supplyPointId)
        vm.updateContractForm {
            it.copy(providerName = "Meine Gaswerke", tariffName = "Gas Fix", notes = "Manuelle Notiz")
        }
        fakeScanner.nextOutcome = DocumentExtractionOutcome.PasswordProtected
        vm.scanDocumentUriForPrefill(DocumentScanTarget.CONTRACT_FORM, "content://locked.pdf")
        assertEquals(DocumentScanBanner.PasswordProtected, vm.uiState.value.contractForm?.scanBanner)
        assertEquals("Meine Gaswerke", vm.uiState.value.contractForm?.providerName)
        assertEquals("Manuelle Notiz", vm.uiState.value.contractForm?.notes)

        // 2. Successful scan prefills detected contract fields, preserves manual fields, and prepares ephemeral tariff handoff
        fakeScanner.nextOutcome = DocumentExtractionOutcome.Success(
            rawText = """
                Vertragsnummer: GAS-778899
                Gültig ab 01.08.2026
                Arbeitspreis: 10,80 ct/kWh
                Grundpreis: 15,00 €/Monat
                Zustandszahl: 0,952
                Brennwert: 11,25 kWh/m³
                Neuer Abschlag: 140,00 €
            """.trimIndent(),
            pageCount = 1,
        )
        vm.scanDocumentUriForPrefill(DocumentScanTarget.CONTRACT_FORM, "content://gas_letter.pdf")
        val contractForm = vm.uiState.value.contractForm!!
        assertEquals("GAS-778899", contractForm.contractNumber)
        assertEquals("1", contractForm.billingCycleStartDayText)
        assertEquals("8", contractForm.billingCycleStartMonthText)
        // Manual fields remain untouched
        assertEquals("Meine Gaswerke", contractForm.providerName)
        assertEquals("Manuelle Notiz", contractForm.notes)
        val contractBanner = contractForm.scanBanner as DocumentScanBanner.Prefilled
        assertTrue(contractBanner.carriedOverTariffRates)

        // 3. Saving contract transfers ephemeral handoff into the newly opened TariffPeriodFormState
        vm.saveContract()
        val tariffForm = vm.uiState.value.tariffPeriodForm!!
        assertEquals(LocalDate.of(2026, 8, 1), tariffForm.validFrom)
        assertEquals("10,8", tariffForm.workPriceCtPerKwhText)
        assertEquals("15", tariffForm.basePriceEurPerMonthText)
        assertEquals("0,952", tariffForm.gasZFactorText)
        assertEquals("11,25", tariffForm.gasCalorificValueHsText)
        assertEquals("140", tariffForm.monthlyPrepaymentEurText)
        assertTrue(tariffForm.scanBanner is DocumentScanBanner.Prefilled)

        // 4. Subsequent scan on TariffPeriodForm only overwrites detected fields (preserves bonus & undetected values)
        vm.updateTariffPeriodForm { it.copy(annualBonusEurText = "120") }
        fakeScanner.nextOutcome = DocumentExtractionOutcome.Success(
            rawText = "Arbeitspreis: 11,10 ct/kWh",
            pageCount = 1,
        )
        vm.scanDocumentUriForPrefill(DocumentScanTarget.TARIFF_PERIOD_FORM, "content://price_update.pdf")
        val updatedTariff = vm.uiState.value.tariffPeriodForm!!
        assertEquals("11,1", updatedTariff.workPriceCtPerKwhText)
        assertEquals("15", updatedTariff.basePriceEurPerMonthText)
        assertEquals("120", updatedTariff.annualBonusEurText)
        assertEquals("0,952", updatedTariff.gasZFactorText)
        vm.dismissTariffPeriodForm()

        // 5. Dismissing contract form discards ephemeral handoff so it never leaks into another meter/contract
        vm.openCreateContract(gasMeter.meter.supplyPointId)
        fakeScanner.nextOutcome = DocumentExtractionOutcome.Success(
            rawText = "Arbeitspreis: 9,99 ct/kWh\nGrundpreis: 12,00 €/Monat",
            pageCount = 1,
        )
        vm.scanDocumentUriForPrefill(DocumentScanTarget.CONTRACT_FORM, "content://leak_check.pdf")
        vm.dismissContractForm()

        vm.openCreateContract(elecMeter.meter.supplyPointId)
        vm.updateContractForm { it.copy(providerName = "Strom AG", tariffName = "Öko") }
        vm.saveContract()
        val elecTariffForm = vm.uiState.value.tariffPeriodForm!!
        assertEquals("", elecTariffForm.workPriceCtPerKwhText)
        assertEquals("", elecTariffForm.basePriceEurPerMonthText)
        assertNull(elecTariffForm.scanBanner)

        collectJob.cancel()
    }

    @Test
    fun `DashboardViewModel MeterRound supports OCR handoff, already-read-today hint, mid-round outlier confirmation, skip cleanup, and completion`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()
        val photoStore = FakeReadingPhotoStore()

        val elec = meterRepo.createMeterWithDefaultRegisters(
            name = "Strom",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "E-1",
            location = "Keller",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )
        val vm = DashboardViewModel(meterRepo, readingRepo, contractRepo, photoStore, fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        // With < 2 active meters, starting a round cleanly returns false
        assertFalse(vm.startMeterRound())
        assertNull(vm.uiState.value.meterRound)

        val gas = meterRepo.createMeterWithDefaultRegisters(
            name = "Gas",
            meterType = MeterType.GAS,
            meterNumber = "G-1",
            location = "Keller",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 2L,
        )
        val water = meterRepo.createMeterWithDefaultRegisters(
            name = "Wasser",
            meterType = MeterType.WATER_COLD,
            meterNumber = "W-1",
            location = "Keller",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 3L,
        )

        // Seed history for Strom so an extreme jump triggers outlier confirmation mid-round
        val elecRegId = elec.registers.first().id
        readingRepo.upsertReading(
            Reading(registerId = elecRegId, readingDate = LocalDate.of(2026, 4, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
        )
        readingRepo.upsertReading(
            Reading(registerId = elecRegId, readingDate = LocalDate.of(2026, 5, 1), recordedAtEpochMillis = 2L, value = BigDecimal("1300")),
        )
        readingRepo.upsertReading(
            Reading(registerId = elecRegId, readingDate = LocalDate.of(2026, 6, 1), recordedAtEpochMillis = 3L, value = BigDecimal("1600")),
        )
        // Seed today's reading for Gas so "already read today" flag triggers on step 2
        val gasRegId = gas.registers.first().id
        readingRepo.upsertReading(
            Reading(registerId = gasRegId, readingDate = fixedTime.today(), recordedAtEpochMillis = 4L, value = BigDecimal("500")),
        )

        assertTrue(vm.startMeterRound())
        val step1 = vm.uiState.value.meterRound!!
        assertEquals(elec.meter.id, step1.currentMeterId)
        assertEquals(3, step1.session.totalCount)
        assertFalse(step1.isCurrentAlreadyReadToday)

        // Apply OCR result directly into active round step (not quickReadingSheet) with a large jump
        vm.applyOcrScanResult(
            OcrScanTransferResult(
                meterId = elec.meter.id,
                valuesByRegisterId = mapOf(elecRegId to "3500"),
                pendingPhotoPath = "/cache/ocr_pending/round_elec.jpg",
            ),
        )
        assertNull(vm.uiState.value.quickReadingSheet)
        assertEquals("3500", vm.uiState.value.meterRound!!.currentDraft!!.registerInputs.first().valueText)

        // Saving triggers outlier confirmation first -> stays on step 1
        vm.saveCurrentMeterInRound()
        assertTrue(vm.uiState.value.meterRound!!.currentDraft!!.pendingOutliers.isNotEmpty())
        assertEquals(elec.meter.id, vm.uiState.value.meterRound!!.currentMeterId)

        // Confirming outlier saves reading, commits photo, and advances to step 2 (Gas)
        vm.confirmMeterRoundSaveDespiteOutlier()
        assertEquals(listOf("/files/reading_photos/round_elec.jpg"), photoStore.committedPaths)
        val step2 = vm.uiState.value.meterRound!!
        assertEquals(gas.meter.id, step2.currentMeterId)
        assertTrue("Gas already read today must show already-read-today hint", step2.isCurrentAlreadyReadToday)
        assertEquals(1, step2.session.savedCount)

        // Attach a pending photo on Gas, then skip -> photo must be discarded and round advances to Water
        vm.applyOcrScanResult(
            OcrScanTransferResult(
                meterId = gas.meter.id,
                valuesByRegisterId = mapOf(gasRegId to "501"),
                pendingPhotoPath = "/cache/ocr_pending/skip_gas.jpg",
            ),
        )
        vm.skipCurrentMeterInRound()
        assertEquals(listOf("/cache/ocr_pending/skip_gas.jpg"), photoStore.discardedPending)

        // Step 3 (Water): manual save completes the round
        val step3 = vm.uiState.value.meterRound!!
        assertEquals(water.meter.id, step3.currentMeterId)
        assertTrue(step3.isLastStep)
        vm.updateMeterRoundValue(water.registers.first().id, "42,5")
        vm.saveCurrentMeterInRound()

        val done = vm.uiState.value.meterRound!!
        assertTrue(done.isCompleted)
        assertEquals(2, done.session.savedCount)
        assertEquals(1, done.session.skippedCount)

        vm.closeMeterRound()
        assertNull(vm.uiState.value.meterRound)

        collectJob.cancel()
    }

    @Test
    fun `completing MeterRound with OCR on all meters never re-opens QuickReadingBottomSheet or leaks stale OCR state`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()
        val photoStore = FakeReadingPhotoStore()

        val m1 = meterRepo.createMeterWithDefaultRegisters(
            name = "Strom",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "E-1",
            location = "Keller",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )
        val m2 = meterRepo.createMeterWithDefaultRegisters(
            name = "Gas",
            meterType = MeterType.GAS,
            meterNumber = "G-1",
            location = "Keller",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 2L,
        )

        val vm = DashboardViewModel(meterRepo, readingRepo, contractRepo, photoStore, fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        assertTrue(vm.startMeterRound())
        assertNull(vm.uiState.value.quickReadingSheet)

        // Meter 1 via OCR -> save
        vm.applyOcrScanResult(
            OcrScanTransferResult(
                meterId = m1.meter.id,
                valuesByRegisterId = mapOf(m1.registers.first().id to "12345"),
                pendingPhotoPath = "/cache/ocr_pending/m1.jpg",
                forMeterRound = true,
            ),
        )
        assertNull(vm.uiState.value.quickReadingSheet)
        vm.saveCurrentMeterInRound()

        // Meter 2 via OCR -> save -> completes round ("2 saved")
        vm.applyOcrScanResult(
            OcrScanTransferResult(
                meterId = m2.meter.id,
                valuesByRegisterId = mapOf(m2.registers.first().id to "5432,1"),
                pendingPhotoPath = "/cache/ocr_pending/m2.jpg",
                forMeterRound = true,
            ),
        )
        assertNull(vm.uiState.value.quickReadingSheet)
        vm.saveCurrentMeterInRound()

        val completed = vm.uiState.value.meterRound!!
        assertTrue(completed.isCompleted)
        assertEquals(2, completed.session.savedCount)
        assertEquals(0, completed.session.skippedCount)
        assertNull(vm.uiState.value.quickReadingSheet)

        // User taps "Done" -> closes round; QuickReadingBottomSheet MUST remain null
        vm.closeMeterRound()
        assertNull(vm.uiState.value.meterRound)
        assertNull(vm.uiState.value.quickReadingSheet)

        // Even if a stale forMeterRound OCR event arrives after round completion/close,
        // QuickReadingBottomSheet must NEVER open and any orphaned photo is discarded.
        vm.applyOcrScanResult(
            OcrScanTransferResult(
                meterId = m2.meter.id,
                valuesByRegisterId = mapOf(m2.registers.first().id to "5432,1"),
                pendingPhotoPath = "/cache/ocr_pending/stale_replay.jpg",
                forMeterRound = true,
            ),
        )
        assertNull(vm.uiState.value.quickReadingSheet)
        assertNull(vm.uiState.value.meterRound)
        assertEquals(listOf("/cache/ocr_pending/stale_replay.jpg"), photoStore.discardedPending)

        collectJob.cancel()
    }

    @Test
    fun `ContractsViewModel moves expired and inactive contracts to collapsed pastContracts and scopes prepaymentRecommendation to current contract`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()

        val electricity = meterRepo.createMeterWithDefaultRegisters(
            name = "Strom Hauptzähler",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "E-100",
            installedOn = LocalDate.of(2025, 10, 1),
            createdAtEpochMillis = 1L,
        )
        val regId = electricity.registers.first().id
        readingRepo.upsertReading(
            Reading(registerId = regId, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
        )
        readingRepo.upsertReading(
            Reading(registerId = regId, readingDate = LocalDate.of(2026, 6, 1), recordedAtEpochMillis = 2L, value = BigDecimal("2510")),
        )

        // Expired contract (isActive = true, all tariff periods ended before today = 2026-06-15)
        val expiredContractId = contractRepo.saveContractWithPeriods(
            contract = Contract(
                supplyPointId = electricity.meter.supplyPointId,
                providerName = "AltStrom GmbH",
                tariffName = "Klassik 2025",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                isActive = true,
                createdAtEpochMillis = 10L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    contractId = 0L,
                    validFrom = LocalDate.of(2025, 10, 1),
                    validUntil = LocalDate.of(2025, 12, 31),
                    basePriceEurPerMonth = BigDecimal("14.00"),
                    monthlyPrepaymentEur = BigDecimal("95.00"),
                    workPriceCtPerKwh = BigDecimal("34.00"),
                ),
            ),
        )

        // Currently running contract (covers today = 2026-06-15)
        val currentContractId = contractRepo.saveContractWithPeriods(
            contract = Contract(
                supplyPointId = electricity.meter.supplyPointId,
                providerName = "NeuStrom AG",
                tariffName = "Öko Fix 2026",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                isActive = true,
                createdAtEpochMillis = 20L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    contractId = 0L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = LocalDate.of(2026, 12, 31),
                    basePriceEurPerMonth = BigDecimal("12.00"),
                    monthlyPrepaymentEur = BigDecimal("80.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
            ),
        )

        // Future contract (validFrom > today) -> stays in active group, receives no prepayment recommendation
        val futureContractId = contractRepo.saveContractWithPeriods(
            contract = Contract(
                supplyPointId = electricity.meter.supplyPointId,
                providerName = "ZukunftStrom AG",
                tariffName = "Öko 2027",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                isActive = true,
                createdAtEpochMillis = 30L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    contractId = 0L,
                    validFrom = LocalDate.of(2027, 1, 1),
                    validUntil = null,
                    basePriceEurPerMonth = BigDecimal("11.00"),
                    monthlyPrepaymentEur = BigDecimal("85.00"),
                    workPriceCtPerKwh = BigDecimal("28.00"),
                ),
            ),
        )

        // Explicitly inactive contract (isActive = false, even without periods) -> moves to pastContracts
        val inactiveContractId = contractRepo.upsertContract(
            Contract(
                supplyPointId = electricity.meter.supplyPointId,
                providerName = "Inaktiv GmbH",
                tariffName = "Alt",
                isActive = false,
                createdAtEpochMillis = 5L,
            ),
        )

        val vm = ContractsViewModel(meterRepo, readingRepo, contractRepo, FakeContractDocumentScanner(), fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        val state = vm.uiState.value
        assertEquals(1, state.groups.size)
        val group = state.groups.first()
        assertEquals(listOf(currentContractId, futureContractId), group.contracts.map { it.contract.id })
        assertEquals(currentContractId, group.recommendationContractId)
        assertEquals(RecommendationAction.INCREASE, group.prepaymentRecommendation?.action)
        assertEquals(RecommendationAction.INCREASE, group.prepaymentRecommendationFor(currentContractId)?.action)
        assertNull(group.prepaymentRecommendationFor(futureContractId))
        assertNull(group.prepaymentRecommendationFor(expiredContractId))

        assertFalse(state.pastContractsExpanded)
        assertEquals(listOf(expiredContractId, inactiveContractId), state.pastContracts.map { it.contractWithPeriods.contract.id })
        assertTrue(state.pastContracts.all { it.prepaymentRecommendation == null })
        assertTrue(state.pastContracts.all { it.primaryMeter.meter.name == "Strom Hauptzähler" })

        vm.togglePastContractsExpanded()
        assertTrue(vm.uiState.value.pastContractsExpanded)
        vm.togglePastContractsExpanded()
        assertFalse(vm.uiState.value.pastContractsExpanded)

        collectJob.cancel()
    }

    @Test
    fun `ContractsViewModel keeps contracts ending today or without periods active and clears recommendation when only expired contracts exist`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()

        val endingTodayMeter = meterRepo.createMeterWithDefaultRegisters(
            name = "Strom Heute",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "E-TODAY",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )
        val noPeriodMeter = meterRepo.createMeterWithDefaultRegisters(
            name = "Wasser Neu",
            meterType = MeterType.WATER_COLD,
            meterNumber = "W-NEW",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 2L,
        )
        val expiredOnlyMeter = meterRepo.createMeterWithDefaultRegisters(
            name = "Gas Altvertrag",
            meterType = MeterType.GAS,
            meterNumber = "G-EXPIRED",
            installedOn = LocalDate.of(2025, 1, 1),
            createdAtEpochMillis = 3L,
        )

        val endingTodayId = contractRepo.saveContractWithPeriods(
            contract = Contract(
                supplyPointId = endingTodayMeter.meter.supplyPointId,
                providerName = "Stadtwerke",
                tariffName = "Bis Heute",
                isActive = true,
                createdAtEpochMillis = 10L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    contractId = 0L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = fixedTime.today(),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
            ),
        )
        val noPeriodId = contractRepo.upsertContract(
            Contract(
                supplyPointId = noPeriodMeter.meter.supplyPointId,
                providerName = "Wasserwerk",
                tariffName = "Entwurf",
                isActive = true,
                createdAtEpochMillis = 20L,
            ),
        )
        val expiredOnlyId = contractRepo.saveContractWithPeriods(
            contract = Contract(
                supplyPointId = expiredOnlyMeter.meter.supplyPointId,
                providerName = "AltGas",
                tariffName = "2025 Fix",
                isActive = true,
                createdAtEpochMillis = 30L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    contractId = 0L,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = LocalDate.of(2025, 12, 31),
                    workPriceCtPerKwh = BigDecimal("11.00"),
                    gasZFactor = BigDecimal("0.95"),
                    gasCalorificValueHs = BigDecimal("11.2"),
                ),
            ),
        )
        readingRepo.upsertReading(
            Reading(registerId = expiredOnlyMeter.registers.first().id, readingDate = LocalDate.of(2025, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("100")),
        )
        readingRepo.upsertReading(
            Reading(registerId = expiredOnlyMeter.registers.first().id, readingDate = LocalDate.of(2025, 12, 31), recordedAtEpochMillis = 2L, value = BigDecimal("1100")),
        )

        val vm = ContractsViewModel(meterRepo, readingRepo, contractRepo, FakeContractDocumentScanner(), fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        val state = vm.uiState.value
        val endingTodayGroup = state.groups.first { it.supplyPointId == endingTodayMeter.meter.supplyPointId }
        val noPeriodGroup = state.groups.first { it.supplyPointId == noPeriodMeter.meter.supplyPointId }
        val expiredOnlyGroup = state.groups.first { it.supplyPointId == expiredOnlyMeter.meter.supplyPointId }

        assertEquals(listOf(endingTodayId), endingTodayGroup.contracts.map { it.contract.id })
        assertEquals(listOf(noPeriodId), noPeriodGroup.contracts.map { it.contract.id })
        assertTrue(expiredOnlyGroup.contracts.isEmpty())
        assertNull(expiredOnlyGroup.prepaymentRecommendation)
        assertNull(expiredOnlyGroup.recommendationContractId)

        assertEquals(listOf(expiredOnlyId), state.pastContracts.map { it.contractWithPeriods.contract.id })
        assertNull(state.pastContracts.first().prepaymentRecommendation)

        collectJob.cancel()
    }

    @Test
    fun `TariffSimulator rounds prefilled consumption to max 1 decimal and classifies zero savings as neutral`() = runTest(testDispatcher) {
        assertEquals("6602,3", TariffSimulatorViewModel.formatConsumptionInput(BigDecimal("6602.284")))
        assertEquals("3650", TariffSimulatorViewModel.formatConsumptionInput(BigDecimal("3650.000")))
        assertEquals("123,5", TariffSimulatorViewModel.formatConsumptionInput(BigDecimal("123.45")))

        assertEquals(SimulatorSavingsTone.NEUTRAL, classifySimulatorSavingsTone(BigDecimal("0.00")))
        assertEquals(SimulatorSavingsTone.SAVINGS, classifySimulatorSavingsTone(BigDecimal("0.01")))
        assertEquals(SimulatorSavingsTone.EXTRA_COST, classifySimulatorSavingsTone(BigDecimal("-0.01")))

        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()
        val simPrefsRepo = FakeSimulatorPreferencesRepository()

        val elec = meterRepo.createMeterWithDefaultRegisters(
            name = "Strom",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "E-SIM",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )
        val regId = elec.registers.first().id
        // 151 days -> 2731 kWh -> annualized = 2731 * 365 / 151 = 6601.4238... -> rounds to "6601,4"
        readingRepo.upsertReading(
            Reading(registerId = regId, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
        )
        readingRepo.upsertReading(
            Reading(registerId = regId, readingDate = LocalDate.of(2026, 6, 1), recordedAtEpochMillis = 2L, value = BigDecimal("3731")),
        )
        val contractId = contractRepo.saveContractWithPeriods(
            contract = Contract(
                supplyPointId = elec.meter.supplyPointId,
                providerName = "EWR",
                tariffName = "Basisstrom",
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    contractId = 0L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("0.00"),
                    workPriceCtPerKwh = BigDecimal("35.05"),
                ),
            ),
        )

        val simVm = TariffSimulatorViewModel(
            savedStateHandle = SavedStateHandle(mapOf("contractId" to contractId)),
            meterRepository = meterRepo,
            readingRepository = readingRepo,
            contractRepository = contractRepo,
            simulatorPreferencesRepository = simPrefsRepo,
            timeProvider = fixedTime,
        )
        val collectJob = launch { simVm.uiState.collect {} }

        val state = simVm.uiState.value
        val prefilled = state.draft.consumptionTexts[RegisterRole.SINGLE_TARIFF]
        assertEquals("6601,4", prefilled)
        assertEquals(
            SimulatorSavingsTone.NEUTRAL,
            classifySimulatorSavingsTone(state.result!!.year1SavingsEur),
        )

        collectJob.cancel()
    }

    @Test
    fun `ContractsViewModel provides frictionless 1-step savings rate for Balcony Solar and restores auto fallback on delete`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()
        val docScanner = FakeContractDocumentScanner()

        val elec = meterRepo.createMeterWithDefaultRegisters(
            name = "Strom",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "E-1",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )
        contractRepo.saveContractWithPeriods(
            contract = Contract(
                supplyPointId = elec.meter.supplyPointId,
                providerName = "Stadtwerke",
                tariffName = "Ökostrom",
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    contractId = 0L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("12.00"),
                    monthlyPrepaymentEur = BigDecimal("85.00"),
                    workPriceCtPerKwh = BigDecimal("32.50"),
                ),
            ),
        )
        val bkw = meterRepo.createMeterWithDefaultRegisters(
            name = "Balkonkraftwerk",
            meterType = MeterType.BALCONY_SOLAR,
            meterNumber = "BKW-01",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 2L,
        )

        val vm = ContractsViewModel(meterRepo, readingRepo, contractRepo, docScanner, fixedTime)
        val collectJob = launch { vm.uiState.collect {} }

        val initialGroup = vm.uiState.value.groups.first { it.supplyPointId == bkw.meter.supplyPointId }
        assertTrue(initialGroup.contracts.isEmpty())
        assertNull(initialGroup.prepaymentRecommendation)
        assertEquals(BigDecimal("32.50"), initialGroup.autoFallbackElectricityRateCtPerKwh)

        // 1-step open skips ContractFormSheet and opens TariffPeriodFormSheet directly
        vm.openCreateContract(bkw.meter.supplyPointId)
        assertNull(vm.uiState.value.contractForm)
        val periodForm = vm.uiState.value.tariffPeriodForm
        assertNotNull(periodForm)
        assertEquals(MeterType.BALCONY_SOLAR, periodForm!!.meterType)

        vm.updateTariffPeriodForm { it.copy(workPriceCtPerKwhText = "22,50") }
        vm.saveTariffPeriod()
        assertNull(vm.uiState.value.tariffPeriodForm)

        val savedGroup = vm.uiState.value.groups.first { it.supplyPointId == bkw.meter.supplyPointId }
        assertEquals(1, savedGroup.contracts.size)
        val savedPeriod = savedGroup.contracts.first().tariffPeriods.single()
        assertEquals(BigDecimal("22.50"), savedPeriod.workPriceCtPerKwh)
        assertEquals(BigDecimal.ZERO, savedPeriod.basePriceEurPerMonth)
        assertEquals(BigDecimal.ZERO, savedPeriod.monthlyPrepaymentEur)
        assertEquals(BigDecimal.ZERO, savedPeriod.annualBonusEur)
        assertNull(savedGroup.prepaymentRecommendation)

        // Deleting the last BKW rate period cleanly removes the internal contract shell too
        vm.requestDeletePeriod(savedPeriod)
        vm.confirmDeletePeriod()
        val restoredGroup = vm.uiState.value.groups.first { it.supplyPointId == bkw.meter.supplyPointId }
        assertTrue(restoredGroup.contracts.isEmpty())

        collectJob.cancel()
    }

    @Test
    fun `MeterDetailViewModel computes Balcony Solar savings via electricity fallback without prepayment recommendation`() = runTest(testDispatcher) {
        val meterRepo = FakeMeterRepository()
        val readingRepo = FakeReadingRepository()
        val contractRepo = FakeContractRepository()
        val photoStore = FakeReadingPhotoStore()

        val elec = meterRepo.createMeterWithDefaultRegisters(
            name = "Strom",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "E-1",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 1L,
        )
        contractRepo.saveContractWithPeriods(
            contract = Contract(
                supplyPointId = elec.meter.supplyPointId,
                providerName = "Stadtwerke",
                tariffName = "Fix",
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    contractId = 0L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
            ),
        )
        val bkw = meterRepo.createMeterWithDefaultRegisters(
            name = "Balkonkraftwerk",
            meterType = MeterType.BALCONY_SOLAR,
            meterNumber = "BKW-01",
            installedOn = LocalDate.of(2026, 1, 1),
            createdAtEpochMillis = 2L,
        )
        val regId = bkw.registers.single().id
        readingRepo.upsertReading(
            Reading(
                registerId = regId,
                readingDate = LocalDate.of(2026, 5, 1),
                recordedAtEpochMillis = 1L,
                value = BigDecimal("100"),
            ),
        )
        readingRepo.upsertReading(
            Reading(
                registerId = regId,
                readingDate = LocalDate.of(2026, 6, 1),
                recordedAtEpochMillis = 2L,
                value = BigDecimal("250"),
            ),
        )

        val detailVm = MeterDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("meterId" to bkw.meter.id)),
            meterRepository = meterRepo,
            readingRepository = readingRepo,
            contractRepository = contractRepo,
            readingPhotoStore = photoStore,
            timeProvider = fixedTime,
        )
        val collectJob = launch { detailVm.uiState.collect {} }

        val state = detailVm.uiState.value
        assertNull(state.prepaymentRecommendation)
        val summary = state.balconySolarSummary
        assertNotNull(summary)
        assertEquals(SavingsRateSource.AUTO_ELECTRICITY_RATE, summary!!.rateSource)
        assertEquals(BigDecimal("150.000"), summary.periodGenerationKwh)
        assertEquals(BigDecimal("45.00"), summary.periodSavingsEur)

        collectJob.cancel()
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

private class FakeSimulatorPreferencesRepository : SimulatorPreferencesRepository {
    private val flow = MutableStateFlow("")
    var storedPostalCode: String? = null
        private set

    override fun observePostalCode(): Flow<String> = flow

    override suspend fun setPostalCode(postalCode: String) {
        storedPostalCode = postalCode.ifEmpty { null }
        flow.value = postalCode
    }
}

private class FakeContractDocumentScanner : ContractDocumentScanner {
    var nextOutcome: DocumentExtractionOutcome = DocumentExtractionOutcome.EmptyText
    var clearCacheCalls: Int = 0
        private set

    override suspend fun extractTextFromDocumentUri(uriString: String): DocumentExtractionOutcome =
        nextOutcome

    override suspend fun extractTextFromEphemeralCameraFile(filePath: String): DocumentExtractionOutcome =
        nextOutcome

    override fun clearEphemeralCameraCache() {
        clearCacheCalls++
    }
}
