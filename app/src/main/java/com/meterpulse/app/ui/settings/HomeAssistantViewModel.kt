package com.meterpulse.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meterpulse.app.data.homeassistant.HaConnectionTestResult
import com.meterpulse.app.data.homeassistant.HaDiscoverSensorsResult
import com.meterpulse.app.data.homeassistant.HaSyncExecutionResult
import com.meterpulse.app.data.homeassistant.HomeAssistantSyncRepository
import com.meterpulse.app.domain.homeassistant.HaSensorCandidate
import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import com.meterpulse.app.domain.homeassistant.HaSyncSkipDetail
import com.meterpulse.app.domain.homeassistant.HaTokenValidationError
import com.meterpulse.app.domain.homeassistant.HaTokenValidationResult
import com.meterpulse.app.domain.homeassistant.HaUrlTransportKind
import com.meterpulse.app.domain.homeassistant.HaUrlValidationError
import com.meterpulse.app.domain.homeassistant.HaUrlValidationResult
import com.meterpulse.app.domain.homeassistant.HomeAssistantConfig
import com.meterpulse.app.domain.homeassistant.HomeAssistantUrlValidator
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.repository.MeterRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface HaConnectionBanner {
    data class Connected(val apiMessage: String?) : HaConnectionBanner
    data class Failed(val errorCode: HaSyncErrorCode, val detail: String?) : HaConnectionBanner
}

data class HomeAssistantUiState(
    val config: HomeAssistantConfig = HomeAssistantConfig(),
    val hasStoredToken: Boolean = false,
    val urlInput: String = "",
    val urlTransportKind: HaUrlTransportKind? = null,
    val urlError: HaUrlValidationError? = null,
    val tokenInput: String = "",
    val tokenError: HaTokenValidationError? = null,
    val activeMeters: List<MeterWithRegisters> = emptyList(),
    val discoveredSensors: List<HaSensorCandidate> = emptyList(),
    val hasLoadedSensors: Boolean = false,
    val sensorsTruncated: Boolean = false,
    val connectionBanner: HaConnectionBanner? = null,
    val lastRunSkips: List<HaSyncSkipDetail> = emptyList(),
    val isTestingConnection: Boolean = false,
    val isLoadingSensors: Boolean = false,
    val isSyncing: Boolean = false,
    val isSavingCredentials: Boolean = false,
    val mappingPickerRegisterId: Long? = null,
) {
    val isBusy: Boolean
        get() = isTestingConnection || isLoadingSensors || isSyncing || isSavingCredentials

    val mappedCount: Int
        get() = config.sensorMappings.count { (_, entityId) -> entityId.isNotBlank() }
}

sealed interface HomeAssistantEvent {
    data object CredentialsSaved : HomeAssistantEvent
    data object TokenSaveFailed : HomeAssistantEvent
    data object TokenCleared : HomeAssistantEvent
    data class SensorsLoaded(val count: Int) : HomeAssistantEvent
    data class SensorsLoadFailed(val errorCode: HaSyncErrorCode, val detail: String?) : HomeAssistantEvent
    data class SyncCompleted(val importedCount: Int, val skippedCount: Int) : HomeAssistantEvent
    data class SyncFailed(val errorCode: HaSyncErrorCode, val detail: String?) : HomeAssistantEvent
}

private data class HaDraftState(
    val urlInput: String = "",
    val urlInitialized: Boolean = false,
    val tokenInput: String = "",
    val tokenError: HaTokenValidationError? = null,
    val discoveredSensors: List<HaSensorCandidate> = emptyList(),
    val hasLoadedSensors: Boolean = false,
    val sensorsTruncated: Boolean = false,
    val connectionBanner: HaConnectionBanner? = null,
    val lastRunSkips: List<HaSyncSkipDetail> = emptyList(),
    val isTestingConnection: Boolean = false,
    val isLoadingSensors: Boolean = false,
    val isSyncing: Boolean = false,
    val isSavingCredentials: Boolean = false,
    val mappingPickerRegisterId: Long? = null,
)

