package com.meterpulse.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meterpulse.app.domain.math.ConsumptionInterpolator
import com.meterpulse.app.domain.math.ConsumptionOutlierDetector
import com.meterpulse.app.domain.math.OutlierAssessment
import com.meterpulse.app.domain.math.PlausibilityReport
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.math.ReadingPlausibilityChecker
import com.meterpulse.app.domain.math.RegisterReadingSegment
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.ocr.ReadingPhotoStore
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.domain.usecase.AggregatedPrepaymentSummary
import com.meterpulse.app.domain.usecase.ArchivedMeterSummary
import com.meterpulse.app.domain.usecase.BuildDashboardSnapshotUseCase
import com.meterpulse.app.domain.usecase.DashboardSnapshot
import com.meterpulse.app.domain.usecase.MeterRoundQueue
import com.meterpulse.app.domain.usecase.MeterRoundSession
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.ocr.OcrScanTransferResult
import dagger.hilt.android.lifecycle.HiltViewModel
import java.math.BigDecimal
import java.time.LocalDate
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

data class RegisterReadingInputState(
    val registerId: Long,
    val role: RegisterRole,
    val obisCode: String?,
    val unit: MeasurementUnit,
    val rolloverDigits: Int?,
    val latestValue: BigDecimal?,
    val latestDate: LocalDate?,
    val valueText: String = "",
    val isRollover: Boolean = false,
    val isOcrPrefilled: Boolean = false,
    val parseError: String? = null,
    val plausibilityReport: PlausibilityReport? = null,
) {
    val parsedValue: BigDecimal?
        get() = if (valueText.isBlank()) null else GermanNumberFormat.parseDecimal(valueText)
}

data class QuickReadingSheetState(
    val selectedMeterId: Long,
    val readingDate: LocalDate,
    val registerInputs: List<RegisterReadingInputState>,
    val note: String = "",
    val reportedToProvider: Boolean = false,
    val pendingPhotoPath: String? = null,
    val isSaving: Boolean = false,
    val formError: String? = null,
    val pendingOutliers: List<OutlierAssessment> = emptyList(),
) {
    val hasAtLeastOneValue: Boolean
        get() = registerInputs.any { it.valueText.isNotBlank() && it.parseError == null && it.parsedValue != null }

    val hasAnyParseError: Boolean
        get() = registerInputs.any { it.valueText.isNotBlank() && it.parseError != null }

    val hasBlockingPlausibilityError: Boolean
        get() = registerInputs.any { it.valueText.isNotBlank() && it.plausibilityReport?.hasErrors == true }

    val canSave: Boolean
        get() = !isSaving && hasAtLeastOneValue && !hasAnyParseError && !hasBlockingPlausibilityError
}

data class MeterFormSheetState(
    val editingMeterId: Long? = null,
    val name: String = "",
    val meterType: MeterType = MeterType.ELECTRICITY_SINGLE,
    val meterNumber: String = "",
    val location: String = "",
    val rolloverDigitsText: String = "",
    val installedOn: LocalDate,
    val initialReadingTexts: Map<RegisterRole, String> = emptyMap(),
    val nameError: String? = null,
    val meterNumberError: String? = null,
    val rolloverError: String? = null,
    val installedOnError: String? = null,
    val initialReadingErrors: Map<RegisterRole, String> = emptyMap(),
    val isSaving: Boolean = false,
) {
    val isEditMode: Boolean
        get() = editingMeterId != null
}

data class MeterRoundState(
    val session: MeterRoundSession,
    val currentDraft: QuickReadingSheetState? = null,
    val isCurrentAlreadyReadToday: Boolean = false,
) {
    val currentMeterId: Long?
        get() = session.currentEntry?.meterId

    val isCompleted: Boolean
        get() = session.isCompleted

    val isLastStep: Boolean
        get() = session.totalCount > 0 && session.currentIndex == session.totalCount - 1
}

data class DashboardUiState(
    val isLoading: Boolean = true,
    val snapshot: DashboardSnapshot = DashboardSnapshot(
        activeMeters = emptyList(),
        archivedMeterCount = 0,
        ampelSummary = AggregatedPrepaymentSummary(
            status = PrepaymentTrafficLight.NO_CONTRACT_DATA,
            projectedBalanceEur = null,
            projectedNetCostEur = null,
            projectedPrepaymentTotalEur = null,
            projectedContractCount = 0,
            activeContractCount = 0,
            contractItems = emptyList(),
        ),
        asOfDate = LocalDate.now(),
    ),
    val ampelExpanded: Boolean = false,
    val archivedExpanded: Boolean = false,
    val quickReadingSheet: QuickReadingSheetState? = null,
    val meterRound: MeterRoundState? = null,
    val meterFormSheet: MeterFormSheetState? = null,
    val pendingDeleteArchivedMeter: ArchivedMeterSummary? = null,
)

sealed interface DashboardEvent {
    data class ShowSnackbar(val message: String) : DashboardEvent
}

private data class RawDashboardData(
    val allMeters: List<MeterWithRegisters> = emptyList(),
    val allReadings: List<Reading> = emptyList(),
    val allContracts: List<ContractWithPeriods> = emptyList(),
    val loaded: Boolean = false,
)

