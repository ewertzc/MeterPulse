package com.meterpulse.app.data.homeassistant

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import com.meterpulse.app.domain.homeassistant.HomeAssistantConfig
import com.meterpulse.app.domain.homeassistant.HomeAssistantLimits
import com.meterpulse.app.domain.homeassistant.HomeAssistantSyncStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.haConfigDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "meterpulse_ha_config",
)

/**
 * Stores non-secret Home Assistant sync configuration and sensor mappings in a dedicated
 * DataStore. Access tokens are NEVER stored here (see [EncryptedHaTokenStore]).
 */
@Singleton
class DataStoreHaConfigRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun observeConfig(): Flow<HomeAssistantConfig> =
        context.haConfigDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map { prefs -> mapPreferencesToConfig(prefs) }

    suspend fun getConfig(): HomeAssistantConfig = observeConfig().first()

    suspend fun setEnabled(enabled: Boolean) {
        context.haConfigDataStore.edit { prefs ->
            prefs[KEY_ENABLED] = enabled
            if (!enabled) {
                prefs[KEY_BACKGROUND_SYNC_ENABLED] = false
            }
        }
    }

    suspend fun setBaseUrl(normalizedBaseUrl: String) {
        context.haConfigDataStore.edit { prefs ->
            prefs[KEY_BASE_URL] = normalizedBaseUrl
        }
    }

    suspend fun setBackgroundSyncEnabled(enabled: Boolean) {
        context.haConfigDataStore.edit { prefs ->
            prefs[KEY_BACKGROUND_SYNC_ENABLED] = enabled
        }
    }

    suspend fun setSensorMapping(registerId: Long, entityId: String?) {
        context.haConfigDataStore.edit { prefs ->
            val current = decodeMappings(prefs[KEY_SENSOR_MAPPINGS_JSON]).toMutableMap()
            val cleaned = entityId?.trim()?.takeIf { it.isNotEmpty() }
            if (cleaned == null) {
                current.remove(registerId)
            } else {
                current[registerId] = cleaned
            }
            prefs[KEY_SENSOR_MAPPINGS_JSON] = encodeMappings(current)
        }
    }

    suspend fun recordSyncOutcome(
        epochMillis: Long,
        status: HomeAssistantSyncStatus,
        importedCount: Int,
        skippedCount: Int,
        errorCode: HaSyncErrorCode,
        errorDetail: String?,
    ) {
        context.haConfigDataStore.edit { prefs ->
            prefs[KEY_LAST_SYNC_EPOCH_MILLIS] = epochMillis
            prefs[KEY_LAST_SYNC_STATUS] = status.name
            prefs[KEY_LAST_SYNC_IMPORTED] = importedCount
            prefs[KEY_LAST_SYNC_SKIPPED] = skippedCount
            prefs[KEY_LAST_SYNC_ERROR_CODE] = errorCode.name
            if (errorDetail.isNullOrBlank()) {
                prefs.remove(KEY_LAST_SYNC_ERROR_DETAIL)
            } else {
                prefs[KEY_LAST_SYNC_ERROR_DETAIL] = errorDetail
            }
        }
    }

    private fun mapPreferencesToConfig(prefs: Preferences): HomeAssistantConfig {
        val status = prefs[KEY_LAST_SYNC_STATUS]
            ?.let { raw -> HomeAssistantSyncStatus.entries.firstOrNull { it.name == raw } }
            ?: HomeAssistantSyncStatus.IDLE
        val errorCode = prefs[KEY_LAST_SYNC_ERROR_CODE]
            ?.let { raw -> HaSyncErrorCode.entries.firstOrNull { it.name == raw } }
            ?: HaSyncErrorCode.NONE
        return HomeAssistantConfig(
            enabled = prefs[KEY_ENABLED] ?: false,
            baseUrl = prefs[KEY_BASE_URL].orEmpty(),
            backgroundSyncEnabled = prefs[KEY_BACKGROUND_SYNC_ENABLED] ?: false,
            syncIntervalHours = prefs[KEY_SYNC_INTERVAL_HOURS]
                ?: HomeAssistantLimits.DEFAULT_SYNC_INTERVAL_HOURS,
            sensorMappings = decodeMappings(prefs[KEY_SENSOR_MAPPINGS_JSON]),
            lastSyncEpochMillis = prefs[KEY_LAST_SYNC_EPOCH_MILLIS],
            lastSyncImportedCount = prefs[KEY_LAST_SYNC_IMPORTED] ?: 0,
            lastSyncSkippedCount = prefs[KEY_LAST_SYNC_SKIPPED] ?: 0,
            lastSyncStatus = status,
            lastSyncErrorCode = errorCode,
            lastSyncErrorDetail = prefs[KEY_LAST_SYNC_ERROR_DETAIL],
        )
    }

    private fun decodeMappings(rawJson: String?): Map<Long, String> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            val stringMap = json.decodeFromString<Map<String, String>>(rawJson)
            buildMap {
                stringMap.forEach { (k, v) ->
                    val id = k.toLongOrNull()
                    val cleaned = v.trim()
                    if (id != null && cleaned.isNotEmpty()) {
                        put(id, cleaned)
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun encodeMappings(mappings: Map<Long, String>): String {
        val stringMap = mappings.entries.associate { (k, v) -> k.toString() to v }
        return json.encodeToString(stringMap)
    }

    private companion object {
        val KEY_ENABLED = booleanPreferencesKey("ha_enabled")
        val KEY_BASE_URL = stringPreferencesKey("ha_base_url")
        val KEY_BACKGROUND_SYNC_ENABLED = booleanPreferencesKey("ha_background_sync_enabled")
        val KEY_SYNC_INTERVAL_HOURS = longPreferencesKey("ha_sync_interval_hours")
        val KEY_SENSOR_MAPPINGS_JSON = stringPreferencesKey("ha_sensor_mappings_json")
        val KEY_LAST_SYNC_EPOCH_MILLIS = longPreferencesKey("ha_last_sync_epoch_millis")
        val KEY_LAST_SYNC_STATUS = stringPreferencesKey("ha_last_sync_status")
        val KEY_LAST_SYNC_IMPORTED = intPreferencesKey("ha_last_sync_imported")
        val KEY_LAST_SYNC_SKIPPED = intPreferencesKey("ha_last_sync_skipped")
        val KEY_LAST_SYNC_ERROR_CODE = stringPreferencesKey("ha_last_sync_error_code")
        val KEY_LAST_SYNC_ERROR_DETAIL = stringPreferencesKey("ha_last_sync_error_detail")
    }
}
