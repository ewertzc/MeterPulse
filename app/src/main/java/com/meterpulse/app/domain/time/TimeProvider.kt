package com.meterpulse.app.domain.time

import java.time.LocalDate

interface TimeProvider {
    fun today(): LocalDate
    fun nowEpochMillis(): Long
}

object SystemTimeProvider : TimeProvider {
    override fun today(): LocalDate = LocalDate.now()
    override fun nowEpochMillis(): Long = System.currentTimeMillis()
}
