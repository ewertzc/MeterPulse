package com.meterpulse.app.domain.repository

import com.meterpulse.app.domain.reminder.ReminderConfig
import com.meterpulse.app.domain.reminder.ReminderDaySpec
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

interface ReminderRepository {
    fun observeConfig(): Flow<ReminderConfig>
    suspend fun getConfig(): ReminderConfig
    suspend fun setReadingReminderEnabled(enabled: Boolean)
    suspend fun setReadingSchedule(daySpec: ReminderDaySpec, hour: Int, minute: Int)
    suspend fun setSmartSkipEnabled(enabled: Boolean)
    suspend fun setContractReminderEnabled(enabled: Boolean)
    suspend fun setContractLeadDays(leadDays: Int)
    suspend fun getNotifiedDeadlineKeys(): Set<String>
    suspend fun markDeadlinesNotified(eventKeys: Set<String>, asOfDate: LocalDate)
}
