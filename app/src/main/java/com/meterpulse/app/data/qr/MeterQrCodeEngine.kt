package com.meterpulse.app.data.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Raw square QR module matrix without border quiet zone (`size × size`, `true` = dark module).
 */
class QrCodeMatrix(
    val size: Int,
    private val modules: BooleanArray,
) {
    fun isDark(x: Int, y: Int): Boolean {
        if (x !in 0 until size || y !in 0 until size) return false
        return modules[y * size + x]
    }
}

/**
 * 100 % offline ZXing-core wrapper strictly confined to `data/qr/`.
 *
 * - Encoding uses [ErrorCorrectionLevel.Q] (25 % damage tolerance for dusty/dim basement stickers)
 *   with `MARGIN = 0` so the PDF renderer draws an exact 4-module white quiet zone in vector space.
 * - Decoding operates directly on CameraX Y-plane luminance bytes (zero Bitmap allocations) with
 *   both [HybridBinarizer] and [GlobalHistogramBinarizer] fallback for uneven basement lighting.
 */
object MeterQrCodeEngine {

    private val decodeHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.CHARACTER_SET to "UTF-8",
    )

    fun encodeMatrix(
        payload: String,
        errorCorrection: ErrorCorrectionLevel = ErrorCorrectionLevel.Q,
    ): QrCodeMatrix {
        require(payload.isNotBlank()) { "QR payload must not be blank." }
        val hints = mapOf<EncodeHintType, Any>(
            EncodeHintType.ERROR_CORRECTION to errorCorrection,
            EncodeHintType.MARGIN to 0,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        val bitMatrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, hints)
        val size = bitMatrix.width
        val modules = BooleanArray(size * size)
        for (y in 0 until size) {
            val rowOffset = y * size
            for (x in 0 until size) {
                if (bitMatrix.get(x, y)) {
                    modules[rowOffset + x] = true
                }
            }
        }
        return QrCodeMatrix(size = size, modules = modules)
    }

    /**
     * Attempts to decode a single QR code from an 8-bit grayscale luminance buffer (`width × height`),
     * optionally cropped to `(cropLeft, cropTop, cropWidth, cropHeight)`.
     */
    fun decodeFromLuminance(
        luma: ByteArray,
        width: Int,
        height: Int,
        cropLeft: Int = 0,
        cropTop: Int = 0,
        cropWidth: Int = width,
        cropHeight: Int = height,
    ): String? {
        if (width <= 0 || height <= 0 || luma.size < width * height) return null
        val safeLeft = cropLeft.coerceIn(0, width - 1)
        val safeTop = cropTop.coerceIn(0, height - 1)
        val safeW = cropWidth.coerceIn(1, width - safeLeft)
        val safeH = cropHeight.coerceIn(1, height - safeTop)

        val source = PlanarYUVLuminanceSource(
            luma,
            width,
            height,
            safeLeft,
            safeTop,
            safeW,
            safeH,
            false,
        )
        val reader = QRCodeReader()

        val hybridResult = try {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), decodeHints)?.text
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }
        if (hybridResult != null) return hybridResult

        return try {
            reader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), decodeHints)?.text
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }
    }
}
