package com.meterpulse.app.ui.ocr

import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.meterpulse.app.data.ocr.OcrFramePacket
import com.meterpulse.app.data.ocr.ReadingPhotoStorage
import com.meterpulse.app.domain.math.PlausibilityFinding
import com.meterpulse.app.domain.math.ReadingPlausibilityChecker
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.ocr.MeterOcrParser
import com.meterpulse.app.domain.ocr.OcrParseContext
import com.meterpulse.app.domain.ocr.OcrPassAssessment
import com.meterpulse.app.domain.ocr.OcrPassKind
import com.meterpulse.app.domain.ocr.OcrPlausibilityStatus
import com.meterpulse.app.domain.ocr.OcrReadingCandidate
import com.meterpulse.app.domain.ocr.OcrReadingStabilizer
import com.meterpulse.app.domain.ocr.OcrStabilityState
import com.meterpulse.app.domain.ocr.OcrTextElement
import com.meterpulse.app.domain.ocr.ReadingPhotoStore
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.navigation.MeterPulseDestination
import dagger.hilt.android.lifecycle.HiltViewModel
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class OcrScanMode {
    /** Default Snap & Scan mode: live preview, explicit shutter snap, instant freeze & multi-pass OCR. */
    PHOTO,

    /** Continuous real-time OCR with sliding-window frame stabilization. */
    LIVE,
}

data class OcrRegisterTarget(
    val registerId: Long,
    val role: RegisterRole,
    val obisCode: String?,
    val unit: MeasurementUnit,
    val rolloverDigits: Int?,
    val latestValue: BigDecimal?,
    val latestDate: LocalDate?,
    val capturedValueText: String? = null,
)

data class OcrDebugSnapshot(
    val passKind: OcrPassKind,
    val rawText: String,
    val previewBitmap: Bitmap? = null,
)

data class OcrScannerUiState(
    val isLoading: Boolean = true,
    val meterId: Long = 0L,
    val meterName: String = "",
    val meterNumber: String = "",
    val registers: List<OcrRegisterTarget> = emptyList(),
    val selectedRegisterId: Long = 0L,
    val scanMode: OcrScanMode = OcrScanMode.PHOTO,
    val isAnalyzingStill: Boolean = false,
    val frozenPreviewBitmap: Bitmap? = null,
    val isFromGallery: Boolean = false,
    val galleryError: Boolean = false,
    val stabilityState: OcrStabilityState = OcrStabilityState.IDLE,
    val consistentHitCount: Int = 0,
    val requiredHitCount: Int = OcrReadingStabilizer.DEFAULT_REQUIRED_MATCHES,
    val selectedCandidate: OcrReadingCandidate? = null,
    val alternativeCandidates: List<OcrReadingCandidate> = emptyList(),
    val detectedObisCodes: List<String> = emptyList(),
    val isFrozen: Boolean = false,
    val isEditingManualValue: Boolean = false,
    val manualEditText: String = "",
    val manualEditStatus: OcrPlausibilityStatus? = null,
    val attachProofPhoto: Boolean = true,
    val stagedPhotoPath: String? = null,
    val torchEnabled: Boolean = false,
    val hasFlashUnit: Boolean = false,
    val zoomRatio: Float = OcrScannerViewModel.DEFAULT_SCANNER_ZOOM_RATIO,
    val minZoomRatio: Float = 1f,
    val maxZoomRatio: Float = OcrScannerViewModel.MAX_SCANNER_ZOOM_RATIO,
    val debugOverlayEnabled: Boolean = false,
    val debugSnapshot: OcrDebugSnapshot? = null,
    val cameraError: Boolean = false,
) {
    val activeRegister: OcrRegisterTarget?
        get() = registers.firstOrNull { it.registerId == selectedRegisterId } ?: registers.firstOrNull()

    val manualEditParsedValue: BigDecimal?
        get() = if (isEditingManualValue) {
            GermanNumberFormat.parseDecimal(manualEditText)?.takeIf { it >= BigDecimal.ZERO }
        } else {
            null
        }

    val effectiveCapturedCount: Int
        get() {
            val map = registers
                .mapNotNull { reg -> reg.capturedValueText?.let { reg.registerId to it } }
                .toMap()
                .toMutableMap()
            val active = activeRegister
            if (active != null) {
                if (isEditingManualValue) {
                    val parsed = manualEditParsedValue
                    if (parsed != null) {
                        map[active.registerId] = GermanNumberFormat.formatInputDecimal(parsed)
                    } else {
                        map.remove(active.registerId)
                    }
                } else {
                    val candidate = selectedCandidate
                    if (candidate != null) {
                        map[active.registerId] = GermanNumberFormat.formatInputDecimal(candidate.value)
                    }
                }
            }
            return map.size
        }

    val canApply: Boolean
        get() = effectiveCapturedCount > 0
}