@HiltViewModel
class HomeAssistantViewModel @Inject constructor(
    private val syncRepository: HomeAssistantSyncRepository,
    meterRepository: MeterRepository,
) : ViewModel() {

    private val draftFlow = MutableStateFlow(HaDraftState())
    private val _events = MutableSharedFlow<HomeAssistantEvent>()
    val events: SharedFlow<HomeAssistantEvent> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            val initialConfig = syncRepository.observeConfig().first()
            draftFlow.update { current ->
                if (current.urlInitialized) {
                    current
                } else {
                    current.copy(urlInput = initialConfig.baseUrl, urlInitialized = true)
                }
            }
        }
    }

    val uiState: StateFlow<HomeAssistantUiState> = combine(
        syncRepository.observeConfig(),
        syncRepository.observeHasToken(),
        meterRepository.observeActiveMetersWithRegisters(),
        draftFlow,
    ) { config, hasToken, meters, draft ->
        val urlText = if (draft.urlInitialized) draft.urlInput else config.baseUrl
        val urlValidation = if (urlText.isBlank()) {
            null
        } else {
            HomeAssistantUrlValidator.validateUrl(urlText)
        }
        HomeAssistantUiState(
            config = config,
            hasStoredToken = hasToken,
            urlInput = urlText,
            urlTransportKind = (urlValidation as? HaUrlValidationResult.Valid)?.transportKind,
            urlError = (urlValidation as? HaUrlValidationResult.Invalid)?.error,
            tokenInput = draft.tokenInput,
            tokenError = draft.tokenError,
            activeMeters = meters,
            discoveredSensors = draft.discoveredSensors,
            hasLoadedSensors = draft.hasLoadedSensors,
            sensorsTruncated = draft.sensorsTruncated,
            connectionBanner = draft.connectionBanner,
            lastRunSkips = draft.lastRunSkips,
            isTestingConnection = draft.isTestingConnection,
            isLoadingSensors = draft.isLoadingSensors,
            isSyncing = draft.isSyncing,
            isSavingCredentials = draft.isSavingCredentials,
            mappingPickerRegisterId = draft.mappingPickerRegisterId,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeAssistantUiState(),
    )

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            syncRepository.setEnabled(enabled)
        }
    }

    fun setBackgroundSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            syncRepository.setBackgroundSyncEnabled(enabled)
        }
    }

    fun onUrlChanged(value: String) {
        draftFlow.update {
            it.copy(
                urlInput = value,
                urlInitialized = true,
                connectionBanner = null,
            )
        }
    }

    fun onTokenChanged(value: String) {
        draftFlow.update {
            it.copy(
                tokenInput = value,
                tokenError = null,
                connectionBanner = null,
            )
        }
    }

    fun saveConnectionSettings() {
        val snapshot = uiState.value
        val urlValidation = HomeAssistantUrlValidator.validateUrl(snapshot.urlInput)
        if (urlValidation !is HaUrlValidationResult.Valid) {
            return
        }

        val rawToken = snapshot.tokenInput
        val validatedToken = if (rawToken.isNotBlank()) {
            when (val tokenResult = HomeAssistantUrlValidator.validateToken(rawToken)) {
                is HaTokenValidationResult.Valid -> tokenResult.token
                is HaTokenValidationResult.Invalid -> {
                    draftFlow.update { it.copy(tokenError = tokenResult.error) }
                    return
                }
            }
        } else {
            null
        }

        viewModelScope.launch {
            draftFlow.update { it.copy(isSavingCredentials = true) }
            try {
                syncRepository.saveBaseUrl(urlValidation.normalizedBaseUrl)
                if (validatedToken != null) {
                    val saveRes = syncRepository.saveToken(validatedToken)
                    if (saveRes.isFailure) {
                        _events.emit(HomeAssistantEvent.TokenSaveFailed)
                        return@launch
                    }
                }
                draftFlow.update {
                    it.copy(
                        urlInput = urlValidation.normalizedBaseUrl,
                        urlInitialized = true,
                        tokenInput = "",
                        tokenError = null,
                    )
                }
                _events.emit(HomeAssistantEvent.CredentialsSaved)
            } finally {
                draftFlow.update { it.copy(isSavingCredentials = false) }
            }
        }
    }

    fun clearStoredToken() {
        viewModelScope.launch {
            syncRepository.clearToken()
            draftFlow.update {
                it.copy(
                    tokenInput = "",
                    tokenError = null,
                    connectionBanner = null,
                )
            }
            _events.emit(HomeAssistantEvent.TokenCleared)
        }
    }

    fun testConnection() {
        val snapshot = uiState.value
        val urlValidation = HomeAssistantUrlValidator.validateUrl(snapshot.urlInput)
        if (urlValidation !is HaUrlValidationResult.Valid) {
            draftFlow.update {
                it.copy(
                    connectionBanner = HaConnectionBanner.Failed(HaSyncErrorCode.INVALID_URL, null),
                )
            }
            return
        }

        val overrideToken = snapshot.tokenInput.takeIf { it.isNotBlank() }?.let { raw ->
            when (val tokenRes = HomeAssistantUrlValidator.validateToken(raw)) {
                is HaTokenValidationResult.Valid -> tokenRes.token
                is HaTokenValidationResult.Invalid -> {
                    draftFlow.update { it.copy(tokenError = tokenRes.error) }
                    return
                }
            }
        }

        viewModelScope.launch {
            draftFlow.update { it.copy(isTestingConnection = true, connectionBanner = null) }
            try {
                when (
                    val result = syncRepository.testConnection(
                        overrideBaseUrl = urlValidation.normalizedBaseUrl,
                        overrideToken = overrideToken,
                    )
                ) {
                    is HaConnectionTestResult.Success -> {
                        draftFlow.update {
                            it.copy(connectionBanner = HaConnectionBanner.Connected(result.apiMessage))
                        }
                    }

                    is HaConnectionTestResult.Failure -> {
                        draftFlow.update {
                            it.copy(
                                connectionBanner = HaConnectionBanner.Failed(
                                    errorCode = result.errorCode,
                                    detail = result.sanitizedDetail,
                                ),
                            )
                        }
                    }
                }
            } finally {
                draftFlow.update { it.copy(isTestingConnection = false) }
            }
        }
    }

    fun loadCompatibleSensors() {
        val snapshot = uiState.value
        val urlValidation = HomeAssistantUrlValidator.validateUrl(snapshot.urlInput)
        if (urlValidation !is HaUrlValidationResult.Valid) {
            viewModelScope.launch {
                _events.emit(HomeAssistantEvent.SensorsLoadFailed(HaSyncErrorCode.INVALID_URL, null))
            }
            return
        }

        val overrideToken = snapshot.tokenInput.takeIf { it.isNotBlank() }?.let { raw ->
            when (val tokenRes = HomeAssistantUrlValidator.validateToken(raw)) {
                is HaTokenValidationResult.Valid -> tokenRes.token
                is HaTokenValidationResult.Invalid -> {
                    draftFlow.update { it.copy(tokenError = tokenRes.error) }
                    return
                }
            }
        }

        viewModelScope.launch {
            draftFlow.update { it.copy(isLoadingSensors = true) }
            try {
                when (
                    val result = syncRepository.fetchCompatibleSensors(
                        overrideBaseUrl = urlValidation.normalizedBaseUrl,
                        overrideToken = overrideToken,
                    )
                ) {
                    is HaDiscoverSensorsResult.Success -> {
                        draftFlow.update {
                            it.copy(
                                discoveredSensors = result.sensors,
                                hasLoadedSensors = true,
                                sensorsTruncated = result.truncated,
                            )
                        }
                        _events.emit(HomeAssistantEvent.SensorsLoaded(result.sensors.size))
                    }

                    is HaDiscoverSensorsResult.Failure -> {
                        _events.emit(
                            HomeAssistantEvent.SensorsLoadFailed(
                                errorCode = result.errorCode,
                                detail = result.sanitizedDetail,
                            ),
                        )
                    }
                }
            } finally {
                draftFlow.update { it.copy(isLoadingSensors = false) }
            }
        }
    }

    fun openMappingPicker(registerId: Long) {
        draftFlow.update { it.copy(mappingPickerRegisterId = registerId) }
    }

    fun dismissMappingPicker() {
        draftFlow.update { it.copy(mappingPickerRegisterId = null) }
    }

    fun setSensorMapping(registerId: Long, entityId: String?) {
        draftFlow.update { it.copy(mappingPickerRegisterId = null) }
        viewModelScope.launch {
            syncRepository.setSensorMapping(registerId, entityId)
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            draftFlow.update { it.copy(isSyncing = true) }
            try {
                when (val result = syncRepository.syncNow(requireEnabled = false)) {
                    is HaSyncExecutionResult.Success -> {
                        draftFlow.update { it.copy(lastRunSkips = result.skipped) }
                        _events.emit(
                            HomeAssistantEvent.SyncCompleted(
                                importedCount = result.importedCount,
                                skippedCount = result.skipped.size,
                            ),
                        )
                    }

                    is HaSyncExecutionResult.Failure -> {
                        draftFlow.update { it.copy(lastRunSkips = emptyList()) }
                        _events.emit(
                            HomeAssistantEvent.SyncFailed(
                                errorCode = result.errorCode,
                                detail = result.sanitizedDetail,
                            ),
                        )
                    }
                }
            } finally {
                draftFlow.update { it.copy(isSyncing = false) }
            }
        }
    }
}
