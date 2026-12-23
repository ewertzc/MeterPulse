package com.meterpulse.app.ui.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meterpulse.app.domain.analytics.AnalyticsEmptyState
import com.meterpulse.app.domain.analytics.AnalyticsGranularity
import com.meterpulse.app.domain.analytics.AnalyticsMetric
import com.meterpulse.app.domain.analytics.AnalyticsScope
import com.meterpulse.app.domain.analytics.AnalyticsSnapshot
import com.meterpulse.app.domain.analytics.BuildAnalyticsSnapshotUseCase
import com.meterpulse.app.domain.repository.ContractRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

enum class AnalyticsOverlayMode(val labelDe: String) {
    NONE("Nur Balken"),
    PRIOR_YEAR("Vorjahr"),
    DAILY_AVERAGE("Ø/Tag-Linie"),
}

data class AnalyticsFilterState(
    val selectedScope: AnalyticsScope? = null,
    val granularity: AnalyticsGranularity = AnalyticsGranularity.MONTHLY,
    val metric: AnalyticsMetric = AnalyticsMetric.CONSUMPTION,
    val overlayMode: AnalyticsOverlayMode = AnalyticsOverlayMode.NONE,
)

data class AnalyticsUiState(
    val isLoading: Boolean = true,
    val snapshot: AnalyticsSnapshot,
    val overlayMode: AnalyticsOverlayMode = AnalyticsOverlayMode.NONE,
)

@HiltViewModel
class AnalyticsViewModel @Inject constructor(
    meterRepository: MeterRepository,
    readingRepository: ReadingRepository,
    contractRepository: ContractRepository,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val filterState = MutableStateFlow(AnalyticsFilterState())

    val uiState: StateFlow<AnalyticsUiState> = combine(
        meterRepository.observeAllMetersWithRegisters(),
        readingRepository.observeAllReadings(),
        contractRepository.observeAllContractsWithPeriods(),
        meterRepository.observeAllReplacements(),
        filterState,
    ) { meters, readings, contracts, replacements, filter ->
        val snapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = meters,
            allReadings = readings,
            allContracts = contracts,
            allReplacements = replacements,
            selectedScope = filter.selectedScope,
            granularity = filter.granularity,
            requestedMetric = filter.metric,
            asOfDate = timeProvider.today(),
        )
        AnalyticsUiState(
            isLoading = false,
            snapshot = snapshot,
            overlayMode = filter.overlayMode,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AnalyticsUiState(
            isLoading = true,
            snapshot = AnalyticsSnapshot(
                filterOptions = emptyList(),
                selectedScope = AnalyticsScope.AllTotalCosts,
                selectedMeterId = null,
                selectedSupplyPointName = null,
                selectedMedium = null,
                selectedMeterType = null,
                granularity = AnalyticsGranularity.MONTHLY,
                requestedMetric = AnalyticsMetric.CONSUMPTION,
                effectiveMetric = AnalyticsMetric.CONSUMPTION,
                isCostOnlyScope = false,
                primaryUnit = null,
                secondaryUnit = null,
                usesCurrencyPrimary = false,
                isDualTariffSplit = false,
                windowRange = null,
                buckets = emptyList(),
                kpis = null,
                pvBalance = null,
                events = emptyList(),
                hasPriorYearData = false,
                includedSupplyPointsInTotalCosts = 0,
                missingContractSupplyPointNames = emptyList(),
                emptyState = AnalyticsEmptyState.NO_METERS,
                asOfDate = timeProvider.today(),
            ),
            overlayMode = AnalyticsOverlayMode.NONE,
        ),
    )

    fun selectScope(scope: AnalyticsScope) {
        filterState.update { current ->
            current.copy(selectedScope = scope)
        }
    }

    fun openTotalCosts() {
        filterState.update { current ->
            current.copy(
                selectedScope = AnalyticsScope.AllTotalCosts,
                metric = AnalyticsMetric.COST,
            )
        }
    }

    fun openForSupplyPoint(supplyPointId: Long) {
        filterState.update { current ->
            current.copy(
                selectedScope = AnalyticsScope.SupplyPoint(supplyPointId),
                metric = AnalyticsMetric.CONSUMPTION,
            )
        }
    }

    fun selectGranularity(granularity: AnalyticsGranularity) {
        filterState.update { current ->
            val nextOverlay = if (
                granularity == AnalyticsGranularity.YEARLY &&
                current.overlayMode == AnalyticsOverlayMode.PRIOR_YEAR
            ) {
                AnalyticsOverlayMode.NONE
            } else {
                current.overlayMode
            }
            current.copy(
                granularity = granularity,
                overlayMode = nextOverlay,
            )
        }
    }

    fun selectMetric(metric: AnalyticsMetric) {
        filterState.update { current ->
            val nextScope = if (
                metric == AnalyticsMetric.CONSUMPTION &&
                current.selectedScope == AnalyticsScope.AllTotalCosts
            ) {
                null
            } else {
                current.selectedScope
            }
            current.copy(
                selectedScope = nextScope,
                metric = metric,
            )
        }
    }

    fun toggleOverlay(mode: AnalyticsOverlayMode) {
        filterState.update { current ->
            if (current.granularity == AnalyticsGranularity.YEARLY && mode == AnalyticsOverlayMode.PRIOR_YEAR) {
                return@update current
            }
            val next = if (current.overlayMode == mode) {
                AnalyticsOverlayMode.NONE
            } else {
                mode
            }
            current.copy(overlayMode = next)
        }
    }
}
