package com.meterpulse.app.domain.model

import java.math.BigDecimal
import java.time.LocalDate

data class Contract(
    val id: Long = 0L,
    val supplyPointId: Long,
    val providerName: String,
    val tariffName: String,
    val contractNumber: String? = null,
    val billingCycleStartMonth: Int = 1,
    val billingCycleStartDay: Int = 1,
    val prepaymentMonthsPerYear: Int = 12,
    val isActive: Boolean = true,
    val notes: String? = null,
    val createdAtEpochMillis: Long,
) {
    init {
        require(billingCycleStartMonth in 1..12) {
            "billingCycleStartMonth must be in 1..12, got $billingCycleStartMonth."
        }
        require(billingCycleStartDay in 1..31) {
            "billingCycleStartDay must be in 1..31, got $billingCycleStartDay."
        }
        require(prepaymentMonthsPerYear in 1..12) {
            "prepaymentMonthsPerYear must be in 1..12, got $prepaymentMonthsPerYear."
        }
    }
}

/**
 * Historical tariff period belonging to a [Contract].
 * Date validity [validFrom, validUntil] is inclusive on both ends; `validUntil == null` means open-ended.
 */
data class TariffPeriod(
    val id: Long = 0L,
    val contractId: Long,
    val validFrom: LocalDate,
    val validUntil: LocalDate? = null,
    val basePriceEurPerMonth: BigDecimal = BigDecimal.ZERO,
    val monthlyPrepaymentEur: BigDecimal = BigDecimal.ZERO,
    val annualBonusEur: BigDecimal = BigDecimal.ZERO,
    val workPriceCtPerKwh: BigDecimal? = null,
    val workPriceHtCtPerKwh: BigDecimal? = null,
    val workPriceNtCtPerKwh: BigDecimal? = null,
    val feedInTariffCtPerKwh: BigDecimal? = null,
    val gasZFactor: BigDecimal? = null,
    val gasCalorificValueHs: BigDecimal? = null,
    val waterPriceEurPerM3: BigDecimal? = null,
    val wastewaterPriceEurPerM3: BigDecimal? = null,
    val excludeWastewater: Boolean = false,
) {
    init {
        if (validUntil != null) {
            require(!validUntil.isBefore(validFrom)) {
                "validUntil ($validUntil) must not be before validFrom ($validFrom)."
            }
        }
    }

    fun covers(date: LocalDate): Boolean =
        !date.isBefore(validFrom) && (validUntil == null || !date.isAfter(validUntil))
}

data class ContractWithPeriods(
    val contract: Contract,
    val tariffPeriods: List<TariffPeriod>,
) {
    /**
     * A contract is considered expired / past as of [asOfDate] when it is explicitly marked
     * inactive (`isActive == false`) or when it has at least one tariff period and every period
     * ended strictly before [asOfDate].
     */
    fun isExpired(asOfDate: LocalDate): Boolean =
        !contract.isActive ||
            (tariffPeriods.isNotEmpty() && tariffPeriods.all { period ->
                period.validUntil != null && period.validUntil.isBefore(asOfDate)
            })
}
