package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageProfileSummaryFormatterTest {

    @Test
    fun `formats German electricity single-tariff summary with 12-month usage, prepayment, cycle end, and PLZ`() {
        val output = UsageProfileSummaryFormatter.format(
            UsageProfileSummaryInput(
                meterType = MeterType.ELECTRICITY_SINGLE,
                annualConsumptionByRole = mapOf(RegisterRole.SINGLE_TARIFF to BigDecimal("3450.4")),
                consumptionBasis = UsageConsumptionBasis.Real12Months,
                basePriceEurPerMonth = BigDecimal("12.50"),
                workPriceCtPerKwh = BigDecimal("31.20"),
                monthlyPrepaymentEur = BigDecimal("105.00"),
                prepaymentMonthsPerYear = 12,
                relevantEndDate = LocalDate.of(2026, 12, 31),
                relevantEndDateKind = ContractDateKind.NEXT_CYCLE_END,
                postalCode = "10115",
                language = UsageSummaryLanguage.DE,
            ),
        )

        assertTrue(output.contains("Verbrauchs-Steckbrief (MeterPulse)"))
        assertTrue(output.contains("Sparte: Strom (Eintarif)"))
        assertTrue(output.contains("Jahresverbrauch: 3.450 kWh (12-Monats-Verbrauch)"))
        assertTrue(output.contains("Aktueller Grundpreis: 12,50 €/Mon."))
        assertTrue(output.contains("Aktueller Arbeitspreis: 31,20 ct/kWh"))
        assertTrue(output.contains("Aktueller Abschlag: 105,00 €/Mon. (12x/Jahr)"))
        assertTrue(output.contains("Nächstes Zyklusende: 31.12.2026"))
        assertTrue(output.contains("PLZ: 10115"))
    }

    @Test
    fun `formats English gas summary with extrapolated days, thermal kWh, contract end, and omitted empty PLZ`() {
        val output = UsageProfileSummaryFormatter.format(
            UsageProfileSummaryInput(
                meterType = MeterType.GAS,
                annualConsumptionByRole = mapOf(RegisterRole.GAS_VOLUME to BigDecimal("1420")),
                consumptionBasis = UsageConsumptionBasis.Extrapolated(coveredDays = 142L),
                gasThermalKwh = BigDecimal("15109"),
                basePriceEurPerMonth = BigDecimal("14.90"),
                workPriceCtPerKwh = BigDecimal("9.85"),
                monthlyPrepaymentEur = BigDecimal("140.00"),
                prepaymentMonthsPerYear = 11,
                relevantEndDate = LocalDate.of(2026, 9, 30),
                relevantEndDateKind = ContractDateKind.CONTRACT_END,
                postalCode = "",
                language = UsageSummaryLanguage.EN,
            ),
        )

        assertTrue(output.contains("Usage Summary (MeterPulse)"))
        assertTrue(output.contains("Utility: Gas"))
        assertTrue(output.contains("1,420 m³ (approx. 15,109 kWh · extrapolated from 142 days)"))
        assertTrue(output.contains("Current base fee: 14.90 €/mo"))
        assertTrue(output.contains("Current unit rate: 9.85 ct/kWh"))
        assertTrue(output.contains("Current prepayment: 140.00 €/mo (11x/year)"))
        assertTrue(output.contains("Contract end: 2026-09-30"))
        assertFalse("Empty postal code must be omitted completely", output.contains("Postal code"))
        assertFalse("Empty postal code must be omitted completely", output.contains("PLZ"))
    }

    @Test
    fun `formats dual HT-NT and garden water without wastewater cleanly`() {
        val dualOut = UsageProfileSummaryFormatter.format(
            UsageProfileSummaryInput(
                meterType = MeterType.ELECTRICITY_DUAL_HT_NT,
                annualConsumptionByRole = mapOf(
                    RegisterRole.HIGH_TARIFF_HT to BigDecimal("2100"),
                    RegisterRole.LOW_TARIFF_NT to BigDecimal("1400"),
                ),
                consumptionBasis = UsageConsumptionBasis.Manual,
                basePriceEurPerMonth = BigDecimal("13.00"),
                workPriceHtCtPerKwh = BigDecimal("33.50"),
                workPriceNtCtPerKwh = BigDecimal("26.80"),
                language = UsageSummaryLanguage.DE,
            ),
        )
        assertTrue(dualOut.contains("HT 2.100 kWh / NT 1.400 kWh (Gesamt 3.500 kWh · manuell angepasst)"))
        assertTrue(dualOut.contains("HT 33,50 ct/kWh / NT 26,80 ct/kWh"))

        val gardenOut = UsageProfileSummaryFormatter.format(
            UsageProfileSummaryInput(
                meterType = MeterType.WATER_GARDEN,
                annualConsumptionByRole = mapOf(RegisterRole.WATER_VOLUME to BigDecimal("45")),
                consumptionBasis = UsageConsumptionBasis.Real12Months,
                basePriceEurPerMonth = BigDecimal("2.00"),
                waterPriceEurPerM3 = BigDecimal("2.15"),
                wastewaterPriceEurPerM3 = BigDecimal("3.10"),
                excludeWastewater = true,
                language = UsageSummaryLanguage.DE,
            ),
        )
        assertTrue(gardenOut.contains("Sparte: Gartenwasser"))
        assertTrue(gardenOut.contains("Frischwasser 2,15 €/m³ (ohne Abwasser)"))
        assertFalse(gardenOut.contains("3,10"))
    }

    @Test
    fun `sanitizePostalCode strips non-digits and enforces max 5 digits`() {
        assertEquals("10115", UsageProfileSummaryFormatter.sanitizePostalCode("D-10115 Berlin"))
        assertEquals("12345", UsageProfileSummaryFormatter.sanitizePostalCode("123456789"))
        assertEquals("", UsageProfileSummaryFormatter.sanitizePostalCode("   abc-! "))
        assertEquals("01067", UsageProfileSummaryFormatter.sanitizePostalCode("01067"))
    }

    @Test
    fun `privacy guarantee - output never contains meter number, contract number, provider, address, or notes`() {
        // Construct realistic domain records containing sensitive PII / identifiers to verify
        // the summary contract can never emit them in either DE or EN output.
        val sensitiveMeter = Meter(
            id = 42L,
            supplyPointId = 7L,
            name = "Max Mustermann Hauptzähler",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "1ISK0074129876",
            location = "Keller Hauptstraße 12b",
            createdAtEpochMillis = 1L,
        )
        val sensitiveContract = Contract(
            id = 99L,
            supplyPointId = 7L,
            providerName = "Stadtwerke Musterstadt GmbH",
            tariffName = "GeheimTarif VIP 2026",
            contractNumber = "VK-9876543210",
            notes = "Kundennummer KD-5551234 Max Mustermann",
            createdAtEpochMillis = 1L,
        )

        val sensitiveTokens = listOf(
            sensitiveMeter.name,
            sensitiveMeter.meterNumber,
            sensitiveMeter.location!!,
            sensitiveContract.providerName,
            sensitiveContract.tariffName,
            sensitiveContract.contractNumber!!,
            "KD-5551234",
            "Mustermann",
            "Hauptstraße",
        )

        for (lang in UsageSummaryLanguage.entries) {
            val formatted = UsageProfileSummaryFormatter.format(
                UsageProfileSummaryInput(
                    meterType = sensitiveMeter.meterType,
                    annualConsumptionByRole = mapOf(RegisterRole.SINGLE_TARIFF to BigDecimal("3200")),
                    consumptionBasis = UsageConsumptionBasis.Real12Months,
                    basePriceEurPerMonth = BigDecimal("11.90"),
                    workPriceCtPerKwh = BigDecimal("30.50"),
                    monthlyPrepaymentEur = BigDecimal("95.00"),
                    prepaymentMonthsPerYear = sensitiveContract.prepaymentMonthsPerYear,
                    relevantEndDate = LocalDate.of(2026, 12, 31),
                    relevantEndDateKind = ContractDateKind.NEXT_CYCLE_END,
                    postalCode = "10115",
                    language = lang,
                ),
            )
            for (token in sensitiveTokens) {
                assertFalse(
                    "Sensitive token '$token' leaked into $lang usage summary:\n$formatted",
                    formatted.contains(token, ignoreCase = true),
                )
            }
        }
    }
}
