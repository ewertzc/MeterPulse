package com.meterpulse.app.ui.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.model.ThemePreferences
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.domain.repository.ThemePreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MeterPulseShellUiState(
    val supportedMedia: List<UtilityMedium> = UtilityMedium.entries,
    val themePreferences: ThemePreferences = ThemePreferences(),
)

@HiltViewModel
class MeterPulseShellViewModel @Inject constructor(
    private val themePreferencesRepository: ThemePreferencesRepository,
) : ViewModel() {

    val uiState: StateFlow<MeterPulseShellUiState> = themePreferencesRepository
        .observeThemePreferences()
        .map { prefs -> MeterPulseShellUiState(themePreferences = prefs) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = MeterPulseShellUiState(),
        )

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            themePreferencesRepository.setThemeMode(mode)
        }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch {
            themePreferencesRepository.setDynamicColor(enabled)
        }
    }
}
