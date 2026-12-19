package com.meterpulse.app.domain.qr

import com.meterpulse.app.domain.model.MeterType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeterQrPayloadTest {

    @Test
    fun `encodes and parses valid positive meter IDs strictly without PII`() {
        val validIds = listOf(1L, 7L, 42L, 987_654_321L, Long.MAX_VALUE)
        for (id in validIds) {
            val encoded = MeterQrPayload.encode(id)
            assertEquals("meterpulse://meter/$id", encoded)
            assertEquals(id, MeterQrPayload.parseMeterId(encoded))
        }

        val item = MeterQrLabelItem(
            meterId = 15L,
            meterName = "Iskra Hauptstrom",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "1ISK0098765432",
            location = "Keller Flur",
        )
        assertEquals("meterpulse://meter/15", item.qrPayload)
        assertFalse(item.qrPayload.contains("Iskra"))
        assertFalse(item.qrPayload.contains("1ISK0098765432"))
        assertFalse(item.qrPayload.contains("Keller"))
    }

    @Test
    fun `rejects foreign schemes, query params, extra path segments, invalid IDs, overflow, and whitespace`() {
        val rejectedInputs = listOf(
            null,
            "",
            "   ",
            "meterpulse://meter/0",
            "meterpulse://meter/-1",
            "meterpulse://meter/+1",
            "meterpulse://meter/01",
            "meterpulse://meter/007",
            "meterpulse://meter/abc",
            "meterpulse://meter/9223372036854775808", // Long.MAX_VALUE + 1 overflow
            "meterpulse://meter/99999999999999999999",
            "meterpulse://meter/12?foo=bar",
            "meterpulse://meter/12#section",
            "meterpulse://meter/12/",
            "meterpulse://meter/12/edit",
            "meterpulse://contract/12",
            "meterpulse://launch/open_scanner",
            "https://meterpulse.app/meter/12",
            "http://meter/12",
            "javascript:alert(1)",
            "METERPULSE://meter/12",
            "meterpulse://METER/12",
            " meterpulse://meter/12",
            "meterpulse://meter/12 ",
            "meterpulse://meter/12\n",
            "\tmeterpulse://meter/12",
        )

        for (raw in rejectedInputs) {
            assertNull("Expected null for untrusted/malformed input '$raw'", MeterQrPayload.parseMeterId(raw))
        }
    }

    @Test
    fun `rejects non-positive meterId in encode`() {
        for (badId in listOf(0L, -1L, Long.MIN_VALUE)) {
            val threw = runCatching { MeterQrPayload.encode(badId) }.isFailure
            assertTrue("Expected encode($badId) to fail", threw)
        }
    }

    @Test
    fun `computes A4 2x4 page counts, routing decisions, and sanitized file names deterministically`() {
        assertEquals(0, MeterQrLabelSpec.pageCountFor(0))
        assertEquals(1, MeterQrLabelSpec.pageCountFor(1))
        assertEquals(1, MeterQrLabelSpec.pageCountFor(8))
        assertEquals(2, MeterQrLabelSpec.pageCountFor(9))
        assertEquals(2, MeterQrLabelSpec.pageCountFor(16))
        assertEquals(3, MeterQrLabelSpec.pageCountFor(17))

        assertEquals(
            QrMeterRouteDecision.OpenScanner(7L),
            MeterQrLabelSpec.resolveRoute(meterId = 7L, activeMeterIds = setOf(3L, 7L)),
        )
        assertEquals(
            QrMeterRouteDecision.NotFoundOrArchived,
            MeterQrLabelSpec.resolveRoute(meterId = 99L, activeMeterIds = setOf(3L, 7L)),
        )
        assertEquals(
            QrMeterRouteDecision.NotFoundOrArchived,
            MeterQrLabelSpec.resolveRoute(meterId = 0L, activeMeterIds = setOf(0L, 7L)),
        )

        val date = LocalDate.of(2026, 12, 14)
        assertEquals(
            "MeterPulse-QR-Labels-2026-12-14.pdf",
            MeterQrLabelSpec.buildSuggestedFileName(singleMeterName = null, asOfDate = date),
        )
        assertEquals(
            "MeterPulse-QR-Hauptstrom-EG-2026-12-14.pdf",
            MeterQrLabelSpec.buildSuggestedFileName(singleMeterName = "Hauptstrom (EG)", asOfDate = date),
        )
    }
}
