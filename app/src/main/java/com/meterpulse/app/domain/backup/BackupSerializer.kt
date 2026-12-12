package com.meterpulse.app.domain.backup

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Pure Kotlin serializer/deserializer for [MeterPulseBackupV1].
 * Checks `schemaVersion` explicitly before typed decoding so unrelated JSON or future versions fail safely.
 */
object BackupSerializer {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = true
    }

    fun encode(backup: MeterPulseBackupV1): String = json.encodeToString(backup)

    fun decode(rawJson: String): BackupDecodeResult {
        val cleaned = rawJson.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) {
            return BackupDecodeResult.MalformedJson("Empty backup file")
        }

        val rootElement = runCatching { json.parseToJsonElement(cleaned) }
            .getOrElse { error ->
                return BackupDecodeResult.MalformedJson(error.message ?: "Invalid JSON")
            }

        val rootObject = rootElement as? JsonObject
            ?: return BackupDecodeResult.MalformedJson("Root JSON element must be an object")

        val schemaVersion = rootObject["schemaVersion"]?.jsonPrimitive?.intOrNull
            ?: return BackupDecodeResult.MalformedJson("Missing integer schemaVersion")

        if (schemaVersion != BackupLimits.CURRENT_SCHEMA_VERSION) {
            return BackupDecodeResult.UnsupportedSchemaVersion(schemaVersion)
        }

        return runCatching {
            val backup = json.decodeFromString<MeterPulseBackupV1>(cleaned)
            BackupDecodeResult.Success(backup)
        }.getOrElse { error ->
            BackupDecodeResult.MalformedJson(error.message ?: "Backup structure mismatch")
        }
    }
}
