package com.meterpulse.app.domain.model

import java.math.BigDecimal
import java.time.LocalDate

enum class ReadingKind {
    REGULAR,
    INITIAL,
    REPLACEMENT_CLOSING,
    REPLACEMENT_OPENING,
}

data class Reading(
    val id: Long = 0L,
    val registerId: Long,
    val readingDate: LocalDate,
    val recordedAtEpochMillis: Long,
    val value: BigDecimal,
    val kind: ReadingKind = ReadingKind.REGULAR,
    val isRollover: Boolean = false,
    val note: String? = null,
    val reportedToProvider: Boolean = false,
    val photoPath: String? = null,
)
