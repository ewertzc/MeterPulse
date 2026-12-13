package com.meterpulse.app.data.backup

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
import com.meterpulse.app.domain.backup.AutoBackupConfig
import com.meterpulse.app.domain.backup.AutoBackupMode
import com.meterpulse.app.domain.backup.AutoBackupPolicy
import com.meterpulse.app.domain.backup.AutoBackupStatus
import com.meterpulse.app.domain.repository.AutoBackupRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.autoBackupDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "meterpulse_auto_backup",
)

@Singleton
class DataStoreAutoBackupRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : AutoBackupRepository {

    override fun observeConfig(): Flow<AutoBackupConfig> =
        context.autoBackupDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map(::mapToConfig)

    override suspend fun getConfig(): AutoBackupConfig = observeConfig().first()

    override suspend fun setFolder(treeUri: String, displayName: String) {
        context.autoBackupDataStore.edit { prefs ->
            prefs[KEY_TREE_URI] = treeUri
            prefs[KEY_FOLDER_DISPLAY_NAME] = displayName
            // Reset stale permission failure once user grants a fresh folder.
            if (prefs[KEY_LAST_AUTO_STATUS] == AutoBackupStatus.PERMISSION_REVOKED.name) {
                prefs[KEY_LAST_AUTO_STATUS] = AutoBackupStatus.NONE.name
                prefs.remove(KEY_LAST_AUTO_ERROR_DETAIL)
            }
        }
    }

    override suspend fun clearFolder() {
        context.autoBackupDataStore.edit { prefs ->
            prefs.remove(KEY_TREE_URI)
            prefs.remove(KEY_FOLDER_DISPLAY_NAME)
            prefs[KEY_MODE] = AutoBackupMode.OFF.name
            prefs[KEY_LAST_AUTO_STATUS] = AutoBackupStatus.NONE.name
            prefs.remove(KEY_LAST_AUTO_ERROR_DETAIL)
        }
    }

    override suspend fun setMode(mode: AutoBackupMode) {
        context.autoBackupDataStore.edit { prefs ->
            prefs[KEY_MODE] = mode.name
        }
    }

    override suspend fun setRetentionCount(retentionCount: Int) {
        val safe = if (retentionCount in AutoBackupPolicy.ALLOWED_RETENTION_COUNTS) {
            retentionCount
        } else {
            AutoBackupPolicy.DEFAULT_RETENTION_COUNT
        }
        context.autoBackupDataStore.edit { prefs ->
            prefs[KEY_RETENTION_COUNT] = safe
        }
    }

    override suspend fun setReminderEnabled(enabled: Boolean) {
        context.autoBackupDataStore.edit { prefs ->
            prefs[KEY_REMINDER_ENABLED] = enabled
        }
    }

    override suspend fun recordManualBackupSuccess(epochMillis: Long) {
        context.autoBackupDataStore.edit { prefs ->
            prefs[KEY_LAST_BACKUP_EPOCH] = epochMillis
            prefs[KEY_LAST_BACKUP_WAS_AUTO] = false
        }
    }

    override suspend fun recordAutoBackupOutcome(
        status: AutoBackupStatus,
        epochMillis: Long,
        errorDetail: String?,
    ) {
        context.autoBackupDataStore.edit { prefs ->
            prefs[KEY_LAST_AUTO_STATUS] = status.name
            if (status == AutoBackupStatus.SUCCESS) {
                prefs[KEY_LAST_BACKUP_EPOCH] = epochMillis
                prefs[KEY_LAST_BACKUP_WAS_AUTO] = true
                prefs.remove(KEY_LAST_AUTO_ERROR_DETAIL)
            } else {
                val cleaned = errorDetail?.trim()?.take(180)
                if (cleaned.isNullOrEmpty()) {
                    prefs.remove(KEY_LAST_AUTO_ERROR_DETAIL)
                } else {
                    prefs[KEY_LAST_AUTO_ERROR_DETAIL] = cleaned
                }
            }
        }
    }

    override suspend fun recordBackupReminderPosted(epochMillis: Long) {
        context.autoBackupDataStore.edit { prefs ->
            prefs[KEY_LAST_REMINDER_EPOCH] = epochMillis
        }
    }

    private fun mapToConfig(prefs: Preferences): AutoBackupConfig {
        val treeUri = prefs[KEY_TREE_URI]?.takeIf { it.isNotBlank() }
        val folderName = prefs[KEY_FOLDER_DISPLAY_NAME]?.takeIf { it.isNotBlank() }
        val rawMode = prefs[KEY_MODE]
        val parsedMode = AutoBackupMode.entries.firstOrNull { it.name == rawMode } ?: AutoBackupMode.OFF
        val effectiveMode = if (treeUri == null) AutoBackupMode.OFF else parsedMode

        val rawRetention = prefs[KEY_RETENTION_COUNT] ?: AutoBackupPolicy.DEFAULT_RETENTION_COUNT
        val retention = if (rawRetention in AutoBackupPolicy.ALLOWED_RETENTION_COUNTS) {
            rawRetention
        } else {
            AutoBackupPolicy.DEFAULT_RETENTION_COUNT
        }
        val rawStatus = prefs[KEY_LAST_AUTO_STATUS]
        val status = AutoBackupStatus.entries.firstOrNull { it.name == rawStatus } ?: AutoBackupStatus.NONE

        return AutoBackupConfig(
            treeUri = treeUri,
            folderDisplayName = folderName,
            mode = effectiveMode,
            retentionCount = retention,
            reminderEnabled = prefs[KEY_REMINDER_ENABLED] ?: false,
            lastBackupEpochMillis = prefs[KEY_LAST_BACKUP_EPOCH],
            lastBackupWasAutomatic = prefs[KEY_LAST_BACKUP_WAS_AUTO] ?: false,
            lastAutoBackupStatus = status,
            lastAutoBackupErrorDetail = prefs[KEY_LAST_AUTO_ERROR_DETAIL],
            lastBackupReminderEpochMillis = prefs[KEY_LAST_REMINDER_EPOCH],
        )
    }

    private companion object {
        val KEY_TREE_URI = stringPreferencesKey("auto_backup_tree_uri")
        val KEY_FOLDER_DISPLAY_NAME = stringPreferencesKey("auto_backup_folder_display_name")
        val KEY_MODE = stringPreferencesKey("auto_backup_mode")
        val KEY_RETENTION_COUNT = intPreferencesKey("auto_backup_retention_count")
        val KEY_REMINDER_ENABLED = booleanPreferencesKey("auto_backup_reminder_enabled")
        val KEY_LAST_BACKUP_EPOCH = longPreferencesKey("last_backup_epoch_millis")
        val KEY_LAST_BACKUP_WAS_AUTO = booleanPreferencesKey("last_backup_was_automatic")
        val KEY_LAST_AUTO_STATUS = stringPreferencesKey("last_auto_backup_status")
        val KEY_LAST_AUTO_ERROR_DETAIL = stringPreferencesKey("last_auto_backup_error_detail")
        val KEY_LAST_REMINDER_EPOCH = longPreferencesKey("last_backup_reminder_epoch_millis")
    }
}
