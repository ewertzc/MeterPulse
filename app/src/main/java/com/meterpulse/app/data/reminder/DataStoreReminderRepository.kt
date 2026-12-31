package com.meterpulse.app.data.reminder

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.meterpulse.app.domain.reminder.ReminderConfig
import com.meterpulse.app.domain.reminder.ReminderDaySpec
import com.meterpulse.app.domain.reminder.ReminderScheduleCalculator
import com.meterpulse.app.domain.repository.ReminderRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.reminderDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "meterpulse_reminders",
)

@Singleton
class DataStoreReminderRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : ReminderRepository {

    override fun observeConfig(): Flow<ReminderConfig> =
        context.reminderDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map { prefs -> mapToConfig(prefs) }

    override suspend fun getConfig(): ReminderConfig = observeConfig().first()

    override suspend fun setReadingReminderEnabled(enabled: Boolean) {
        context.reminderDataStore.edit { prefs ->
            prefs[KEY_READING_ENABLED] = enabled
        }
    }

    override suspend fun setReadingSchedule(daySpec: ReminderDaySpec, hour: Int, minute: Int) {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        context.reminderDataStore.edit { prefs ->
            when (daySpec) {
                is ReminderDaySpec.FixedDay -> {
                    prefs[KEY_READING_IS_LAST_DAY] = false
                    prefs[KEY_READING_FIXED_DAY] = daySpec.day.coerceIn(
                        ReminderDaySpec.MIN_FIXED_DAY,
                        ReminderDaySpec.MAX_FIXED_DAY,
                    )
                }
                ReminderDaySpec.LastDayOfMonth -> {
                    prefs[KEY_READING_IS_LAST_DAY] = true
                }
            }
            prefs[KEY_READING_HOUR] = safeHour
            prefs[KEY_READING_MINUTE] = safeMinute
        }
    }

    override suspend fun setSmartSkipEnabled(enabled: Boolean) {
        context.reminderDataStore.edit { prefs ->
            prefs[KEY_SMART_SKIP_ENABLED] = enabled
        }
    }

    override suspend fun setContractReminderEnabled(enabled: Boolean) {
        context.reminderDataStore.edit { prefs ->
            prefs[KEY_CONTRACT_ENABLED] = enabled
        }
    }

    override suspend fun setContractLeadDays(leadDays: Int) {
        val safeLeadDays = if (leadDays in ReminderConfig.ALLOWED_CONTRACT_LEAD_DAYS) {
            leadDays
        } else {
            ReminderConfig.DEFAULT_CONTRACT_LEAD_DAYS
        }
        context.reminderDataStore.edit { prefs ->
            prefs[KEY_CONTRACT_LEAD_DAYS] = safeLeadDays
        }
    }

    override suspend fun getNotifiedDeadlineKeys(): Set<String> =
        context.reminderDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map { prefs -> prefs[KEY_NOTIFIED_DEADLINE_KEYS].orEmpty() }
            .first()

    override suspend fun markDeadlinesNotified(eventKeys: Set<String>, asOfDate: LocalDate) {
        if (eventKeys.isEmpty()) return
        context.reminderDataStore.edit { prefs ->
            val merged = prefs[KEY_NOTIFIED_DEADLINE_KEYS].orEmpty() + eventKeys
            prefs[KEY_NOTIFIED_DEADLINE_KEYS] = ReminderScheduleCalculator.pruneExpiredDeadlineKeys(
                keys = merged,
                cutoffDate = asOfDate.minusDays(30),
            )
        }
    }

    private fun mapToConfig(prefs: Preferences): ReminderConfig {
        val readingEnabled = prefs[KEY_READING_ENABLED] ?: false
        val isLastDay = prefs[KEY_READING_IS_LAST_DAY] ?: true
        val fixedDay = (prefs[KEY_READING_FIXED_DAY] ?: 1).coerceIn(
            ReminderDaySpec.MIN_FIXED_DAY,
            ReminderDaySpec.MAX_FIXED_DAY,
        )
        val daySpec = if (isLastDay) {
            ReminderDaySpec.LastDayOfMonth
        } else {
            ReminderDaySpec.FixedDay(fixedDay)
        }
        val hour = (prefs[KEY_READING_HOUR] ?: ReminderConfig.DEFAULT_READING_HOUR).coerceIn(0, 23)
        val minute = (prefs[KEY_READING_MINUTE] ?: ReminderConfig.DEFAULT_READING_MINUTE).coerceIn(0, 59)
        val smartSkipEnabled = prefs[KEY_SMART_SKIP_ENABLED] ?: true
        val contractEnabled = prefs[KEY_CONTRACT_ENABLED] ?: false
        val rawLead = prefs[KEY_CONTRACT_LEAD_DAYS] ?: ReminderConfig.DEFAULT_CONTRACT_LEAD_DAYS
        val leadDays = if (rawLead in ReminderConfig.ALLOWED_CONTRACT_LEAD_DAYS) {
            rawLead
        } else {
            ReminderConfig.DEFAULT_CONTRACT_LEAD_DAYS
        }

        return ReminderConfig(
            readingReminderEnabled = readingEnabled,
            readingDaySpec = daySpec,
            readingHour = hour,
            readingMinute = minute,
            contractReminderEnabled = contractEnabled,
            contractLeadDays = leadDays,
            smartSkipEnabled = smartSkipEnabled,
        )
    }

    private companion object {
        val KEY_READING_ENABLED = booleanPreferencesKey("reading_reminder_enabled")
        val KEY_READING_IS_LAST_DAY = booleanPreferencesKey("reading_reminder_is_last_day")
        val KEY_READING_FIXED_DAY = intPreferencesKey("reading_reminder_fixed_day")
        val KEY_READING_HOUR = intPreferencesKey("reading_reminder_hour")
        val KEY_READING_MINUTE = intPreferencesKey("reading_reminder_minute")
        val KEY_SMART_SKIP_ENABLED = booleanPreferencesKey("smart_skip_enabled")
        val KEY_CONTRACT_ENABLED = booleanPreferencesKey("contract_reminder_enabled")
        val KEY_CONTRACT_LEAD_DAYS = intPreferencesKey("contract_reminder_lead_days")
        val KEY_NOTIFIED_DEADLINE_KEYS = stringSetPreferencesKey("notified_deadline_keys")
    }
}
