package com.meterpulse.app.ui.report

import android.net.Uri
import com.meterpulse.app.data.report.HandoverProtocolPdfExporter
import com.meterpulse.app.data.report.PdfExportResult
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterReplacement
import com.meterpulse.app.domain.model.MeterReplacementRequest
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.SupplyPoint
import com.meterpulse.app.domain.ocr.ReadingPhotoStore
import com.meterpulse.app.domain.report.HandoverProtocolData
import com.meterpulse.app.domain.report.HandoverReason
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
class HandoverProtocolExportViewModelTest {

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

    private fun activeMeter(id: Long = 1L, name: String = "Hausstrom") = MeterWithRegisters(
        meter = Meter(
            id = id,
            supplyPointId = 10L,
            name = name,
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "EL-01",
            isActive = true,
            createdAtEpochMillis = 1L,
        ),
        registers = listOf(
            MeterRegister(id = id * 100 + 1, meterId = id, role = RegisterRole.SINGLE_TARIFF, sortOrder = 0),
        ),
    )

    private fun archivedMeter(id: Long = 2L, name: String = "Alt-Zähler") = MeterWithRegisters(
        meter = Meter(
            id = id,
            supplyPointId = 10L,
            name = name,
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "EL-OLD",
            isActive = false,
            removedOn = LocalDate.of(2026, 5, 1),
            createdAtEpochMillis = 1L,
        ),
        registers = listOf(
            MeterRegister(id = id * 100 + 1, meterId = id, role = RegisterRole.SINGLE_TARIFF, sortOrder = 0),
        ),
    )

    @Test
    fun `METER_REPLACEMENT automatically reveals archived meters while MOVE_OUT keeps them hidden by default`() =
        runTest(testDispatcher) {
            val vm = HandoverProtocolExportViewModel(
                meterRepository = HandoverFakeMeterRepo(listOf(activeMeter(1L), archivedMeter(2L))),
                readingRepository = HandoverFakeReadingRepo(emptyList()),
                readingPhotoStore = FakePhotoStore(emptySet()),
                exportRepository = RecordingHandoverExporter(),
                timeProvider = fixedTime,
            )
            val job = launch { vm.uiState.collect {} }

            vm.openSheet()
            val initial = vm.uiState.value
            assertTrue(initial.isVisible)
            assertEquals(HandoverReason.MOVE_OUT, initial.reason)
            assertTrue(initial.hasArchivedMeters)
            assertFalse(initial.showArchivedMeters)
            assertEquals(listOf(1L), initial.visibleMeters.map { it.meterId })
            assertEquals(setOf(1L), initial.selectedMeterIds)
            assertEquals("MeterPulse-Handover-2026-06-15.pdf", initial.suggestedFileName)

            // Switching to METER_REPLACEMENT automatically enables archived meters
            vm.selectReason(HandoverReason.METER_REPLACEMENT)
            val replacement = vm.uiState.value
            assertTrue(replacement.showArchivedMeters)
            assertEquals(listOf(1L, 2L), replacement.visibleMeters.map { it.meterId })

            // Manual toggle hides them again
            vm.setShowArchivedMeters(false)
            assertFalse(vm.uiState.value.showArchivedMeters)
            assertEquals(listOf(1L), vm.uiState.value.visibleMeters.map { it.meterId })

            job.cancel()
        }

