package com.meterpulse.app.data.qr

import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.meterpulse.app.domain.qr.MeterQrPayload
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Lightweight, 100 % offline CameraX [ImageAnalysis.Analyzer] for scanning MeterPulse QR stickers.
 *
 * Guardrails:
 * - **Single-fire lock:** After the first valid `meterpulse://meter/{id}` payload is decoded,
 *   [hasMatched] locks immediately so duplicate callbacks or back-navigation loops cannot occur.
 * - **Zero Bitmap allocation:** Reads only the Y (luminance) plane of `YUV_420_888` frames.
 * - **Strict untrusted-input gate:** Foreign QR payloads (URLs, Wi-Fi, arbitrary text) are NEVER
 *   opened and only trigger a rate-limited [onForeignQrDetected] callback.
 * - Guaranteed `imageProxy.close()` in `finally`.
 */
class MeterQrImageAnalyzer(
    private val onValidMeterQr: (meterId: Long) -> Unit,
    private val onForeignQrDetected: () -> Unit,
) : ImageAnalysis.Analyzer {

    private val isClosed = AtomicBoolean(false)
    private val hasMatched = AtomicBoolean(false)
    private val lastAnalyzedMs = AtomicLong(0L)
    private val lastForeignNoticeMs = AtomicLong(0L)

    override fun analyze(imageProxy: ImageProxy) {
        try {
            if (isClosed.get() || hasMatched.get()) return

            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastAnalyzedMs.get() < MIN_ANALYSIS_INTERVAL_MS) return
            lastAnalyzedMs.set(nowMs)

            val yPlane = imageProxy.planes.firstOrNull() ?: return
            val width = imageProxy.width
            val height = imageProxy.height
            if (width <= 0 || height <= 0) return

            val luma = extractTightLuminance(
                buffer = yPlane.buffer,
                width = width,
                height = height,
                rowStride = yPlane.rowStride,
                pixelStride = yPlane.pixelStride,
            )

            // Fast center-crop decode (matches on-screen viewfinder square), then full-frame fallback.
            val cropSize = (minOf(width, height) * 0.78f).toInt().coerceAtLeast(1)
            val cropLeft = (width - cropSize) / 2
            val cropTop = (height - cropSize) / 2

            val decoded = MeterQrCodeEngine.decodeFromLuminance(
                luma = luma,
                width = width,
                height = height,
                cropLeft = cropLeft,
                cropTop = cropTop,
                cropWidth = cropSize,
                cropHeight = cropSize,
            ) ?: MeterQrCodeEngine.decodeFromLuminance(
                luma = luma,
                width = width,
                height = height,
            )

            if (decoded == null) return

            val meterId = MeterQrPayload.parseMeterId(decoded)
            if (meterId != null) {
                if (hasMatched.compareAndSet(false, true)) {
                    onValidMeterQr(meterId)
                }
            } else {
                val prevNotice = lastForeignNoticeMs.get()
                if (nowMs - prevNotice >= FOREIGN_NOTICE_COOLDOWN_MS &&
                    lastForeignNoticeMs.compareAndSet(prevNotice, nowMs)
                ) {
                    onForeignQrDetected()
                }
            }
        } finally {
            imageProxy.close()
        }
    }

    fun close() {
        isClosed.set(true)
    }

    private fun extractTightLuminance(
        buffer: java.nio.ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
    ): ByteArray {
        val dup = buffer.duplicate()
        dup.rewind()
        val out = ByteArray(width * height)
        if (rowStride == width && pixelStride == 1) {
            dup.get(out, 0, minOf(out.size, dup.remaining()))
            return out
        }
        val rowBytes = ByteArray(rowStride)
        for (y in 0 until height) {
            val remaining = dup.remaining()
            if (remaining <= 0) break
            val toRead = minOf(rowStride, remaining)
            dup.get(rowBytes, 0, toRead)
            val dstRow = y * width
            if (pixelStride == 1) {
                System.arraycopy(rowBytes, 0, out, dstRow, minOf(width, toRead))
            } else {
                var srcX = 0
                for (x in 0 until width) {
                    if (srcX >= toRead) break
                    out[dstRow + x] = rowBytes[srcX]
                    srcX += pixelStride
                }
            }
        }
        return out
    }

    companion object {
        private const val MIN_ANALYSIS_INTERVAL_MS: Long = 140L
        private const val FOREIGN_NOTICE_COOLDOWN_MS: Long = 1_800L
    }
}
