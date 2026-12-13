package com.meterpulse.app.domain.widget

import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate

/**
 * Pure-Kotlin hook allowing repositories to request an asynchronous homescreen widget refresh
 * without coupling domain or unit tests to Android/Glance APIs.
 */
interface WidgetRefresher {
    fun requestRefresh()
}

object NoOpWidgetRefresher : WidgetRefresher {
    override fun requestRefresh() = Unit
}

data class WidgetMeterRow(
    val meterId: Long,
    val meterName: String,
    val medium: UtilityMedium,
    val latestReadingValue: BigDecimal?,
    val unit: MeasurementUnit,
    val latestReadingDate: LocalDate?,
    val projectedBalanceEur: BigDecimal?,
    val trafficLight: PrepaymentTrafficLight?,
)

data class WidgetSnapshot(
    val asOfDate: LocalDate,
    val hasMeters: Boolean,
    val activeMeterCount: Int,
    val hasProjectedContracts: Boolean,
    val status: PrepaymentTrafficLight,
    val projectedBalanceEur: BigDecimal?,
    val projectedNetCostEur: BigDecimal?,
    val projectedPrepaymentTotalEur: BigDecimal?,
    val latestReadingDate: LocalDate?,
    val meterRows: List<WidgetMeterRow>,
    val remainingMeterCount: Int,
) {
    companion object {
        fun empty(asOfDate: LocalDate): WidgetSnapshot = WidgetSnapshot(
            asOfDate = asOfDate,
            hasMeters = false,
            activeMeterCount = 0,
            hasProjectedContracts = false,
            status = PrepaymentTrafficLight.NO_CONTRACT_DATA,
            projectedBalanceEur = null,
            projectedNetCostEur = null,
            projectedPrepaymentTotalEur = null,
            latestReadingDate = null,
            meterRows = emptyList(),
            remainingMeterCount = 0,
        )
    }
}
