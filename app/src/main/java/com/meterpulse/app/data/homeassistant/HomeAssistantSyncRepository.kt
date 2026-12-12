package com.meterpulse.app.data.homeassistant

import com.meterpulse.app.domain.homeassistant.HaSensorCandidate
import com.meterpulse.app.domain.homeassistant.HaStatesParseResult
import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import com.meterpulse.app.domain.homeassistant.HaSyncSkipDetail
import com.meterpulse.app.domain.homeassistant.HaUrlValidationResult
import com.meterpulse.app.domain.homeassistant.HomeAssistantConfig
import com.meterpulse.app.domain.homeassistant.HomeAssistantSensorParser
import com.meterpulse.app.domain.homeassistant.HomeAssistantSyncPlanner
import com.meterpulse.app.domain.homeassistant.HomeAssistantSyncStatus
import com.meterpulse.app.domain.homeassistant.HomeAssistantUrlValidator
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.time.TimeProvider
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

sealed interface HaConnectionTestResult {
    data class Success(val apiMessage: String?) : HaConnectionTestResult
    data class Failure(
        val errorCode: HaSyncErrorCode,
        val sanitizedDetail: String? = null,
    ) : HaConnectionTestResult
}

sealed interface HaDiscoverSensorsResult {
    data class Success(
        val sensors: List<HaSensorCandidate>,
        val truncated: Boolean,
    ) : HaDiscoverSensorsResult

    data class Failure(
        val errorCode: HaSyncErrorCode,
        val sanitizedDetail: String? = null,
    ) : HaDiscoverSensorsResult
}

sealed interface HaSyncExecutionResult {
    data class Success(
        val importedCount: Int,
        val skipped: List<HaSyncSkipDetail>,
        val timestampEpochMillis: Long,
    ) : HaSyncExecutionResult

    data class Failure(
        val errorCode: HaSyncErrorCode,
        val sanitizedDetail: String? = null,
        val timestampEpochMillis: Long,
    ) : HaSyncExecutionResult
}

