package com.meterpulse.app.domain.repository

import com.meterpulse.app.domain.backup.AutoBackupConfig
import com.meterpulse.app.domain.backup.AutoBackupMode
import com.meterpulse.app.domain.backup.AutoBackupStatus
import kotlinx.coroutines.flow.Flow

interface AutoBackupRepository {
    fun observeConfig(): Flow<AutoBackupConfig>
    suspend fun getConfig(): AutoBackupConfig
    suspend fun setFolder(treeUri: String, displayName: String)
    suspend fun clearFolder()
    suspend fun setMode(mode: AutoBackupMode)
    suspend fun setRetentionCount(retentionCount: Int)
    suspend fun setReminderEnabled(enabled: Boolean)
    suspend fun recordManualBackupSuccess(epochMillis: Long)
    suspend fun recordAutoBackupOutcome(
        status: AutoBackupStatus,
        epochMillis: Long,
        errorDetail: String? = null,
    )
    suspend fun recordBackupReminderPosted(epochMillis: Long)
}
