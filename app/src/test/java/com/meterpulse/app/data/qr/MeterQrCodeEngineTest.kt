package com.meterpulse.app.data.qr

import com.meterpulse.app.domain.qr.MeterQrLabelSpec
import com.meterpulse.app.domain.qr.MeterQrPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeterQrCodeEngineTest {

    @Test
    fun `encodes and decodes meter QR payload cleanly across luminance round-trip with 4-module quiet zone`() {
        val payload = MeterQrPayload.encode(42L)
        val matrix = MeterQrCodeEngine.encodeMatrix(payload)
        assertTrue("QR matrix must be at least 21x21 modules", matrix.size >= 21)

        // Render matrix with 4-module white quiet zone into an 8-bit grayscale luminance frame,
        // mirroring both the printed A4 sticker geometry and CameraX Y-plane decoding.
        val scale = 6
        val quiet = MeterQrLabelSpec.QUIET_ZONE_MODULES
        val totalModules = matrix.size + quiet * 2
        val imgSize = totalModules * scale
        val luma = ByteArray(imgSize * imgSize) { 0xF0.toByte() } // bright paper

        for (my in 0 until matrix.size) {
            for (mx in 0 until matrix.size) {
                if (matrix.isDark(mx, my)) {
                    val px0 = (mx + quiet) * scale
                    val py0 = (my + quiet) * scale
                    for (dy in 0 until scale) {
                        val row = (py0 + dy) * imgSize
                        for (dx in 0 until scale) {
                            luma[row + px0 + dx] = 0x10.toByte() // dark ink
                        }
                    }
                }
            }
        }

        val decoded = MeterQrCodeEngine.decodeFromLuminance(luma, imgSize, imgSize)
        assertEquals(payload, decoded)
        assertEquals(42L, MeterQrPayload.parseMeterId(decoded))
    }

    @Test
    fun `decodes foreign QR string cleanly while MeterQrPayload strictly rejects it`() {
        val foreignUrl = "https://example.com/phishing?meter=1"
        val matrix = MeterQrCodeEngine.encodeMatrix(foreignUrl)
        val scale = 5
        val quiet = 4
        val imgSize = (matrix.size + quiet * 2) * scale
        val luma = ByteArray(imgSize * imgSize) { 0xFF.toByte() }

        for (my in 0 until matrix.size) {
            for (mx in 0 until matrix.size) {
                if (matrix.isDark(mx, my)) {
                    val px0 = (mx + quiet) * scale
                    val py0 = (my + quiet) * scale
                    for (dy in 0 until scale) {
                        val row = (py0 + dy) * imgSize
                        for (dx in 0 until scale) {
                            luma[row + px0 + dx] = 0x00.toByte()
                        }
                    }
                }
            }
        }

        val decoded = MeterQrCodeEngine.decodeFromLuminance(luma, imgSize, imgSize)
        assertEquals(foreignUrl, decoded)
        assertNull(MeterQrPayload.parseMeterId(decoded))
    }

    @Test
    fun `returns null safely on blank or degenerate luminance buffers`() {
        assertNull(MeterQrCodeEngine.decodeFromLuminance(ByteArray(0), 0, 0))
        assertNull(MeterQrCodeEngine.decodeFromLuminance(ByteArray(64 * 64) { 0x80.toByte() }, 64, 64))
    }
}