@Singleton
class HomeAssistantSyncRepository @Inject constructor(
    private val configRepository: DataStoreHaConfigRepository,
    private val tokenStore: EncryptedHaTokenStore,
    private val httpClient: HomeAssistantHttpClient,
    private val meterRepository: MeterRepository,
    private val readingRepository: ReadingRepository,
    private val timeProvider: TimeProvider,
    private val workScheduler: HomeAssistantWorkScheduler,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun observeConfig(): Flow<HomeAssistantConfig> = configRepository.observeConfig()

    fun observeHasToken(): Flow<Boolean> = tokenStore.hasTokenFlow

    suspend fun setEnabled(enabled: Boolean) {
        configRepository.setEnabled(enabled)
        val config = configRepository.getConfig()
        workScheduler.syncSchedule(
            enabled = config.enabled && config.backgroundSyncEnabled,
            intervalHours = config.syncIntervalHours,
        )
    }

    suspend fun setBackgroundSyncEnabled(enabled: Boolean) {
        configRepository.setBackgroundSyncEnabled(enabled)
        val config = configRepository.getConfig()
        workScheduler.syncSchedule(
            enabled = config.enabled && config.backgroundSyncEnabled,
            intervalHours = config.syncIntervalHours,
        )
    }

    suspend fun saveBaseUrl(normalizedBaseUrl: String) {
        configRepository.setBaseUrl(normalizedBaseUrl)
    }

    suspend fun saveToken(token: String): Result<Unit> = tokenStore.saveToken(token)

    suspend fun clearToken() {
        tokenStore.clearToken()
        configRepository.setBackgroundSyncEnabled(false)
        workScheduler.cancel()
    }

    suspend fun setSensorMapping(registerId: Long, entityId: String?) {
        configRepository.setSensorMapping(registerId, entityId)
    }

    suspend fun testConnection(
        overrideBaseUrl: String? = null,
        overrideToken: String? = null,
    ): HaConnectionTestResult {
        val creds = when (val resolved = resolveCredentials(overrideBaseUrl, overrideToken)) {
            is ResolvedCredentials.Valid -> resolved
            is ResolvedCredentials.Invalid ->
                return HaConnectionTestResult.Failure(resolved.errorCode, resolved.detail)
        }

        return when (val response = httpClient.pingApi(creds.baseUrl, creds.token)) {
            is HaHttpResponse.Success -> {
                val message = runCatching {
                    json.parseToJsonElement(response.body)
                        .jsonObject["message"]
                        ?.jsonPrimitive
                        ?.content
                }.getOrNull()
                HaConnectionTestResult.Success(apiMessage = message)
            }

            is HaHttpResponse.Failure -> HaConnectionTestResult.Failure(
                errorCode = response.errorCode,
                sanitizedDetail = response.sanitizedDetail,
            )
        }
    }

    suspend fun fetchCompatibleSensors(
        overrideBaseUrl: String? = null,
        overrideToken: String? = null,
    ): HaDiscoverSensorsResult {
        val creds = when (val resolved = resolveCredentials(overrideBaseUrl, overrideToken)) {
            is ResolvedCredentials.Valid -> resolved
            is ResolvedCredentials.Invalid ->
                return HaDiscoverSensorsResult.Failure(resolved.errorCode, resolved.detail)
        }

        return when (val response = httpClient.fetchStatesJson(creds.baseUrl, creds.token)) {
            is HaHttpResponse.Success -> {
                when (val parsed = HomeAssistantSensorParser.parseCompatibleSensors(response.body)) {
                    is HaStatesParseResult.Success -> HaDiscoverSensorsResult.Success(
                        sensors = parsed.candidates,
                        truncated = parsed.truncated,
                    )

                    is HaStatesParseResult.InvalidJson -> HaDiscoverSensorsResult.Failure(
                        errorCode = HaSyncErrorCode.INVALID_PAYLOAD,
                        sanitizedDetail = parsed.reason,
                    )
                }
            }

            is HaHttpResponse.Failure -> HaDiscoverSensorsResult.Failure(
                errorCode = response.errorCode,
                sanitizedDetail = response.sanitizedDetail,
            )
        }
    }

    suspend fun syncNow(requireEnabled: Boolean = true): HaSyncExecutionResult {
        val nowMillis = timeProvider.nowEpochMillis()
        val syncDate = timeProvider.today()
        val config = configRepository.getConfig()

        if (requireEnabled && !config.enabled) {
            return HaSyncExecutionResult.Failure(
                errorCode = HaSyncErrorCode.NOT_ENABLED,
                timestampEpochMillis = nowMillis,
            )
        }

        if (config.sensorMappings.isEmpty()) {
            configRepository.recordSyncOutcome(
                epochMillis = nowMillis,
                status = HomeAssistantSyncStatus.ERROR,
                importedCount = 0,
                skippedCount = 0,
                errorCode = HaSyncErrorCode.NO_MAPPINGS,
                errorDetail = null,
            )
            return HaSyncExecutionResult.Failure(
                errorCode = HaSyncErrorCode.NO_MAPPINGS,
                timestampEpochMillis = nowMillis,
            )
        }

        val creds = when (val resolved = resolveCredentials(overrideBaseUrl = null, overrideToken = null)) {
            is ResolvedCredentials.Valid -> resolved
            is ResolvedCredentials.Invalid -> {
                configRepository.recordSyncOutcome(
                    epochMillis = nowMillis,
                    status = HomeAssistantSyncStatus.ERROR,
                    importedCount = 0,
                    skippedCount = 0,
                    errorCode = resolved.errorCode,
                    errorDetail = resolved.detail,
                )
                return HaSyncExecutionResult.Failure(
                    errorCode = resolved.errorCode,
                    sanitizedDetail = resolved.detail,
                    timestampEpochMillis = nowMillis,
                )
            }
        }

        val response = httpClient.fetchStatesJson(creds.baseUrl, creds.token)
        val rawBody = when (response) {
            is HaHttpResponse.Success -> response.body
            is HaHttpResponse.Failure -> {
                configRepository.recordSyncOutcome(
                    epochMillis = nowMillis,
                    status = HomeAssistantSyncStatus.ERROR,
                    importedCount = 0,
                    skippedCount = 0,
                    errorCode = response.errorCode,
                    errorDetail = response.sanitizedDetail,
                )
                return HaSyncExecutionResult.Failure(
                    errorCode = response.errorCode,
                    sanitizedDetail = response.sanitizedDetail,
                    timestampEpochMillis = nowMillis,
                )
            }
        }

        val parsedSensors = when (val parsed = HomeAssistantSensorParser.parseCompatibleSensors(rawBody)) {
            is HaStatesParseResult.Success -> parsed.candidates
            is HaStatesParseResult.InvalidJson -> {
                configRepository.recordSyncOutcome(
                    epochMillis = nowMillis,
                    status = HomeAssistantSyncStatus.ERROR,
                    importedCount = 0,
                    skippedCount = 0,
                    errorCode = HaSyncErrorCode.INVALID_PAYLOAD,
                    errorDetail = parsed.reason,
                )
                return HaSyncExecutionResult.Failure(
                    errorCode = HaSyncErrorCode.INVALID_PAYLOAD,
                    sanitizedDetail = parsed.reason,
                    timestampEpochMillis = nowMillis,
                )
            }
        }

        val activeMeters = meterRepository.observeActiveMetersWithRegisters().first()
        val existingByRegister = buildMap {
            activeMeters.forEach { meterWithRegisters ->
                meterWithRegisters.registers.forEach { register ->
                    if (config.sensorMappings.containsKey(register.id)) {
                        put(register.id, readingRepository.getReadingsForRegister(register.id))
                    }
                }
            }
        }

        val plan = HomeAssistantSyncPlanner.planSync(
            activeMeters = activeMeters,
            sensorMappings = config.sensorMappings,
            fetchedSensors = parsedSensors,
            existingReadingsByRegister = existingByRegister,
            syncDate = syncDate,
            syncTimestampEpochMillis = nowMillis,
        )

        if (plan.readingsToInsert.isNotEmpty()) {
            readingRepository.upsertReadings(plan.readingsToInsert)
        }

        val finalStatus = when {
            plan.readingsToInsert.isNotEmpty() && plan.skipped.isNotEmpty() -> HomeAssistantSyncStatus.PARTIAL
            else -> HomeAssistantSyncStatus.SUCCESS
        }

        configRepository.recordSyncOutcome(
            epochMillis = nowMillis,
            status = finalStatus,
            importedCount = plan.readingsToInsert.size,
            skippedCount = plan.skipped.size,
            errorCode = HaSyncErrorCode.NONE,
            errorDetail = null,
        )

        return HaSyncExecutionResult.Success(
            importedCount = plan.readingsToInsert.size,
            skipped = plan.skipped,
            timestampEpochMillis = nowMillis,
        )
    }

    private sealed interface ResolvedCredentials {
        data class Valid(val baseUrl: String, val token: String) : ResolvedCredentials
        data class Invalid(
            val errorCode: HaSyncErrorCode,
            val detail: String? = null,
        ) : ResolvedCredentials
    }

    private suspend fun resolveCredentials(
        overrideBaseUrl: String?,
        overrideToken: String?,
    ): ResolvedCredentials {
        val rawUrl = overrideBaseUrl ?: configRepository.getConfig().baseUrl
        val validUrl = when (val validation = HomeAssistantUrlValidator.validateUrl(rawUrl)) {
            is HaUrlValidationResult.Valid -> validation.normalizedBaseUrl
            is HaUrlValidationResult.Invalid -> {
                return ResolvedCredentials.Invalid(HaSyncErrorCode.INVALID_URL)
            }
        }

        val token = if (!overrideToken.isNullOrBlank()) {
            overrideToken.trim()
        } else {
            when (val readResult = tokenStore.readToken()) {
                is HaTokenReadResult.Present -> readResult.token
                HaTokenReadResult.Missing ->
                    return ResolvedCredentials.Invalid(HaSyncErrorCode.TOKEN_MISSING)
                HaTokenReadResult.CorruptedOrInvalidated ->
                    return ResolvedCredentials.Invalid(HaSyncErrorCode.TOKEN_CORRUPTED)
            }
        }

        return ResolvedCredentials.Valid(validUrl, token)
    }
}
