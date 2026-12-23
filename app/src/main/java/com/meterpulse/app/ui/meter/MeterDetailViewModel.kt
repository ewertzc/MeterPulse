package com.meterpulse.app.ui.meter

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.meterpulse.app.domain.math.BalconySolarSavingsCalculator
import com.meterpulse.app.domain.math.BalconySolarSummary
import com.meterpulse.app.domain.math.ConsumptionInterpolator
import com.meterpulse.app.domain.math.ConsumptionOutlierDetector
import com.meterpulse.app.domain.math.ConsumptionTimeline
import com.meterpulse.app.domain.math.InstallationDateValidationResult
import com.meterpulse.app.domain.math.MeterInstallationDateValidator
import com.meterpulse.app.domain.math.OutlierAssessment
import com.meterpulse.app.domain.math.PlausibilityReport
import com.meterpulse.app.domain.math.PrepaymentProjectionEngine
import com.meterpulse.app.domain.math.PrepaymentRecommendation
import com.meterpulse.app.domain.math.ReadingPlausibilityChecker
import com.meterpulse.app.domain.math.RegisterReadingSegment
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterReplacement
import com.meterpulse.app.domain.model.MeterReplacementRequest
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.ReplacementRegisterSpec
import com.meterpulse.app.domain.ocr.ReadingPhotoStore
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.domain.usecase.BuildDashboardSnapshotUseCase
import com.meterpulse.app.domain.usecase.BuildMeterDetailInsightsUseCase
import com.meterpulse.app.domain.usecase.MeterDetailInsights
import com.meterpulse.app.domain.usecase.ReadingHistoryItem
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.navigation.MeterPulseDestination
import dagger.hilt.android.lifecycle.HiltViewModel
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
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

data class EditReadingSheetState(
    val reading: Reading,
    val registerRole: RegisterRole,
    val unit: MeasurementUnit,
    val rolloverDigits: Int?,
    val readingDate: LocalDate,
    val valueText: String,
    val isRollover: Boolean,
    val note: String,
    val reportedToProvider: Boolean,
    val parseError: String? = null,
    val plausibilityReport: PlausibilityReport? = null,
    val isSaving: Boolean = false,
    val pendingOutlier: OutlierAssessment? = null,
) {
    val canSave: Boolean
        get() = !isSaving &&
            valueText.isNotBlank() &&
            parseError == null &&
            plausibilityReport?.hasErrors != true
}

data class EditMeterSheetState(
    val name: String,
    val meterNumber: String,
    val location: String,
    val rolloverDigitsText: String,
    val installedOn: LocalDate? = null,
    val removedOn: LocalDate? = null,
    val earliestReadingDate: LocalDate? = null,
    val predecessorRemovedOn: LocalDate? = null,
    val maxSelectableDate: LocalDate = LocalDate.now(),
    val initialPickerDate: LocalDate = LocalDate.now(),
    val dateValidation: InstallationDateValidationResult = InstallationDateValidationResult(),
    val nameError: String? = null,
    val meterNumberError: String? = null,
    val rolloverError: String? = null,
    val isSaving: Boolean = false,
)

data class MeterReplacementSheetState(
    val removedOn: LocalDate,
    val installedOn: LocalDate,
    val newMeterName: String,
    val newMeterType: MeterType,
    val newMeterNumber: String = "",
    val newLocation: String = "",
    val newRolloverDigitsText: String = "",
    val oldClosingTexts: Map<Long, String> = emptyMap(),
    val newOpeningTexts: Map<RegisterRole, String> = emptyMap(),
    val note: String = "",
    val reportedToProvider: Boolean = true,
    val errorMessage: String? = null,
    val isSaving: Boolean = false,
)

