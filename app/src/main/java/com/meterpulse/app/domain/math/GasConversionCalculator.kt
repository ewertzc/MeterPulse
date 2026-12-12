package com.meterpulse.app.domain.math

import java.math.BigDecimal

/**
 * Deterministic thermal gas energy converter following `kWh = m³ * z * H_s`.
 */
object GasConversionCalculator {
    fun convertM3ToKwh(
        volumeM3: BigDecimal,
        zFactor: BigDecimal,
        calorificValueHs: BigDecimal,
    ): BigDecimal = convertM3ToKwhExact(volumeM3, zFactor, calorificValueHs).roundReading()

    internal fun convertM3ToKwhExact(
        volumeM3: BigDecimal,
        zFactor: BigDecimal,
        calorificValueHs: BigDecimal,
    ): BigDecimal {
        require(volumeM3 >= BigDecimal.ZERO) {
            "Gas volume ($volumeM3) must not be negative."
        }
        require(zFactor > BigDecimal.ZERO) {
            "Gas Zustandszahl z ($zFactor) must be positive."
        }
        require(calorificValueHs > BigDecimal.ZERO) {
            "Gas Brennwert H_s ($calorificValueHs) must be positive."
        }
        return volumeM3.multiply(zFactor).multiply(calorificValueHs)
    }

    /**
     * Null-safe variant used when a gas contract or tariff period has no `z`/`H_s` configured yet.
     */
    fun tryConvertM3ToKwh(
        volumeM3: BigDecimal,
        zFactor: BigDecimal?,
        calorificValueHs: BigDecimal?,
    ): BigDecimal? = tryConvertM3ToKwhExact(volumeM3, zFactor, calorificValueHs)?.roundReading()

    internal fun tryConvertM3ToKwhExact(
        volumeM3: BigDecimal,
        zFactor: BigDecimal?,
        calorificValueHs: BigDecimal?,
    ): BigDecimal? {
        if (volumeM3 < BigDecimal.ZERO) return null
        if (zFactor == null || calorificValueHs == null) return null
        if (zFactor <= BigDecimal.ZERO || calorificValueHs <= BigDecimal.ZERO) return null
        return volumeM3.multiply(zFactor).multiply(calorificValueHs)
    }
}
