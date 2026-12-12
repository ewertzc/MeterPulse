package com.meterpulse.app.domain.homeassistant

import com.meterpulse.app.domain.math.DomainMathConfig
import com.meterpulse.app.domain.model.MeasurementUnit
import java.math.BigDecimal
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

sealed interface HaStatesParseResult {
    data class Success(
        val candidates: List<HaSensorCandidate>,
        val totalEntitiesInspected: Int,
        val truncated: Boolean,
    ) : HaStatesParseResult

    data class InvalidJson(val reason: String) : HaStatesParseResult
}

@Serializable
private data class HaRawStateDto(
    @SerialName("entity_id")
    val entityId: String? = null,
    @SerialName("state")
    val state: String? = null,
    @SerialName("last_updated")
    val lastUpdated: String? = null,
    @SerialName("attributes")
    val attributes: Map<String, JsonElement>? = null,
)

object HomeAssistantSensorParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        explicitNulls = false
    }

    private val SUPPORTED_STATE_CLASSES = setOf("total_increasing", "total")

    fun parseCompatibleSensors(rawJson: String): HaStatesParseResult {
        if (rawJson.isBlank()) {
            return HaStatesParseResult.InvalidJson("Empty states payload")
        }

        val rawList = try {
            json.decodeFromString<List<HaRawStateDto>>(rawJson)
        } catch (e: Exception) {
            return HaStatesParseResult.InvalidJson(e.message ?: "Malformed JSON")
        }

        val truncated = rawList.size > HomeAssistantLimits.MAX_ENTITY_COUNT
        val bounded = if (truncated) {
            rawList.subList(0, HomeAssistantLimits.MAX_ENTITY_COUNT)
        } else {
            rawList
        }

        val candidates = mutableListOf<HaSensorCandidate>()
        for (dto in bounded) {
            val entityId = dto.entityId?.trim() ?: continue
            if (!entityId.startsWith("sensor.", ignoreCase = false)) continue

            val attrs = dto.attributes ?: continue
            val stateClass = attrs.stringAttr("state_class")?.lowercase(Locale.ROOT) ?: continue
            if (stateClass !in SUPPORTED_STATE_CLASSES) continue

            val rawUnit = attrs.stringAttr("unit_of_measurement") ?: continue
            val unit = parseUnit(rawUnit) ?: continue

            val friendlyName = attrs.stringAttr("friendly_name")?.takeIf { it.isNotBlank() } ?: entityId
            val deviceClass = attrs.stringAttr("device_class")?.lowercase(Locale.ROOT)
            val parsedState = parseStateValue(dto.state)

            candidates.add(
                HaSensorCandidate(
                    entityId = entityId,
                    friendlyName = friendlyName,
                    unit = unit,
                    rawUnit = rawUnit,
                    stateClass = stateClass,
                    deviceClass = deviceClass,
                    stateValue = parsedState,
                    lastUpdatedIso = dto.lastUpdated?.trim()?.takeIf { it.isNotEmpty() },
                ),
            )
        }

        candidates.sortWith(
            compareBy<HaSensorCandidate>(
                { it.friendlyName.lowercase(Locale.ROOT) },
                { it.entityId.lowercase(Locale.ROOT) },
            ),
        )

        return HaStatesParseResult.Success(
            candidates = candidates,
            totalEntitiesInspected = bounded.size,
            truncated = truncated,
        )
    }

    fun parseUnit(rawUnit: String): MeasurementUnit? {
        val normalized = rawUnit.trim()
        return when {
            normalized.equals("kWh", ignoreCase = true) -> MeasurementUnit.KWH
            normalized == "m³" || normalized.equals("m3", ignoreCase = true) -> MeasurementUnit.CUBIC_METER
            else -> null
        }
    }

    fun parseStateValue(rawState: String?): HaSensorStateValue {
        val trimmed = rawState?.trim()
        if (trimmed.isNullOrEmpty()) {
            return HaSensorStateValue.Unknown
        }
        return when (trimmed.lowercase(Locale.ROOT)) {
            "unavailable" -> HaSensorStateValue.Unavailable
            "unknown", "none", "null" -> HaSensorStateValue.Unknown
            else -> {
                val parsed = try {
                    BigDecimal(trimmed)
                } catch (_: NumberFormatException) {
                    return HaSensorStateValue.InvalidNumeric(trimmed.take(32))
                }
                if (parsed < BigDecimal.ZERO) {
                    HaSensorStateValue.Negative(parsed)
                } else {
                    val normalized = if (parsed.scale() > DomainMathConfig.READING_SCALE) {
                        parsed.setScale(DomainMathConfig.READING_SCALE, DomainMathConfig.ROUNDING_MODE)
                    } else {
                        parsed
                    }
                    HaSensorStateValue.Valid(normalized)
                }
            }
        }
    }

    private fun Map<String, JsonElement>.stringAttr(key: String): String? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return primitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }
}
