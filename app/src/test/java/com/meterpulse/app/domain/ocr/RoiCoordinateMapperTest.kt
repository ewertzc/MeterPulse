package com.meterpulse.app.domain.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoiCoordinateMapperTest {

    // Asymmetric ROI so 0°/90°/180°/270° bugs are immediately caught!
    private val roi = NormalizedRect(
        left = 0.10f,
        top = 0.20f,
        right = 0.70f,
        bottom = 0.40f,
    )

    @Test
    fun `maps ROI accurately at 0 degrees`() {
        val full = IntCropRect(0, 0, 1000, 500)
        val mapped = RoiCoordinateMapper.mapUprightRoiToBuffer(
            uprightRoi = roi,
            bufferWidth = 1000,
            bufferHeight = 500,
            bufferCropRect = full,
            rotationDegrees = 0,
        )

        assertEquals(IntCropRect(100, 100, 700, 200), mapped)
    }

    @Test
    fun `maps ROI accurately at 90 degrees portrait sensor orientation`() {
        // Typical portrait phone: raw buffer is 1000x500 landscape rotated 90° CW -> upright is 500x1000.
        // Inverse of 90° CW: rx = [v0, v1] = [0.20, 0.40], ry = [1 - u1, 1 - u0] = [0.30, 0.90].
        val full = IntCropRect(0, 0, 1000, 500)
        val mapped = RoiCoordinateMapper.mapUprightRoiToBuffer(
            uprightRoi = roi,
            bufferWidth = 1000,
            bufferHeight = 500,
            bufferCropRect = full,
            rotationDegrees = 90,
        )

        assertEquals(IntCropRect(200, 150, 400, 450), mapped)
    }

    @Test
    fun `maps ROI accurately at 180 degrees`() {
        // Inverse of 180°: rx = [1 - u1, 1 - u0] = [0.30, 0.90], ry = [1 - v1, 1 - v0] = [0.60, 0.80].
        val full = IntCropRect(0, 0, 1000, 500)
        val mapped = RoiCoordinateMapper.mapUprightRoiToBuffer(
            uprightRoi = roi,
            bufferWidth = 1000,
            bufferHeight = 500,
            bufferCropRect = full,
            rotationDegrees = 180,
        )

        assertEquals(IntCropRect(300, 300, 900, 400), mapped)
    }

    @Test
    fun `maps ROI accurately at 270 degrees`() {
        // Inverse of 270° CW: rx = [1 - v1, 1 - v0] = [0.60, 0.80], ry = [u0, u1] = [0.10, 0.70].
        val full = IntCropRect(0, 0, 1000, 500)
        val mapped = RoiCoordinateMapper.mapUprightRoiToBuffer(
            uprightRoi = roi,
            bufferWidth = 1000,
            bufferHeight = 500,
            bufferCropRect = full,
            rotationDegrees = 270,
        )

        assertEquals(IntCropRect(600, 50, 800, 350), mapped)
    }

    @Test
    fun `applies FILL_CENTER viewport aspect alignment when HAL leaves full cropRect uncropped`() {
        // Raw 1200x800 landscape rotated 90° -> upright 800x1200 (aspect 0.667).
        // Viewport is 500x1000 (aspect 0.500 -> narrower than 0.667).
        // Aligned upright crop should center-trim width from 800 to 600 (trim 100 on each side -> raw Y in [100..700]).
        val aligned = RoiCoordinateMapper.alignCropToViewportAspect(
            crop = IntCropRect(0, 0, 1200, 800),
            rotationDegrees = 90,
            viewportWidth = 500,
            viewportHeight = 1000,
        )

        assertEquals(IntCropRect(0, 100, 1200, 700), aligned)
    }

    @Test
    fun `handles zero or invalid buffer dimensions without throwing`() {
        val mapped = RoiCoordinateMapper.mapUprightRoiToBuffer(
            uprightRoi = roi,
            bufferWidth = 0,
            bufferHeight = 0,
            bufferCropRect = IntCropRect(0, 0, 0, 0),
            rotationDegrees = 90,
        )
        assertTrue(mapped.isEmpty)
    }
}