private data class OcrInternalState(
    val selectedRegisterId: Long? = null,
    val scanMode: OcrScanMode = OcrScanMode.PHOTO,
    val isAnalyzingStill: Boolean = false,
    val frozenPreviewBitmap: Bitmap? = null,
    val isFromGallery: Boolean = false,
    val galleryError: Boolean = false,
    val capturedValuesByRegister: Map<Long, String> = emptyMap(),
    val stabilityState: OcrStabilityState = OcrStabilityState.IDLE,
    val consistentHitCount: Int = 0,
    val requiredHitCount: Int = OcrReadingStabilizer.DEFAULT_REQUIRED_MATCHES,
    val selectedCandidate: OcrReadingCandidate? = null,
    val alternativeCandidates: List<OcrReadingCandidate> = emptyList(),
    val detectedObisCodes: List<String> = emptyList(),
    val isFrozen: Boolean = false,
    val isEditingManualValue: Boolean = false,
    val manualEditText: String = "",
    val manualEditStatus: OcrPlausibilityStatus? = null,
    val attachProofPhoto: Boolean = true,
    val stagedPhotoPath: String? = null,
    val torchEnabled: Boolean = false,
    val hasFlashUnit: Boolean = false,
    val zoomRatio: Float = OcrScannerViewModel.DEFAULT_SCANNER_ZOOM_RATIO,
    val minZoomRatio: Float = 1f,
    val maxZoomRatio: Float = OcrScannerViewModel.MAX_SCANNER_ZOOM_RATIO,
    val debugOverlayEnabled: Boolean = false,
    val debugSnapshot: OcrDebugSnapshot? = null,
    val cameraError: Boolean = false,
)

