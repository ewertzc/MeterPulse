package com.meterpulse.app.domain.usecase

import com.meterpulse.app.domain.math.PrepaymentRecommendation
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.math.RecommendationAction
import com.meterpulse.app.domain.math.RecommendationScope
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.TariffPeriod
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildContractsInsightsUseCaseTest {

    @Test
    fun `hero aggregates monthly prepayments by medium, excludes Balcony Solar and zero-prepayment segments`() {
        val heat = ActiveContractMixInput(
            medium = UtilityMedium.HEAT,
            meterType = MeterType.HEAT_KWH,
            contractWithPeriods = ContractWithPeriods(
                contract = Contract(
                    id = 1L,
                    supplyPointId = 10L,
                    providerName = "Fernwärme",
                    tariffName = "Komfort",
                    prepaymentMonthsPerYear = 12,
                    createdAtEpochMillis = 1L,
                ),
                tariffPeriods = listOf(
                    TariffPeriod(
                        id = 11L,
                        contractId = 1L,
                        validFrom = LocalDate.of(2025, 11, 1),
                        basePriceEurPerMonth = BigDecimal("25.00"),
                        monthlyPrepaymentEur = BigDecimal("357.38"),
                        workPriceCtPerKwh = BigDecimal("14.00"),
                    ),
                ),
            ),
        )
        val strom1 = ActiveContractMixInput(
            medium = UtilityMedium.ELECTRICITY,
            meterType = MeterType.ELECTRICITY_SINGLE,
            contractWithPeriods = ContractWithPeriods(
                contract = Contract(
                    id = 2L,
                    supplyPointId = 20L,
                    providerName = "EWR",
                    tariffName = "Basis",
                    prepaymentMonthsPerYear = 12,
                    createdAtEpochMillis = 2L,
                ),
                tariffPeriods = listOf(
                    TariffPeriod(
                        id = 21L,
                        contractId = 2L,
                        validFrom = LocalDate.of(2025, 11, 1),
                        basePriceEurPerMonth = BigDecimal("14.00"),
                        monthlyPrepaymentEur = BigDecimal("190.00"),
                        workPriceCtPerKwh = BigDecimal("30.00"),
                    ),
                ),
            ),
        )
        val waterZero = ActiveContractMixInput(
            medium = UtilityMedium.WATER,
            meterType = MeterType.WATER_COLD,
            contractWithPeriods = ContractWithPeriods(
                contract = Contract(
                    id = 3L,
                    supplyPointId = 30L,
                    providerName = "Wasserwerk",
                    tariffName = "Standard",
                    prepaymentMonthsPerYear = 11,
                    createdAtEpochMillis = 3L,
                ),
                tariffPeriods = listOf(
                    TariffPeriod(
                        id = 31L,
                        contractId = 3L,
                        validFrom = LocalDate.of(2026, 1, 1),
                        monthlyPrepaymentEur = BigDecimal.ZERO,
                        waterPriceEurPerM3 = BigDecimal("2.50"),
                    ),
                ),
            ),
        )
        val balconySolar = ActiveContractMixInput(
            medium = UtilityMedium.PV_FEED_IN,
            meterType = MeterType.BALCONY_SOLAR,
            contractWithPeriods = ContractWithPeriods(
                contract = Contract(
                    id = 4L,
                    supplyPointId = 40L,
                    providerName = "Balkon",
                    tariffName = "Satz",
                    createdAtEpochMillis = 4L,
                ),
                tariffPeriods = listOf(
                    TariffPeriod(
                        id = 41L,
                        contractId = 4L,
                        validFrom = LocalDate.of(2026, 1, 1),
                        monthlyPrepaymentEur = BigDecimal("99.00"), // must be ignored for Balcony Solar
                        workPriceCtPerKwh = BigDecimal("35.00"),
                    ),
                ),
            ),
        )

        val hero = BuildContractsInsightsUseCase.buildHeroSummary(
            activeUtilityContracts = listOf(heat, strom1, waterZero, balconySolar),
            asOfDate = LocalDate.of(2026, 12, 23),
        )

        assertNotNull(hero)
        assertEquals(BigDecimal("547.38"), hero!!.totalMonthlyPrepaymentEur)
        assertEquals(BigDecimal("6568.56"), hero.totalAnnualPrepaymentEur)
        assertEquals(3, hero.activeContractCount) // Heat + Strom + Water (Balcony Solar excluded)
        assertEquals(2, hero.contractsWithPrepaymentCount) // Water 0 EUR excluded
        assertTrue(hero.hasMixedInstallmentSchedules) // Water has 11/yr
        assertTrue(hero.hasPositivePrepayments)
        // Only 2 non-zero segments (Heat first, then Electricity) — zero-width Water omitted!
        assertEquals(2, hero.segments.size)
        assertEquals(UtilityMedium.HEAT, hero.segments[0].medium)
        assertEquals(65, hero.segments[0].sharePercent)
        assertEquals(UtilityMedium.ELECTRICITY, hero.segments[1].medium)
        assertEquals(35, hero.segments[1].sharePercent)
        assertTrue(hero.segments.all { it.shareFraction > 0f })
    }

    @Test
    fun `hero handles all-zero prepayments safely without div-by-zero or empty segments`() {
        val zeroContract = ActiveContractMixInput(
            medium = UtilityMedium.GAS,
            meterType = MeterType.GAS,
            contractWithPeriods = ContractWithPeriods(
                contract = Contract(
                    id = 1L,
                    supplyPointId = 10L,
                    providerName = "Gas",
                    tariffName = "Flex",
                    createdAtEpochMillis = 1L,
                ),
                tariffPeriods = listOf(
                    TariffPeriod(
                        id = 11L,
                        contractId = 1L,
                        validFrom = LocalDate.of(2026, 1, 1),
                        monthlyPrepaymentEur = BigDecimal.ZERO,
                        workPriceCtPerKwh = BigDecimal("10.00"),
                    ),
                ),
            ),
        )

        val hero = BuildContractsInsightsUseCase.buildHeroSummary(
            activeUtilityContracts = listOf(zeroContract),
            asOfDate = LocalDate.of(2026, 6, 15),
        )

        assertNotNull(hero)
        assertEquals(BigDecimal("0.00"), hero!!.totalMonthlyPrepaymentEur)
        assertFalse(hero.hasPositivePrepayments)
        assertTrue(hero.segments.isEmpty())
    }

    @Test
    fun `billing cycle progress handles regular year, leap year, start day, and last day deterministically`() {
        val janContract = Contract(
            id = 1L,
            supplyPointId = 10L,
            providerName = "EWR",
            tariffName = "Basis",
            billingCycleStartMonth = 1,
            billingCycleStartDay = 1,
            createdAtEpochMillis = 1L,
        )

        // Regular year near end (Dec 23 -> 8 days left, 357/365 = 98%)
        val dec23 = BuildContractsInsightsUseCase.computeCycleProgress(janContract, LocalDate.of(2026, 12, 23))
        assertEquals(365L, dec23.totalDays)
        assertEquals(8L, dec23.remainingDays)
        assertEquals(357L, dec23.elapsedDays)
        assertEquals(98, dec23.progressPercent)

        // Exact last day (Dec 31 -> remainingDays == 0, 100%)
        val lastDay = BuildContractsInsightsUseCase.computeCycleProgress(janContract, LocalDate.of(2026, 12, 31))
        assertEquals(0L, lastDay.remainingDays)
        assertEquals(365L, lastDay.elapsedDays)
        assertEquals(100, lastDay.progressPercent)
        assertEquals(1.0f, lastDay.progressFraction, 1e-4f)

        // Exact start day (Jan 1 -> 1 day elapsed, 364 remaining)
        val firstDay = BuildContractsInsightsUseCase.computeCycleProgress(janContract, LocalDate.of(2026, 1, 1))
        assertEquals(1L, firstDay.elapsedDays)
        assertEquals(364L, firstDay.remainingDays)
        assertEquals(0, firstDay.progressPercent)

        // Leap year (2028 has 366 days)
        val leap = BuildContractsInsightsUseCase.computeCycleProgress(janContract, LocalDate.of(2028, 7, 1))
        assertEquals(366L, leap.totalDays)
        assertEquals(leap.totalDays, leap.elapsedDays + leap.remainingDays)
    }

    @Test
    fun `prepayment scale classifies green, amber, and red tones and card insights detects upcoming tariff period`() {
        val mildRec = PrepaymentRecommendation(
            scope = RecommendationScope.NEXT_CYCLE,
            action = RecommendationAction.INCREASE,
            recommendedMonthlyEur = BigDecimal("195"),
            currentMonthlyPrepaymentEur = BigDecimal("190.00"),
            deltaEur = BigDecimal("5.00"),
            paidInstallments = 12,
            remainingInstallments = 0,
            totalInstallments = 12,
            paidPrepaymentsSoFarEur = BigDecimal("2280.00"),
            remainingNeededEur = BigDecimal("0.00"),
            isAlreadyCovered = false,
        )
        val mildScale = BuildContractsInsightsUseCase.buildPrepaymentScale(mildRec, PrepaymentTrafficLight.ON_TRACK)!!
        assertEquals(PrepaymentScaleTone.MILD_INCREASE, mildScale.tone)
        assertEquals(1.0f, mildScale.recommendedFraction, 1e-4f)
        assertTrue(mildScale.currentFraction in 0.97f..0.98f)

        val deficitScale = BuildContractsInsightsUseCase.buildPrepaymentScale(mildRec, PrepaymentTrafficLight.DEFICIT)!!
        assertEquals(PrepaymentScaleTone.DEFICIT_INCREASE, deficitScale.tone)

        val creditRec = mildRec.copy(
            action = RecommendationAction.DECREASE,
            recommendedMonthlyEur = BigDecimal("336"),
            currentMonthlyPrepaymentEur = BigDecimal("357.38"),
            deltaEur = BigDecimal("-21.38"),
        )
        val creditScale = BuildContractsInsightsUseCase.buildPrepaymentScale(creditRec, PrepaymentTrafficLight.CREDIT)!!
        assertEquals(PrepaymentScaleTone.CREDIT_OR_ON_TRACK, creditScale.tone)
        assertEquals(1.0f, creditScale.currentFraction, 1e-4f)
        assertTrue(creditScale.recommendedFraction in 0.93f..0.95f)

        // Active vs upcoming tariff period resolution + expired suppression
        val cwp = ContractWithPeriods(
            contract = Contract(id = 1L, supplyPointId = 10L, providerName = "EWR", tariffName = "Fix", createdAtEpochMillis = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2025, 11, 1),
                    validUntil = LocalDate.of(2026, 12, 31),
                    monthlyPrepaymentEur = BigDecimal("190.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
                TariffPeriod(
                    id = 2L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2027, 1, 1),
                    monthlyPrepaymentEur = BigDecimal("210.00"),
                    workPriceCtPerKwh = BigDecimal("32.50"),
                ),
            ),
        )

        val activeInsights = BuildContractsInsightsUseCase.buildCardInsights(
            contractWithPeriods = cwp,
            meterType = MeterType.ELECTRICITY_SINGLE,
            isExpiredOrArchived = false,
            projection = null,
            asOfDate = LocalDate.of(2026, 12, 23),
        )
        assertEquals(1L, activeInsights.activePeriod?.id)
        assertEquals(LocalDate.of(2027, 1, 1), activeInsights.upcomingPeriodStartDate)
        assertNotNull(activeInsights.cycleProgress)

        val expiredInsights = BuildContractsInsightsUseCase.buildCardInsights(
            contractWithPeriods = cwp,
            meterType = MeterType.ELECTRICITY_SINGLE,
            isExpiredOrArchived = true,
            projection = null,
            asOfDate = LocalDate.of(2026, 12, 23),
        )
        assertNull(expiredInsights.cycleProgress)
        assertNull(expiredInsights.prepaymentScale)
        assertNull(expiredInsights.upcomingPeriodStartDate)
    }
}
