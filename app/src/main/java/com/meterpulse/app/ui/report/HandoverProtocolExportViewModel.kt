package com.meterpulse.app.ui.report

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meterpulse.app.data.report.HandoverProtocolPdfExporter
import com.meterpulse.app.data.report.PdfExportResult
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.ocr.ReadingPhotoStore
import com.meterpulse.app.domain.report.BuildHandoverProtocolUseCase
import com.meterpulse.app.domain.report.HandoverProtocolData
import com.meterpulse.app.domain.report.HandoverProtocolRequest
import com.meterpulse.app.domain.report.HandoverReason
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HandoverMeterOption(
    val meterId: Long,
    val meterName: String,
    val meterType: MeterType,
    val isActive: Boolean,
)

data class HandoverProtocolSheetState(
    val isVisible: Boolean = false,
    val isExporting: Boolean = false,
    val reason: HandoverReason = HandoverReason.MOVE_OUT,
    val handoverDate: LocalDate = LocalDate.now(),
    val propertyAddress: String = "",
    val handoverFromName: String = "",
    val handoverToName: String = "",
    val notes: String = "",
    val visibleMeters: List<HandoverMeterOption> = emptyList(),
    val selectedMeterIds: Set<Long> = emptySet(),
    val hasArchivedMeters: Boolean = false,
    val showArchivedMeters: Boolean = false,
    val hasAvailableProofPhotos: Boolean = false,
    val includePhotos: Boolean = true,
    val suggestedFileName: String = "MeterPulse-Handover.pdf",
) {
    val canExport: Boolean
        get() = !isExporting && selectedMeterIds.isNotEmpty()
}

sealed interface HandoverProtocolExportEvent {
    data class LaunchSafCreatePdf(val suggestedFileName: String) : HandoverProtocolExportEvent
    data class LaunchSharePdf(val uri: Uri, val fileName: String) : HandoverProtocolExportEvent
    data class SavedSuccessfully(val fileName: String) : HandoverProtocolExportEvent
    data class ExportFailed(val reason: String?) : HandoverProtocolExportEvent
}

private data class HandoverRawInputs(
    val meters: List<MeterWithRegisters> = emptyList(),
    val readings: List<Reading> = emptyList(),
)

private data class HandoverSheetControls(
    val isVisible: Boolean = false,
    val isExporting: Boolean = false,
    val reason: HandoverReason = HandoverReason.MOVE_OUT,
    val handoverDate: LocalDate? = null,
    /** `null` = preselect all active meters. */
    val selectedMeterIds: Set<Long>? = null,
    /** `null` = auto-show archived meters when [reason] is [HandoverReason.METER_REPLACEMENT]. */
    val showArchivedOverride: Boolean? = null,
    val includePhotos: Boolean = true,
    val propertyAddress: String = "",
    val handoverFromName: String = "",
    val handoverToName: String = "",
    val notes: String = "",
)

