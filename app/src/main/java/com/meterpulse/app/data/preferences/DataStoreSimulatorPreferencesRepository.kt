package com.meterpulse.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.meterpulse.app.domain.math.UsageProfileSummaryFormatter
import com.meterpulse.app.domain.repository.SimulatorPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.simulatorDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "meterpulse_simulator",
)

@Singleton
class DataStoreSimulatorPreferencesRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : SimulatorPreferencesRepository {

    override fun observePostalCode(): Flow<String> =
        context.simulatorDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map { prefs ->
                prefs[KEY_POSTAL_CODE]
                    ?.let(UsageProfileSummaryFormatter::sanitizePostalCode)
                    .orEmpty()
            }

    override suspend fun setPostalCode(postalCode: String) {
        val sanitized = UsageProfileSummaryFormatter.sanitizePostalCode(postalCode)
        context.simulatorDataStore.edit { prefs ->
            if (sanitized.isEmpty()) {
                prefs.remove(KEY_POSTAL_CODE)
            } else {
                prefs[KEY_POSTAL_CODE] = sanitized
            }
        }
    }

    private companion object {
        val KEY_POSTAL_CODE = stringPreferencesKey("postal_code")
    }
}
