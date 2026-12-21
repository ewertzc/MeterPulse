package com.meterpulse.app.ui.report

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meterpulse.app.data.report.AnnualReportPdfExporter
import com.meterpulse.app.data.report.PdfExportResult
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.report.AnnualReportData
import com.meterpulse.app.domain.report.BuildAnnualReportUseCase
import com.meterpulse.app.domain.report.ReportComparisonSpec
import com.meterpulse.app.domain.report.ReportPeriodSpec
import com.meterpulse.app.domain.report.ReportScope
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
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

data class ReportMeterOption(
    val meterId: Long,
    val meterName: String,
    val meterType: MeterType,
)

data class AnnualReportSheetState(
    val isVisible: Boolean = false,
    val isExporting: Boolean = false,
    val selectedPeriod: ReportPeriodSpec = ReportPeriodSpec.CurrentBillingCycle,
    val selectedScope: ReportScope = ReportScope.AllActiveMeters,
    val availableYears: List<Int> = emptyList(),
    val availableComparisonYears: List<Int> = emptyList(),
    val selectedComparisonYears: Set<Int> = emptySet(),
    val comparePreviousCycle: Boolean = false,
    val hasPreviousCycleData: Boolean = false,
    val activeMeters: List<ReportMeterOption> = emptyList(),
    val suggestedFileName: String = "MeterPulse-Report.pdf",
) {
    val canExport: Boolean
        get() = !isExporting && activeMeters.isNotEmpty()

    val allComparisonYearsSelected: Boolean
        get() = availableComparisonYears.isNotEmpty() &&
            availableComparisonYears.all { it in selectedComparisonYears }

    val effectiveComparisonSpec: ReportComparisonSpec
        get() = when (selectedPeriod) {
            is ReportPeriodSpec.CalendarYear -> {
                val filtered = selectedComparisonYears.filter { it != selectedPeriod.year }.toSet()
                if (filtered.isEmpty()) ReportComparisonSpec.None else ReportComparisonSpec.CalendarYears(filtered)
            }

            ReportPeriodSpec.CurrentBillingCycle -> {
                if (comparePreviousCycle) ReportComparisonSpec.PreviousBillingCycle else ReportComparisonSpec.None
            }
        }
}

sealed interface AnnualReportExportEvent {
    data class LaunchSafCreatePdf(val suggestedFileName: String) : AnnualReportExportEvent
    data class LaunchSharePdf(val uri: Uri, val fileName: String) : AnnualReportExportEvent
    data class SavedSuccessfully(val fileName: String) : AnnualReportExportEvent
    data class ExportFailed(val reason: String?) : AnnualReportExportEvent
}

private data class ReportRawInputs(
    val meters: List<MeterWithRegisters> = emptyList(),
    val readings: List<Reading> = emptyList(),
    val contracts: List<ContractWithPeriods> = emptyList(),
)

private data class ReportDialogControls(
    val isVisible: Boolean = false,
    val isExporting: Boolean = false,
    val selectedPeriod: ReportPeriodSpec? = null,
    val selectedScope: ReportScope = ReportScope.AllActiveMeters,
    /** `null` = resolve smart default (`primaryYear - 1` if measured data exists). */
    val selectedComparisonYears: Set<Int>? = null,
    /** `null` = resolve smart default (`true` if previous billing cycle has measured data). */
    val comparePreviousCycle: Boolean? = null,
)