@HiltViewModel
class HandoverProtocolExportViewModel @Inject constructor(
    meterRepository: MeterRepository,
    readingRepository: ReadingRepository,
    private val readingPhotoStore: ReadingPhotoStore,
    private val exportRepository: HandoverProtocolPdfExporter,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val controls = MutableStateFlow(HandoverSheetControls())
    private val latestInputs = MutableStateFlow(HandoverRawInputs())
    private var pendingProtocolForSaf: HandoverProtocolData? = null

    private val _events = MutableSharedFlow<HandoverProtocolExportEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<HandoverProtocolExportEvent> = _events.asSharedFlow()

    val uiState: StateFlow<HandoverProtocolSheetState> = combine(
        meterRepository.observeAllMetersWithRegisters(),
        readingRepository.observeAllReadings(),
        controls,
    ) { meters, readings, ctrl ->
        latestInputs.value = HandoverRawInputs(meters = meters, readings = readings)
        val today = timeProvider.today()
        val effectiveDate = ctrl.handoverDate ?: today

        val sortedAll = meters.sortedWith(
            compareBy<MeterWithRegisters>(
                { it.meter.meterType.primaryMedium.ordinal },
                { !it.meter.isActive },
                { it.meter.name.lowercase(Locale.ROOT) },
                { it.meter.id },
            ),
        )
        val activeOptions = sortedAll
            .filter { it.meter.isActive }
            .map { HandoverMeterOption(it.meter.id, it.meter.name, it.meter.meterType, isActive = true) }
        val archivedOptions = sortedAll
            .filter { !it.meter.isActive }
            .map { HandoverMeterOption(it.meter.id, it.meter.name, it.meter.meterType, isActive = false) }
        val hasArchivedMeters = archivedOptions.isNotEmpty()

        val effectiveShowArchived = if (!hasArchivedMeters) {
            false
        } else {
            ctrl.showArchivedOverride ?: (ctrl.reason == HandoverReason.METER_REPLACEMENT)
        }

        val visibleMeters = if (effectiveShowArchived) {
            sortedAll.map {
                HandoverMeterOption(it.meter.id, it.meter.name, it.meter.meterType, isActive = it.meter.isActive)
            }
        } else {
            activeOptions
        }
        val visibleIds = visibleMeters.map { it.meterId }.toSet()

        val effectiveSelectedIds = if (ctrl.selectedMeterIds == null) {
            activeOptions.map { it.meterId }.toSet()
        } else {
            ctrl.selectedMeterIds.filterTo(LinkedHashSet()) { it in visibleIds }
        }

        val candidatePhotoPaths = BuildHandoverProtocolUseCase.collectCandidatePhotoPaths(
            allMeters = meters,
            allReadings = readings,
            selectedMeterIds = effectiveSelectedIds,
            handoverDate = effectiveDate,
        )
        val hasRealProofPhoto = candidatePhotoPaths.any { path ->
            readingPhotoStore.committedPhotoExists(path)
        }

        HandoverProtocolSheetState(
            isVisible = ctrl.isVisible,
            isExporting = ctrl.isExporting,
            reason = ctrl.reason,
            handoverDate = effectiveDate,
            propertyAddress = ctrl.propertyAddress,
            handoverFromName = ctrl.handoverFromName,
            handoverToName = ctrl.handoverToName,
            notes = ctrl.notes,
            visibleMeters = visibleMeters,
            selectedMeterIds = effectiveSelectedIds,
            hasArchivedMeters = hasArchivedMeters,
            showArchivedMeters = effectiveShowArchived,
            hasAvailableProofPhotos = hasRealProofPhoto,
            includePhotos = ctrl.includePhotos,
            suggestedFileName = BuildHandoverProtocolUseCase.buildSuggestedFileName(effectiveDate),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HandoverProtocolSheetState(handoverDate = timeProvider.today()),
    )

    fun openSheet(initialReason: HandoverReason = HandoverReason.MOVE_OUT) {
        controls.value = HandoverSheetControls(
            isVisible = true,
            isExporting = false,
            reason = initialReason,
            handoverDate = timeProvider.today(),
            selectedMeterIds = null,
            showArchivedOverride = null,
            includePhotos = true,
        )
    }

    fun dismissSheet() {
        if (controls.value.isExporting) return
        controls.update { it.copy(isVisible = false) }
    }

    fun selectReason(reason: HandoverReason) {
        controls.update {
            it.copy(
                reason = reason,
                // Reset manual override on reason switch so METER_REPLACEMENT automatically reveals archived meters.
                showArchivedOverride = null,
            )
        }
    }

    fun selectHandoverDate(date: LocalDate) {
        controls.update { it.copy(handoverDate = date) }
    }

    fun updatePropertyAddress(value: String) {
        val capped = value.take(BuildHandoverProtocolUseCase.MAX_SINGLE_LINE_CHARS)
        controls.update { it.copy(propertyAddress = capped) }
    }

    fun updateHandoverFromName(value: String) {
        val capped = value.take(BuildHandoverProtocolUseCase.MAX_SINGLE_LINE_CHARS)
        controls.update { it.copy(handoverFromName = capped) }
    }

    fun updateHandoverToName(value: String) {
        val capped = value.take(BuildHandoverProtocolUseCase.MAX_SINGLE_LINE_CHARS)
        controls.update { it.copy(handoverToName = capped) }
    }

    fun updateNotes(value: String) {
        val capped = value.take(BuildHandoverProtocolUseCase.MAX_NOTES_CHARS)
        controls.update { it.copy(notes = capped) }
    }

    fun setShowArchivedMeters(show: Boolean) {
        controls.update { it.copy(showArchivedOverride = show) }
    }

    fun toggleMeterSelection(meterId: Long) {
        val currentSelected = uiState.value.selectedMeterIds
        val updated = if (meterId in currentSelected) {
            currentSelected - meterId
        } else {
            currentSelected + meterId
        }
        controls.update { it.copy(selectedMeterIds = updated) }
    }

    fun setIncludePhotos(enabled: Boolean) {
        controls.update { it.copy(includePhotos = enabled) }
    }

    fun requestSavePdfViaSaf() {
        val state = uiState.value
        if (!state.canExport) return
        val protocol = buildCurrentProtocol(state)
        pendingProtocolForSaf = protocol
        viewModelScope.launch {
            _events.emit(HandoverProtocolExportEvent.LaunchSafCreatePdf(protocol.suggestedFileName))
        }
    }

    fun onSafDestinationSelected(uri: Uri?) {
        val protocol = pendingProtocolForSaf
        pendingProtocolForSaf = null
        if (uri == null || protocol == null) return

        viewModelScope.launch {
            controls.update { it.copy(isExporting = true) }
            try {
                when (val result = exportRepository.exportToSafUri(uri, protocol)) {
                    is PdfExportResult.SavedToSaf -> {
                        controls.update { it.copy(isVisible = false, isExporting = false) }
                        _events.emit(HandoverProtocolExportEvent.SavedSuccessfully(result.fileName))
                    }

                    is PdfExportResult.Failure -> {
                        controls.update { it.copy(isExporting = false) }
                        _events.emit(HandoverProtocolExportEvent.ExportFailed(result.reason))
                    }

                    is PdfExportResult.ShareReady -> {
                        controls.update { it.copy(isExporting = false) }
                    }
                }
            } finally {
                controls.update { it.copy(isExporting = false) }
            }
        }
    }

    fun requestSharePdf() {
        val state = uiState.value
        if (!state.canExport) return
        val protocol = buildCurrentProtocol(state)

        viewModelScope.launch {
            controls.update { it.copy(isExporting = true) }
            try {
                when (val result = exportRepository.prepareShareablePdf(protocol)) {
                    is PdfExportResult.ShareReady -> {
                        controls.update { it.copy(isVisible = false, isExporting = false) }
                        _events.emit(
                            HandoverProtocolExportEvent.LaunchSharePdf(
                                uri = result.uri,
                                fileName = result.fileName,
                            ),
                        )
                    }

                    is PdfExportResult.Failure -> {
                        controls.update { it.copy(isExporting = false) }
                        _events.emit(HandoverProtocolExportEvent.ExportFailed(result.reason))
                    }

                    is PdfExportResult.SavedToSaf -> {
                        controls.update { it.copy(isExporting = false) }
                    }
                }
            } finally {
                controls.update { it.copy(isExporting = false) }
            }
        }
    }

    private fun buildCurrentProtocol(state: HandoverProtocolSheetState): HandoverProtocolData {
        val inputs = latestInputs.value
        return BuildHandoverProtocolUseCase.build(
            allMeters = inputs.meters,
            allReadings = inputs.readings,
            request = HandoverProtocolRequest(
                reason = state.reason,
                handoverDate = state.handoverDate,
                selectedMeterIds = state.selectedMeterIds,
                includePhotos = state.includePhotos && state.hasAvailableProofPhotos,
                propertyAddress = state.propertyAddress,
                handoverFromName = state.handoverFromName,
                handoverToName = state.handoverToName,
                notes = state.notes,
            ),
            generatedOn = timeProvider.today(),
        )
    }
}