    @Test
    fun `proof photo toggle is only visible when a selected meter has an existing committed photo`() =
        runTest(testDispatcher) {
            val existingPhoto = "reading_ok.jpg"
            val missingPhoto = "reading_missing.jpg"
            val meters = listOf(activeMeter(1L, "Strom"), activeMeter(2L, "Gas"))
            val readings = listOf(
                Reading(1L, 101L, LocalDate.of(2026, 6, 10), 10L, BigDecimal("1000"), photoPath = existingPhoto),
                Reading(2L, 201L, LocalDate.of(2026, 6, 10), 10L, BigDecimal("500"), photoPath = missingPhoto),
            )
            val vm = HandoverProtocolExportViewModel(
                meterRepository = HandoverFakeMeterRepo(meters),
                readingRepository = HandoverFakeReadingRepo(readings),
                readingPhotoStore = FakePhotoStore(setOf(existingPhoto)),
                exportRepository = RecordingHandoverExporter(),
                timeProvider = fixedTime,
            )
            val job = launch { vm.uiState.collect {} }

            vm.openSheet()
            assertTrue(vm.uiState.value.hasAvailableProofPhotos)
            assertTrue(vm.uiState.value.includePhotos)

            // Deselect the meter with the existing photo -> only meter 2 (missing file) remains -> toggle hidden
            vm.toggleMeterSelection(1L)
            assertFalse(vm.uiState.value.hasAvailableProofPhotos)

            // Re-select meter 1 -> toggle reappears
            vm.toggleMeterSelection(1L)
            assertTrue(vm.uiState.value.hasAvailableProofPhotos)

            job.cancel()
        }

    @Test
    fun `disables export and blocks SAF and Share actions when 0 meters are selected`() =
        runTest(testDispatcher) {
            val exporter = RecordingHandoverExporter()
            val vm = HandoverProtocolExportViewModel(
                meterRepository = HandoverFakeMeterRepo(listOf(activeMeter(1L))),
                readingRepository = HandoverFakeReadingRepo(emptyList()),
                readingPhotoStore = FakePhotoStore(emptySet()),
                exportRepository = exporter,
                timeProvider = fixedTime,
            )
            val collectedEvents = mutableListOf<HandoverProtocolExportEvent>()
            val stateJob = launch { vm.uiState.collect {} }
            val eventJob = launch { vm.events.collect { collectedEvents.add(it) } }

            vm.openSheet()
            assertTrue(vm.uiState.value.canExport)

            // Deselect the only meter -> 0 selected -> export disabled
            vm.toggleMeterSelection(1L)
            assertTrue(vm.uiState.value.selectedMeterIds.isEmpty())
            assertFalse(vm.uiState.value.canExport)

            vm.requestSavePdfViaSaf()
            vm.requestSharePdf()
            assertTrue(collectedEvents.isEmpty())
            assertEquals(0, exporter.shareCalls)

            // Re-select -> export enabled and SAF launch event emitted
            vm.toggleMeterSelection(1L)
            assertTrue(vm.uiState.value.canExport)
            vm.requestSavePdfViaSaf()
            assertEquals(1, collectedEvents.size)
            assertEquals(
                HandoverProtocolExportEvent.LaunchSafCreatePdf("MeterPulse-Handover-2026-06-15.pdf"),
                collectedEvents.single(),
            )

            stateJob.cancel()
            eventJob.cancel()
        }
}

private class FakePhotoStore(private val existing: Set<String>) : ReadingPhotoStore {
    override suspend fun commitPendingPhoto(pendingPhotoPath: String): String? = null
    override suspend fun discardPendingPhoto(pendingPhotoPath: String) {}
    override suspend fun deleteCommittedPhoto(photoPath: String) {}
    override suspend fun pruneStalePendingPhotos(maxAgeMillis: Long) {}
    override suspend fun committedPhotoExists(photoPath: String): Boolean = photoPath in existing
}

private class RecordingHandoverExporter : HandoverProtocolPdfExporter {
    var shareCalls: Int = 0
    var lastProtocol: HandoverProtocolData? = null

    override suspend fun exportToSafUri(destinationUri: Uri, protocol: HandoverProtocolData): PdfExportResult {
        lastProtocol = protocol
        return PdfExportResult.SavedToSaf(protocol.suggestedFileName)
    }

    override suspend fun prepareShareablePdf(protocol: HandoverProtocolData): PdfExportResult {
        shareCalls++
        lastProtocol = protocol
        return PdfExportResult.Failure("Not needed in unit test")
    }
}

private class HandoverFakeMeterRepo(initial: List<MeterWithRegisters>) : MeterRepository {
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

private class HandoverFakeReadingRepo(initial: List<Reading>) : ReadingRepository {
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
