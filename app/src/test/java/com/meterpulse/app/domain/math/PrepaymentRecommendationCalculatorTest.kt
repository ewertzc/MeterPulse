package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrepaymentRecommendationCalculatorTest {

    @Test
    fun `deficit case rounds recommended monthly prepayment up to whole Euro with positive delta`() {
        // Cycle 2026-01-01..2026-12-31, 12 installments, current prepayment 100 EUR/mo.
        // As of 2026-06-15: 6 installments paid (Jan..Jun = 600 EUR), 6 remaining (Jul..Dec).
        // Projected net cost = 1,425.00 EUR -> remainingNeeded = 825.00 EUR.
        // Exact = 825 / 6 = 137.50 -> CEILING = 138 EUR (+38 EUR).
        val contract = testContract(prepaymentMonthsPerYear = 12)
        val period = testPeriod(monthlyPrepayment = "100.00")
        val rec = PrepaymentRecommendationCalculator.calculate(
            status = PrepaymentTrafficLight.DEFICIT,
            billingCycle = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
            asOfDate = LocalDate.of(2026, 6, 15),
            anchorContract = contract,
            sortedPeriods = listOf(ResolvedTariffPeriod(contract, period)),
            projectedNetCostEur = BigDecimal("1425.00"),
        )

        assertNotNull(rec)
        rec!!
        assertEquals(RecommendationScope.REMAINING_CYCLE, rec.scope)
        assertEquals(RecommendationAction.INCREASE, rec.action)
        assertEquals(BigDecimal("138"), rec.recommendedMonthlyEur)
        assertEquals(BigDecimal("38.00"), rec.deltaEur)
        assertEquals(6, rec.paidInstallments)
        assertEquals(6, rec.remainingInstallments)
        assertEquals(BigDecimal("600.00"), rec.paidPrepaymentsSoFarEur)
        assertEquals(BigDecimal("825.00"), rec.remainingNeededEur)
        assertFalse(rec.isAlreadyCovered)
        assertTrue(rec.requiresAttention)
    }

    @Test
    fun `credit case recommends lower whole-Euro prepayment with negative delta`() {
        // Cycle 2026-01-01..2026-12-31, 12 installments, current prepayment 100 EUR/mo.
        // As of 2026-06-15: 6 paid (600 EUR), 6 remaining.
        // Projected net cost = 1,105.00 EUR -> remainingNeeded = 505.00 EUR.
        // Exact = 505 / 6 = 84.166... -> CEILING = 85 EUR (-15 EUR).
        val contract = testContract(prepaymentMonthsPerYear = 12)
        val period = testPeriod(monthlyPrepayment = "100.00")
        val rec = PrepaymentRecommendationCalculator.calculate(
            status = PrepaymentTrafficLight.CREDIT,
            billingCycle = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
            asOfDate = LocalDate.of(2026, 6, 15),
            anchorContract = contract,
            sortedPeriods = listOf(ResolvedTariffPeriod(contract, period)),
            projectedNetCostEur = BigDecimal("1105.00"),
        )

        assertNotNull(rec)
        rec!!
        assertEquals(RecommendationScope.REMAINING_CYCLE, rec.scope)
        assertEquals(RecommendationAction.DECREASE, rec.action)
        assertEquals(BigDecimal("85"), rec.recommendedMonthlyEur)
        assertEquals(BigDecimal("-15.00"), rec.deltaEur)
        assertFalse(rec.isAlreadyCovered)
        assertTrue(rec.requiresAttention)
    }

    @Test
    fun `single remaining installment puts entire remaining need into last installment`() {
        // 12 installments; as of 2026-11-15: Jan..Nov paid (11 * 100 = 1100 EUR), 1 left (Dec 1).
        // Projected net cost = 1,245.50 EUR -> remainingNeeded = 145.50 -> CEILING = 146 EUR (+46 EUR).
        val contract = testContract(prepaymentMonthsPerYear = 12)
        val period = testPeriod(monthlyPrepayment = "100.00")
        val rec = PrepaymentRecommendationCalculator.calculate(
            status = PrepaymentTrafficLight.ON_TRACK,
            billingCycle = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
            asOfDate = LocalDate.of(2026, 11, 15),
            anchorContract = contract,
            sortedPeriods = listOf(ResolvedTariffPeriod(contract, period)),
            projectedNetCostEur = BigDecimal("1245.50"),
        )

        assertNotNull(rec)
        rec!!
        assertEquals(RecommendationScope.REMAINING_CYCLE, rec.scope)
        assertEquals(RecommendationAction.INCREASE, rec.action)
        assertEquals(11, rec.paidInstallments)
        assertEquals(1, rec.remainingInstallments)
        assertEquals(BigDecimal("146"), rec.recommendedMonthlyEur)
        assertEquals(BigDecimal("46.00"), rec.deltaEur)
    }

    @Test
    fun `zero remaining installments switches cleanly to next-cycle recommendation`() {
        // 12 installments; as of 2026-12-15 all 12 installments (Jan 1..Dec 1) have already fallen due.
        // Projected net cost = 1,500.00 EUR -> next cycle = 1500 / 12 = 125 EUR (+25 EUR).
        val contract = testContract(prepaymentMonthsPerYear = 12)
        val period = testPeriod(monthlyPrepayment = "100.00")
        val rec = PrepaymentRecommendationCalculator.calculate(
            status = PrepaymentTrafficLight.DEFICIT,
            billingCycle = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
            asOfDate = LocalDate.of(2026, 12, 15),
            anchorContract = contract,
            sortedPeriods = listOf(ResolvedTariffPeriod(contract, period)),
            projectedNetCostEur = BigDecimal("1500.00"),
        )

        assertNotNull(rec)
        rec!!
        assertEquals(RecommendationScope.NEXT_CYCLE, rec.scope)
        assertEquals(RecommendationAction.INCREASE, rec.action)
        assertEquals(12, rec.paidInstallments)
        assertEquals(0, rec.remainingInstallments)
        assertEquals(BigDecimal("125"), rec.recommendedMonthlyEur)
        assertEquals(BigDecimal("25.00"), rec.deltaEur)
        assertFalse(rec.isAlreadyCovered)
        assertTrue(rec.requiresAttention)
    }

    @Test
    fun `11 vs 12 installments per year handles settlement month accurately on Nov 15`() {
        // On 2026-11-15:
        // - 11-installment schedule (Jan..Nov): all 11 installments already paid -> 0 remaining -> NEXT_CYCLE (1320/11 = 120 EUR).
        // - 12-installment schedule (Jan..Dec): 11 paid, 1 remaining (Dec 1) -> REMAINING_CYCLE (220/1 = 220 EUR).
        val c11 = testContract(prepaymentMonthsPerYear = 11)
        val p11 = testPeriod(monthlyPrepayment = "100.00")
        val rec11 = PrepaymentRecommendationCalculator.calculate(
            status = PrepaymentTrafficLight.DEFICIT,
            billingCycle = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
            asOfDate = LocalDate.of(2026, 11, 15),
            anchorContract = c11,
            sortedPeriods = listOf(ResolvedTariffPeriod(c11, p11)),
            projectedNetCostEur = BigDecimal("1320.00"),
        )!!

        val c12 = testContract(prepaymentMonthsPerYear = 12)
        val p12 = testPeriod(monthlyPrepayment = "100.00")
        val rec12 = PrepaymentRecommendationCalculator.calculate(
            status = PrepaymentTrafficLight.DEFICIT,
            billingCycle = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
            asOfDate = LocalDate.of(2026, 11, 15),
            anchorContract = c12,
            sortedPeriods = listOf(ResolvedTariffPeriod(c12, p12)),
            projectedNetCostEur = BigDecimal("1320.00"),
        )!!

        assertEquals(RecommendationScope.NEXT_CYCLE, rec11.scope)
        assertEquals(0, rec11.remainingInstallments)
        assertEquals(BigDecimal("120"), rec11.recommendedMonthlyEur)
        assertEquals(BigDecimal("20.00"), rec11.deltaEur)

        assertEquals(RecommendationScope.REMAINING_CYCLE, rec12.scope)
        assertEquals(1, rec12.remainingInstallments)
        assertEquals(BigDecimal("220"), rec12.recommendedMonthlyEur)
        assertEquals(BigDecimal("120.00"), rec12.deltaEur)
    }

    @Test
    fun `already overpaid cycle sets remainingNeeded to zero and flags isAlreadyCovered`() {
        // As of 2026-08-15: 8 installments paid @ 120 EUR = 960 EUR, 4 remaining.
        // Projected net cost is only 850 EUR -> remainingNeeded = 0 -> already covered!
        val contract = testContract(prepaymentMonthsPerYear = 12)
        val period = testPeriod(monthlyPrepayment = "120.00")
        val rec = PrepaymentRecommendationCalculator.calculate(
            status = PrepaymentTrafficLight.CREDIT,
            billingCycle = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
            asOfDate = LocalDate.of(2026, 8, 15),
            anchorContract = contract,
            sortedPeriods = listOf(ResolvedTariffPeriod(contract, period)),
            projectedNetCostEur = BigDecimal("850.00"),
        )!!

        assertEquals(RecommendationScope.REMAINING_CYCLE, rec.scope)
        assertEquals(RecommendationAction.DECREASE, rec.action)
        assertEquals(BigDecimal("0.00"), rec.remainingNeededEur)
        assertEquals(BigDecimal.ZERO, rec.recommendedMonthlyEur)
        assertEquals(BigDecimal("-120.00"), rec.deltaEur)
        assertTrue(rec.isAlreadyCovered)
        assertTrue(rec.requiresAttention)
    }

    @Test
    fun `small delta under 5 EUR while on track classifies as ON_TRACK with requiresAttention false`() {
        // 6 paid @ 100 EUR = 600 EUR, 6 remaining; projected cost = 1218 EUR -> remaining = 618 / 6 = 103 EUR (+3 EUR).
        val contract = testContract(prepaymentMonthsPerYear = 12)
        val period = testPeriod(monthlyPrepayment = "100.00")
        val rec = PrepaymentRecommendationCalculator.calculate(
            status = PrepaymentTrafficLight.ON_TRACK,
            billingCycle = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
            asOfDate = LocalDate.of(2026, 6, 15),
            anchorContract = contract,
            sortedPeriods = listOf(ResolvedTariffPeriod(contract, period)),
            projectedNetCostEur = BigDecimal("1218.00"),
        )!!

        assertEquals(RecommendationAction.ON_TRACK, rec.action)
        assertEquals(BigDecimal("103"), rec.recommendedMonthlyEur)
        assertEquals(BigDecimal("3.00"), rec.deltaEur)
        assertFalse(rec.isAlreadyCovered)
        assertFalse(rec.requiresAttention)
    }

    @Test
    fun `mid-cycle prepayment change sums exact historical installments paid so far`() {
        // Jan..Apr @ 80 EUR (4 * 80 = 320 EUR), May..Dec @ 110 EUR (May & Jun paid = 220 EUR -> total paid 540 EUR).
        // As of 2026-06-15: 6 paid, 6 remaining. Projected net cost = 1,200 EUR -> remaining = 660 / 6 = 110 EUR (delta 0 -> ON_TRACK).
        val contract = testContract(prepaymentMonthsPerYear = 12)
        val p1 = testPeriod(
            id = 1L,
            validFrom = LocalDate.of(2026, 1, 1),
            validUntil = LocalDate.of(2026, 4, 30),
            monthlyPrepayment = "80.00",
        )
        val p2 = testPeriod(
            id = 2L,
            validFrom = LocalDate.of(2026, 5, 1),
            validUntil = null,
            monthlyPrepayment = "110.00",
        )
        val rec = PrepaymentRecommendationCalculator.calculate(
            status = PrepaymentTrafficLight.ON_TRACK,
            billingCycle = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
            asOfDate = LocalDate.of(2026, 6, 15),
            anchorContract = contract,
            sortedPeriods = listOf(ResolvedTariffPeriod(contract, p1), ResolvedTariffPeriod(contract, p2)),
            projectedNetCostEur = BigDecimal("1200.00"),
        )!!

        assertEquals(BigDecimal("540.00"), rec.paidPrepaymentsSoFarEur)
        assertEquals(BigDecimal("660.00"), rec.remainingNeededEur)
        assertEquals(BigDecimal("110"), rec.recommendedMonthlyEur)
        assertEquals(BigDecimal("0.00"), rec.deltaEur)
        assertEquals(RecommendationAction.ON_TRACK, rec.action)
    }

    @Test
    fun `zero configured prepayment returns SET_INITIAL without misleading overview alert`() {
        val contract = testContract(prepaymentMonthsPerYear = 12)
        val period = testPeriod(monthlyPrepayment = "0.00")
        val rec = PrepaymentRecommendationCalculator.calculate(
            status = PrepaymentTrafficLight.DEFICIT,
            billingCycle = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
            asOfDate = LocalDate.of(2026, 6, 15),
            anchorContract = contract,
            sortedPeriods = listOf(ResolvedTariffPeriod(contract, period)),
            projectedNetCostEur = BigDecimal("1200.00"),
        )!!

        assertEquals(RecommendationAction.SET_INITIAL, rec.action)
        assertEquals(BigDecimal("200"), rec.recommendedMonthlyEur)
        assertFalse(rec.requiresAttention)
    }

    @Test
    fun `insufficient data or missing contract yields null recommendation`() {
        val contract = testContract(prepaymentMonthsPerYear = 12)
        val period = testPeriod(monthlyPrepayment = "100.00")

        val insufficient = PrepaymentRecommendationCalculator.calculate(
            status = PrepaymentTrafficLight.INSUFFICIENT_DATA,
            billingCycle = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)),
            asOfDate = LocalDate.of(2026, 6, 15),
            anchorContract = contract,
            sortedPeriods = listOf(ResolvedTariffPeriod(contract, period)),
            projectedNetCostEur = null,
        )
        assertNull(insufficient)

        val noContract = PrepaymentRecommendationCalculator.calculate(
            status = PrepaymentTrafficLight.NO_CONTRACT_DATA,
            billingCycle = null,
            asOfDate = LocalDate.of(2026, 6, 15),
            anchorContract = null,
            sortedPeriods = emptyList(),
            projectedNetCostEur = null,
        )
        assertNull(noContract)
    }

    @Test
    fun `PrepaymentProjectionEngine populates prepaymentRecommendation end-to-end`() {
        // 365 days @ 10 kWh/day = 3650 kWh @ 30 ct = 1095 EUR + 240 EUR base = 1335 EUR/yr.
        // As of 2026-04-15: 4 paid @ 100 EUR = 400 EUR, 8 remaining -> 935 / 8 = 116.875 -> CEILING = 117 EUR (+17 EUR).
        val readings = listOf(
            Reading(id = 1L, registerId = 1L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000.000")),
            Reading(id = 2L, registerId = 1L, readingDate = LocalDate.of(2026, 4, 1), recordedAtEpochMillis = 2L, value = BigDecimal("1900.000")),
        )
        val timeline = ConsumptionInterpolator.buildTimeline(
            listOf(
                RegisterReadingSegment(
                    registerId = 1L,
                    role = RegisterRole.SINGLE_TARIFF,
                    unit = MeasurementUnit.KWH,
                    rolloverDigits = null,
                    readings = readings,
                ),
            ),
            MeasurementUnit.KWH,
        )
        val contract = testContract(prepaymentMonthsPerYear = 12)
        val period = testPeriod(baseMonthly = "20.00", workPriceCt = "30.00", monthlyPrepayment = "100.00")

        val projection = PrepaymentProjectionEngine.projectBillingCycle(
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(ContractWithPeriods(contract, listOf(period))),
            asOfDate = LocalDate.of(2026, 4, 15),
        )

        assertEquals(PrepaymentTrafficLight.DEFICIT, projection.status)
        val rec = projection.prepaymentRecommendation
        assertNotNull(rec)
        rec!!
        assertEquals(RecommendationScope.REMAINING_CYCLE, rec.scope)
        assertEquals(RecommendationAction.INCREASE, rec.action)
        assertEquals(BigDecimal("117"), rec.recommendedMonthlyEur)
        assertEquals(BigDecimal("17.00"), rec.deltaEur)
        assertEquals(8, rec.remainingInstallments)
    }

    private fun testContract(prepaymentMonthsPerYear: Int = 12): Contract = Contract(
        id = 1L,
        supplyPointId = 1L,
        providerName = "TestEnergie",
        tariffName = "Basis",
        billingCycleStartMonth = 1,
        billingCycleStartDay = 1,
        prepaymentMonthsPerYear = prepaymentMonthsPerYear,
        createdAtEpochMillis = 1L,
    )

    private fun testPeriod(
        id: Long = 1L,
        validFrom: LocalDate = LocalDate.of(2026, 1, 1),
        validUntil: LocalDate? = null,
        baseMonthly: String = "10.00",
        workPriceCt: String = "30.00",
        monthlyPrepayment: String = "100.00",
    ): TariffPeriod = TariffPeriod(
        id = id,
        contractId = 1L,
        validFrom = validFrom,
        validUntil = validUntil,
        basePriceEurPerMonth = BigDecimal(baseMonthly),
        monthlyPrepaymentEur = BigDecimal(monthlyPrepayment),
        workPriceCtPerKwh = BigDecimal(workPriceCt),
    )
}