data class MeterDetailUiState(
    val isLoading: Boolean = true,
    val meterWithRegisters: MeterWithRegisters? = null,
    val history: List<ReadingHistoryItem> = emptyList(),
    val insights: MeterDetailInsights = MeterDetailInsights(),
    val canOpenAnalytics: Boolean = false,
    val replacements: List<MeterReplacement> = emptyList(),
    val prepaymentRecommendation: PrepaymentRecommendation? = null,
    val balconySolarSummary: BalconySolarSummary? = null,
    val editReadingSheet: EditReadingSheetState? = null,
    val pendingDeleteReading: ReadingHistoryItem? = null,
    val editMeterSheet: EditMeterSheetState? = null,
    val replacementSheet: MeterReplacementSheetState? = null,
    val showArchiveConfirmDialog: Boolean = false,
)

sealed interface MeterDetailEvent {
    data class ShowSnackbar(val message: String) : MeterDetailEvent
    data class NavigateToReplacedMeter(val newMeterId: Long) : MeterDetailEvent
    data object NavigateBack : MeterDetailEvent
}

private data class MeterDetailOverlayState(
    val selectedActivityYear: Int? = null,
    val selectedMonthFilter: YearMonth? = null,
    val editReadingSheet: EditReadingSheetState? = null,
    val pendingDeleteReading: ReadingHistoryItem? = null,
    val editMeterSheet: EditMeterSheetState? = null,
    val replacementSheet: MeterReplacementSheetState? = null,
    val showArchiveConfirmDialog: Boolean = false,
)

