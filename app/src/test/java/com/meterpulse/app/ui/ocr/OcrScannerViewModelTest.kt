package com.meterpulse.app.ui.ocr

import androidx.lifecycle.SavedStateHandle
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterReplacement
import com.meterpulse.app.domain.model.MeterReplacementRequest
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.SupplyPoint
import com.meterpulse.app.domain.ocr.NormalizedRect
import com.meterpulse.app.domain.ocr.OcrPassKind
import com.meterpulse.app.domain.ocr.OcrPlausibilityStatus
import com.meterpulse.app.domain.ocr.OcrStabilityState
import com.meterpulse.app.domain.ocr.OcrTextElement
import com.meterpulse.app.domain.ocr.ReadingPhotoStore
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale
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
class OcrScannerViewModelTest {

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
    fun `prunes stale pending photos on init and supports sequential PV multi-register scanning`() = runTest(testDispatcher) {
        val pvMeter = MeterWithRegisters(
            meter = Meter(
                id = 10L,
                supplyPointId = 100L,
                name = "PV Zweirichtung",
                meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
                meterNumber = "1ISK-PV",
                rolloverDigits = 6,
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 101L, meterId = 10L, role = RegisterRole.GRID_IMPORT, sortOrder = 0),
                MeterRegister(id = 102L, meterId = 10L, role = RegisterRole.PV_FEED_IN, sortOrder = 1),
            ),
        )
        val meterRepo = StubMeterRepo(listOf(pvMeter))
        val readingRepo = StubReadingRepo(
            listOf(
                Reading(id = 1L, registerId = 101L, readingDate = LocalDate.of(2026, 11, 9), recordedAtEpochMillis = 1L, value = BigDecimal("4500")),
                Reading(id = 2L, registerId = 102L, readingDate = LocalDate.of(2026, 11, 9), recordedAtEpochMillis = 1L, value = BigDecimal("2100")),
            ),
        )
        val photoStore = RecordingPhotoStore()

        val vm = OcrScannerViewModel(
            savedStateHandle = SavedStateHandle(mapOf("meterId" to 10L, "initialRegisterId" to 101L)),
            meterRepository = meterRepo,
            readingRepository = readingRepo,
            readingPhotoStore = photoStore,
            timeProvider = fixedTime,
        )
        val collectJob = launch { vm.uiState.collect {} }

        // Refinement #2: Stale pending photo cleanup runs on init
        assertEquals(1, photoStore.pruneCalls)
        // Proof photo toggle defaults to ON and default scan mode is PHOTO (Snap & Scan)
        assertTrue(vm.uiState.value.attachProofPhoto)
        assertEquals(OcrScanMode.PHOTO, vm.uiState.value.scanMode)
        assertEquals(101L, vm.uiState.value.selectedRegisterId)

        // Switch into LIVE mode for continuous multi-register stabilization flow
        vm.setScanMode(OcrScanMode.LIVE)
        assertEquals(OcrScanMode.LIVE, vm.uiState.value.scanMode)

        // Push 3 consistent frames for 1.8.0 (GRID_IMPORT) -> locks and keeps proof photo
        vm.onOcrFrameText("1.8.0 004620,5 kWh", isManualTrigger = false, pendingPhotoPathFromFrame = "/cache/p1.jpg")
        vm.onOcrFrameText("1.8.0 004620,5 kWh", isManualTrigger = false, pendingPhotoPathFromFrame = "/cache/p2.jpg")
        vm.onOcrFrameText("1.8.0 004620,5 kWh", isManualTrigger = false, pendingPhotoPathFromFrame = "/cache/p3.jpg")

        assertEquals(OcrStabilityState.LOCKED, vm.uiState.value.stabilityState)
        assertEquals("/cache/p3.jpg", vm.uiState.value.stagedPhotoPath)
        // Earlier unlocked frames discarded cleanly
        assertTrue(photoStore.discardedPending.containsAll(listOf("/cache/p1.jpg", "/cache/p2.jpg")))

        // Switch to 2.8.0 (PV_FEED_IN) -> preserves 1.8.0 reading and resets stabilizer
        vm.selectRegister(102L)
        assertEquals(102L, vm.uiState.value.selectedRegisterId)
        assertEquals("4620,5", vm.uiState.value.registers.first { it.registerId == 101L }.capturedValueText)
        assertEquals(OcrStabilityState.SCANNING, vm.uiState.value.stabilityState)