@HiltViewModel
class OcrScannerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    meterRepository: MeterRepository,
    readingRepository: ReadingRepository,
    private val readingPhotoStore: ReadingPhotoStore,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    val meterId: Long = savedStateHandle.get<Long>("meterId")
        ?: savedStateHandle.toRoute<MeterPulseDestination.OcrScanner>().meterId
    private val initialRegisterId: Long? = if (savedStateHandle.contains("meterId")) {
        savedStateHandle.get<Long>("initialRegisterId")
    } else {
        savedStateHandle.toRoute<MeterPulseDestination.OcrScanner>().initialRegisterId
    }

    private val stabilizer = OcrReadingStabilizer()
    private val latestReadingsByRegister = MutableStateFlow<Map<Long, List<Reading>>>(emptyMap())
    private val latestTargets = MutableStateFlow<List<OcrRegisterTarget>>(emptyList())
    private val internalState = MutableStateFlow(
        OcrInternalState(selectedRegisterId = initialRegisterId),
    )

    private var photoHandedOff = false

    init {
        // Prune orphaned pending photos (> 24h) on scanner start.
        viewModelScope.launch {
            readingPhotoStore.pruneStalePendingPhotos()
        }
    }

    val uiState: StateFlow<OcrScannerUiState> = combine(
        meterRepository.observeAllMetersWithRegisters(),
        readingRepository.observeReadingsForMeter(meterId),
        internalState,
    ) { allMeters, meterReadings, state ->
        val meterWithRegisters = allMeters.firstOrNull { it.meter.id == meterId }
        val readingsByReg = meterReadings.groupBy { it.registerId }
        latestReadingsByRegister.value = readingsByReg

        val targets = meterWithRegisters?.registers
            ?.sortedBy { it.sortOrder }
            ?.map { reg ->
                val latest = readingsByReg[reg.id]
                    .orEmpty()
                    .maxWithOrNull(compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }))
                OcrRegisterTarget(
                    registerId = reg.id,
                    role = reg.role,
                    obisCode = reg.obisCode,
                    unit = reg.unit,
                    rolloverDigits = reg.effectiveRolloverDigits(meterWithRegisters.meter.rolloverDigits),
                    latestValue = latest?.value,
                    latestDate = latest?.readingDate,
                    capturedValueText = state.capturedValuesByRegister[reg.id],
                )
            }
            .orEmpty()
        latestTargets.value = targets

        val resolvedSelectedId = state.selectedRegisterId
            ?.takeIf { id -> targets.any { it.registerId == id } }
            ?: targets.firstOrNull()?.registerId
            ?: 0L

        OcrScannerUiState(
            isLoading = meterWithRegisters == null && allMeters.isEmpty(),
            meterId = meterId,
            meterName = meterWithRegisters?.meter?.name.orEmpty(),
            meterNumber = meterWithRegisters?.meter?.meterNumber.orEmpty(),
            registers = targets,
            selectedRegisterId = resolvedSelectedId,
            scanMode = state.scanMode,
            isAnalyzingStill = state.isAnalyzingStill,
            frozenPreviewBitmap = state.frozenPreviewBitmap,
            isFromGallery = state.isFromGallery,
            galleryError = state.galleryError,
            stabilityState = state.stabilityState,
            consistentHitCount = state.consistentHitCount,
            requiredHitCount = state.requiredHitCount,
            selectedCandidate = state.selectedCandidate,
            alternativeCandidates = state.alternativeCandidates,
            detectedObisCodes = state.detectedObisCodes,
            isFrozen = state.isFrozen,
            isEditingManualValue = state.isEditingManualValue,
            manualEditText = state.manualEditText,
            manualEditStatus = state.manualEditStatus,
            attachProofPhoto = state.attachProofPhoto,
            stagedPhotoPath = state.stagedPhotoPath,
            torchEnabled = state.torchEnabled,
            hasFlashUnit = state.hasFlashUnit,
            zoomRatio = state.zoomRatio,
            minZoomRatio = state.minZoomRatio,
            maxZoomRatio = state.maxZoomRatio,
            debugOverlayEnabled = state.debugOverlayEnabled,
            debugSnapshot = state.debugSnapshot,
            cameraError = state.cameraError,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = OcrScannerUiState(meterId = meterId),
    )

    fun setScanMode(mode: OcrScanMode) {
        if (internalState.value.scanMode == mode && !internalState.value.isFromGallery) return
        stabilizer.reset()
        internalState.update {
            it.copy(
                scanMode = mode,
                isFrozen = false,
                isEditingManualValue = false,
                manualEditText = "",
                manualEditStatus = null,
                isAnalyzingStill = false,
                frozenPreviewBitmap = null,
                isFromGallery = false,
                galleryError = false,
                stabilityState = if (mode == OcrScanMode.LIVE) OcrStabilityState.SCANNING else OcrStabilityState.IDLE,
                consistentHitCount = 0,
                selectedCandidate = null,
                alternativeCandidates = emptyList(),
                detectedObisCodes = emptyList(),
            )
        }
    }

    fun onStillCaptureStarted() {
        internalState.update {
            it.copy(
                isAnalyzingStill = true,
                galleryError = false,
            )
        }
    }

    fun onStillCaptureFailed() {
        internalState.update { it.copy(isAnalyzingStill = false) }
    }

    fun onGalleryImportFailed() {
        internalState.update {
            it.copy(
                isAnalyzingStill = false,
                galleryError = true,
            )
        }
    }

    fun selectRegister(registerId: Long) {
        val current = internalState.value
        val activeRegId = resolveActiveRegisterId(current)
        if (activeRegId == registerId) return

        // Preserve any locked/frozen/selected or manually edited value from the register we are leaving
        // so multi-register meters (HT/NT or PV 1.8.0/2.8.0) can be scanned sequentially in one session.
        val updatedCaptured = current.capturedValuesByRegister.toMutableMap()
        if (activeRegId != null) {
            if (current.isEditingManualValue) {
                val edited = GermanNumberFormat.parseDecimal(current.manualEditText)
                    ?.takeIf { it >= BigDecimal.ZERO }
                if (edited != null) {
                    updatedCaptured[activeRegId] = GermanNumberFormat.formatInputDecimal(edited)
                }
            } else {
                val leavingCandidate = current.selectedCandidate
                if (leavingCandidate != null &&
                    (current.isFrozen || current.stabilityState == OcrStabilityState.LOCKED)
                ) {
                    updatedCaptured[activeRegId] = GermanNumberFormat.formatInputDecimal(leavingCandidate.value)
                }
            }
        }

        stabilizer.reset()
        internalState.update {
            it.copy(
                selectedRegisterId = registerId,
                capturedValuesByRegister = updatedCaptured,
                stabilityState = if (it.scanMode == OcrScanMode.LIVE) OcrStabilityState.SCANNING else OcrStabilityState.IDLE,
                consistentHitCount = 0,
                selectedCandidate = null,
                alternativeCandidates = emptyList(),
                detectedObisCodes = emptyList(),
                isFrozen = false,
                isEditingManualValue = false,
                manualEditText = "",
                manualEditStatus = null,
                isAnalyzingStill = false,
                frozenPreviewBitmap = null,
                isFromGallery = false,
                galleryError = false,
            )
        }
    }

    /**
     * Thread-safe pass evaluator called on the camera/OCR analysis thread so [MeterOcrImageAnalyzer]
     * and [com.meterpulse.app.domain.ocr.OcrPassArbiter] can compare Pass 1, Pass 2, and Pass 3.
     */
    fun evaluatePass(
        rawText: String,
        elements: List<OcrTextElement>,
        roiAspectRatio: Float,
    ): OcrPassAssessment {
        val current = internalState.value
        val activeTarget = resolveActiveTarget(current) ?: return OcrPassAssessment(
            hasCandidate = false,
            isPlausibleMainCandidate = false,
        )

        val today = timeProvider.today()
        val context = OcrParseContext(
            registerId = activeTarget.registerId,
            registerRole = activeTarget.role,
            obisCode = activeTarget.obisCode,
            rolloverDigits = activeTarget.rolloverDigits,
            existingReadings = latestReadingsByRegister.value[activeTarget.registerId].orEmpty(),
            candidateDate = today,
            asOfDate = today,
        )

        val parseResult = MeterOcrParser.parse(
            rawText = rawText,
            context = context,
            elements = elements,
            roiAspectRatio = roiAspectRatio,
        )
        val top = parseResult.topCandidate ?: return OcrPassAssessment(
            hasCandidate = false,
            isPlausibleMainCandidate = false,
        )

        val topRawDigits = top.rawMatchedText.filter { it in '0'..'9' }
        val topHasExplicitDecimal = !top.inferredDecimal &&
            (top.rawMatchedText.contains('.') || top.rawMatchedText.contains(','))
        val digitCount = topRawDigits.length
        val strongWithoutHistory = top.plausibilityStatus == OcrPlausibilityStatus.NO_HISTORY &&
            digitCount >= 4 &&
            (top.normalizedBounds == null || (top.normalizedBounds.height >= 0.30f && top.normalizedBounds.centerX >= 0.25f))
        val isPlausibleMain = top.plausibilityStatus == OcrPlausibilityStatus.PLAUSIBLE || strongWithoutHistory

        val latestPositiveValue = context.existingReadings
            .maxWithOrNull(compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }))
            ?.value
            ?.takeIf { it > BigDecimal.ZERO }
        val magnitudeDiff = latestPositiveValue?.let { latest ->
            kotlin.math.abs(top.value.toBigInteger().toString().length - latest.toBigInteger().toString().length)
        }
        val relativeDist = latestPositiveValue?.let { latest ->
            top.value.subtract(latest).abs().toFloat() / latest.toFloat().coerceAtLeast(1f)
        }

        return OcrPassAssessment(
            hasCandidate = true,
            isPlausibleMainCandidate = isPlausibleMain,
            topScore = top.score,
            topRawDigits = topRawDigits,
            topHasExplicitDecimal = topHasExplicitDecimal,
            magnitudeDiffFromLatest = magnitudeDiff,
            relativeDistanceFromLatest = relativeDist,
        )
    }

    fun onOcrFrameText(
        rawText: String,
        isManualTrigger: Boolean,
        pendingPhotoPathFromFrame: String? = null,
        elements: List<OcrTextElement> = emptyList(),
        roiAspectRatio: Float = MeterOcrParser.DEFAULT_ROI_ASPECT_RATIO,
        passKind: OcrPassKind = OcrPassKind.RAW,
        debugPreviewBitmap: Bitmap? = null,
        frozenPreviewBitmap: Bitmap? = null,
        isFromGallery: Boolean = false,
        secondaryRawText: String? = null,
        secondaryElements: List<OcrTextElement> = emptyList(),
    ): Boolean {
        val current = internalState.value
        if (current.isFrozen && !isManualTrigger) {
            if (pendingPhotoPathFromFrame != null) {
                viewModelScope.launch { readingPhotoStore.discardPendingPhoto(pendingPhotoPathFromFrame) }
            }
            return false
        }

        val activeTarget = resolveActiveTarget(current) ?: run {
            if (pendingPhotoPathFromFrame != null) {
                viewModelScope.launch { readingPhotoStore.discardPendingPhoto(pendingPhotoPathFromFrame) }
            }
            if (isManualTrigger) {
                internalState.update { it.copy(isAnalyzingStill = false) }
            }
            return false
        }

        val today = timeProvider.today()
        val context = OcrParseContext(
            registerId = activeTarget.registerId,
            registerRole = activeTarget.role,
            obisCode = activeTarget.obisCode,
            rolloverDigits = activeTarget.rolloverDigits,
            existingReadings = latestReadingsByRegister.value[activeTarget.registerId].orEmpty(),
            candidateDate = today,
            asOfDate = today,
        )

        val primaryParseResult = MeterOcrParser.parse(
            rawText = rawText,
            context = context,
            elements = elements,
            roiAspectRatio = roiAspectRatio,
        )
        val secondaryParseResult = if (!secondaryRawText.isNullOrBlank() || secondaryElements.isNotEmpty()) {
            MeterOcrParser.parse(
                rawText = secondaryRawText.orEmpty(),
                context = context,
                elements = secondaryElements,
                roiAspectRatio = roiAspectRatio,
            )
        } else {
            null
        }
        val parseResult = MeterOcrParser.mergePassResults(primaryParseResult, secondaryParseResult)

        val nextDebugSnapshot = if (current.debugOverlayEnabled) {
            OcrDebugSnapshot(
                passKind = passKind,
                rawText = compactDebugText(rawText),
                previewBitmap = debugPreviewBitmap,
            )
        } else {
            null
        }

        if (isManualTrigger) {
            // In Photo/Gallery mode, show the fresh capture's candidates cleanly (never leak a
            // stale candidate from a prior shot if this snap detected nothing). In Live freeze,
            // fall back to the already-stabilized candidate if the instant freeze frame was blank.
            val keepPriorLiveCandidate = current.scanMode == OcrScanMode.LIVE && !isFromGallery
            val chosen = parseResult.topCandidate
                ?: if (keepPriorLiveCandidate) current.selectedCandidate else null
            val alternatives = if (parseResult.candidates.isNotEmpty()) {
                parseResult.candidates
            } else if (keepPriorLiveCandidate) {
                current.alternativeCandidates
            } else {
                emptyList()
            }

            val shouldKeepNewPhoto = current.attachProofPhoto && pendingPhotoPathFromFrame != null
            val previousPhoto = current.stagedPhotoPath
            if (shouldKeepNewPhoto && previousPhoto != null && previousPhoto != pendingPhotoPathFromFrame) {
                viewModelScope.launch { readingPhotoStore.discardPendingPhoto(previousPhoto) }
            } else if (!shouldKeepNewPhoto && pendingPhotoPathFromFrame != null) {
                viewModelScope.launch { readingPhotoStore.discardPendingPhoto(pendingPhotoPathFromFrame) }
            }

            internalState.update {
                it.copy(
                    isFrozen = true,
                    isEditingManualValue = false,
                    manualEditText = "",
                    manualEditStatus = null,
                    isAnalyzingStill = false,
                    frozenPreviewBitmap = frozenPreviewBitmap ?: it.frozenPreviewBitmap,
                    isFromGallery = isFromGallery,
                    galleryError = false,
                    stabilityState = if (chosen != null) OcrStabilityState.LOCKED else OcrStabilityState.IDLE,
                    consistentHitCount = if (chosen != null) it.requiredHitCount else 0,
                    selectedCandidate = chosen,
                    alternativeCandidates = alternatives,
                    detectedObisCodes = parseResult.detectedObisCodes.ifEmpty {
                        if (keepPriorLiveCandidate) it.detectedObisCodes else emptyList()
                    },
                    stagedPhotoPath = if (shouldKeepNewPhoto) pendingPhotoPathFromFrame else it.stagedPhotoPath,
                    debugSnapshot = if (it.debugOverlayEnabled) nextDebugSnapshot else null,
                )
            }
            return current.attachProofPhoto && pendingPhotoPathFromFrame == null
        }

        val snapshot = stabilizer.pushFrame(parseResult)
        val newlyLocked = snapshot.state == OcrStabilityState.LOCKED && current.stabilityState != OcrStabilityState.LOCKED
        val wantsPhotoForLock = current.attachProofPhoto &&
            (newlyLocked || (snapshot.state == OcrStabilityState.LOCKED && current.stagedPhotoPath == null))
        val shouldStorePhoto = wantsPhotoForLock && pendingPhotoPathFromFrame != null

        if (shouldStorePhoto) {
            val oldPath = current.stagedPhotoPath
            if (oldPath != null && oldPath != pendingPhotoPathFromFrame) {
                viewModelScope.launch { readingPhotoStore.discardPendingPhoto(oldPath) }
            }
        } else if (pendingPhotoPathFromFrame != null) {
            viewModelScope.launch { readingPhotoStore.discardPendingPhoto(pendingPhotoPathFromFrame) }
        }

        internalState.update {
            it.copy(
                stabilityState = snapshot.state,
                consistentHitCount = snapshot.consistentHitCount,
                requiredHitCount = snapshot.requiredHitCount,
                selectedCandidate = snapshot.bestCandidate,
                alternativeCandidates = snapshot.alternativeCandidates,
                detectedObisCodes = snapshot.detectedObisCodes,
                stagedPhotoPath = if (shouldStorePhoto) pendingPhotoPathFromFrame else it.stagedPhotoPath,
                debugSnapshot = if (it.debugOverlayEnabled) nextDebugSnapshot else null,
            )
        }
        return wantsPhotoForLock && pendingPhotoPathFromFrame == null
    }

    /**
     * Parses & stabilizes on CPU first; writes a private EXIF-stripped proof JPEG into
     * `cacheDir/ocr_pending/` when a Photo/Gallery capture completes or Live mode locks.
     */
    fun onCameraFrameRecognized(
        packet: OcrFramePacket,
        photoStorage: ReadingPhotoStorage,
    ) {
        val shouldPersistProof = onOcrFrameText(
            rawText = packet.rawText,
            isManualTrigger = packet.isManualTrigger,
            pendingPhotoPathFromFrame = null,
            elements = packet.elements,
            roiAspectRatio = packet.roiAspectRatio,
            passKind = packet.passKind,
            debugPreviewBitmap = packet.debugPreviewBitmap,
            frozenPreviewBitmap = packet.frozenPreviewBitmap,
            isFromGallery = packet.isFromGallery,
            secondaryRawText = packet.secondaryRawText,
            secondaryElements = packet.secondaryElements,
        )

        val fullFrameBitmap = packet.fullFrameForProof
        if (!shouldPersistProof || fullFrameBitmap == null || fullFrameBitmap.isRecycled) {
            fullFrameBitmap?.takeIf { !it.isRecycled }?.recycle()
            return
        }

        viewModelScope.launch {
            val stagedPath = try {
                photoStorage.savePendingBitmap(fullFrameBitmap)
            } finally {
                if (!fullFrameBitmap.isRecycled) {
                    fullFrameBitmap.recycle()
                }
            }
            if (stagedPath != null) {
                attachStagedPhotoPath(stagedPath)
            }
        }
    }

    private fun attachStagedPhotoPath(newPath: String) {
        val current = internalState.value
        if (!current.attachProofPhoto) {
            viewModelScope.launch { readingPhotoStore.discardPendingPhoto(newPath) }
            return
        }
        val oldPath = current.stagedPhotoPath
        internalState.update { it.copy(stagedPhotoPath = newPath) }
        if (oldPath != null && oldPath != newPath) {
            viewModelScope.launch { readingPhotoStore.discardPendingPhoto(oldPath) }
        }
    }

    fun selectCandidate(candidate: OcrReadingCandidate) {
        internalState.update {
            it.copy(
                selectedCandidate = candidate,
                isFrozen = true,
                isEditingManualValue = false,
                manualEditText = "",
                manualEditStatus = null,
                stabilityState = OcrStabilityState.LOCKED,
                consistentHitCount = it.requiredHitCount,
            )
        }
    }

    /**
     * Opens fast 1-tap inline editing in the Frozen-Preview review card, pre-filling the raw
     * editable reading value without thousands separators or unit (e.g. `1574` or `1234,5`).
     */
    fun startManualEdit(locale: Locale = Locale.getDefault()) {
        val current = internalState.value
        val initialText = current.selectedCandidate?.value?.let {
            GermanNumberFormat.formatEditableDecimal(it, locale)
        }.orEmpty()
        val parsed = GermanNumberFormat.parseDecimal(initialText)?.takeIf { it >= BigDecimal.ZERO }
        val status = parsed?.let { evaluateManualPlausibility(it, current) }
        internalState.update {
            it.copy(
                isFrozen = true,
                isEditingManualValue = true,
                manualEditText = initialText,
                manualEditStatus = status,
            )
        }
    }

    fun updateManualEditText(raw: String) {
        if (raw.length > MAX_MANUAL_EDIT_CHARS) return
        val filtered = raw.filter { it in '0'..'9' || it == ',' || it == '.' }
        val current = internalState.value
        val parsed = GermanNumberFormat.parseDecimal(filtered)?.takeIf { it >= BigDecimal.ZERO }
        val status = parsed?.let { evaluateManualPlausibility(it, current) }
        internalState.update {
            it.copy(
                isEditingManualValue = true,
                manualEditText = filtered,
                manualEditStatus = status,
            )
        }
    }

    fun cancelManualEdit() {
        internalState.update {
            it.copy(
                isEditingManualValue = false,
                manualEditText = "",
                manualEditStatus = null,
            )
        }
    }

    private fun evaluateManualPlausibility(
        value: BigDecimal,
        state: OcrInternalState,
    ): OcrPlausibilityStatus? {
        val activeTarget = resolveActiveTarget(state) ?: return null
        val existingReadings = latestReadingsByRegister.value[activeTarget.registerId].orEmpty()
        if (existingReadings.isEmpty()) return OcrPlausibilityStatus.NO_HISTORY

        val today = timeProvider.today()
        val report = ReadingPlausibilityChecker.check(
            candidateDate = today,
            candidateValue = value,
            isRolloverMarked = false,
            existingReadings = existingReadings,
            registerRole = activeTarget.role,
            rolloverDigits = activeTarget.rolloverDigits,
            asOfDate = today,
        )
        if (report.hasErrors) return OcrPlausibilityStatus.IMPLAUSIBLE
        val hasBackwards = report.findings.any {
            it is PlausibilityFinding.BackwardsReading || it is PlausibilityFinding.ExceedsNextReading
        }
        val hasJump = report.findings.any { it is PlausibilityFinding.ImplausibleJump }
        val hasRollover = report.findings.any { it is PlausibilityFinding.LikelyRolloverDetected }
        return if (!hasBackwards && !hasJump && !hasRollover) {
            OcrPlausibilityStatus.PLAUSIBLE
        } else {
            OcrPlausibilityStatus.WARNING
        }
    }

    fun freezeCurrentCandidate() {
        internalState.update { it.copy(isFrozen = true) }
    }

    /**
     * Clears any frozen photo / gallery preview and returns to live camera preview (ready to snap
     * again in [OcrScanMode.PHOTO] or continuously scanning in [OcrScanMode.LIVE]).
     */
    fun resumeLiveScanning() {
        stabilizer.reset()
        internalState.update {
            it.copy(
                isFrozen = false,
                isEditingManualValue = false,
                manualEditText = "",
                manualEditStatus = null,
                isAnalyzingStill = false,
                frozenPreviewBitmap = null,
                isFromGallery = false,
                galleryError = false,
                stabilityState = if (it.scanMode == OcrScanMode.LIVE) OcrStabilityState.SCANNING else OcrStabilityState.IDLE,
                consistentHitCount = 0,
                selectedCandidate = if (it.scanMode == OcrScanMode.PHOTO) null else it.selectedCandidate,
                alternativeCandidates = if (it.scanMode == OcrScanMode.PHOTO) emptyList() else it.alternativeCandidates,
            )
        }
    }

    fun toggleAttachProofPhoto(enabled: Boolean) {
        val oldPhoto = internalState.value.stagedPhotoPath
        internalState.update {
            it.copy(
                attachProofPhoto = enabled,
                stagedPhotoPath = if (enabled) it.stagedPhotoPath else null,
            )
        }
        if (!enabled && oldPhoto != null) {
            viewModelScope.launch {
                readingPhotoStore.discardPendingPhoto(oldPhoto)
            }
        }
    }

    fun updateCameraCapabilities(
        hasFlashUnit: Boolean,
        minZoomRatio: Float,
        maxZoomRatio: Float,
    ) {
        val clampedMax = maxZoomRatio.coerceIn(minZoomRatio.coerceAtLeast(1f), MAX_SCANNER_ZOOM_RATIO)
        internalState.update {
            it.copy(
                hasFlashUnit = hasFlashUnit,
                minZoomRatio = minZoomRatio.coerceAtLeast(1f),
                maxZoomRatio = clampedMax,
                zoomRatio = it.zoomRatio.coerceIn(minZoomRatio.coerceAtLeast(1f), clampedMax),
                cameraError = false,
            )
        }
    }

    fun setTorchEnabled(enabled: Boolean) {
        internalState.update { it.copy(torchEnabled = enabled && it.hasFlashUnit) }
    }

    fun setZoomRatio(ratio: Float) {
        internalState.update {
            it.copy(zoomRatio = ratio.coerceIn(it.minZoomRatio, it.maxZoomRatio))
        }
    }

    fun toggleDebugOverlay() {
        internalState.update { state ->
            val nextEnabled = !state.debugOverlayEnabled
            state.copy(
                debugOverlayEnabled = nextEnabled,
                debugSnapshot = if (nextEnabled) state.debugSnapshot else null,
            )
        }
    }

    fun onCameraError() {
        internalState.update { it.copy(cameraError = true, torchEnabled = false, isAnalyzingStill = false) }
    }

    /**
     * Produces the confirmed hand-off payload for `QuickReadingBottomSheet` and transfers ownership
     * of any staged pending proof photo to `DashboardViewModel`.
     */
    fun buildTransferResult(): OcrScanTransferResult? {
        val current = internalState.value
        val activeRegId = resolveActiveRegisterId(current)
        val mergedValues = current.capturedValuesByRegister.toMutableMap()
        if (activeRegId != null) {
            if (current.isEditingManualValue) {
                val parsedManual = GermanNumberFormat.parseDecimal(current.manualEditText)
                    ?.takeIf { it >= BigDecimal.ZERO }
                if (parsedManual != null) {
                    mergedValues[activeRegId] = GermanNumberFormat.formatInputDecimal(parsedManual)
                } else {
                    mergedValues.remove(activeRegId)
                }
            } else {
                val candidate = current.selectedCandidate
                if (candidate != null) {
                    mergedValues[activeRegId] = GermanNumberFormat.formatInputDecimal(candidate.value)
                }
            }
        }
        if (mergedValues.isEmpty()) return null

        val photoToTransfer = if (current.attachProofPhoto) current.stagedPhotoPath else null
        photoHandedOff = photoToTransfer != null

        return OcrScanTransferResult(
            meterId = meterId,
            valuesByRegisterId = mergedValues,
            pendingPhotoPath = photoToTransfer,
        )
    }

    fun discardSessionPhoto() {
        val path = internalState.value.stagedPhotoPath ?: return
        if (photoHandedOff) return
        internalState.update { it.copy(stagedPhotoPath = null) }
        viewModelScope.launch {
            readingPhotoStore.discardPendingPhoto(path)
        }
    }

    override fun onCleared() {
        super.onCleared()
        val path = internalState.value.stagedPhotoPath
        if (!photoHandedOff && path != null) {
            // Fire-and-forget cleanup using a fresh scope since viewModelScope is cancelled in onCleared.
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                readingPhotoStore.discardPendingPhoto(path)
            }
        }
    }

    private fun resolveActiveRegisterId(state: OcrInternalState): Long? {
        val targets = latestTargets.value
        return state.selectedRegisterId?.takeIf { id -> targets.any { it.registerId == id } }
            ?: targets.firstOrNull()?.registerId
    }

    private fun resolveActiveTarget(state: OcrInternalState): OcrRegisterTarget? {
        val targets = latestTargets.value
        val id = resolveActiveRegisterId(state) ?: return null
        return targets.firstOrNull { it.registerId == id }
    }

    private fun compactDebugText(rawText: String): String {
        val sb = StringBuilder(rawText.length.coerceAtMost(MAX_DEBUG_RAW_CHARS))
        var prevSpace = true
        for (ch in rawText) {
            if (sb.length >= MAX_DEBUG_RAW_CHARS) break
            if (ch.isWhitespace()) {
                if (!prevSpace) {
                    sb.append(' ')
                    prevSpace = true
                }
            } else if (ch.code >= 0x20 && ch.code != 0x7F) {
                sb.append(ch)
                prevSpace = false
            }
        }
        return sb.toString().trim()
    }

    companion object {
        const val DEFAULT_SCANNER_ZOOM_RATIO: Float = 2f
        const val MAX_SCANNER_ZOOM_RATIO: Float = 4f
        private const val MAX_DEBUG_RAW_CHARS: Int = 80
        private const val MAX_MANUAL_EDIT_CHARS: Int = 16
    }
}
