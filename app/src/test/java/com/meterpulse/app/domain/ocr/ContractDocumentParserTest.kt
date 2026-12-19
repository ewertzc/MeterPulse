package com.meterpulse.app.domain.ocr

import com.meterpulse.app.domain.model.MeterType
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContractDocumentParserTest {

    @Test
    fun `German electricity price-increase letter prefers Brutto in Netto-Brutto table and converts annual base fee`() {
        val letter = """
            Stadtwerke Musterstadt GmbH
            Vertragsnummer: VK-2026-448812
            Zählernummer: 1ISK0074123456
            
            Preisanpassung für Ihren Stromvertrag
            Die neuen Preise sind gültig ab 01.07.2026 (Vertragsende 30.06.2027).
            
            Preisübersicht        Netto           Brutto (inkl. 19% MwSt.)
            Arbeitspreis          26,47 ct/kWh    31,50 ct/kWh
            Grundpreis            150,25 €/Jahr   178,80 €/Jahr
            
            Ihr neuer Abschlag beträgt ab Juli 115,00 € (11 Monatsabschläge pro Jahr).
        """.trimIndent()

        val result = ContractDocumentParser.parse(letter)

        assertEquals("VK-2026-448812", result.contractNumber)
        assertEquals("1ISK0074123456", result.meterNumber)
        assertEquals(LocalDate.of(2026, 7, 1), result.validFrom)
        assertEquals(LocalDate.of(2027, 6, 30), result.validUntil)
        assertEquals(BigDecimal("31.50"), result.workPriceCtPerKwh)
        assertEquals(BigDecimal("14.90"), result.basePriceEurPerMonth)
        assertTrue(result.basePriceWasConvertedFromAnnual)
        assertEquals(BigDecimal("115.00"), result.monthlyPrepaymentEur)
        assertEquals(11, result.prepaymentMonthsPerYear)
    }

    @Test
    fun `converts EUR per kWh to ct per kWh and reads monthly base fee directly`() {
        val letter = """
            Stromtarif Komfort 2026
            Gültig ab: 01.01.2026
            Arbeitspreis (brutto): 0,3245 €/kWh
            Grundpreis: 13,90 EUR/Monat
            Monatsabschlag: 98,50 €
        """.trimIndent()

        val result = ContractDocumentParser.parse(letter)

        assertEquals(LocalDate.of(2026, 1, 1), result.validFrom)
        assertEquals(BigDecimal("32.45"), result.workPriceCtPerKwh)
        assertEquals(BigDecimal("13.90"), result.basePriceEurPerMonth)
        assertFalse(result.basePriceWasConvertedFromAnnual)
        assertEquals(BigDecimal("98.50"), result.monthlyPrepaymentEur)
    }

    @Test
    fun `extracts German Gas letter with work price, z-factor, calorific value Hs, and ignores total paid prepayments`() {
        val letter = """
            Jahresabrechnung Erdgas
            Vertragskonto: 9012345678
            
            Abrechnungsdaten Gas:
            Zustandszahl (z-Zahl): 0,9542
            Brennwert Hs: 11,234 kWh/m³
            
            Tarifkonditionen (brutto):
            Arbeitspreis: 10,85 ct/kWh
            Grundpreis: 15,50 €/Mon.
            
            Summe Abschläge: 1.560,00 €
            Ihr neuer Abschlag ab 01.05.2026: 145,00 € monatlich (12 Abschläge)
        """.trimIndent()

        val result = ContractDocumentParser.parse(letter)

        assertEquals("9012345678", result.contractNumber)
        assertEquals(BigDecimal("10.85"), result.workPriceCtPerKwh)
        assertEquals(BigDecimal("0.9542"), result.gasZFactor)
        assertEquals(BigDecimal("11.234"), result.gasCalorificValueHs)
        assertEquals(BigDecimal("15.50"), result.basePriceEurPerMonth)
        assertEquals(BigDecimal("145.00"), result.monthlyPrepaymentEur)
        assertEquals(12, result.prepaymentMonthsPerYear)

        val gasFields = result.detectedTariffFieldsFor(MeterType.GAS)
        assertTrue(gasFields.contains(ExtractedContractField.WORK_PRICE))
        assertTrue(gasFields.contains(ExtractedContractField.GAS_Z_FACTOR))
        assertTrue(gasFields.contains(ExtractedContractField.GAS_CALORIFIC_VALUE_HS))
        assertTrue(gasFields.contains(ExtractedContractField.BASE_PRICE))
        assertTrue(gasFields.contains(ExtractedContractField.MONTHLY_PREPAYMENT))
    }

    @Test
    fun `extracts dual HT and NT electricity rates without cross-row bleed`() {
        val letter = """
            Zweitarif-Stromvertrag
            HT (Hochtarif) brutto: 34,20 ct/kWh
            NT (Niedertarif) brutto: 26,80 ct/kWh
            Grundpreis: 16,40 €/Monat
        """.trimIndent()

        val result = ContractDocumentParser.parse(letter)

        assertEquals(BigDecimal("34.20"), result.workPriceHtCtPerKwh)
        assertEquals(BigDecimal("26.80"), result.workPriceNtCtPerKwh)
        assertEquals(BigDecimal("16.40"), result.basePriceEurPerMonth)
    }

    @Test
    fun `extracts district heating and water plus wastewater rates accurately`() {
        val heatLetter = """
            Fernwärme-Preismitteilung
            Wärmepreis: 12,40 ct/kWh (inkl. MwSt.)
            Grundpreis: 240,00 EUR p.a.
            Monatlicher Abschlag: 130,00 €
        """.trimIndent()

        val heat = ContractDocumentParser.parse(heatLetter)
        assertEquals(BigDecimal("12.40"), heat.workPriceCtPerKwh)
        assertEquals(BigDecimal("20.00"), heat.basePriceEurPerMonth)
        assertTrue(heat.basePriceWasConvertedFromAnnual)
        assertEquals(BigDecimal("130.00"), heat.monthlyPrepaymentEur)

        val waterLetter = """
            Gebührenbescheid Wasser / Abwasser
            Trinkwasser: 2,15 €/m³
            Schmutzwasser / Abwasser: 3,05 €/m³
            Grundgebühr: 6,50 €/Monat
        """.trimIndent()

        val water = ContractDocumentParser.parse(waterLetter)
        assertEquals(BigDecimal("2.15"), water.waterPriceEurPerM3)
        assertEquals(BigDecimal("3.05"), water.wastewaterPriceEurPerM3)
        assertEquals(BigDecimal("6.50"), water.basePriceEurPerMonth)

        // Garden water excludes wastewater from detected tariff fields
        val gardenFields = water.detectedTariffFieldsFor(MeterType.WATER_GARDEN)
        assertTrue(gardenFields.contains(ExtractedContractField.WATER_PRICE))
        assertFalse(gardenFields.contains(ExtractedContractField.WASTEWATER_PRICE))
    }

    @Test
    fun `extracts English utility contract letter with dot decimals and ISO dates`() {
        val letter = """
            GreenPower Energy Supply
            Contract number: EN-987654
            Effective from: 2026-04-01
            Valid until: 2027-03-31
            
            Unit rate (gross, incl. VAT): 0.2850 EUR/kWh
            Standing charge: 144.00 EUR/year
            Monthly prepayment: 95.00 EUR
        """.trimIndent()

        val result = ContractDocumentParser.parse(letter)

        assertEquals("EN-987654", result.contractNumber)
        assertEquals(LocalDate.of(2026, 4, 1), result.validFrom)
        assertEquals(LocalDate.of(2027, 3, 31), result.validUntil)
        assertEquals(BigDecimal("28.50"), result.workPriceCtPerKwh)
        assertEquals(BigDecimal("12.00"), result.basePriceEurPerMonth)
        assertTrue(result.basePriceWasConvertedFromAnnual)
        assertEquals(BigDecimal("95.00"), result.monthlyPrepaymentEur)
    }

    @Test
    fun `empty or unreadable OCR garbage returns zero false positives`() {
        val empty = ContractDocumentParser.parse("   \n\t  ")
        assertNull(empty.workPriceCtPerKwh)
        assertNull(empty.basePriceEurPerMonth)
        assertNull(empty.monthlyPrepaymentEur)
        assertNull(empty.contractNumber)
        assertFalse(empty.hasAnyTariffPrefill(MeterType.ELECTRICITY_SINGLE))

        val garbage = ContractDocumentParser.parse(
            """
            Sehr geehrte Damen und Herren,
            vielen Dank für Ihre Nachricht vom Montag.
            Wir wünschen Ihnen eine angenehme Woche und bleiben erreichbar unter 0800 123456.
            Mit freundlichen Grüßen, Ihr Serviceteam.
            """.trimIndent(),
        )
        assertNull(garbage.workPriceCtPerKwh)
        assertNull(garbage.basePriceEurPerMonth)
        assertNull(garbage.monthlyPrepaymentEur)
        assertNull(garbage.gasZFactor)
        assertNull(garbage.gasCalorificValueHs)
        assertNull(garbage.contractNumber)
        assertNull(garbage.validFrom)
        assertFalse(garbage.hasAnyTariffPrefill(MeterType.ELECTRICITY_SINGLE))
        assertFalse(garbage.hasAnyTariffPrefill(MeterType.GAS))
    }
}
