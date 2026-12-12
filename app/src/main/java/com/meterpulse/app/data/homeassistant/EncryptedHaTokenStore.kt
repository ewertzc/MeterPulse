package com.meterpulse.app.data.homeassistant

import android.content.Context
import androidx.core.content.edit
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface HaTokenReadResult {
    data class Present(val token: String) : HaTokenReadResult
    data object Missing : HaTokenReadResult
    data object CorruptedOrInvalidated : HaTokenReadResult
}

/**
 * Dedicated encrypted storage for the Home Assistant Long-Lived Access Token.
 *
 * Security boundaries:
 * - Encrypted via Android Keystore master key + Google Tink AEAD (AES256_GCM).
 * - Stored in a dedicated app-private file (`ha_secrets/ha_access_token.enc`), strictly
 *   separate from unencrypted DataStore preferences, Room tables, and Step-05 JSON backups.
 * - Excluded from cloud backup and device transfer via `allowBackup="false"`,
 *   `res/xml/data_extraction_rules.xml`, and `res/xml/backup_rules.xml`.
 * - Handles `GeneralSecurityException` gracefully without crashing if Keystore keys were
 *   invalidated, surfacing `CorruptedOrInvalidated` so the user can re-enter the token.
 * - Never writes token material or ciphertext to logs or exceptions.
 */
@Singleton
class EncryptedHaTokenStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val mutex = Mutex()
    private val secretDir: File = File(context.filesDir, SECRET_DIR_NAME)
    private val tokenFile: File = File(secretDir, TOKEN_FILE_NAME)

    private val _hasTokenFlow = MutableStateFlow(tokenFile.exists() && tokenFile.length() > 0L)
    val hasTokenFlow: Flow<Boolean> = _hasTokenFlow.asStateFlow()

    @Volatile
    private var cachedAead: Aead? = null

    suspend fun saveToken(rawToken: String): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val aead = obtainOrResetAead(resetOnFailure = true)
                val ciphertext = aead.encrypt(rawToken.toByteArray(Charsets.UTF_8), ASSOCIATED_DATA)
                if (!secretDir.exists() && !secretDir.mkdirs()) {
                    return@withContext Result.failure(IOException("Secret storage unavailable"))
                }
                val tempFile = File(secretDir, "$TOKEN_FILE_NAME.tmp")
                tempFile.writeBytes(ciphertext)
                if (tokenFile.exists() && !tokenFile.delete()) {
                    tokenFile.writeBytes(ciphertext)
                    tempFile.delete()
                } else if (!tempFile.renameTo(tokenFile)) {
                    tokenFile.writeBytes(ciphertext)
                    tempFile.delete()
                }
                _hasTokenFlow.value = true
                Result.success(Unit)
            } catch (_: GeneralSecurityException) {
                Result.failure(GeneralSecurityException("Keystore encryption failed"))
            } catch (_: IOException) {
                Result.failure(IOException("Failed to persist encrypted token"))
            }
        }
    }

    suspend fun readToken(): HaTokenReadResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!tokenFile.exists() || tokenFile.length() == 0L) {
                _hasTokenFlow.value = false
                return@withContext HaTokenReadResult.Missing
            }
            try {
                val aead = obtainOrResetAead(resetOnFailure = false)
                val ciphertext = tokenFile.readBytes()
                if (ciphertext.isEmpty()) {
                    _hasTokenFlow.value = false
                    return@withContext HaTokenReadResult.Missing
                }
                val plaintextBytes = aead.decrypt(ciphertext, ASSOCIATED_DATA)
                val token = String(plaintextBytes, Charsets.UTF_8)
                plaintextBytes.fill(0)
                if (token.isBlank()) {
                    HaTokenReadResult.Missing
                } else {
                    HaTokenReadResult.Present(token)
                }
            } catch (_: GeneralSecurityException) {
                cachedAead = null
                HaTokenReadResult.CorruptedOrInvalidated
            } catch (_: IOException) {
                HaTokenReadResult.CorruptedOrInvalidated
            } catch (_: IllegalArgumentException) {
                HaTokenReadResult.CorruptedOrInvalidated
            }
        }
    }

    suspend fun clearToken() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (tokenFile.exists()) {
                tokenFile.delete()
            }
            _hasTokenFlow.value = false
        }
    }

    private fun obtainOrResetAead(resetOnFailure: Boolean): Aead {
        cachedAead?.let { return it }
        ensureTinkRegistered()
        return try {
            buildAead().also { cachedAead = it }
        } catch (ex: GeneralSecurityException) {
            if (!resetOnFailure) throw ex
            resetKeysetPreferences()
            buildAead().also { cachedAead = it }
        } catch (ex: IOException) {
            if (!resetOnFailure) throw ex
            resetKeysetPreferences()
            buildAead().also { cachedAead = it }
        }
    }

    private fun buildAead(): Aead {
        val keysetManager = AndroidKeysetManager.Builder()
            .withSharedPref(context, KEYSET_NAME, KEYSET_PREF_FILE)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
        return keysetManager.keysetHandle.getPrimitive(
            RegistryConfiguration.get(),
            Aead::class.java,
        )
    }

    private fun resetKeysetPreferences() {
        cachedAead = null
        context.getSharedPreferences(KEYSET_PREF_FILE, Context.MODE_PRIVATE)
            .edit(commit = true) { clear() }
    }

    companion object {
        private val tinkInitialized = AtomicBoolean(false)

        private const val SECRET_DIR_NAME = "ha_secrets"
        private const val TOKEN_FILE_NAME = "ha_access_token.enc"
        private const val KEYSET_NAME = "meterpulse_ha_token_keyset"
        private const val KEYSET_PREF_FILE = "meterpulse_ha_keyset_prefs"
        private const val MASTER_KEY_URI = "android-keystore://meterpulse_ha_master_key"
        private val ASSOCIATED_DATA = "meterpulse:ha:token:v1".toByteArray(Charsets.UTF_8)

        private fun ensureTinkRegistered() {
            if (tinkInitialized.compareAndSet(false, true)) {
                try {
                    AeadConfig.register()
                } catch (ex: GeneralSecurityException) {
                    tinkInitialized.set(false)
                    throw ex
                }
            }
        }
    }
}
