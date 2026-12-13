package com.meterpulse.app.ui.report

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.domain.usecase.BuildProviderReportChecklistUseCase
import com.meterpulse.app.domain.usecase.ProviderReportChecklistSnapshot
import com.meterpulse.app.domain.usecase.ProviderReportMeterItem
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ProviderReportUiState(
    val isLoading: Boolean = true,
    val snapshot: ProviderReportChecklistSnapshot = ProviderReportChecklistSnapshot(
        items = emptyList(),
        reportedCount = 0,
        totalCount = 0,
        asOfDate = LocalDate.now(),
    ),
)

@HiltViewModel
class ProviderReportViewModel @Inject constructor(
    meterRepository: MeterRepository,
    private val readingRepository: ReadingRepository,
    contractRepository: ContractRepository,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    val uiState: StateFlow<ProviderReportUiState> = combine(
        meterRepository.observeAllMetersWithRegisters(),
        readingRepository.observeAllReadings(),
        contractRepository.observeAllContractsWithPeriods(),
    ) { meters, readings, contracts ->
        ProviderReportUiState(
            isLoading = false,
            snapshot = BuildProviderReportChecklistUseCase.build(
                allMeters = meters,
                allReadings = readings,
                allContracts = contracts,
                asOfDate = timeProvider.today(),
            ),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ProviderReportUiState(
            snapshot = ProviderReportChecklistSnapshot(
                items = emptyList(),
                reportedCount = 0,
                totalCount = 0,
                asOfDate = timeProvider.today(),
            ),
        ),
    )

    /**
     * Marks all latest register readings for [item] as reported or unreported in Room.
     * Supports single-register, HT/NT dual-tariff, and PV bidirectional meters uniformly.
     */
    fun toggleMeterReported(item: ProviderReportMeterItem, reported: Boolean) {
        val targets = item.latestReadings
        if (targets.isEmpty()) return
        viewModelScope.launch {
            readingRepository.updateReportedStatus(
                readings = targets,
                reported = reported,
            )
        }
    }
}
