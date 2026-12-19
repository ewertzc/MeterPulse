package com.meterpulse.app.domain.repository

import kotlinx.coroutines.flow.Flow

/**
 * Local-only preferences for the tariff switch simulator (no Room schema changes, no location permissions).
 */
interface SimulatorPreferencesRepository {
    fun observePostalCode(): Flow<String>
    suspend fun setPostalCode(postalCode: String)
}