private data class DashboardOverlayState(
    val ampelExpanded: Boolean = false,
    val archivedExpanded: Boolean = false,
    val quickReadingSheet: QuickReadingSheetState? = null,
    val meterRound: MeterRoundState? = null,
    val meterFormSheet: MeterFormSheetState? = null,
    val pendingDeleteArchivedMeter: ArchivedMeterSummary? = null,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val meterRepository: MeterRepository,
    private val readingRepository: ReadingRepository,
    private val contractRepository: ContractRepository,
    private val readingPhotoStore: ReadingPhotoStore,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val overlayState = MutableStateFlow(DashboardOverlayState())
    private val latestRawData = MutableStateFlow(RawDashboardData())

    private val _events = MutableSharedFlow<DashboardEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<DashboardEvent> = _events.asSharedFlow()

    private val rawDataFlow = combine(
        meterRepository.observeAllMetersWithRegisters(),
        readingRepository.observeAllReadings(),
        contractRepository.observeAllContractsWithPeriods(),
    ) { meters, readings, contracts ->
        val raw = RawDashboardData(
            allMeters = meters,
            allReadings = readings,
            allContracts = contracts,
            loaded = true,
        )
        latestRawData.value = raw
        raw
    }

    val uiState: StateFlow<DashboardUiState> = combine(
        rawDataFlow,
        overlayState,
    ) { raw, overlay ->
        val snapshot = BuildDashboardSnapshotUseCase.build(
            allMeters = raw.allMeters,
            allReadings = raw.allReadings,
            allContracts = raw.allContracts,
            asOfDate = timeProvider.today(),
        )
        DashboardUiState(
            isLoading = !raw.loaded,
            snapshot = snapshot,
            ampelExpanded = overlay.ampelExpanded,
            archivedExpanded = overlay.archivedExpanded,
            quickReadingSheet = overlay.quickReadingSheet,
            meterRound = overlay.meterRound,
            meterFormSheet = overlay.meterFormSheet,
            pendingDeleteArchivedMeter = overlay.pendingDeleteArchivedMeter,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState(
            snapshot = DashboardSnapshot(
                activeMeters = emptyList(),
                archivedMeterCount = 0,
                ampelSummary = AggregatedPrepaymentSummary(
                    status = PrepaymentTrafficLight.NO_CONTRACT_DATA,
                    projectedBalanceEur = null,
                    projectedNetCostEur = null,
                    projectedPrepaymentTotalEur = null,
                    projectedContractCount = 0,
                    activeContractCount = 0,
                    contractItems = emptyList(),
                ),
                asOfDate = timeProvider.today(),
            ),
        ),
    )

    fun toggleAmpelExpanded() {
        overlayState.update { it.copy(ampelExpanded = !it.ampelExpanded) }
    }

    fun toggleArchivedExpanded() {
        overlayState.update { it.copy(archivedExpanded = !it.archivedExpanded) }
    }

    fun requestDeleteArchivedMeter(summary: ArchivedMeterSummary) {
        if (summary.meterWithRegisters.meter.isActive) return
        overlayState.update { it.copy(pendingDeleteArchivedMeter = summary) }
    }

    fun dismissDeleteArchivedMeter() {
        overlayState.update { it.copy(pendingDeleteArchivedMeter = null) }
    }

    fun confirmDeleteArchivedMeter() {
        val target = overlayState.value.pendingDeleteArchivedMeter ?: return
        overlayState.update { it.copy(pendingDeleteArchivedMeter = null) }
        val meter = target.meterWithRegisters.meter
        viewModelScope.launch {
            runCatching {
                meterRepository.deleteArchivedMeter(meter.id)
            }.onSuccess { candidatePhotoPaths ->
                // Clean up orphaned proof photos strictly AFTER the Room transaction has committed.
                candidatePhotoPaths.forEach { photoPath ->
                    runCatching {
                        if (readingRepository.countReadingsWithPhotoPath(photoPath) == 0) {
                            readingPhotoStore.deleteCommittedPhoto(photoPath)
                        }
                    }
                }
                _events.emit(DashboardEvent.ShowSnackbar("Archivierter Zähler „${meter.name}“ endgültig gelöscht."))
            }.onFailure { error ->
                _events.emit(DashboardEvent.ShowSnackbar(error.message ?: "Zähler konnte nicht gelöscht werden."))
            }
        }
    }

    fun openQuickReadingSheet(preselectedMeterId: Long? = null) {
        val raw = latestRawData.value
        val activeMeters = raw.allMeters
            .filter { it.meter.isActive }
            .sortedWith(compareBy({ it.meter.meterType.primaryMedium.ordinal }, { it.meter.name.lowercase() }, { it.meter.id }))

        if (activeMeters.isEmpty()) {
            openCreateMeterSheet()
            return
        }

        val targetMeter = preselectedMeterId?.let { id -> activeMeters.firstOrNull { it.meter.id == id } }
            ?: activeMeters.first()

        val date = timeProvider.today()
        overlayState.update {
            it.copy(
                quickReadingSheet = buildQuickReadingSheetState(
                    meterWithRegisters = targetMeter,
                    allReadings = raw.allReadings,
                    readingDate = date,
                ),
            )
        }
    }

    fun dismissQuickReadingSheet() {
        val pendingPhoto = overlayState.value.quickReadingSheet?.pendingPhotoPath
        overlayState.update { it.copy(quickReadingSheet = null) }
        if (pendingPhoto != null) {
            viewModelScope.launch { readingPhotoStore.discardPendingPhoto(pendingPhoto) }
        }
    }

    fun selectQuickReadingMeter(meterId: Long) {
        val raw = latestRawData.value
        val targetMeter = raw.allMeters.firstOrNull { it.meter.id == meterId && it.meter.isActive } ?: return
        val current = overlayState.value.quickReadingSheet ?: return
        val stalePhoto = if (current.selectedMeterId != meterId) current.pendingPhotoPath else null
        overlayState.update {
            it.copy(
                quickReadingSheet = buildQuickReadingSheetState(
                    meterWithRegisters = targetMeter,
                    allReadings = raw.allReadings,
                    readingDate = current.readingDate,
                    note = current.note,
                    reportedToProvider = current.reportedToProvider,
                ),
            )
        }
        if (stalePhoto != null) {
            viewModelScope.launch { readingPhotoStore.discardPendingPhoto(stalePhoto) }
        }
    }

    /**
     * Applies verified-pending OCR values and optional proof photo from `OcrScannerScreen`
     * onto the active Quick-Reading draft without discarding previously typed fields.
     * Never writes directly to Room — user MUST review and tap Save.
     */
    fun applyOcrScanResult(result: OcrScanTransferResult) {
        val raw = latestRawData.value
        val targetMeter = raw.allMeters.firstOrNull { it.meter.id == result.meterId && it.meter.isActive }
            ?: return

        var photoToDiscard: String? = null
        overlayState.update { overlay ->
            val activeRound = overlay.meterRound
            val matchesActiveRoundStep = activeRound != null &&
                !activeRound.isCompleted &&
                activeRound.currentMeterId == result.meterId

            // OCR scans launched from MeterRound MUST NEVER fall through and open QuickReadingBottomSheet
            if (result.forMeterRound) {
                if (!matchesActiveRoundStep) {
                    photoToDiscard = result.pendingPhotoPath
                    return@update overlay
                }
                val baseDraft = activeRound.currentDraft ?: buildQuickReadingSheetState(
                    meterWithRegisters = targetMeter,
                    allReadings = raw.allReadings,
                    readingDate = timeProvider.today(),
                )
                val (updatedDraft, stalePhoto) = applyOcrToDraft(baseDraft, result, raw.allReadings)
                photoToDiscard = stalePhoto
                return@update overlay.copy(
                    meterRound = activeRound.copy(currentDraft = updatedDraft),
                )
            }

            if (matchesActiveRoundStep) {
                val baseDraft = activeRound.currentDraft ?: buildQuickReadingSheetState(
                    meterWithRegisters = targetMeter,
                    allReadings = raw.allReadings,
                    readingDate = timeProvider.today(),
                )
                val (updatedDraft, stalePhoto) = applyOcrToDraft(baseDraft, result, raw.allReadings)
                photoToDiscard = stalePhoto
                return@update overlay.copy(
                    meterRound = activeRound.copy(currentDraft = updatedDraft),
                )
            }

            val baseSheet = overlay.quickReadingSheet?.takeIf { it.selectedMeterId == result.meterId }
                ?: buildQuickReadingSheetState(
                    meterWithRegisters = targetMeter,
                    allReadings = raw.allReadings,
                    readingDate = timeProvider.today(),
                )
            val (updatedSheet, stalePhoto) = applyOcrToDraft(baseSheet, result, raw.allReadings)
            photoToDiscard = stalePhoto

            overlay.copy(quickReadingSheet = updatedSheet)
        }

        photoToDiscard?.let { stale ->
            viewModelScope.launch { readingPhotoStore.discardPendingPhoto(stale) }
        }
    }

    private fun applyOcrToDraft(
        baseDraft: QuickReadingSheetState,
        result: OcrScanTransferResult,
        allReadings: List<Reading>,
    ): Pair<QuickReadingSheetState, String?> {
        val updatedInputs = baseDraft.registerInputs.map { input ->
            val scannedText = result.valuesByRegisterId[input.registerId]
            if (scannedText != null) {
                evaluateRegisterInput(
                    input = input.copy(
                        valueText = scannedText,
                        isOcrPrefilled = true,
                    ),
                    readingDate = baseDraft.readingDate,
                    allReadings = allReadings,
                )
            } else {
                input
            }
        }
        val nextPhotoPath = result.pendingPhotoPath ?: baseDraft.pendingPhotoPath
        val stalePhoto = if (
            result.pendingPhotoPath != null &&
            baseDraft.pendingPhotoPath != null &&
            baseDraft.pendingPhotoPath != result.pendingPhotoPath
        ) {
            baseDraft.pendingPhotoPath
        } else {
            null
        }
        return baseDraft.copy(
            registerInputs = updatedInputs,
            pendingPhotoPath = nextPhotoPath,
            formError = null,
        ) to stalePhoto
    }

    fun removeQuickReadingPhoto() {
        val pendingPhoto = overlayState.value.quickReadingSheet?.pendingPhotoPath ?: return
        overlayState.update { overlay ->
            val current = overlay.quickReadingSheet ?: return@update overlay
            overlay.copy(quickReadingSheet = current.copy(pendingPhotoPath = null))
        }
        viewModelScope.launch { readingPhotoStore.discardPendingPhoto(pendingPhoto) }
    }

    fun updateQuickReadingDate(date: LocalDate) {
        val raw = latestRawData.value
        overlayState.update { overlay ->
            val current = overlay.quickReadingSheet ?: return@update overlay
            val updatedInputs = current.registerInputs.map { input ->
                evaluateRegisterInput(input = input, readingDate = date, allReadings = raw.allReadings)
            }
            overlay.copy(
                quickReadingSheet = current.copy(
                    readingDate = date,
                    registerInputs = updatedInputs,
                    formError = null,
                ),
            )
        }
    }

    fun updateQuickReadingValue(registerId: Long, rawValue: String) {
        val raw = latestRawData.value
        overlayState.update { overlay ->
            val current = overlay.quickReadingSheet ?: return@update overlay
            val updatedInputs = current.registerInputs.map { input ->
                if (input.registerId == registerId) {
                    evaluateRegisterInput(
                        input = input.copy(
                            valueText = rawValue,
                            isOcrPrefilled = false,
                        ),
                        readingDate = current.readingDate,
                        allReadings = raw.allReadings,
                    )
                } else {
                    input
                }
            }
            overlay.copy(
                quickReadingSheet = current.copy(
                    registerInputs = updatedInputs,
                    formError = null,
                ),
            )
        }
    }

    fun toggleQuickReadingRollover(registerId: Long, isRollover: Boolean) {
        val raw = latestRawData.value
        overlayState.update { overlay ->
            val current = overlay.quickReadingSheet ?: return@update overlay
            val updatedInputs = current.registerInputs.map { input ->
                if (input.registerId == registerId) {
                    evaluateRegisterInput(
                        input = input.copy(isRollover = isRollover),
                        readingDate = current.readingDate,
                        allReadings = raw.allReadings,
                    )
                } else {
                    input
                }
            }
            overlay.copy(
                quickReadingSheet = current.copy(
                    registerInputs = updatedInputs,
                    formError = null,
                ),
            )
        }
    }

    fun updateQuickReadingNote(note: String) {
        overlayState.update { overlay ->
            val current = overlay.quickReadingSheet ?: return@update overlay
            overlay.copy(quickReadingSheet = current.copy(note = note))
        }
    }

    fun updateQuickReadingReported(reported: Boolean) {
        overlayState.update { overlay ->
            val current = overlay.quickReadingSheet ?: return@update overlay
            overlay.copy(quickReadingSheet = current.copy(reportedToProvider = reported))
        }
    }

    fun dismissQuickReadingOutlierDialog() {
        overlayState.update { overlay ->
            val current = overlay.quickReadingSheet ?: return@update overlay
            overlay.copy(quickReadingSheet = current.copy(pendingOutliers = emptyList()))
        }
    }

    fun confirmQuickReadingSaveDespiteOutlier() {
        saveQuickReading(ignoreOutlierWarning = true)
    }

    fun saveQuickReading(ignoreOutlierWarning: Boolean = false) {
        val current = overlayState.value.quickReadingSheet ?: return
        if (!current.canSave) {
            overlayState.update { overlay ->
                overlay.copy(
                    quickReadingSheet = current.copy(
                        formError = "Bitte mindestens einen gültigen Zählerstand eingeben.",
                    ),
                )
            }
            return
        }

        val filledInputs = current.registerInputs.filter { it.valueText.isNotBlank() }
        if (filledInputs.isEmpty()) return

        if (!ignoreOutlierWarning) {
            val raw = latestRawData.value
            val selectedMeter = raw.allMeters.firstOrNull { it.meter.id == current.selectedMeterId }
            val supplyPointMeters = selectedMeter?.let { target ->
                raw.allMeters.filter { it.meter.supplyPointId == target.meter.supplyPointId }
            }.orEmpty()
            val readingsByRegister = raw.allReadings.groupBy { it.registerId }

            val detectedOutliers = filledInputs.mapNotNull { input ->
                val parsed = input.parsedValue ?: return@mapNotNull null
                val roleSegments = supplyPointMeters.flatMap { mwr ->
                    mwr.registers
                        .filter { it.role == input.role }
                        .map { reg ->
                            RegisterReadingSegment(
                                registerId = reg.id,
                                role = reg.role,
                                unit = reg.unit,
                                rolloverDigits = reg.effectiveRolloverDigits(mwr.meter.rolloverDigits),
                                readings = readingsByRegister[reg.id].orEmpty(),
                            )
                        }
                }
                val supplyTimeline = if (roleSegments.isNotEmpty()) {
                    ConsumptionInterpolator.buildTimeline(roleSegments, input.unit)
                } else {
                    null
                }
                ConsumptionOutlierDetector.evaluateCandidate(
                    candidateDate = current.readingDate,
                    candidateValue = parsed,
                    isRolloverMarked = input.isRollover,
                    existingRegisterReadings = readingsByRegister[input.registerId].orEmpty(),
                    registerRole = input.role,
                    rolloverDigits = input.rolloverDigits,
                    priorSupplyPointTimeline = supplyTimeline,
                )
            }

            if (detectedOutliers.isNotEmpty()) {
                overlayState.update { overlay ->
                    overlay.copy(
                        quickReadingSheet = current.copy(pendingOutliers = detectedOutliers),
                    )
                }
                return
            }
        }

        overlayState.update { overlay ->
            overlay.copy(
                quickReadingSheet = current.copy(
                    isSaving = true,
                    formError = null,
                    pendingOutliers = emptyList(),
                ),
            )
        }

        val now = timeProvider.nowEpochMillis()
        val trimmedNote = current.note.trim().ifBlank { null }
        val pendingPhotoPath = current.pendingPhotoPath
        val feedbackMessage = buildQuickReadingFeedback(filledInputs)

        viewModelScope.launch {
            var committedPhotoPath: String? = null
            runCatching {
                committedPhotoPath = if (pendingPhotoPath != null) {
                    readingPhotoStore.commitPendingPhoto(pendingPhotoPath)
                } else {
                    null
                }
                val readingsToSave = filledInputs.mapNotNull { input ->
                    val value = input.parsedValue ?: return@mapNotNull null
                    Reading(
                        registerId = input.registerId,
                        readingDate = current.readingDate,
                        recordedAtEpochMillis = now,
                        value = value,
                        kind = ReadingKind.REGULAR,
                        isRollover = input.isRollover,
                        note = trimmedNote,
                        reportedToProvider = current.reportedToProvider,
                        photoPath = committedPhotoPath,
                    )
                }
                readingRepository.upsertReadings(readingsToSave)
            }.onSuccess {
                overlayState.update { it.copy(quickReadingSheet = null) }
                _events.emit(DashboardEvent.ShowSnackbar(feedbackMessage))
            }.onFailure { error ->
                committedPhotoPath?.let { orphan ->
                    readingPhotoStore.deleteCommittedPhoto(orphan)
                }
                overlayState.update { overlay ->
                    overlay.copy(
                        quickReadingSheet = overlay.quickReadingSheet?.copy(
                            isSaving = false,
                            formError = error.message ?: "Speichern fehlgeschlagen.",
                        ),
                    )
                }
            }
        }
    }

    // ---- Guided Multi-Meter Reading Round ("Keller-Runde") ----

    fun startMeterRound(): Boolean {
        val raw = latestRawData.value
        val session = MeterRoundQueue.buildSession(raw.allMeters)
        val stalePhoto = overlayState.value.meterRound?.currentDraft?.pendingPhotoPath
        if (stalePhoto != null) {
            viewModelScope.launch { readingPhotoStore.discardPendingPhoto(stalePhoto) }
        }

        if (session.totalCount < MeterRoundQueue.MIN_METERS_FOR_ROUND) {
            overlayState.update { it.copy(meterRound = null) }
            return false
        }

        val today = timeProvider.today()
        val roundState = buildMeterRoundStateForSession(
            session = session,
            raw = raw,
            readingDate = today,
            today = today,
        )
        overlayState.update {
            it.copy(
                quickReadingSheet = null,
                meterRound = roundState,
            )
        }
        return true
    }

    fun closeMeterRound() {
        val pendingPhoto = overlayState.value.meterRound?.currentDraft?.pendingPhotoPath
        overlayState.update { it.copy(meterRound = null) }
        if (pendingPhoto != null) {
            viewModelScope.launch { readingPhotoStore.discardPendingPhoto(pendingPhoto) }
        }
    }

    fun skipCurrentMeterInRound() {
        val currentRound = overlayState.value.meterRound ?: return
        if (currentRound.isCompleted) return
        val stalePhoto = currentRound.currentDraft?.pendingPhotoPath
        val nextSession = currentRound.session.markCurrentSkipped()
        val preservedDate = currentRound.currentDraft?.readingDate ?: timeProvider.today()
        val nextState = buildMeterRoundStateForSession(
            session = nextSession,
            raw = latestRawData.value,
            readingDate = preservedDate,
            today = timeProvider.today(),
        )
        overlayState.update { it.copy(meterRound = nextState) }
        if (stalePhoto != null) {
            viewModelScope.launch { readingPhotoStore.discardPendingPhoto(stalePhoto) }
        }
    }

    fun updateMeterRoundDate(date: LocalDate) {
        val raw = latestRawData.value
        overlayState.update { overlay ->
            val round = overlay.meterRound ?: return@update overlay
            val draft = round.currentDraft ?: return@update overlay
            val updatedInputs = draft.registerInputs.map { input ->
                evaluateRegisterInput(input = input, readingDate = date, allReadings = raw.allReadings)
            }
            overlay.copy(
                meterRound = round.copy(
                    currentDraft = draft.copy(
                        readingDate = date,
                        registerInputs = updatedInputs,
                        formError = null,
                    ),
                ),
            )
        }
    }

    fun updateMeterRoundValue(registerId: Long, rawValue: String) {
        val raw = latestRawData.value
        overlayState.update { overlay ->
            val round = overlay.meterRound ?: return@update overlay
            val draft = round.currentDraft ?: return@update overlay
            val updatedInputs = draft.registerInputs.map { input ->
                if (input.registerId == registerId) {
                    evaluateRegisterInput(
                        input = input.copy(
                            valueText = rawValue,
                            isOcrPrefilled = false,
                        ),
                        readingDate = draft.readingDate,
                        allReadings = raw.allReadings,
                    )
                } else {
                    input
                }
            }
            overlay.copy(
                meterRound = round.copy(
                    currentDraft = draft.copy(
                        registerInputs = updatedInputs,
                        formError = null,
                    ),
                ),
            )
        }
    }

    fun toggleMeterRoundRollover(registerId: Long, isRollover: Boolean) {
        val raw = latestRawData.value
        overlayState.update { overlay ->
            val round = overlay.meterRound ?: return@update overlay
            val draft = round.currentDraft ?: return@update overlay
            val updatedInputs = draft.registerInputs.map { input ->
                if (input.registerId == registerId) {
                    evaluateRegisterInput(
                        input = input.copy(isRollover = isRollover),
                        readingDate = draft.readingDate,
                        allReadings = raw.allReadings,
                    )
                } else {
                    input
                }
            }
            overlay.copy(
                meterRound = round.copy(
                    currentDraft = draft.copy(
                        registerInputs = updatedInputs,
                        formError = null,
                    ),
                ),
            )
        }
    }

    fun updateMeterRoundNote(note: String) {
        overlayState.update { overlay ->
            val round = overlay.meterRound ?: return@update overlay
            val draft = round.currentDraft ?: return@update overlay
            overlay.copy(meterRound = round.copy(currentDraft = draft.copy(note = note)))
        }
    }

    fun removeMeterRoundPhoto() {
        val pendingPhoto = overlayState.value.meterRound?.currentDraft?.pendingPhotoPath ?: return
        overlayState.update { overlay ->
            val round = overlay.meterRound ?: return@update overlay
            val draft = round.currentDraft ?: return@update overlay
            overlay.copy(meterRound = round.copy(currentDraft = draft.copy(pendingPhotoPath = null)))
        }
        viewModelScope.launch { readingPhotoStore.discardPendingPhoto(pendingPhoto) }
    }

    fun dismissMeterRoundOutlierDialog() {
        overlayState.update { overlay ->
            val round = overlay.meterRound ?: return@update overlay
            val draft = round.currentDraft ?: return@update overlay
            overlay.copy(meterRound = round.copy(currentDraft = draft.copy(pendingOutliers = emptyList())))
        }
    }

    fun confirmMeterRoundSaveDespiteOutlier() {
        saveCurrentMeterInRound(ignoreOutlierWarning = true)
    }

    fun saveCurrentMeterInRound(ignoreOutlierWarning: Boolean = false) {
        val round = overlayState.value.meterRound ?: return
        val current = round.currentDraft ?: return
        if (round.isCompleted || current.isSaving) return

        if (!current.canSave) {
            overlayState.update { overlay ->
                val active = overlay.meterRound ?: return@update overlay
                overlay.copy(
                    meterRound = active.copy(
                        currentDraft = current.copy(
                            formError = "Bitte mindestens einen gültigen Zählerstand eingeben.",
                        ),
                    ),
                )
            }
            return
        }

        val filledInputs = current.registerInputs.filter { it.valueText.isNotBlank() }
        if (filledInputs.isEmpty()) return

        if (!ignoreOutlierWarning) {
            val detectedOutliers = detectOutliersForDraft(current, filledInputs, latestRawData.value)
            if (detectedOutliers.isNotEmpty()) {
                overlayState.update { overlay ->
                    val active = overlay.meterRound ?: return@update overlay
                    overlay.copy(
                        meterRound = active.copy(
                            currentDraft = current.copy(pendingOutliers = detectedOutliers),
                        ),
                    )
                }
                return
            }
        }

        overlayState.update { overlay ->
            val active = overlay.meterRound ?: return@update overlay
            overlay.copy(
                meterRound = active.copy(
                    currentDraft = current.copy(
                        isSaving = true,
                        formError = null,
                        pendingOutliers = emptyList(),
                    ),
                ),
            )
        }

        val now = timeProvider.nowEpochMillis()
        val trimmedNote = current.note.trim().ifBlank { null }
        val pendingPhotoPath = current.pendingPhotoPath
        val preservedDate = current.readingDate

        viewModelScope.launch {
            var committedPhotoPath: String? = null
            runCatching {
                committedPhotoPath = if (pendingPhotoPath != null) {
                    readingPhotoStore.commitPendingPhoto(pendingPhotoPath)
                } else {
                    null
                }
                val readingsToSave = filledInputs.mapNotNull { input ->
                    val value = input.parsedValue ?: return@mapNotNull null
                    Reading(
                        registerId = input.registerId,
                        readingDate = current.readingDate,
                        recordedAtEpochMillis = now,
                        value = value,
                        kind = ReadingKind.REGULAR,
                        isRollover = input.isRollover,
                        note = trimmedNote,
                        reportedToProvider = current.reportedToProvider,
                        photoPath = committedPhotoPath,
                    )
                }
                readingRepository.upsertReadings(readingsToSave)
            }.onSuccess {
                overlayState.update { overlay ->
                    val active = overlay.meterRound ?: return@update overlay
                    val nextSession = active.session.markCurrentSaved()
                    overlay.copy(
                        meterRound = buildMeterRoundStateForSession(
                            session = nextSession,
                            raw = latestRawData.value,
                            readingDate = preservedDate,
                            today = timeProvider.today(),
                        ),
                    )
                }
            }.onFailure { error ->
                committedPhotoPath?.let { orphan ->
                    readingPhotoStore.deleteCommittedPhoto(orphan)
                }
                overlayState.update { overlay ->
                    val active = overlay.meterRound ?: return@update overlay
                    overlay.copy(
                        meterRound = active.copy(
                            currentDraft = active.currentDraft?.copy(
                                isSaving = false,
                                formError = error.message ?: "Speichern fehlgeschlagen.",
                            ),
                        ),
                    )
                }
            }
        }
    }

    private fun buildMeterRoundStateForSession(
        session: MeterRoundSession,
        raw: RawDashboardData,
        readingDate: LocalDate,
        today: LocalDate,
    ): MeterRoundState {
        val nextEntry = session.currentEntry
            ?: return MeterRoundState(
                session = session,
                currentDraft = null,
                isCurrentAlreadyReadToday = false,
            )
        val meter = raw.allMeters.firstOrNull { it.meter.id == nextEntry.meterId && it.meter.isActive }
            ?: return MeterRoundState(
                session = session.markCurrentSkipped(),
                currentDraft = null,
                isCurrentAlreadyReadToday = false,
            )
        val draft = buildQuickReadingSheetState(
            meterWithRegisters = meter,
            allReadings = raw.allReadings,
            readingDate = readingDate,
        )
        val alreadyReadToday = draft.registerInputs.any { it.latestDate == today }
        return MeterRoundState(
            session = session,
            currentDraft = draft,
            isCurrentAlreadyReadToday = alreadyReadToday,
        )
    }

    private fun detectOutliersForDraft(
        draft: QuickReadingSheetState,
        filledInputs: List<RegisterReadingInputState>,
        raw: RawDashboardData,
    ): List<OutlierAssessment> {
        val selectedMeter = raw.allMeters.firstOrNull { it.meter.id == draft.selectedMeterId }
        val supplyPointMeters = selectedMeter?.let { target ->
            raw.allMeters.filter { it.meter.supplyPointId == target.meter.supplyPointId }
        }.orEmpty()
        val readingsByRegister = raw.allReadings.groupBy { it.registerId }

        return filledInputs.mapNotNull { input ->
            val parsed = input.parsedValue ?: return@mapNotNull null
            val roleSegments = supplyPointMeters.flatMap { mwr ->
                mwr.registers
                    .filter { it.role == input.role }
                    .map { reg ->
                        RegisterReadingSegment(
                            registerId = reg.id,
                            role = reg.role,
                            unit = reg.unit,
                            rolloverDigits = reg.effectiveRolloverDigits(mwr.meter.rolloverDigits),
                            readings = readingsByRegister[reg.id].orEmpty(),
                        )
                    }
            }
            val supplyTimeline = if (roleSegments.isNotEmpty()) {
                ConsumptionInterpolator.buildTimeline(roleSegments, input.unit)
            } else {
                null
            }
            ConsumptionOutlierDetector.evaluateCandidate(
                candidateDate = draft.readingDate,
                candidateValue = parsed,
                isRolloverMarked = input.isRollover,
                existingRegisterReadings = readingsByRegister[input.registerId].orEmpty(),
                registerRole = input.role,
                rolloverDigits = input.rolloverDigits,
                priorSupplyPointTimeline = supplyTimeline,
            )
        }
    }

    fun openCreateMeterSheet() {
        overlayState.update {
            it.copy(
                meterFormSheet = MeterFormSheetState(
                    installedOn = timeProvider.today(),
                ),
            )
        }
    }

    fun dismissMeterFormSheet() {
        overlayState.update { it.copy(meterFormSheet = null) }
    }

    fun updateMeterFormName(value: String) {
        overlayState.update { overlay ->
            val form = overlay.meterFormSheet ?: return@update overlay
            overlay.copy(meterFormSheet = form.copy(name = value, nameError = null))
        }
    }

    fun updateMeterFormType(meterType: MeterType) {
        overlayState.update { overlay ->
            val form = overlay.meterFormSheet ?: return@update overlay
            val keptInitials = form.initialReadingTexts.filterKeys { it in meterType.defaultRegisterRoles }
            overlay.copy(
                meterFormSheet = form.copy(
                    meterType = meterType,
                    initialReadingTexts = keptInitials,
                    initialReadingErrors = emptyMap(),
                ),
            )
        }
    }

    fun updateMeterFormNumber(value: String) {
        overlayState.update { overlay ->
            val form = overlay.meterFormSheet ?: return@update overlay
            overlay.copy(meterFormSheet = form.copy(meterNumber = value, meterNumberError = null))
        }
    }

    fun updateMeterFormLocation(value: String) {
        overlayState.update { overlay ->
            val form = overlay.meterFormSheet ?: return@update overlay
            overlay.copy(meterFormSheet = form.copy(location = value))
        }
    }

    fun updateMeterFormRolloverDigits(value: String) {
        overlayState.update { overlay ->
            val form = overlay.meterFormSheet ?: return@update overlay
            overlay.copy(meterFormSheet = form.copy(rolloverDigitsText = value, rolloverError = null))
        }
    }

    fun updateMeterFormInstalledOn(date: LocalDate) {
        val today = timeProvider.today()
        val dateErr = if (date.isAfter(today)) "Einbaudatum darf nicht in der Zukunft liegen." else null
        overlayState.update { overlay ->
            val form = overlay.meterFormSheet ?: return@update overlay
            overlay.copy(meterFormSheet = form.copy(installedOn = date, installedOnError = dateErr))
        }
    }

    fun updateMeterFormInitialReading(role: RegisterRole, value: String) {
        overlayState.update { overlay ->
            val form = overlay.meterFormSheet ?: return@update overlay
            val updatedTexts = form.initialReadingTexts.toMutableMap().apply {
                this[role] = value
            }
            val updatedErrors = form.initialReadingErrors.toMutableMap().apply {
                remove(role)
            }
            overlay.copy(
                meterFormSheet = form.copy(
                    initialReadingTexts = updatedTexts,
                    initialReadingErrors = updatedErrors,
                ),
            )
        }
    }

    fun saveMeterForm() {
        val form = overlayState.value.meterFormSheet ?: return
        if (form.isSaving) return

        val trimmedName = form.name.trim()
        val trimmedNumber = form.meterNumber.trim()
        val nameError = if (trimmedName.isEmpty()) "Bitte einen Zählernamen angeben." else null
        val numberError = if (trimmedNumber.isEmpty()) "Bitte die Zählernummer angeben." else null

        val rolloverDigits: Int?
        val rolloverError: String?
        if (form.rolloverDigitsText.isBlank()) {
            rolloverDigits = null
            rolloverError = null
        } else {
            val parsed = GermanNumberFormat.parsePositiveInt(form.rolloverDigitsText)
            if (parsed == null || parsed !in 1..12) {
                rolloverDigits = null
                rolloverError = "Gültige Vorkommastellen: 1 bis 12 (z. B. 5 oder 6)."
            } else {
                rolloverDigits = parsed
                rolloverError = null
            }
        }

        val parsedInitials = mutableMapOf<RegisterRole, BigDecimal>()
        val initialErrors = mutableMapOf<RegisterRole, String>()
        if (!form.isEditMode) {
            for (role in form.meterType.defaultRegisterRoles) {
                val raw = form.initialReadingTexts[role].orEmpty()
                if (raw.isNotBlank()) {
                    val value = GermanNumberFormat.parseDecimal(raw)
                    when {
                        value == null -> initialErrors[role] = "Ungültiger Zahlenwert."
                        value < BigDecimal.ZERO -> initialErrors[role] = "Wert darf nicht negativ sein."
                        rolloverDigits != null && value >= BigDecimal.TEN.pow(rolloverDigits) ->
                            initialErrors[role] = "Überschreitet $rolloverDigits Vorkommastellen."
                        else -> parsedInitials[role] = value
                    }
                }
            }
        }

        val installedOnError = if (form.installedOn.isAfter(timeProvider.today())) {
            "Einbaudatum darf nicht in der Zukunft liegen."
        } else {
            null
        }

        if (nameError != null ||
            numberError != null ||
            rolloverError != null ||
            installedOnError != null ||
            initialErrors.isNotEmpty()
        ) {
            overlayState.update { overlay ->
                overlay.copy(
                    meterFormSheet = form.copy(
                        nameError = nameError,
                        meterNumberError = numberError,
                        rolloverError = rolloverError,
                        installedOnError = installedOnError,
                        initialReadingErrors = initialErrors,
                    ),
                )
            }
            return
        }

        overlayState.update { overlay ->
            overlay.copy(meterFormSheet = form.copy(isSaving = true))
        }

        val now = timeProvider.nowEpochMillis()
        val location = form.location.trim().ifBlank { null }

        viewModelScope.launch {
            runCatching {
                val created = meterRepository.createMeterWithDefaultRegisters(
                    name = trimmedName,
                    meterType = form.meterType,
                    meterNumber = trimmedNumber,
                    location = location,
                    rolloverDigits = rolloverDigits,
                    installedOn = form.installedOn,
                    createdAtEpochMillis = now,
                )
                if (parsedInitials.isNotEmpty()) {
                    val initialReadings = created.registers.mapNotNull { reg ->
                        val startVal = parsedInitials[reg.role] ?: return@mapNotNull null
                        Reading(
                            registerId = reg.id,
                            readingDate = form.installedOn,
                            recordedAtEpochMillis = now,
                            value = startVal,
                            kind = ReadingKind.INITIAL,
                            isRollover = false,
                        )
                    }
                    if (initialReadings.isNotEmpty()) {
                        readingRepository.upsertReadings(initialReadings)
                    }
                }
            }.onSuccess {
                overlayState.update { it.copy(meterFormSheet = null) }
                _events.emit(DashboardEvent.ShowSnackbar("Zähler „$trimmedName“ angelegt."))
            }.onFailure { error ->
                overlayState.update { overlay ->
                    overlay.copy(
                        meterFormSheet = overlay.meterFormSheet?.copy(
                            isSaving = false,
                            nameError = error.message ?: "Zähler konnte nicht gespeichert werden.",
                        ),
                    )
                }
            }
        }
    }

    private fun buildQuickReadingSheetState(
        meterWithRegisters: MeterWithRegisters,
        allReadings: List<Reading>,
        readingDate: LocalDate,
        note: String = "",
        reportedToProvider: Boolean = false,
    ): QuickReadingSheetState {
        val readingsByRegister = allReadings.groupBy { it.registerId }
        val inputs = meterWithRegisters.registers
            .sortedBy { it.sortOrder }
            .map { register ->
                val regReadings = readingsByRegister[register.id]
                    .orEmpty()
                    .sortedWith(compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }))
                val latest = regReadings.lastOrNull()
                RegisterReadingInputState(
                    registerId = register.id,
                    role = register.role,
                    obisCode = register.obisCode,
                    unit = register.unit,
                    rolloverDigits = register.effectiveRolloverDigits(meterWithRegisters.meter.rolloverDigits),
                    latestValue = latest?.value,
                    latestDate = latest?.readingDate,
                )
            }

        return QuickReadingSheetState(
            selectedMeterId = meterWithRegisters.meter.id,
            readingDate = readingDate,
            registerInputs = inputs,
            note = note,
            reportedToProvider = reportedToProvider,
        )
    }

    private fun evaluateRegisterInput(
        input: RegisterReadingInputState,
        readingDate: LocalDate,
        allReadings: List<Reading>,
    ): RegisterReadingInputState {
        if (input.valueText.isBlank()) {
            return input.copy(parseError = null, plausibilityReport = null)
        }
        val parsed = GermanNumberFormat.parseDecimal(input.valueText)
            ?: return input.copy(
                parseError = "Bitte eine gültige Zahl eingeben (z. B. 1234,5).",
                plausibilityReport = null,
            )

        val existingForRegister = allReadings.filter { it.registerId == input.registerId }
        val report = ReadingPlausibilityChecker.check(
            candidateDate = readingDate,
            candidateValue = parsed,
            isRolloverMarked = input.isRollover,
            existingReadings = existingForRegister,
            registerRole = input.role,
            rolloverDigits = input.rolloverDigits,
            asOfDate = timeProvider.today(),
        )
        return input.copy(
            parseError = null,
            plausibilityReport = report,
        )
    }

    private fun buildQuickReadingFeedback(filledInputs: List<RegisterReadingInputState>): String {
        if (filledInputs.size == 1) {
            val single = filledInputs.first()
            val report = single.plausibilityReport
            val delta = report?.estimatedDelta
            val daily = report?.estimatedDailyRate
            return when {
                delta != null && daily != null ->
                    "Ablesung gespeichert: ${GermanNumberFormat.formatDelta(delta, single.unit)} (${GermanNumberFormat.formatDailyAverage(daily, single.unit)})"
                delta != null ->
                    "Ablesung gespeichert: ${GermanNumberFormat.formatDelta(delta, single.unit)}"
                else -> {
                    val value = single.parsedValue
                    if (value != null) {
                        "Ablesung gespeichert: ${GermanNumberFormat.formatReading(value, single.unit)}"
                    } else {
                        "Ablesung gespeichert."
                    }
                }
            }
        }

        val parts = filledInputs.mapNotNull { input ->
            val delta = input.plausibilityReport?.estimatedDelta
            val label = shortRoleLabel(input.role)
            when {
                delta != null -> "$label ${GermanNumberFormat.formatDelta(delta, input.unit)}"
                input.parsedValue != null -> "$label ${GermanNumberFormat.formatReading(input.parsedValue!!, input.unit)}"
                else -> null
            }
        }
        return if (parts.isNotEmpty()) {
            "Gespeichert: ${parts.joinToString(" · ")}"
        } else {
            "Ablesungen gespeichert."
        }
    }

    private fun shortRoleLabel(role: RegisterRole): String = when (role) {
        RegisterRole.SINGLE_TARIFF -> "Bezug"
        RegisterRole.HIGH_TARIFF_HT -> "HT"
        RegisterRole.LOW_TARIFF_NT -> "NT"
        RegisterRole.GRID_IMPORT -> "Bezug"
        RegisterRole.PV_FEED_IN -> "Einspeisung"
        RegisterRole.SOLAR_GENERATION -> "Solar"
        RegisterRole.GAS_VOLUME -> "Gas"
        RegisterRole.HEAT_ENERGY -> "Wärme"
        RegisterRole.WATER_VOLUME -> "Wasser"
    }
}
