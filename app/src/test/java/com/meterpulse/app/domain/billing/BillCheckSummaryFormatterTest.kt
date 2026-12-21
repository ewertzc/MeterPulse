package com.meterpulse.app.domain.billing

import com.meterpulse.app.domain.math.CostCalculationStatus
import com.meterpulse.app.domain.math.DateRange
import com.meterpulse.app.domain.math.UsageSummaryLanguage
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BillCheckSummaryFormatterTest {

    private fun sampleGasResult(): BillCheckResult = BillCheckResult(
        contractId = 999L,
        supplyPointId = 888L,
        meterType = MeterType.GAS,
        range = DateRange(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)),
        totalDays = 365L,
        coveredDays = 365L,
        isInterpolated = true,
        verdict = BillCheckVerdict.CHECK_REQUIRED,
        consumptionUnit = MeasurementUnit.KWH,
        consumption = BillMetricComparison(
            expected = BigDecimal("10640.000"),
            billed = BigDecimal("10640.000"),
            delta = BigDecimal("0.000"),
            deltaPercent = BigDecimal("0.0"),
            verdict = BillCheckDimensionVerdict.MATCH,
        ),
        expectedGasRawM3 = BigDecimal("1000.000"),
        expectedGasThermalKwh = BigDecimal("10640.000"),
        grossCost = BillMetricComparison(
            expected = BigDecimal("1244.00"),
            billed = BigDecimal("1394.00"),
            delta = BigDecimal("150.00"),
            deltaPercent = BigDecimal("12.1"),
            verdict = BillCheckDimensionVerdict.CHECK_REQUIRED,
        ),
        prepayments = BillMetricComparison(
            expected = BigDecimal("1320.00"),
            billed = BigDecimal("1210.00"),
            delta = BigDecimal("-110.00"),
            deltaPercent = BigDecimal("-8.3"),
            verdict = BillCheckDimensionVerdict.CHECK_REQUIRED,
        ),
        balance = BillMetricComparison(
            expected = BigDecimal("76.00"),
            billed = BigDecimal("-184.00"),
            delta = BigDecimal("-260.00"),
        ),
        breakdown = BillCheckCostBreakdown(
            energyCostEur = BigDecimal("1064.00"),
            htCostEur = null,
            ntCostEur = null,
            freshWaterCostEur = null,
            wastewaterCostEur = null,
            baseCostEur = BigDecimal("180.00"),
            bonusCreditEur = BigDecimal.ZERO,
            feedInCreditEur = BigDecimal.ZERO,
            grossSupplyCostEur = BigDecimal("1244.00"),
            netCostEur = BigDecimal("1244.00"),
            gasRawM3 = BigDecimal("1000.000"),
            gasThermalKwh = BigDecimal("10640.000"),
            gasZFactor = BigDecimal("0.95"),
            gasCalorificValueHs = BigDecimal("11.20"),
            costStatus = CostCalculationStatus.COMPLETE,
            coveredTariffDays = 365L,
            uncoveredTariffDays = 0L,
        ),
        findings = listOf(
            BillCheckFinding.TariffOrPriceDeviation(
                costDeltaEur = BigDecimal("150.00"),
                costDeltaPercent = BigDecimal("12.1"),
                consumptionMatched = true,
                direction = DeviationDirection.HIGHER_ON_BILL,
                severity = BillCheckFindingSeverity.CRITICAL,
            ),
            BillCheckFinding.PrepaymentDeviation(
                deltaEur = BigDecimal("-110.00"),
                expectedPrepaymentsEur = BigDecimal("1320.00"),
                billedPrepaymentsEur = BigDecimal("1210.00"),
                direction = DeviationDirection.LOWER_ON_BILL,
                severity = BillCheckFindingSeverity.CRITICAL,
            ),
            BillCheckFinding.BoundaryInterpolated(365L, 365L),
        ),
    )

    @Test
    fun `formats German report cleanly with privacy guarantees`() {
        val text = BillCheckSummaryFormatter.format(sampleGasResult(), UsageSummaryLanguage.DE)

        assertTrue(text.contains("Abrechnungs-Prüfbericht (MeterPulse)"))
        assertTrue(text.contains("Sparte: Gas"))
        assertTrue(text.contains("Zeitraum: 01.01.2025 – 31.12.2025 (365 Tage)"))
        assertTrue(text.contains("Ergebnis: Prüfung empfohlen"))
        assertTrue(text.contains("Gas-Soll-Umrechnung: 1.000 m³ ≈ 10.640 kWh"))
        assertTrue(text.contains("Gesamtkosten (Brutto)"))
        assertTrue(text.contains("1.244,00 €"))
        assertTrue(text.contains("1.394,00 €"))
        assertTrue(text.contains("+150,00 €"))
        assertTrue(text.contains("Abschläge"))
        assertTrue(text.contains("−110,00 €"))
        assertTrue(text.contains("Guthaben"))
        assertTrue(text.contains("Nachzahlung"))
        assertTrue(text.contains("365/365 Tage (Randtage interpoliert)"))

        // Privacy by construction: never contains internal IDs, meter numbers, contract numbers, or addresses
        assertFalse(text.contains("999"))
        assertFalse(text.contains("888"))
        assertFalse(text.lowercase().contains("zählernummer"))
        assertFalse(text.lowercase().contains("vertragsnummer"))
        assertFalse(text.lowercase().contains("adresse"))
    }

    @Test
    fun `formats English report cleanly with ISO dates and dot decimals`() {
        val text = BillCheckSummaryFormatter.format(sampleGasResult(), UsageSummaryLanguage.EN)

        assertTrue(text.contains("Utility Bill Check Report (MeterPulse)"))
        assertTrue(text.contains("Utility: Gas"))
        assertTrue(text.contains("Period: 2025-01-01 – 2025-12-31 (365 days)"))
        assertTrue(text.contains("Verdict: Check recommended"))
        assertTrue(text.contains("1,244.00 €"))
        assertTrue(text.contains("1,394.00 €"))
        assertTrue(text.contains("Reading coverage: 365/365 days (boundary interpolated)"))
        assertFalse(text.lowercase().contains("meter number"))
        assertFalse(text.lowercase().contains("contract number"))
        assertFalse(text.lowercase().contains("address"))
    }
}
