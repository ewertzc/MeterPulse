package com.meterpulse.app.domain

import java.math.BigDecimal
import java.math.RoundingMode

object MeterReadingDeltaSmoke {
    private const val READING_SCALE = 3

    fun computeNonNegativeDelta(
        previousReading: BigDecimal,
        currentReading: BigDecimal,
    ): BigDecimal {
        require(currentReading >= previousReading) {
            "Current reading ($currentReading) must be >= previous reading ($previousReading)."
        }
        return currentReading
            .subtract(previousReading)
            .setScale(READING_SCALE, RoundingMode.HALF_UP)
    }
}
