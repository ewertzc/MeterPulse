package com.meterpulse.app.domain.csv

import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvStreamParserAndValueParsersTest {

    @Test
    fun `strips UTF-8 BOM and auto-detects semicolon delimiter and header`() {
        val csv = "\uFEFFDatum;Zählerstand;Notiz\r\n" +
            "01.03.2026;12.345,6;Ablesung Keller\r\n" +
            "15.03.2026;12.400,2;\"Mit;Semikolon\"\r\n"

        val doc = CsvStreamParser.parse(csv)
        assertEquals(CsvDelimiter.SEMICOLON, doc.delimiter)
        assertTrue(doc.hasHeaderRow)
        assertEquals(listOf("Datum", "Zählerstand", "Notiz"), doc.headerColumns)
        assertEquals(2, doc.rows.size)
        assertEquals(2, doc.rows[0].lineNumber)
        assertEquals(listOf("01.03.2026", "12.345,6", "Ablesung Keller"), doc.rows[0].fields)
        assertEquals(listOf("15.03.2026", "12.400,2", "Mit;Semikolon"), doc.rows[1].fields)
        assertNull(doc.rows[1].structuralError)
    }

    @Test
    fun `auto-detects comma and tab delimiters and handles RFC-4180 quotes and multiline notes`() {
        val commaCsv = "date,value,note\n" +
            "2026-01-01,100.5,\"Line 1\nLine 2 with \"\"quotes\"\", ok\"\n" +
            "2026-02-01,200.5,Simple\n"

        val commaDoc = CsvStreamParser.parse(commaCsv)
        assertEquals(CsvDelimiter.COMMA, commaDoc.delimiter)
        assertEquals(2, commaDoc.rows.size)
        assertEquals("Line 1\nLine 2 with \"quotes\", ok", commaDoc.rows[0].fields[2])
        assertEquals(2, commaDoc.rows[0].lineNumber)
        assertEquals(4, commaDoc.rows[1].lineNumber)

        val tabCsv = "date\tvalue\n2026-01-01\t42.0\n2026-01-02\t45.5\n"
        val tabDoc = CsvStreamParser.parse(tabCsv)
        assertEquals(CsvDelimiter.TAB, tabDoc.delimiter)
        assertEquals(2, tabDoc.rows.size)
    }

    @Test
    fun `handles malformed quotes without throwing exceptions`() {
        val brokenCsv = "date;value;note\n" +
            "2026-01-01;100;\"unclosed quote\n"
        val doc = CsvStreamParser.parse(brokenCsv)
        assertEquals(1, doc.rows.size)
        assertEquals(CsvStructuralError.UNCLOSED_QUOTE, doc.rows[0].structuralError)

        val midQuoteCsv = "date;value;note\n" +
            "2026-01-01;100;ab\"cd\n" +
            "2026-01-02;110;valid\n"
        val doc2 = CsvStreamParser.parse(midQuoteCsv)
        assertEquals(2, doc2.rows.size)
        assertEquals(CsvStructuralError.UNEXPECTED_QUOTE_IN_FIELD, doc2.rows[0].structuralError)
        assertNull(doc2.rows[1].structuralError)
    }

    @Test
    fun `enforces maxRows and maxFieldLength safety bounds`() {
        val longCell = "x".repeat(600)
        val csv = "date;value;note\n2026-01-01;100;$longCell\n"
        val doc = CsvStreamParser.parse(csv, maxFieldLength = 512)
        assertEquals(CsvStructuralError.FIELD_TOO_LONG, doc.rows[0].structuralError)
        assertEquals(512, doc.rows[0].fields[2].length)

        val manyRows = buildString {
            appendLine("date;value")
            repeat(20) { i -> appendLine("2026-01-${(i % 28 + 1).toString().padStart(2, '0')};${100 + i}") }
        }
        val cappedDoc = CsvStreamParser.parse(manyRows, maxRows = 6) // 1 header + 5 data rows
        assertTrue(cappedDoc.truncatedByRowLimit)
        assertEquals(5, cappedDoc.rows.size)
    }

    @Test
    fun `parses German ISO slash and timestamp dates strictly`() {
        assertEquals(LocalDate.of(2026, 3, 15), CsvValueParsers.parseDate("2026-03-15"))
        assertEquals(LocalDate.of(2026, 3, 15), CsvValueParsers.parseDate("15.03.2026"))
        assertEquals(LocalDate.of(2026, 3, 5), CsvValueParsers.parseDate("5.3.2026"))
        assertEquals(LocalDate.of(2026, 3, 15), CsvValueParsers.parseDate("15/03/2026"))
        assertEquals(LocalDate.of(2026, 3, 15), CsvValueParsers.parseDate("2026-03-15 14:30"))
        assertEquals(LocalDate.of(2026, 3, 15), CsvValueParsers.parseDate("2026-03-15T14:30:00Z"))
        assertEquals(LocalDate.of(2026, 3, 15), CsvValueParsers.parseDate("15.03.2026 08:15:00"))

        assertNull(CsvValueParsers.parseDate("2026-02-30"))
        assertNull(CsvValueParsers.parseDate("2026-03-15 invalid"))
        assertNull(CsvValueParsers.parseDate("not-a-date"))
    }

    @Test
    fun `parses German and international decimals and rejects garbage`() {
        assertEquals(0, BigDecimal("12345.6").compareTo(CsvValueParsers.parseDecimal("12.345,6")))
        assertEquals(0, BigDecimal("12345.67").compareTo(CsvValueParsers.parseDecimal("12,345.67")))
        assertEquals(0, BigDecimal("12345.6").compareTo(CsvValueParsers.parseDecimal("12345.6")))
        assertEquals(0, BigDecimal("12345.6").compareTo(CsvValueParsers.parseDecimal("12345,6")))
        assertEquals(0, BigDecimal("1.234").compareTo(CsvValueParsers.parseDecimal("1.234")))
        assertEquals(0, BigDecimal("1234567").compareTo(CsvValueParsers.parseDecimal("1.234.567")))
        assertEquals(0, BigDecimal("-42.5").compareTo(CsvValueParsers.parseDecimal("-42,5")))

        assertNull(CsvValueParsers.parseDecimal("12.34,56"))
        assertNull(CsvValueParsers.parseDecimal("abc"))
        assertNull(CsvValueParsers.parseDecimal("12..3"))
        assertNull(CsvValueParsers.parseDecimal(""))
    }

    @Test
    fun `detects headerless CSV and infers date and value columns`() {
        val csv = "2026-01-01;1000,5\n2026-02-01;1250,0\n"
        val doc = CsvStreamParser.parse(csv)
        assertFalse(doc.hasHeaderRow)
        val mapping = CsvStreamParser.autoDetectColumnMapping(doc)
        assertEquals(0, mapping.dateColumn)
        assertEquals(1, mapping.valueColumn)
    }
}
