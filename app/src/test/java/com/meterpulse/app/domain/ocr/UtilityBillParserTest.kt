package com.meterpulse.app.domain.ocr

import com.meterpulse.app.domain.model.MeterType
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UtilityBillParserTest {

    @Test
    fun `parses synthetic German annual electricity bill accurately and ignores balance due and monthly new prepayment`() {
        val billText = """
            Stadtwerke Musterstadt GmbH
            Jahresabrechnung Strom
            Rechnungsdatum: 18.01.2026
            Abrechnungszeitraum: 01.01.2025 - 31.12.2025
            Zählerstand alt: 12.000 kWh
            Zählerstand neu: 15.450 kWh
            Vorjahresverbrauch: 3.800 kWh
            Ihr Gesamtverbrauch: 3.450 kWh
            Arbeitspreis: 31,50 ct/kWh
            Grundpreis: 14,90 €/Monat

            Preisübersicht           Netto        Brutto
            Gesamtkosten der Lieferung   1.049,16 €   1.248,50 €
            19 % MwSt.                    199,34 €
            Geleistete Abschläge:        -1.100,00 €
            Zu zahlender Betrag (Nachzahlung): 148,50 €
            Ihr neuer Abschlag ab 01.02.2026: 115,00 €/Monat
        """.trimIndent()

        val result = UtilityBillParser.parse(billText)

        assertEquals(LocalDate.of(2025, 1, 1), result.periodStart)
        assertEquals(LocalDate.of(2025, 12, 31), result.periodEnd)
        assertEquals(BigDecimal("3450"), result.consumptionKwh)
        assertEquals(BigDecimal("1248.50"), result.grossCostEur)
        assertEquals(BigDecimal("1100.00"), result.prepaymentsEur)

        val fields = result.detectedFieldsFor(MeterType.ELECTRICITY_SINGLE)
        assertEquals(
            listOf(
                ExtractedBillField.PERIOD,
                ExtractedBillField.CONSUMPTION_KWH,
                ExtractedBillField.GROSS_COST,
                ExtractedBillField.PREPAYMENTS,
            ),
            fields,
        )
    }

    @Test
    fun `parses synthetic German gas bill with both m3 and thermal kWh and ignores calorific value`() {
        val gasBill = """
            Erdgas-Jahresrechnung
            Lieferzeitraum: vom 01.10.2024 bis 30.09.2025
            Zustandszahl: 0,9500
            Brennwert: 11,20 kWh/m³
            Gasverbrauch: 1.250 m³ (13.300 kWh)
            Rechnungsbetrag brutto: 1.540,25 €
            Abzüglich geleisteter Abschläge: − 1.650,00 €
            Ihr Guthaben: 109,75 €
        """.trimIndent()

        val result = UtilityBillParser.parse(gasBill)

        assertEquals(LocalDate.of(2024, 10, 1), result.periodStart)
        assertEquals(LocalDate.of(2025, 9, 30), result.periodEnd)
        assertEquals(BigDecimal("1250"), result.consumptionM3)
        assertEquals(BigDecimal("13300"), result.consumptionKwh)
        assertEquals(BigDecimal("1540.25"), result.grossCostEur)
        assertEquals(BigDecimal("1650.00"), result.prepaymentsEur)

        // With z/Hs configured: prefers kWh; without z/Hs: falls back to m³
        assertTrue(result.detectedFieldsFor(MeterType.GAS, gasSupportsThermalKwh = true).contains(ExtractedBillField.CONSUMPTION_KWH))
        assertTrue(result.detectedFieldsFor(MeterType.GAS, gasSupportsThermalKwh = false).contains(ExtractedBillField.CONSUMPTION_M3))
    }

    @Test
    fun `parses German HT and NT dual-tariff bill on single line and derives total`() {
        val htNtBill = """
            Abrechnungszeitraum
            01.01.2025 bis 31.12.2025
            HT: 2.150 kWh / NT: 950 kWh
            Gesamtbetrag (inkl. MwSt.): 1.185,40 EUR
            Summe Ihrer Abschläge: 1.200,00 EUR
            Erstattung: 14,60 EUR
        """.trimIndent()

        val result = UtilityBillParser.parse(htNtBill)

        assertEquals(LocalDate.of(2025, 1, 1), result.periodStart)
        assertEquals(LocalDate.of(2025, 12, 31), result.periodEnd)
        assertEquals(BigDecimal("2150"), result.consumptionHtKwh)
        assertEquals(BigDecimal("950"), result.consumptionNtKwh)
        assertEquals(BigDecimal("3100"), result.consumptionKwh)
        assertEquals(BigDecimal("1185.40"), result.grossCostEur)
        assertEquals(BigDecimal("1200.00"), result.prepaymentsEur)
    }

    @Test
    fun `parses synthetic English utility bill with US number formatting and ISO dates`() {
        val enBill = """
            NorthGrid Energy Annual Statement
            Billing period: 2025-01-01 to 2025-12-31
            Prior year usage: 3,900 kWh
            Total consumption: 3,450 kWh
            Unit rate: 31.20 ct/kWh
            Subtotal (net): €1,049.16
            Invoice total (gross): €1,248.50
            Paid prepayments: -€1,100.00
            Balance due: €148.50
            New monthly prepayment: €115.00/month
        """.trimIndent()

        val result = UtilityBillParser.parse(enBill)

        assertEquals(LocalDate.of(2025, 1, 1), result.periodStart)
        assertEquals(LocalDate.of(2025, 12, 31), result.periodEnd)
        assertEquals(BigDecimal("3450"), result.consumptionKwh)
        assertEquals(BigDecimal("1248.50"), result.grossCostEur)
        assertEquals(BigDecimal("1100.00"), result.prepaymentsEur)
    }

    @Test
    fun `parses German water bill with fractional cubic meters`() {
        val waterBill = """
            Wasserverband Jahresabrechnung
            Leistungszeitraum: 01.01.2025 - 31.12.2025
            Wasserverbrauch: 124,5 m³
            Gesamtkosten brutto: 512,80 €
            Gezahlte Abschläge: 480,00 €
            Restbetrag: 32,80 €
        """.trimIndent()

        val result = UtilityBillParser.parse(waterBill)

        assertEquals(BigDecimal("124.5"), result.consumptionM3)
        assertEquals(BigDecimal("512.80"), result.grossCostEur)
        assertEquals(BigDecimal("480.00"), result.prepaymentsEur)
    }

    @Test
    fun `enforces max input cap and remains linear on oversized adversarial input`() {
        val adversarialPrefix = "a".repeat(UtilityBillParser.MAX_INPUT_CHARS + 5000)
        val trailingIgnored = "\nGesamtbetrag brutto: 999,00 €\nGesamtverbrauch: 1.234 kWh"
        val startNs = System.nanoTime()
        val result = UtilityBillParser.parse(adversarialPrefix + trailingIgnored)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertTrue("Parser took too long ($elapsedMs ms)", elapsedMs < 2_000L)
        assertNull("Content beyond MAX_INPUT_CHARS must be truncated", result.grossCostEur)
        assertNull(result.consumptionKwh)
    }
}