        // Manual freeze on 2.8.0
        vm.onOcrFrameText("2.8.0 002250,0 kWh", isManualTrigger = true, pendingPhotoPathFromFrame = "/cache/p4.jpg")
        assertTrue(vm.uiState.value.isFrozen)
        assertEquals(2, vm.uiState.value.effectiveCapturedCount)

        // Build hand-off payload -> contains BOTH registers + latest pending photo
        val payload = vm.buildTransferResult()
        assertNotNull(payload)
        assertEquals(10L, payload!!.meterId)
        assertEquals("4620,5", payload.valuesByRegisterId[101L])
        assertEquals("2250", payload.valuesByRegisterId[102L])
        assertEquals("/cache/p4.jpg", payload.pendingPhotoPath)

        // Toggling attachProofPhoto OFF would have discarded, but here photo was handed off -> discardSessionPhoto is a no-op
        vm.discardSessionPhoto()
        assertFalse(photoStore.discardedPending.contains("/cache/p4.jpg"))

        collectJob.cancel()
    }

    @Test
    fun `toggling attachProofPhoto off discards staged photo immediately`() = runTest(testDispatcher) {
        val meter = MeterWithRegisters(
            meter = Meter(
                id = 5L,
                supplyPointId = 50L,
                name = "Gas",
                meterType = MeterType.GAS,
                meterNumber = "G-1",
                rolloverDigits = 5,
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(MeterRegister(id = 51L, meterId = 5L, role = RegisterRole.GAS_VOLUME, sortOrder = 0)),
        )
        val photoStore = RecordingPhotoStore()
        val vm = OcrScannerViewModel(
            savedStateHandle = SavedStateHandle(mapOf("meterId" to 5L)),
            meterRepository = StubMeterRepo(listOf(meter)),
            readingRepository = StubReadingRepo(emptyList()),
            readingPhotoStore = photoStore,
            timeProvider = fixedTime,
        )
        val collectJob = launch { vm.uiState.collect {} }

        vm.onOcrFrameText("01234,5 m3", isManualTrigger = true, pendingPhotoPathFromFrame = "/cache/gas.jpg")
        assertEquals("/cache/gas.jpg", vm.uiState.value.stagedPhotoPath)

        vm.toggleAttachProofPhoto(false)
        assertNull(vm.uiState.value.stagedPhotoPath)
        assertTrue(photoStore.discardedPending.contains("/cache/gas.jpg"))

        val payload = vm.buildTransferResult()
        assertNotNull(payload)
        assertNull(payload!!.pendingPhotoPath)

        collectJob.cancel()
    }

    @Test
    fun `defaults to 2x zoom, toggles debug diagnostics cleanly, and triggers Pass 2 when Pass 1 only sees dotless OBIS`() = runTest(testDispatcher) {
        val meter = MeterWithRegisters(
            meter = Meter(
                id = 7L,
                supplyPointId = 70L,
                name = "Iskra eHZ",
                meterType = MeterType.ELECTRICITY_SINGLE,
                meterNumber = "1ISK0074",
                rolloverDigits = 6,
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(MeterRegister(id = 71L, meterId = 7L, role = RegisterRole.SINGLE_TARIFF, sortOrder = 0)),
        )
        val vm = OcrScannerViewModel(
            savedStateHandle = SavedStateHandle(mapOf("meterId" to 7L)),
            meterRepository = StubMeterRepo(listOf(meter)),
            readingRepository = StubReadingRepo(emptyList()),
            readingPhotoStore = RecordingPhotoStore(),
            timeProvider = fixedTime,
        )
        val collectJob = launch { vm.uiState.collect {} }

        // Default zoom starts at 2x, debug overlay starts OFF.
        assertEquals(2f, vm.uiState.value.zoomRatio, 0.001f)
        assertFalse(vm.uiState.value.debugOverlayEnabled)
        assertNull(vm.uiState.value.debugSnapshot)

        // Capabilities 1x..4x preserve 2x default zoom and still allow changing freely to 1x..4x.
        vm.updateCameraCapabilities(hasFlashUnit = true, minZoomRatio = 1f, maxZoomRatio = 8f)
        assertEquals(2f, vm.uiState.value.zoomRatio, 0.001f)
        vm.setZoomRatio(1f)
        assertEquals(1f, vm.uiState.value.zoomRatio, 0.001f)
        vm.setZoomRatio(3.5f)
        assertEquals(3.5f, vm.uiState.value.zoomRatio, 0.001f)

        // Pass 1 sees only small left-edge "180" -> not plausible, triggers Pass 2 LCD boost.
        val pass1Eval = vm.evaluatePass(
            rawText = "180",
            elements = listOf(OcrTextElement("180", NormalizedRect(0.05f, 0.30f, 0.16f, 0.54f))),
            roiAspectRatio = 2.7f,
        )
        assertFalse(pass1Eval.hasCandidate)
        assertFalse(pass1Eval.isPlausibleMainCandidate)

        // Pass 2 LCD Boost detects split "00" + "74" + "12" -> plausible main candidate.
        val lcdElements = listOf(
            OcrTextElement("00", NormalizedRect(0.24f, 0.18f, 0.38f, 0.78f)),
            OcrTextElement("74", NormalizedRect(0.41f, 0.19f, 0.55f, 0.79f)),
            OcrTextElement("12", NormalizedRect(0.58f, 0.18f, 0.72f, 0.78f)),
        )
        val pass2Eval = vm.evaluatePass(
            rawText = "00 74 12",
            elements = lcdElements,
            roiAspectRatio = 2.7f,
        )
        assertTrue(pass2Eval.hasCandidate)
        assertTrue(pass2Eval.isPlausibleMainCandidate)

        // Enable debug toggle -> frame updates debugSnapshot; disabling clears it.
        vm.toggleDebugOverlay()
        assertTrue(vm.uiState.value.debugOverlayEnabled)
        vm.onOcrFrameText(
            rawText = "00 74 12\nkWh",
            isManualTrigger = false,
            elements = lcdElements,
            passKind = OcrPassKind.LCD_MILD,
        )
        val debug = vm.uiState.value.debugSnapshot
        assertNotNull(debug)
        assertEquals(OcrPassKind.LCD_MILD, debug!!.passKind)
        assertEquals("00 74 12 kWh", debug.rawText)

        // 7-segment decoder pass snapshot reports SEVEN_SEGMENT cleanly.
        vm.onOcrFrameText(
            rawText = "007412",
            isManualTrigger = false,
            elements = listOf(OcrTextElement("007412", NormalizedRect(0.18f, 0.24f, 0.78f, 0.80f))),
            passKind = OcrPassKind.SEVEN_SEGMENT,
        )
        assertEquals(OcrPassKind.SEVEN_SEGMENT, vm.uiState.value.debugSnapshot?.passKind)
        assertEquals("007412", vm.uiState.value.debugSnapshot?.rawText)

        vm.toggleDebugOverlay()
        assertFalse(vm.uiState.value.debugOverlayEnabled)
        assertNull(vm.uiState.value.debugSnapshot)

        collectJob.cancel()
    }

    @Test
    fun `defaults to PHOTO Snap & Scan mode, supports retake and gallery import without stale candidate leakage`() = runTest(testDispatcher) {
        val heatMeter = MeterWithRegisters(
            meter = Meter(
                id = 21L,
                supplyPointId = 210L,
                name = "Wärmezähler",
                meterType = MeterType.HEAT_KWH,
                meterNumber = "Q-HEAT-1",
                rolloverDigits = 5,
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(MeterRegister(id = 211L, meterId = 21L, role = RegisterRole.HEAT_ENERGY, sortOrder = 0)),
        )
        val photoStore = RecordingPhotoStore()
        val vm = OcrScannerViewModel(
            savedStateHandle = SavedStateHandle(mapOf("meterId" to 21L)),
            meterRepository = StubMeterRepo(listOf(heatMeter)),
            readingRepository = StubReadingRepo(
                listOf(
                    Reading(id = 1L, registerId = 211L, readingDate = LocalDate.of(2026, 11, 9), recordedAtEpochMillis = 1L, value = BigDecimal("12500")),
                ),
            ),
            readingPhotoStore = photoStore,
            timeProvider = fixedTime,
        )
        val collectJob = launch { vm.uiState.collect {} }

        assertEquals(OcrScanMode.PHOTO, vm.uiState.value.scanMode)
        assertFalse(vm.uiState.value.isFrozen)

        // Snap & Scan captures QUNDIS 12713 kWh -> freezes immediately and stages proof photo
        vm.onStillCaptureStarted()
        assertTrue(vm.uiState.value.isAnalyzingStill)
        vm.onOcrFrameText(
            rawText = "12713",
            isManualTrigger = true,
            pendingPhotoPathFromFrame = "/cache/snap1.jpg",
            passKind = OcrPassKind.SEVEN_SEGMENT,
        )
        assertFalse(vm.uiState.value.isAnalyzingStill)
        assertTrue(vm.uiState.value.isFrozen)
        assertFalse(vm.uiState.value.isFromGallery)
        assertEquals(0, BigDecimal("12713").compareTo(vm.uiState.value.selectedCandidate!!.value))
        assertEquals("/cache/snap1.jpg", vm.uiState.value.stagedPhotoPath)

        // Retake unfreezes and clears candidate cleanly
        vm.resumeLiveScanning()
        assertFalse(vm.uiState.value.isFrozen)
        assertNull(vm.uiState.value.selectedCandidate)

        // Gallery import with valid reading sets isFromGallery = true and stages proof photo
        vm.onOcrFrameText(
            rawText = "12713",
            isManualTrigger = true,
            pendingPhotoPathFromFrame = "/cache/gallery1.jpg",
            passKind = OcrPassKind.SEVEN_SEGMENT,
            isFromGallery = true,
        )
        assertTrue(vm.uiState.value.isFrozen)
        assertTrue(vm.uiState.value.isFromGallery)
        assertEquals("/cache/gallery1.jpg", vm.uiState.value.stagedPhotoPath)
        assertTrue(photoStore.discardedPending.contains("/cache/snap1.jpg"))

        // Gallery import of unreadable photo clears previous candidate (no stale leak)
        vm.onOcrFrameText(
            rawText = "",
            isManualTrigger = true,
            pendingPhotoPathFromFrame = "/cache/gallery2.jpg",
            isFromGallery = true,
        )
        assertTrue(vm.uiState.value.isFrozen)
        assertNull(vm.uiState.value.selectedCandidate)

        collectJob.cancel()
    }

    @Test
    fun `frozen preview inline edit prefills plain editable digits, updates plausibility live, and enables Apply after no-match`() = runTest(testDispatcher) {
        val iskraMeter = MeterWithRegisters(
            meter = Meter(
                id = 31L,
                supplyPointId = 310L,
                name = "Iskra Strom",
                meterType = MeterType.ELECTRICITY_SINGLE,
                meterNumber = "1ISK-7574",
                rolloverDigits = 6,
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(MeterRegister(id = 311L, meterId = 31L, role = RegisterRole.SINGLE_TARIFF, sortOrder = 0)),
        )
        val photoStore = RecordingPhotoStore()
        val vm = OcrScannerViewModel(
            savedStateHandle = SavedStateHandle(mapOf("meterId" to 31L)),
            meterRepository = StubMeterRepo(listOf(iskraMeter)),
            readingRepository = StubReadingRepo(
                listOf(
                    Reading(id = 1L, registerId = 311L, readingDate = LocalDate.of(2026, 11, 9), recordedAtEpochMillis = 1L, value = BigDecimal("7007")),
                ),
            ),
            readingPhotoStore = photoStore,
            timeProvider = fixedTime,
        )
        val collectJob = launch { vm.uiState.collect {} }

        // 1. Frozen photo initially misreads "1574" (WARNING / Check value against 7007)
        vm.onOcrFrameText(
            rawText = "1574 kWh",
            isManualTrigger = true,
            pendingPhotoPathFromFrame = "/cache/iskra_1574.jpg",
            passKind = OcrPassKind.RAW,
        )
        assertTrue(vm.uiState.value.isFrozen)
        assertEquals(OcrPlausibilityStatus.WARNING, vm.uiState.value.selectedCandidate?.plausibilityStatus)

        // 1-tap inline edit prefills raw "1574" without thousands separator or unit
        vm.startManualEdit(Locale.GERMANY)
        assertTrue(vm.uiState.value.isEditingManualValue)
        assertEquals("1574", vm.uiState.value.manualEditText)
        assertEquals(OcrPlausibilityStatus.WARNING, vm.uiState.value.manualEditStatus)

        // Fixing single flipped digit 1 -> 7 immediately turns status to PLAUSIBLE
        vm.updateManualEditText("7574")
        assertEquals(OcrPlausibilityStatus.PLAUSIBLE, vm.uiState.value.manualEditStatus)
        assertTrue(vm.uiState.value.canApply)

        // Transfer payload carries corrected value + staged proof photo
        val correctedPayload = vm.buildTransferResult()
        assertNotNull(correctedPayload)
        assertEquals("7574", correctedPayload!!.valuesByRegisterId[311L])
        assertEquals("/cache/iskra_1574.jpg", correctedPayload.pendingPhotoPath)

        // Retake resets manual edit state cleanly
        vm.resumeLiveScanning()
        assertFalse(vm.uiState.value.isEditingManualValue)
        assertEquals("", vm.uiState.value.manualEditText)

        // 2. Frozen photo with no match -> canApply starts false, typing value enables Apply + transfers proof photo
        vm.onOcrFrameText(
            rawText = "",
            isManualTrigger = true,
            pendingPhotoPathFromFrame = "/cache/iskra_nomatch.jpg",
            passKind = OcrPassKind.RAW,
        )
        assertTrue(vm.uiState.value.isFrozen)
        assertNull(vm.uiState.value.selectedCandidate)
        assertFalse(vm.uiState.value.canApply)

        vm.startManualEdit(Locale.US)
        assertTrue(vm.uiState.value.isEditingManualValue)
        assertEquals("", vm.uiState.value.manualEditText)
        assertFalse(vm.uiState.value.canApply)

        vm.updateManualEditText("7574.5")
        assertTrue(vm.uiState.value.canApply)
        assertEquals(OcrPlausibilityStatus.PLAUSIBLE, vm.uiState.value.manualEditStatus)

        val manualPayload = vm.buildTransferResult()
        assertNotNull(manualPayload)
        assertEquals("7574,5", manualPayload!!.valuesByRegisterId[311L])
        assertEquals("/cache/iskra_nomatch.jpg", manualPayload.pendingPhotoPath)

        // 3. Locale-aware decimal formatting on prefill (DE ',' vs EN '.') without thousands separators
        vm.onOcrFrameText(
            rawText = "7574,5 kWh",
            isManualTrigger = true,
            pendingPhotoPathFromFrame = "/cache/iskra_dec.jpg",
            passKind = OcrPassKind.RAW,
        )
        vm.startManualEdit(Locale.GERMANY)
        assertEquals("7574,5", vm.uiState.value.manualEditText)
        vm.startManualEdit(Locale.US)
        assertEquals("7574.5", vm.uiState.value.manualEditText)

        collectJob.cancel()
    }
}

private class RecordingPhotoStore : ReadingPhotoStore {
    val committed = mutableListOf<String>()
    val discardedPending = mutableListOf<String>()
    val deletedCommitted = mutableListOf<String>()
    var pruneCalls: Int = 0

    override suspend fun commitPendingPhoto(pendingPhotoPath: String): String {
        val target = pendingPhotoPath.replace("/cache/", "/files/reading_photos/")
        committed.add(target)
        return target
    }

    override suspend fun discardPendingPhoto(pendingPhotoPath: String) {
        discardedPending.add(pendingPhotoPath)
    }

    override suspend fun deleteCommittedPhoto(photoPath: String) {
        deletedCommitted.add(photoPath)
    }

    override suspend fun pruneStalePendingPhotos(maxAgeMillis: Long) {
        pruneCalls++
    }
}

private class StubMeterRepo(initial: List<MeterWithRegisters>) : MeterRepository {
    private val meters = MutableStateFlow(initial)
    override fun observeActiveMetersWithRegisters(): Flow<List<MeterWithRegisters>> = meters.map { l -> l.filter { it.meter.isActive } }
    override fun observeAllMetersWithRegisters(): Flow<List<MeterWithRegisters>> = meters
    override fun observeMetersForSupplyPoint(supplyPointId: Long): Flow<List<MeterWithRegisters>> = meters
    override fun observeReplacementsForSupplyPoint(supplyPointId: Long): Flow<List<MeterReplacement>> = MutableStateFlow(emptyList())
    override fun observeAllReplacements(): Flow<List<MeterReplacement>> = MutableStateFlow(emptyList())
    override suspend fun getSupplyPoint(supplyPointId: Long): SupplyPoint? = null
    override suspend fun getMeterWithRegisters(meterId: Long): MeterWithRegisters? = meters.value.firstOrNull { it.meter.id == meterId }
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

private class StubReadingRepo(initial: List<Reading>) : ReadingRepository {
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
    override suspend fun countReadingsWithPhotoPath(photoPath: String): Int =
        readings.value.count { it.photoPath == photoPath }
}
