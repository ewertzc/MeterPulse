package com.meterpulse.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.model.ThemePreferences
import com.meterpulse.app.domain.repository.ThemePreferencesRepository
import com.meterpulse.app.domain.widget.WidgetRefresher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.meterPulseDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "meterpulse_preferences",
)

@Singleton
class DataStoreThemePreferencesRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val widgetRefresher: WidgetRefresher,
) : ThemePreferencesRepository {

    override fun observeThemePreferences(): Flow<ThemePreferences> =
        context.meterPulseDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map { prefs ->
                val mode = resolveThemeMode(prefs[KEY_THEME_MODE])
                val dynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: true
                ThemePreferences(
                    themeMode = mode,
                    dynamicColor = dynamicColor,
                )
            }

    override suspend fun setThemeMode(mode: ThemeMode) {
        context.meterPulseDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
        widgetRefresher.requestRefresh()
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        context.meterPulseDataStore.edit { prefs ->
            prefs[KEY_DYNAMIC_COLOR] = enabled
        }
    }

    internal companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")

        fun resolveThemeMode(raw: String?): ThemeMode = ThemeMode.fromPersistedValue(raw)
    }
}
