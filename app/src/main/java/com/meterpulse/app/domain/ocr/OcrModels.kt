package com.meterpulse.app.domain.ocr

import com.meterpulse.app.domain.math.PlausibilityReport
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate

/**
 * Normalized rectangle in upright display/viewport coordinates (`0f..1f`).
 */
data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    init {
        require(left in 0f..1f && top in 0f..1f && right in 0f..1f && bottom in 0f..1f) {
            "NormalizedRect coordinates must be in 0..1: ($left, $top, $right, $bottom)"
        }
        require(right > left && bottom > top) {
            "NormalizedRect must have positive area: ($left, $top, $right, $bottom)"
        }
    }

    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    companion object {
        /**
         * Narrow horizontal target strip tailored for mechanical roller dials and LCD meter windows.
         */
        val DefaultMeterWindow = NormalizedRect(
            left = 0.08f,
            top = 0.37f,
            right = 0.92f,
            bottom = 0.51f,
        )
    }
}

/**
 * Structured OCR text element extracted from ML Kit (`Text.Element` or `Text.Line`) with bounds
 * normalized to the upright ROI frame (`0f..1f` along X and Y).
 */
data class OcrTextElement(
    val text: String,
    val normalizedBounds: NormalizedRect,
)

/**
 * Which preprocessing pass produced a given OCR observation.
 */
enum class OcrPassKind {
    RAW,
    SEVEN_SEGMENT,
    LCD_MILD,
    LCD_STRONG,
}

/**
 * Pure-Kotlin integer pixel rectangle (no `android.graphics.Rect` dependency inside `domain/`).
 */
data class IntCropRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}

enum class OcrPlausibilityStatus {
    PLAUSIBLE,
    WARNING,
    IMPLAUSIBLE,
    NO_HISTORY,
}

data class OcrParseContext(
    val registerId: Long,
    val registerRole: RegisterRole,
    val obisCode: String? = registerRole.defaultObisCode,
    val rolloverDigits: Int? = null,
    val existingReadings: List<Reading> = emptyList(),
    val candidateDate: LocalDate,
    val asOfDate: LocalDate = candidateDate,
)

data class OcrReadingCandidate(
    val value: BigDecimal,
    val canonicalKey: String,
    val rawMatchedText: String,
    val inferredDecimal: Boolean,
    val matchedObisCode: String?,
    val score: Int,
    val plausibilityStatus: OcrPlausibilityStatus,
    val plausibilityReport: PlausibilityReport?,
    val normalizedBounds: NormalizedRect? = null,
)

data class OcrParseResult(
    val candidates: List<OcrReadingCandidate>,
    val detectedObisCodes: List<String>,
    val wasTruncated: Boolean,
) {
    val topCandidate: OcrReadingCandidate?
        get() = candidates.firstOrNull()
}

enum class OcrStabilityState {
    IDLE,
    SCANNING,
    STABILIZING,
    LOCKED,
}

data class OcrStabilizerSnapshot(
    val state: OcrStabilityState,
    val bestCandidate: OcrReadingCandidate?,
    val alternativeCandidates: List<OcrReadingCandidate>,
    val detectedObisCodes: List<String>,
    val consistentHitCount: Int,
    val requiredHitCount: Int,
)
