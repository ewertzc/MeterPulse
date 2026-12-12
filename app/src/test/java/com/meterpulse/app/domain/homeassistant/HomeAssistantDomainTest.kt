package com.meterpulse.app.domain.homeassistant

import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAssistantDomainTest {

    // ---- URL & Token Validation ----

    @Test
    fun `validateUrl accepts https local and custom domains and strips trailing slash`() {
        val result = HomeAssistantUrlValidator.validateUrl("https://ha.example.home:8443/ha/")
        assertTrue(result is HaUrlValidationResult.Valid)
        val valid = result as HaUrlValidationResult.Valid
        assertEquals("https://ha.example.home:8443/ha", valid.normalizedBaseUrl)
        assertEquals(HaUrlTransportKind.HTTPS, valid.transportKind)
    }

    @Test
    fun `validateUrl accepts local mDNS http and classifies LOCAL_MDNS_HTTP`() {
        val local = HomeAssistantUrlValidator.validateUrl("http://homeassistant.local:8123/")
        assertTrue(local is HaUrlValidationResult.Valid)
        assertEquals(HaUrlTransportKind.LOCAL_MDNS_HTTP, (local as HaUrlValidationResult.Valid).transportKind)
        assertEquals("http://homeassistant.local:8123", local.normalizedBaseUrl)

        val fritz = HomeAssistantUrlValidator.validateUrl("http://ha.fritz.box:8123")
        assertTrue(fritz is HaUrlValidationResult.Valid)
        assertEquals(HaUrlTransportKind.LOCAL_MDNS_HTTP, (fritz as HaUrlValidationResult.Valid).transportKind)
    }

    @Test
    fun `validateUrl classifies RFC1918 http IP as LOCAL_IP_HTTP and rejects public http`() {
        val lanIp = HomeAssistantUrlValidator.validateUrl("http://192.168.178.42:8123")
        assertTrue(lanIp is HaUrlValidationResult.Valid)
        assertEquals(HaUrlTransportKind.LOCAL_IP_HTTP, (lanIp as HaUrlValidationResult.Valid).transportKind)

        val tenNet = HomeAssistantUrlValidator.validateUrl("http://10.0.1.5:8123")
        assertTrue(tenNet is HaUrlValidationResult.Valid)
        assertEquals(HaUrlTransportKind.LOCAL_IP_HTTP, (tenNet as HaUrlValidationResult.Valid).transportKind)

        val publicHttp = HomeAssistantUrlValidator.validateUrl("http://ha.public-cloud.org:8123")
        assertEquals(
            HaUrlValidationResult.Invalid(HaUrlValidationError.PUBLIC_HTTP_NOT_ALLOWED),
            publicHttp,
        )
    }

    @Test
    fun `validateUrl rejects embedded credentials query fragments and unsupported schemes`() {
        assertEquals(
            HaUrlValidationResult.Invalid(HaUrlValidationError.CREDENTIALS_NOT_ALLOWED),
            HomeAssistantUrlValidator.validateUrl("https://user:secret@homeassistant.local:8123"),
        )
        assertEquals(
            HaUrlValidationResult.Invalid(HaUrlValidationError.QUERY_OR_FRAGMENT_NOT_ALLOWED),
            HomeAssistantUrlValidator.validateUrl("https://homeassistant.local:8123?token=abc"),
        )
        assertEquals(
            HaUrlValidationResult.Invalid(HaUrlValidationError.UNSUPPORTED_SCHEME),
            HomeAssistantUrlValidator.validateUrl("ftp://homeassistant.local"),
        )
        assertEquals(
            HaUrlValidationResult.Invalid(HaUrlValidationError.TOO_LONG),
            HomeAssistantUrlValidator.validateUrl("https://" + "a".repeat(300) + ".local"),
        )
    }

    @Test
    fun `validateToken enforces length and rejects whitespace or control chars`() {
        val ok = HomeAssistantUrlValidator.validateToken("  eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9_valid  ")
        assertTrue(ok is HaTokenValidationResult.Valid)
        assertEquals("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9_valid", (ok as HaTokenValidationResult.Valid).token)

        assertEquals(
            HaTokenValidationResult.Invalid(HaTokenValidationError.EMPTY),
            HomeAssistantUrlValidator.validateToken("   "),
        )
        assertEquals(
            HaTokenValidationResult.Invalid(HaTokenValidationError.TOO_SHORT),
            HomeAssistantUrlValidator.validateToken("short_tok"),
        )
        assertEquals(
            HaTokenValidationResult.Invalid(HaTokenValidationError.CONTAINS_WHITESPACE_OR_CONTROL),
            HomeAssistantUrlValidator.validateToken("eyJhbGciOiJIUzI1Ni\nInjectedHeader"),
        )
    }

    // ---- Sensor Parsing & Filtering ----

    @Test
    fun `parseCompatibleSensors filters state_class units and handles unavailable unknown negative`() {
        val payload = """
            [
              {
                "entity_id": "sensor.strom_bezug_180",
                "state": "12345.6789",
                "last_updated": "2026-12-09T18:00:00+00:00",
                "attributes": {
                  "state_class": "total_increasing",
                  "device_class": "energy",
                  "unit_of_measurement": "kWh",
                  "friendly_name": "Strom Bezug 1.8.0"
                }
              },
              {
                "entity_id": "sensor.waermezaehler_gesamt",
                "state": "8420.5",
                "attributes": {
                  "state_class": "total",
                  "device_class": "energy",
                  "unit_of_measurement": "kWh",
                  "friendly_name": "Wärmezähler"
                }
              },
              {
                "entity_id": "sensor.gas_zaehler",
                "state": "unavailable",
                "attributes": {
                  "state_class": "total_increasing",
                  "device_class": "gas",
                  "unit_of_measurement": "m³",
                  "friendly_name": "Gaszähler"
                }
              },
              {
                "entity_id": "sensor.wasser_kalt",
                "state": "unknown",
                "attributes": {
                  "state_class": "total_increasing",
                  "device_class": "water",
                  "unit_of_measurement": "m3",
                  "friendly_name": "Kaltwasser"
                }
              },
              {
                "entity_id": "sensor.pv_fehlerhaft_negativ",
                "state": "-12.4",
                "attributes": {
                  "state_class": "total_increasing",
                  "device_class": "energy",
                  "unit_of_measurement": "kWh",
                  "friendly_name": "PV Negativ"
                }
              },
              {
                "entity_id": "sensor.strom_leistung_watt",
                "state": "420",
                "attributes": {
                  "state_class": "measurement",
                  "device_class": "power",
                  "unit_of_measurement": "W",
                  "friendly_name": "Aktuelle Leistung"
                }
              },
              {
                "entity_id": "switch.heizung",
                "state": "on",
                "attributes": {
                  "state_class": "total_increasing",
                  "unit_of_measurement": "kWh"
                }
              }
            ]
        """.trimIndent()

        val result = HomeAssistantSensorParser.parseCompatibleSensors(payload)
        assertTrue(result is HaStatesParseResult.Success)
        val candidates = (result as HaStatesParseResult.Success).candidates
        assertEquals(5, candidates.size)

        val strom = candidates.first { it.entityId == "sensor.strom_bezug_180" }
        assertEquals(MeasurementUnit.KWH, strom.unit)
        assertEquals(HaSensorStateValue.Valid(BigDecimal("12345.679")), strom.stateValue)

        val heat = candidates.first { it.entityId == "sensor.waermezaehler_gesamt" }
        assertEquals(MeasurementUnit.KWH, heat.unit)
        assertEquals(HaSensorStateValue.Valid(BigDecimal("8420.5")), heat.stateValue)

        val gas = candidates.first { it.entityId == "sensor.gas_zaehler" }
        assertEquals(MeasurementUnit.CUBIC_METER, gas.unit)
        assertEquals(HaSensorStateValue.Unavailable, gas.stateValue)

        val water = candidates.first { it.entityId == "sensor.wasser_kalt" }
        assertEquals(MeasurementUnit.CUBIC_METER, water.unit)
        assertEquals(HaSensorStateValue.Unknown, water.stateValue)

        val negative = candidates.first { it.entityId == "sensor.pv_fehlerhaft_negativ" }
        assertTrue(negative.stateValue is HaSensorStateValue.Negative)
    }

    // ---- Sync Planner (All Media incl. HEAT_KWH + Plausibility + Manual Guard) ----

    @Test
    fun `planSync imports valid electricity PV gas water and HEAT_KWH readings`() {
        val syncDate = LocalDate.of(2026, 12, 9)
        val prevDate = LocalDate.of(2026, 12, 1)

        val pvMeter = meterWithRegisters(
            id = 1L,
            type = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            registers = listOf(
                MeterRegister(id = 10L, meterId = 1L, role = RegisterRole.GRID_IMPORT, obisCode = "1.8.0"),
                MeterRegister(id = 11L, meterId = 1L, role = RegisterRole.PV_FEED_IN, obisCode = "2.8.0"),
            ),
        )
        val heatMeter = meterWithRegisters(
            id = 2L,
            type = MeterType.HEAT_KWH,
            registers = listOf(
                MeterRegister(id = 20L, meterId = 2L, role = RegisterRole.HEAT_ENERGY),
            ),
        )
        val gasMeter = meterWithRegisters(
            id = 3L,
            type = MeterType.GAS,
            registers = listOf(
                MeterRegister(id = 30L, meterId = 3L, role = RegisterRole.GAS_VOLUME),
            ),
        )
        val waterMeter = meterWithRegisters(
            id = 4L,
            type = MeterType.WATER_COLD,
            registers = listOf(
                MeterRegister(id = 40L, meterId = 4L, role = RegisterRole.WATER_VOLUME),
            ),
        )

        val sensors = listOf(
            candidate("sensor.grid_180", MeasurementUnit.KWH, BigDecimal("5100.25"), "energy"),
            candidate("sensor.pv_280", MeasurementUnit.KWH, BigDecimal("2210.50"), "energy"),
            candidate("sensor.heat_kwh", MeasurementUnit.KWH, BigDecimal("8620.0"), "energy"),
            candidate("sensor.gas_m3", MeasurementUnit.CUBIC_METER, BigDecimal("1410.2"), "gas"),
            candidate("sensor.water_m3", MeasurementUnit.CUBIC_METER, BigDecimal("312.8"), "water"),
        )

        val existing = mapOf(
            10L to listOf(reading(10L, prevDate, "5020.0")),
            11L to listOf(reading(11L, prevDate, "2180.0")),
            20L to listOf(reading(20L, prevDate, "8500.0")),
            30L to listOf(reading(30L, prevDate, "1390.0")),
            40L to listOf(reading(40L, prevDate, "310.0")),
        )

        val plan = HomeAssistantSyncPlanner.planSync(
            activeMeters = listOf(pvMeter, heatMeter, gasMeter, waterMeter),
            sensorMappings = mapOf(
                10L to "sensor.grid_180",
                11L to "sensor.pv_280",
                20L to "sensor.heat_kwh",
                30L to "sensor.gas_m3",
                40L to "sensor.water_m3",
            ),
            fetchedSensors = sensors,
            existingReadingsByRegister = existing,
            syncDate = syncDate,
            syncTimestampEpochMillis = 1_796_800_000_000L,
        )

        assertEquals(5, plan.readingsToInsert.size)
        assertTrue(plan.skipped.isEmpty())
        val heatInsert = plan.readingsToInsert.first { it.registerId == 20L }
        assertEquals(BigDecimal("8620.0"), heatInsert.value)
        assertEquals("Home Assistant (sensor.heat_kwh)", heatInsert.note)
    }

    @Test
    fun `planSync never overwrites manual reading on same day and blocks implausible or unavailable values`() {
        val syncDate = LocalDate.of(2026, 12, 9)
        val prevDate = LocalDate.of(2026, 12, 8)

        val meters = listOf(
            meterWithRegisters(
                id = 1L,
                type = MeterType.ELECTRICITY_SINGLE,
                rolloverDigits = 5,
                registers = listOf(MeterRegister(id = 10L, meterId = 1L, role = RegisterRole.SINGLE_TARIFF, obisCode = "1.8.0")),
            ),
            meterWithRegisters(
                id = 2L,
                type = MeterType.HEAT_KWH,
                registers = listOf(MeterRegister(id = 20L, meterId = 2L, role = RegisterRole.HEAT_ENERGY)),
            ),
            meterWithRegisters(
                id = 3L,
                type = MeterType.GAS,
                registers = listOf(MeterRegister(id = 30L, meterId = 3L, role = RegisterRole.GAS_VOLUME)),
            ),
            meterWithRegisters(
                id = 4L,
                type = MeterType.WATER_COLD,
                registers = listOf(MeterRegister(id = 40L, meterId = 4L, role = RegisterRole.WATER_VOLUME)),
            ),
            meterWithRegisters(
                id = 5L,
                type = MeterType.ELECTRICITY_SINGLE,
                registers = listOf(MeterRegister(id = 50L, meterId = 5L, role = RegisterRole.SINGLE_TARIFF, obisCode = "1.8.0")),
            ),
        )

        val sensors = listOf(
            // Same date already has manual reading -> must NOT overwrite!
            candidate("sensor.manual_day", MeasurementUnit.KWH, BigDecimal("1010.0"), "energy"),
            // Backwards reading for HEAT_KWH -> must skip!
            candidate("sensor.heat_backwards", MeasurementUnit.KWH, BigDecimal("4900.0"), "energy"),
            // Unavailable gas sensor -> must skip!
            HaSensorCandidate(
                entityId = "sensor.gas_unavail",
                friendlyName = "Gas",
                unit = MeasurementUnit.CUBIC_METER,
                rawUnit = "m³",
                stateClass = "total_increasing",
                deviceClass = "gas",
                stateValue = HaSensorStateValue.Unavailable,
            ),
            // Unit mismatch (kWh mapped to water m³) -> must skip!
            candidate("sensor.wrong_unit", MeasurementUnit.KWH, BigDecimal("500.0"), "energy"),
            // Extreme jump (+500 kWh in 1 day, exceeds 250 kWh/day max) -> must skip!
            candidate("sensor.extreme_jump", MeasurementUnit.KWH, BigDecimal("2500.0"), "energy"),
        )

        val existing = mapOf(
            10L to listOf(reading(10L, syncDate, "1005.0", note = "Manuelle Ablesung")),
            20L to listOf(reading(20L, prevDate, "5000.0")),
            30L to listOf(reading(30L, prevDate, "200.0")),
            40L to listOf(reading(40L, prevDate, "50.0")),
            50L to listOf(reading(50L, prevDate, "2000.0")),
        )

        val plan = HomeAssistantSyncPlanner.planSync(
            activeMeters = meters,
            sensorMappings = mapOf(
                10L to "sensor.manual_day",
                20L to "sensor.heat_backwards",
                30L to "sensor.gas_unavail",
                40L to "sensor.wrong_unit",
                50L to "sensor.extreme_jump",
            ),
            fetchedSensors = sensors,
            existingReadingsByRegister = existing,
            syncDate = syncDate,
            syncTimestampEpochMillis = 1_796_800_000_000L,
        )

        assertTrue(plan.readingsToInsert.isEmpty())
        assertEquals(5, plan.skipped.size)
        val reasonsByRegister = plan.skipped.associate { it.registerId to it.reason }
        assertEquals(HaSkippedReason.DUPLICATE_OR_EXISTING_DATE, reasonsByRegister[10L])
        assertEquals(HaSkippedReason.BACKWARDS_READING, reasonsByRegister[20L])
        assertEquals(HaSkippedReason.UNAVAILABLE, reasonsByRegister[30L])
        assertEquals(HaSkippedReason.UNIT_MISMATCH, reasonsByRegister[40L])
        assertEquals(HaSkippedReason.IMPLAUSIBLE_JUMP, reasonsByRegister[50L])
    }

    // ---- Error Sanitization (Zero Token Leak) ----

    @Test
    fun `error sanitizer redacts raw token bearer header authorization and url credentials`() {
        val secret = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.superSecretPayload.signature123"
        val raw = "Failed connecting to https://admin:pass123@homeassistant.local:8123 " +
            "with Authorization: Bearer $secret and token=$secret\nNext line"

        val sanitized = HomeAssistantErrorSanitizer.sanitize(raw, secretToken = secret)
        assertFalse(sanitized.contains(secret))
        assertFalse(sanitized.contains("pass123"))
        assertFalse(sanitized.contains("superSecretPayload"))
        assertFalse(sanitized.contains('\n'))
        assertTrue(sanitized.contains("[REDACTED]"))
    }

    private fun meterWithRegisters(
        id: Long,
        type: MeterType,
        rolloverDigits: Int? = null,
        registers: List<MeterRegister>,
    ): MeterWithRegisters = MeterWithRegisters(
        meter = Meter(
            id = id,
            supplyPointId = id,
            name = "Meter $id",
            meterType = type,
            meterNumber = "NR-$id",
            rolloverDigits = rolloverDigits,
            installedOn = LocalDate.of(2024, 1, 1),
            createdAtEpochMillis = 1_700_000_000_000L,
        ),
        registers = registers,
    )

    private fun candidate(
        entityId: String,
        unit: MeasurementUnit,
        value: BigDecimal,
        deviceClass: String?,
    ): HaSensorCandidate = HaSensorCandidate(
        entityId = entityId,
        friendlyName = entityId,
        unit = unit,
        rawUnit = unit.symbol,
        stateClass = "total_increasing",
        deviceClass = deviceClass,
        stateValue = HaSensorStateValue.Valid(value),
    )

    private fun reading(
        registerId: Long,
        date: LocalDate,
        value: String,
        note: String? = null,
    ): Reading = Reading(
        id = registerId * 100L,
        registerId = registerId,
        readingDate = date,
        recordedAtEpochMillis = 1_700_000_000_000L,
        value = BigDecimal(value),
        kind = ReadingKind.REGULAR,
        note = note,
    )
}
