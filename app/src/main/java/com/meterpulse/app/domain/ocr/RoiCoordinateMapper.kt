package com.meterpulse.app.domain.ocr

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin coordinate mapper translating an upright viewport ROI ([NormalizedRect]) into
 * exact raw camera-buffer pixel bounds across all sensor orientations (`0°`, `90°`, `180°`, `270°`).
 */
object RoiCoordinateMapper {

    /**
     * Maps [uprightRoi] defined on the visible upright viewfinder (`viewportWidth x viewportHeight`)
     * into pixel bounds inside the raw unrotated `ImageProxy` buffer (`bufferWidth x bufferHeight`).
     *
     * If [bufferCropRect] does not yet match the upright viewport aspect ratio (e.g. OEM HAL ignored
     * `ViewPort` crop on `ImageAnalysis`), this method automatically applies `FILL_CENTER` aspect
     * cropping to [bufferCropRect] first so the cropped ROI still matches what the user sees.
     */
    fun mapUprightRoiToBuffer(
        uprightRoi: NormalizedRect,
        bufferWidth: Int,
        bufferHeight: Int,
        bufferCropRect: IntCropRect,
        rotationDegrees: Int,
        viewportWidth: Int = 0,
        viewportHeight: Int = 0,
    ): IntCropRect {
        if (bufferWidth <= 0 || bufferHeight <= 0) {
            return IntCropRect(0, 0, 0, 0)
        }

        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        val clampedCrop = clampToBuffer(bufferCropRect, bufferWidth, bufferHeight)
        val alignedCrop = alignCropToViewportAspect(
            crop = clampedCrop,
            rotationDegrees = normalizedRotation,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
        )

        val u0 = uprightRoi.left
        val u1 = uprightRoi.right
        val v0 = uprightRoi.top
        val v1 = uprightRoi.bottom

        // Inverse of clockwise image rotation by `normalizedRotation` degrees:
        //   0°:   rx = u,       ry = v
        //   90°:  rx = v,       ry = 1 - u
        //   180°: rx = 1 - u,   ry = 1 - v
        //   270°: rx = 1 - v,   ry = u
        val rx0: Float
        val rx1: Float
        val ry0: Float
        val ry1: Float
        when (normalizedRotation) {
            90 -> {
                rx0 = v0
                rx1 = v1
                ry0 = 1f - u1
                ry1 = 1f - u0
            }

            180 -> {
                rx0 = 1f - u1
                rx1 = 1f - u0
                ry0 = 1f - v1
                ry1 = 1f - v0
            }

            270 -> {
                rx0 = 1f - v1
                rx1 = 1f - v0
                ry0 = u0
                ry1 = u1
            }

            else -> {
                rx0 = u0
                rx1 = u1
                ry0 = v0
                ry1 = v1
            }
        }

        val cropW = alignedCrop.width.toFloat()
        val cropH = alignedCrop.height.toFloat()

        val rawLeft = (alignedCrop.left + rx0 * cropW).roundToInt().coerceIn(0, bufferWidth - 1)
        val rawTop = (alignedCrop.top + ry0 * cropH).roundToInt().coerceIn(0, bufferHeight - 1)
        val rawRight = (alignedCrop.left + rx1 * cropW).roundToInt().coerceIn(rawLeft + 1, bufferWidth)
        val rawBottom = (alignedCrop.top + ry1 * cropH).roundToInt().coerceIn(rawTop + 1, bufferHeight)

        return IntCropRect(
            left = rawLeft,
            top = rawTop,
            right = rawRight,
            bottom = rawBottom,
        )
    }

    /**
     * Ensures [crop] matches the `FILL_CENTER` aspect ratio of the upright viewport when viewport
     * dimensions are known.
     */
    fun alignCropToViewportAspect(
        crop: IntCropRect,
        rotationDegrees: Int,
        viewportWidth: Int,
        viewportHeight: Int,
    ): IntCropRect {
        if (crop.isEmpty || viewportWidth <= 0 || viewportHeight <= 0) return crop

        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        val swapsAxes = normalizedRotation == 90 || normalizedRotation == 270

        val uprightCropW = if (swapsAxes) crop.height.toFloat() else crop.width.toFloat()
        val uprightCropH = if (swapsAxes) crop.width.toFloat() else crop.height.toFloat()
        val cropAspect = uprightCropW / uprightCropH
        val viewAspect = viewportWidth.toFloat() / viewportHeight.toFloat()

        // Already aligned within 2% tolerance (CameraX ViewPort crop applied cleanly).
        if (abs(cropAspect - viewAspect) / viewAspect <= 0.02f) {
            return crop
        }

        // Compute centered sub-crop in upright dimensions, then map back to buffer axes.
        val targetUprightW: Float
        val targetUprightH: Float
        if (cropAspect > viewAspect) {
            targetUprightH = uprightCropH
            targetUprightW = uprightCropH * viewAspect
        } else {
            targetUprightW = uprightCropW
            targetUprightH = uprightCropW / viewAspect
        }

        val targetRawW = (if (swapsAxes) targetUprightH else targetUprightW).roundToInt().coerceIn(1, crop.width)
        val targetRawH = (if (swapsAxes) targetUprightW else targetUprightH).roundToInt().coerceIn(1, crop.height)

        val trimX = (crop.width - targetRawW) / 2
        val trimY = (crop.height - targetRawH) / 2

        return IntCropRect(
            left = crop.left + trimX,
            top = crop.top + trimY,
            right = crop.left + trimX + targetRawW,
            bottom = crop.top + trimY + targetRawH,
        )
    }

    private fun clampToBuffer(rect: IntCropRect, bufferWidth: Int, bufferHeight: Int): IntCropRect {
        if (rect.isEmpty) {
            return IntCropRect(0, 0, bufferWidth, bufferHeight)
        }
        val l = rect.left.coerceIn(0, bufferWidth - 1)
        val t = rect.top.coerceIn(0, bufferHeight - 1)
        val r = rect.right.coerceIn(l + 1, bufferWidth)
        val b = rect.bottom.coerceIn(t + 1, bufferHeight)
        return IntCropRect(l, t, r, b)
    }
}