@HiltViewModel
class MeterDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val meterRepository: MeterRepository,
    private val readingRepository: ReadingRepository,
    private val contractRepository: ContractRepository,
    private val readingPhotoStore: ReadingPhotoStore,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    val meterId: Long = savedStateHandle.get<Long>("meterId")
        ?: savedStateHandle.toRoute<MeterPulseDestination.MeterDetail>().meterId

    private val overlayState = MutableStateFlow(MeterDetailOverlayState())
    private val latestMeter = MutableStateFlow<MeterWithRegisters?>(null)
    private val latestReadings = MutableStateFlow<List<Reading>>(emptyList())

    private val _events = MutableSharedFlow<MeterDetailEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<MeterDetailEvent> = _events.asSharedFlow()

    val uiState: StateFlow<MeterDetailUiState> = combine(
        meterRepository.observeAllMetersWithRegisters(),
        readingRepository.observeAllReadings(),
        contractRepository.observeAllContractsWithPeriods(),
        overlayState,
    ) { allMeters, allReadings, allContracts, overlay ->
        val meter = allMeters.firstOrNull { it.meter.id == meterId }
        val meterRegisterIds = meter?.registers?.mapTo(HashSet()) { it.id }.orEmpty()
        val meterReadings = if (meterRegisterIds.isEmpty()) {
            emptyList()
        } else {
            allReadings.filter { it.registerId in meterRegisterIds }
        }
        latestMeter.value = meter
        latestReadings.value = meterReadings
        val history = if (meter != null) {
            BuildDashboardSnapshotUseCase.buildMeterHistory(meter, meterReadings)
        } else {
            emptyList()
        }
        val isBalconySolar = meter?.meter?.meterType?.isBalconySolar == true
        val spMeters = if (meter != null) {
            allMeters.filter { it.meter.supplyPointId == meter.meter.supplyPointId }
        } else {
            emptyList()
        }
        val spContracts = if (meter != null) {
            allContracts.filter { it.contract.supplyPointId == meter.meter.supplyPointId }
        } else {
            emptyList()
        }
        val today = timeProvider.today()
        val chartScopeMeters = when {
            meter == null -> emptyList()
            meter.meter.isActive -> spMeters
            else -> listOf(meter)
        }
        val chartTimelinesByRole = if (chartScopeMeters.isNotEmpty()) {
            buildTimelinesByRole(chartScopeMeters, allReadings)
        } else {
            emptyMap()
        }
        val spTimelinesByRole = if (meter != null && meter.meter.isActive) {
            chartTimelinesByRole
        } else if (spMeters.isNotEmpty()) {
            buildTimelinesByRole(spMeters, allReadings)
        } else {
            emptyMap()
        }
        val insights = if (meter != null) {
            BuildMeterDetailInsightsUseCase.build(
                meterWithRegisters = meter,
                meterReadings = meterReadings,
                chartScopeMeters = chartScopeMeters,
                chartTimelinesByRole = chartTimelinesByRole,
                allReadings = allReadings,
                history = history,
                asOfDate = today,
                selectedActivityYear = overlay.selectedActivityYear,
                selectedMonthFilter = overlay.selectedMonthFilter,
            )
        } else {
            MeterDetailInsights()
        }
        val canOpenAnalytics = spMeters.any { it.meter.isActive }
        val balconySolarSummary = if (meter != null && isBalconySolar) {
            BalconySolarSavingsCalculator.buildSummary(
                timeline = spTimelinesByRole[RegisterRole.SOLAR_GENERATION],
                balconySolarContracts = spContracts,
                allMeters = allMeters,
                allContracts = allContracts,
                asOfDate = today,
            )
        } else {
            null
        }
        val recommendation = if (meter != null && meter.meter.isActive && !isBalconySolar) {
            if (spContracts.any { it.contract.isActive }) {
                PrepaymentProjectionEngine.projectBillingCycle(
                    meterType = meter.meter.meterType,
                    timelinesByRole = spTimelinesByRole,
                    contracts = spContracts,
                    asOfDate = today,
                ).prepaymentRecommendation
            } else {
                null
            }
        } else {
            null
        }
        MeterDetailUiState(
            isLoading = false,
            meterWithRegisters = meter,
            history = history,
            insights = insights,
            canOpenAnalytics = canOpenAnalytics,
            prepaymentRecommendation = recommendation,
            balconySolarSummary = balconySolarSummary,
            editReadingSheet = overlay.editReadingSheet,
            pendingDeleteReading = overlay.pendingDeleteReading,
            editMeterSheet = overlay.editMeterSheet,
            replacementSheet = overlay.replacementSheet,
            showArchiveConfirmDialog = overlay.showArchiveConfirmDialog,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MeterDetailUiState(),
    )

    fun selectActivityYear(year: Int) {
        overlayState.update { current ->
            val nextMonth = current.selectedMonthFilter?.takeIf { it.year == year }
            current.copy(
                selectedActivityYear = year,
                selectedMonthFilter = nextMonth,
            )
        }
    }

    fun toggleMonthFilter(yearMonth: YearMonth) {
        overlayState.update { current ->
            val nextMonth = if (current.selectedMonthFilter == yearMonth) null else yearMonth
            current.copy(
                selectedActivityYear = yearMonth.year,
                selectedMonthFilter = nextMonth,
            )
        }
    }

    fun clearMonthFilter() {
        overlayState.update { it.copy(selectedMonthFilter = null) }
    }

    fun openEditReading(item: ReadingHistoryItem) {
        val meter = latestMeter.value ?: return
        val rolloverDigits = item.register.effectiveRolloverDigits(meter.meter.rolloverDigits)
        val initial = EditReadingSheetState(
            reading = item.reading,
            registerRole = item.register.role,
            unit = item.register.unit,
            rolloverDigits = rolloverDigits,
            readingDate = item.reading.readingDate,
            valueText = GermanNumberFormat.formatInputDecimal(item.reading.value),
            isRollover = item.reading.isRollover,
            note = item.reading.note.orEmpty(),
            reportedToProvider = item.reading.reportedToProvider,
        )
        overlayState.update {
            it.copy(editReadingSheet = evaluateEditReading(initial))
        }
    }

    fun dismissEditReading() {
        overlayState.update { it.copy(editReadingSheet = null) }
    }

    fun updateEditReadingValue(rawValue: String) {
        overlayState.update { overlay ->
            val current = overlay.editReadingSheet ?: return@update overlay
            overlay.copy(editReadingSheet = evaluateEditReading(current.copy(valueText = rawValue)))
        }
    }

    fun updateEditReadingDate(date: LocalDate) {
        overlayState.update { overlay ->
            val current = overlay.editReadingSheet ?: return@update overlay
            overlay.copy(editReadingSheet = evaluateEditReading(current.copy(readingDate = date)))
        }
    }

    fun updateEditReadingRollover(isRollover: Boolean) {
        overlayState.update { overlay ->
            val current = overlay.editReadingSheet ?: return@update overlay
            overlay.copy(editReadingSheet = evaluateEditReading(current.copy(isRollover = isRollover)))
        }
    }

    fun updateEditReadingNote(note: String) {
        overlayState.update { overlay ->
            val current = overlay.editReadingSheet ?: return@update overlay
            overlay.copy(editReadingSheet = current.copy(note = note))
        }
    }

    fun updateEditReadingReported(reported: Boolean) {
        overlayState.update { overlay ->
            val current = overlay.editReadingSheet ?: return@update overlay
            overlay.copy(editReadingSheet = current.copy(reportedToProvider = reported))
        }
    }

    fun dismissEditReadingOutlierDialog() {
        overlayState.update { overlay ->
            val current = overlay.editReadingSheet ?: return@update overlay
            overlay.copy(editReadingSheet = current.copy(pendingOutlier = null))
        }
    }

    fun confirmEditReadingSaveDespiteOutlier() {
        saveEditedReading(ignoreOutlierWarning = true)
    }

    fun saveEditedReading(ignoreOutlierWarning: Boolean = false) {
        val sheet = overlayState.value.editReadingSheet ?: return
        if (!sheet.canSave) return
        val parsed = GermanNumberFormat.parseDecimal(sheet.valueText) ?: return

        if (!ignoreOutlierWarning) {
            val sameRegisterReadings = latestReadings.value.filter { it.registerId == sheet.reading.registerId }
            val outlier = ConsumptionOutlierDetector.evaluateCandidate(
                candidateDate = sheet.readingDate,
                candidateValue = parsed,
                isRolloverMarked = sheet.isRollover,
                existingRegisterReadings = sameRegisterReadings,
                registerRole = sheet.registerRole,
                rolloverDigits = sheet.rolloverDigits,
                editingReadingId = sheet.reading.id,
            )
            if (outlier != null) {
                overlayState.update { overlay ->
                    overlay.copy(editReadingSheet = sheet.copy(pendingOutlier = outlier))
                }
                return
            }
        }

        overlayState.update { overlay ->
            overlay.copy(editReadingSheet = sheet.copy(isSaving = true, pendingOutlier = null))
        }

        val updated = sheet.reading.copy(
            readingDate = sheet.readingDate,
            value = parsed,
            isRollover = sheet.isRollover,
            note = sheet.note.trim().ifBlank { null },
            reportedToProvider = sheet.reportedToProvider,
        )

        viewModelScope.launch {
            runCatching {
                readingRepository.upsertReading(updated)
            }.onSuccess {
                overlayState.update { it.copy(editReadingSheet = null) }
                _events.emit(MeterDetailEvent.ShowSnackbar("Ablesung aktualisiert."))
            }.onFailure { error ->
                overlayState.update { overlay ->
                    overlay.copy(
                        editReadingSheet = overlay.editReadingSheet?.copy(
                            isSaving = false,
                            parseError = error.message ?: "Aktualisierung fehlgeschlagen.",
                        ),
                    )
                }
            }
        }
    }

    fun requestDeleteReading(item: ReadingHistoryItem) {
        overlayState.update { it.copy(pendingDeleteReading = item) }
    }

    fun dismissDeleteReading() {
        overlayState.update { it.copy(pendingDeleteReading = null) }
    }

    fun confirmDeleteReading() {
        val target = overlayState.value.pendingDeleteReading ?: return
        overlayState.update { it.copy(pendingDeleteReading = null) }
        viewModelScope.launch {
            runCatching {
                readingRepository.deleteReading(target.reading.id)
                val photoPath = target.reading.photoPath
                if (!photoPath.isNullOrBlank() && readingRepository.countReadingsWithPhotoPath(photoPath) == 0) {
                    readingPhotoStore.deleteCommittedPhoto(photoPath)
                }
            }.onSuccess {
                _events.emit(MeterDetailEvent.ShowSnackbar("Ablesung gelöscht."))
            }.onFailure { error ->
                _events.emit(MeterDetailEvent.ShowSnackbar(error.message ?: "Löschen fehlgeschlagen."))
            }
        }
    }

    fun openEditMeterSheet() {
        val mwr = latestMeter.value ?: return
        val meter = mwr.meter
        val today = timeProvider.today()
        val meterRegisterIds = mwr.registers.mapTo(HashSet()) { it.id }
        val earliestReading = MeterInstallationDateValidator.findEarliestReadingDate(
            meterRegisterIds = meterRegisterIds,
            allReadings = latestReadings.value,
        )
        val predecessorRemoved = MeterInstallationDateValidator.findPredecessorRemovedOn(
            meterId = meter.id,
            replacements = uiState.value.replacements,
        )
        val maxSelectable = MeterInstallationDateValidator.resolveMaxSelectableDate(
            asOfDate = today,
            removedOn = meter.removedOn,
        )
        val initialPicker = MeterInstallationDateValidator.resolveInitialPickerDate(
            currentInstalledOn = meter.installedOn,
            earliestReadingDate = earliestReading,
            asOfDate = today,
            removedOn = meter.removedOn,
        )
        val validation = MeterInstallationDateValidator.validate(
            candidateInstalledOn = meter.installedOn,
            asOfDate = today,
            removedOn = meter.removedOn,
            earliestReadingDate = earliestReading,
            predecessorRemovedOn = predecessorRemoved,
        )
        overlayState.update {
            it.copy(
                editMeterSheet = EditMeterSheetState(
                    name = meter.name,
                    meterNumber = meter.meterNumber,
                    location = meter.location.orEmpty(),
                    rolloverDigitsText = meter.rolloverDigits?.toString().orEmpty(),
                    installedOn = meter.installedOn,
                    removedOn = meter.removedOn,
                    earliestReadingDate = earliestReading,
                    predecessorRemovedOn = predecessorRemoved,
                    maxSelectableDate = maxSelectable,
                    initialPickerDate = initialPicker,
                    dateValidation = validation,
                ),
            )
        }
    }

    fun dismissEditMeterSheet() {
        overlayState.update { it.copy(editMeterSheet = null) }
    }

    fun updateEditMeterName(value: String) {
        overlayState.update { o -> o.copy(editMeterSheet = o.editMeterSheet?.copy(name = value, nameError = null)) }
    }

    fun updateEditMeterNumber(value: String) {
        overlayState.update { o ->
            o.copy(editMeterSheet = o.editMeterSheet?.copy(meterNumber = value, meterNumberError = null))
        }
    }

    fun updateEditMeterLocation(value: String) {
        overlayState.update { o -> o.copy(editMeterSheet = o.editMeterSheet?.copy(location = value)) }
    }

    fun updateEditMeterRollover(value: String) {
        overlayState.update { o ->
            o.copy(editMeterSheet = o.editMeterSheet?.copy(rolloverDigitsText = value, rolloverError = null))
        }
    }

    fun updateEditMeterInstalledOn(date: LocalDate) {
        val today = timeProvider.today()
        overlayState.update { o ->
            val current = o.editMeterSheet ?: return@update o
            val validation = MeterInstallationDateValidator.validate(
                candidateInstalledOn = date,
                asOfDate = today,
                removedOn = current.removedOn,
                earliestReadingDate = current.earliestReadingDate,
                predecessorRemovedOn = current.predecessorRemovedOn,
            )
            o.copy(
                editMeterSheet = current.copy(
                    installedOn = date,
                    dateValidation = validation,
                ),
            )
        }
    }

    fun applyEarliestReadingAsInstalledOn() {
        val earliest = overlayState.value.editMeterSheet?.earliestReadingDate ?: return
        updateEditMeterInstalledOn(earliest)
    }

    fun saveEditedMeter() {
        val sheet = overlayState.value.editMeterSheet ?: return
        val existing = latestMeter.value?.meter ?: return
        if (sheet.isSaving) return

        val trimmedName = sheet.name.trim()
        val trimmedNumber = sheet.meterNumber.trim()
        val nameError = if (trimmedName.isEmpty()) "Bitte eine Bezeichnung angeben." else null
        val numberError = if (trimmedNumber.isEmpty()) "Bitte eine Zählernummer angeben." else null
        val rolloverDigits: Int?
        val rolloverError: String?
        if (sheet.rolloverDigitsText.isBlank()) {
            rolloverDigits = null
            rolloverError = null
        } else {
            val parsed = GermanNumberFormat.parsePositiveInt(sheet.rolloverDigitsText)
            if (parsed == null || parsed !in 1..12) {
                rolloverDigits = null
                rolloverError = "Gültige Vorkommastellen: 1 bis 12."
            } else {
                rolloverDigits = parsed
                rolloverError = null
            }
        }

        val dateValidation = MeterInstallationDateValidator.validate(
            candidateInstalledOn = sheet.installedOn,
            asOfDate = timeProvider.today(),
            removedOn = existing.removedOn,
            earliestReadingDate = sheet.earliestReadingDate,
            predecessorRemovedOn = sheet.predecessorRemovedOn,
        )

        if (nameError != null || numberError != null || rolloverError != null || !dateValidation.isValid) {
            overlayState.update { o ->
                o.copy(
                    editMeterSheet = sheet.copy(
                        nameError = nameError,
                        meterNumberError = numberError,
                        rolloverError = rolloverError,
                        dateValidation = dateValidation,
                    ),
                )
            }
            return
        }

        overlayState.update { o -> o.copy(editMeterSheet = sheet.copy(isSaving = true)) }

        viewModelScope.launch {
            runCatching {
                meterRepository.updateMeter(
                    existing.copy(
                        name = trimmedName,
                        meterNumber = trimmedNumber,
                        location = sheet.location.trim().ifBlank { null },
                        rolloverDigits = rolloverDigits,
                        installedOn = sheet.installedOn,
                    ),
                )
            }.onSuccess {
                overlayState.update { it.copy(editMeterSheet = null) }
                _events.emit(MeterDetailEvent.ShowSnackbar("Zähler aktualisiert."))
            }.onFailure { error ->
                overlayState.update { o ->
                    o.copy(
                        editMeterSheet = o.editMeterSheet?.copy(
                            isSaving = false,
                            nameError = error.message ?: "Speichern fehlgeschlagen.",
                        ),
                    )
                }
            }
        }
    }

    fun openReplacementWizard() {
        val mwr = latestMeter.value ?: return
        val today = timeProvider.today()
        val readingsByReg = latestReadings.value.groupBy { it.registerId }
        val prefilledClosing = mwr.registers.associate { reg ->
            val lastVal = readingsByReg[reg.id]
                ?.maxWithOrNull(compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }))
                ?.value
            reg.id to (lastVal?.let { GermanNumberFormat.formatInputDecimal(it) } ?: "")
        }
        val defaultOpening = mwr.meter.meterType.defaultRegisterRoles.associateWith { "0" }
        overlayState.update {
            it.copy(
                replacementSheet = MeterReplacementSheetState(
                    removedOn = today,
                    installedOn = today,
                    newMeterName = mwr.meter.name,
                    newMeterType = mwr.meter.meterType,
                    newLocation = mwr.meter.location.orEmpty(),
                    newRolloverDigitsText = mwr.meter.rolloverDigits?.toString().orEmpty(),
                    oldClosingTexts = prefilledClosing,
                    newOpeningTexts = defaultOpening,
                ),
            )
        }
    }

    fun dismissReplacementWizard() {
        overlayState.update { it.copy(replacementSheet = null) }
    }

    fun updateReplacementState(transform: (MeterReplacementSheetState) -> MeterReplacementSheetState) {
        overlayState.update { overlay ->
            val current = overlay.replacementSheet ?: return@update overlay
            overlay.copy(replacementSheet = transform(current).copy(errorMessage = null))
        }
    }

    fun submitMeterReplacement() {
        val sheet = overlayState.value.replacementSheet ?: return
        val oldMwr = latestMeter.value ?: return
        if (sheet.isSaving) return

        val newName = sheet.newMeterName.trim()
        val newNumber = sheet.newMeterNumber.trim()
        if (newName.isEmpty() || newNumber.isEmpty()) {
            overlayState.update { o ->
                o.copy(replacementSheet = sheet.copy(errorMessage = "Bitte Bezeichnung und Zählernummer des neuen Zählers angeben."))
            }
            return
        }
        if (sheet.installedOn.isBefore(sheet.removedOn)) {
            overlayState.update { o ->
                o.copy(replacementSheet = sheet.copy(errorMessage = "Das Einbaudatum darf nicht vor dem Ausbaudatum liegen."))
            }
            return
        }

        val newRolloverDigits = if (sheet.newRolloverDigitsText.isBlank()) {
            null
        } else {
            val parsed = GermanNumberFormat.parsePositiveInt(sheet.newRolloverDigitsText)
            if (parsed == null || parsed !in 1..12) {
                overlayState.update { o ->
                    o.copy(replacementSheet = sheet.copy(errorMessage = "Vorkommastellen müssen zwischen 1 und 12 liegen."))
                }
                return
            }
            parsed
        }

        val oldRegsByRole = oldMwr.registers.associateBy { it.role }
        val newRoles = sheet.newMeterType.defaultRegisterRoles
        val allRoles = (oldMwr.registers.map { it.role } + newRoles).distinct()

        val transfers = mutableListOf<ReplacementRegisterSpec>()
        for (role in allRoles) {
            val oldReg = oldRegsByRole[role]
            val closingText = oldReg?.let { sheet.oldClosingTexts[it.id].orEmpty() }.orEmpty()
            val closingVal = if (closingText.isNotBlank()) {
                val v = GermanNumberFormat.parseDecimal(closingText)
                if (v == null || v < BigDecimal.ZERO) {
                    overlayState.update { o ->
                        o.copy(replacementSheet = sheet.copy(errorMessage = "Ungültiger Endstand für ${role.displayNameDe}."))
                    }
                    return
                }
                v
            } else {
                null
            }

            val hasNewRole = role in newRoles
            val openingText = if (hasNewRole) sheet.newOpeningTexts[role].orEmpty() else ""
            val openingVal = if (openingText.isNotBlank()) {
                val v = GermanNumberFormat.parseDecimal(openingText)
                if (v == null || v < BigDecimal.ZERO) {
                    overlayState.update { o ->
                        o.copy(replacementSheet = sheet.copy(errorMessage = "Ungültiger Startstand für ${role.displayNameDe}."))
                    }
                    return
                }
                v
            } else {
                null
            }

            transfers.add(
                ReplacementRegisterSpec(
                    oldRegisterId = oldReg?.id,
                    oldClosingValue = closingVal,
                    newRole = if (hasNewRole) role else null,
                    newObisCode = if (hasNewRole) role.defaultObisCode else null,
                    newOpeningValue = openingVal,
                    newRolloverDigits = newRolloverDigits,
                    reportedToProvider = sheet.reportedToProvider,
                ),
            )
        }

        overlayState.update { o -> o.copy(replacementSheet = sheet.copy(isSaving = true, errorMessage = null)) }

        val request = MeterReplacementRequest(
            oldMeterId = oldMwr.meter.id,
            newMeterName = newName,
            newMeterType = sheet.newMeterType,
            newMeterNumber = newNumber,
            newLocation = sheet.newLocation.trim().ifBlank { null },
            newRolloverDigits = newRolloverDigits,
            removedOn = sheet.removedOn,
            installedOn = sheet.installedOn,
            note = sheet.note.trim().ifBlank { null },
            recordedAtEpochMillis = timeProvider.nowEpochMillis(),
            registerTransfers = transfers,
        )

        viewModelScope.launch {
            runCatching {
                meterRepository.replaceMeter(request)
            }.onSuccess { replacement ->
                overlayState.update { it.copy(replacementSheet = null) }
                _events.emit(MeterDetailEvent.ShowSnackbar("Zählerwechsel erfolgreich durchgeführt."))
                _events.emit(MeterDetailEvent.NavigateToReplacedMeter(replacement.newMeterId))
            }.onFailure { error ->
                overlayState.update { o ->
                    o.copy(
                        replacementSheet = o.replacementSheet?.copy(
                            isSaving = false,
                            errorMessage = error.message ?: "Zählerwechsel fehlgeschlagen.",
                        ),
                    )
                }
            }
        }
    }

    fun requestArchiveMeter() {
        overlayState.update { it.copy(showArchiveConfirmDialog = true) }
    }

    fun dismissArchiveMeter() {
        overlayState.update { it.copy(showArchiveConfirmDialog = false) }
    }

    fun confirmArchiveMeter() {
        overlayState.update { it.copy(showArchiveConfirmDialog = false) }
        viewModelScope.launch {
            runCatching {
                meterRepository.archiveMeter(meterId = meterId, removedOn = timeProvider.today())
            }.onSuccess {
                _events.emit(MeterDetailEvent.ShowSnackbar("Zähler archiviert."))
                _events.emit(MeterDetailEvent.NavigateBack)
            }.onFailure { error ->
                _events.emit(MeterDetailEvent.ShowSnackbar(error.message ?: "Archivieren fehlgeschlagen."))
            }
        }
    }

    private fun evaluateEditReading(sheet: EditReadingSheetState): EditReadingSheetState {
        if (sheet.valueText.isBlank()) {
            return sheet.copy(parseError = "Bitte einen Zählerstand eingeben.", plausibilityReport = null)
        }
        val parsed = GermanNumberFormat.parseDecimal(sheet.valueText)
            ?: return sheet.copy(parseError = "Ungültiger Zahlenwert.", plausibilityReport = null)

        val regReadings = latestReadings.value.filter { it.registerId == sheet.reading.registerId }
        val report = ReadingPlausibilityChecker.check(
            candidateDate = sheet.readingDate,
            candidateValue = parsed,
            isRolloverMarked = sheet.isRollover,
            existingReadings = regReadings,
            registerRole = sheet.registerRole,
            rolloverDigits = sheet.rolloverDigits,
            asOfDate = timeProvider.today(),
            editingReadingId = sheet.reading.id,
        )
        return sheet.copy(parseError = null, plausibilityReport = report)
    }

    private fun buildTimelinesByRole(
        supplyPointMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
    ): Map<RegisterRole, ConsumptionTimeline> {
        val readingsByRegister = allReadings.groupBy { it.registerId }
        val segmentsByRole = mutableMapOf<RegisterRole, MutableList<RegisterReadingSegment>>()
        for (mwr in supplyPointMeters) {
            for (reg in mwr.registers) {
                val seg = RegisterReadingSegment(
                    registerId = reg.id,
                    role = reg.role,
                    unit = reg.unit,
                    rolloverDigits = reg.effectiveRolloverDigits(mwr.meter.rolloverDigits),
                    readings = readingsByRegister[reg.id].orEmpty(),
                )
                segmentsByRole.getOrPut(reg.role) { mutableListOf() }.add(seg)
            }
        }
        return segmentsByRole.mapValues { (role, segments) ->
            ConsumptionInterpolator.buildTimeline(segments, role.unit)
        }
    }
}