@HiltViewModel
class AnnualReportExportViewModel @Inject constructor(
    meterRepository: MeterRepository,
    readingRepository: ReadingRepository,
    contractRepository: ContractRepository,
    private val exportRepository: AnnualReportPdfExporter,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val controls = MutableStateFlow(ReportDialogControls())
    private val latestInputs = MutableStateFlow(ReportRawInputs())
    private var pendingReportForSaf: AnnualReportData? = null

    private val _events = MutableSharedFlow<AnnualReportExportEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<AnnualReportExportEvent> = _events.asSharedFlow()

    val uiState: StateFlow<AnnualReportSheetState> = combine(
        meterRepository.observeAllMetersWithRegisters(),
        readingRepository.observeAllReadings(),
        contractRepository.observeAllContractsWithPeriods(),
        controls,
    ) { meters, readings, contracts, ctrl ->
        latestInputs.value = ReportRawInputs(meters = meters, readings = readings, contracts = contracts)
        val today = timeProvider.today()
        val years = BuildAnnualReportUseCase.discoverAvailableYears(readings, today)
        val activeMeters = meters
            .filter { it.meter.isActive }
            .sortedWith(
                compareBy<MeterWithRegisters>(
                    { it.meter.meterType.primaryMedium.ordinal },
                    { it.meter.name.lowercase() },
                    { it.meter.id },
                ),
            )
            .map { ReportMeterOption(it.meter.id, it.meter.name, it.meter.meterType) }

        val effectivePeriod = ctrl.selectedPeriod ?: ReportPeriodSpec.CalendarYear(years.firstOrNull() ?: today.year)
        val effectiveScope = when (val s = ctrl.selectedScope) {
            ReportScope.AllActiveMeters -> ReportScope.AllActiveMeters
            is ReportScope.SingleMeter ->
                if (activeMeters.any { it.meterId == s.meterId }) s else ReportScope.AllActiveMeters
        }

        val availableComparisonYears = when (effectivePeriod) {
            is ReportPeriodSpec.CalendarYear -> years.filter { it != effectivePeriod.year }
            ReportPeriodSpec.CurrentBillingCycle -> emptyList()
        }
        val selectedComparisonYears = when (effectivePeriod) {
            is ReportPeriodSpec.CalendarYear -> {
                val raw = ctrl.selectedComparisonYears ?: BuildAnnualReportUseCase.resolveDefaultComparisonYears(
                    allMeters = meters,
                    allReadings = readings,
                    scope = effectiveScope,
                    primaryYear = effectivePeriod.year,
                    availableYears = years,
                    asOfDate = today,
                )
                raw.filter { it in availableComparisonYears }.toSet()
            }

            ReportPeriodSpec.CurrentBillingCycle -> emptySet()
        }

        val hasPrevCycleData = if (activeMeters.isNotEmpty()) {
            BuildAnnualReportUseCase.hasMeasuredDataForPreviousCycle(
                allMeters = meters,
                allReadings = readings,
                allContracts = contracts,
                scope = effectiveScope,
                asOfDate = today,
            )
        } else {
            false
        }
        val comparePreviousCycle = ctrl.comparePreviousCycle ?: hasPrevCycleData

        val effectiveComparisonSpec = when (effectivePeriod) {
            is ReportPeriodSpec.CalendarYear ->
                if (selectedComparisonYears.isEmpty()) {
                    ReportComparisonSpec.None
                } else {
                    ReportComparisonSpec.CalendarYears(selectedComparisonYears)
                }

            ReportPeriodSpec.CurrentBillingCycle ->
                if (comparePreviousCycle) {
                    ReportComparisonSpec.PreviousBillingCycle
                } else {
                    ReportComparisonSpec.None
                }
        }

        val singleMeterName = (effectiveScope as? ReportScope.SingleMeter)?.let { scope ->
            activeMeters.firstOrNull { it.meterId == scope.meterId }?.meterName
        }

        AnnualReportSheetState(
            isVisible = ctrl.isVisible,
            isExporting = ctrl.isExporting,
            selectedPeriod = effectivePeriod,
            selectedScope = effectiveScope,
            availableYears = years,
            availableComparisonYears = availableComparisonYears,
            selectedComparisonYears = selectedComparisonYears,
            comparePreviousCycle = comparePreviousCycle,
            hasPreviousCycleData = hasPrevCycleData,
            activeMeters = activeMeters,
            suggestedFileName = BuildAnnualReportUseCase.buildSuggestedFileName(
                periodSpec = effectivePeriod,
                scope = effectiveScope,
                singleMeterName = singleMeterName,
                asOfDate = today,
                comparisonSpec = effectiveComparisonSpec,
            ),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AnnualReportSheetState(),
    )

    fun openSheet(preselectedMeterId: Long? = null) {
        val today = timeProvider.today()
        val years = BuildAnnualReportUseCase.discoverAvailableYears(latestInputs.value.readings, today)
        val initialPeriod = ReportPeriodSpec.CalendarYear(years.firstOrNull() ?: today.year)
        val initialScope = if (preselectedMeterId != null) {
            ReportScope.SingleMeter(preselectedMeterId)
        } else {
            ReportScope.AllActiveMeters
        }
        controls.value = ReportDialogControls(
            isVisible = true,
            isExporting = false,
            selectedPeriod = initialPeriod,
            selectedScope = initialScope,
            selectedComparisonYears = null,
            comparePreviousCycle = null,
        )
    }

    fun dismissSheet() {
        if (controls.value.isExporting) return
        controls.update { it.copy(isVisible = false) }
    }

    fun selectPeriod(periodSpec: ReportPeriodSpec) {
        controls.update {
            it.copy(
                selectedPeriod = periodSpec,
                selectedComparisonYears = null,
                comparePreviousCycle = null,
            )
        }
    }

    fun toggleComparisonYear(year: Int) {
        val state = uiState.value
        if (state.selectedPeriod !is ReportPeriodSpec.CalendarYear) return
        if (year !in state.availableComparisonYears) return
        val updated = if (year in state.selectedComparisonYears) {
            state.selectedComparisonYears - year
        } else {
            state.selectedComparisonYears + year
        }
        controls.update { it.copy(selectedComparisonYears = updated) }
    }

    fun toggleAllComparisonYears() {
        val state = uiState.value
        if (state.selectedPeriod !is ReportPeriodSpec.CalendarYear) return
        val available = state.availableComparisonYears
        if (available.isEmpty()) return
        val updated = if (state.allComparisonYearsSelected) {
            emptySet()
        } else {
            available.toSet()
        }
        controls.update { it.copy(selectedComparisonYears = updated) }
    }

    fun setComparePreviousCycle(enabled: Boolean) {
        controls.update { it.copy(comparePreviousCycle = enabled) }
    }

    fun selectScope(scope: ReportScope) {
        controls.update { it.copy(selectedScope = scope) }
    }

    fun requestSavePdfViaSaf() {
        val state = uiState.value
        if (!state.canExport) return
        val report = buildCurrentReport(state)
        pendingReportForSaf = report
        viewModelScope.launch {
            _events.emit(AnnualReportExportEvent.LaunchSafCreatePdf(report.suggestedFileName))
        }
    }

    fun onSafDestinationSelected(uri: Uri?) {
        val report = pendingReportForSaf
        pendingReportForSaf = null
        if (uri == null || report == null) return

        viewModelScope.launch {
            controls.update { it.copy(isExporting = true) }
            try {
                when (val result = exportRepository.exportToSafUri(uri, report)) {
                    is PdfExportResult.SavedToSaf -> {
                        controls.update { it.copy(isVisible = false, isExporting = false) }
                        _events.emit(AnnualReportExportEvent.SavedSuccessfully(result.fileName))
                    }
                    is PdfExportResult.Failure -> {
                        controls.update { it.copy(isExporting = false) }
                        _events.emit(AnnualReportExportEvent.ExportFailed(result.reason))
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
        val report = buildCurrentReport(state)

        viewModelScope.launch {
            controls.update { it.copy(isExporting = true) }
            try {
                when (val result = exportRepository.prepareShareablePdf(report)) {
                    is PdfExportResult.ShareReady -> {
                        controls.update { it.copy(isVisible = false, isExporting = false) }
                        _events.emit(
                            AnnualReportExportEvent.LaunchSharePdf(
                                uri = result.uri,
                                fileName = result.fileName,
                            ),
                        )
                    }
                    is PdfExportResult.Failure -> {
                        controls.update { it.copy(isExporting = false) }
                        _events.emit(AnnualReportExportEvent.ExportFailed(result.reason))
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

    private fun buildCurrentReport(state: AnnualReportSheetState): AnnualReportData {
        val inputs = latestInputs.value
        return BuildAnnualReportUseCase.build(
            allMeters = inputs.meters,
            allReadings = inputs.readings,
            allContracts = inputs.contracts,
            periodSpec = state.selectedPeriod,
            scope = state.selectedScope,
            asOfDate = timeProvider.today(),
            comparisonSpec = state.effectiveComparisonSpec,
        )
    }
}
