package com.meterpulse.app.domain.csv

import com.meterpulse.app.domain.math.PlausibilityFinding
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvImportPlannerAndExporterTest {

    private val asOfDate = LocalDate.of(2026, 6, 1)

    private fun sampleMeters(): List<MeterWithRegisters> {
        val pvMeter = MeterWithRegisters(
            meter = Meter(
                id = 1L,
                supplyPointId = 1L,
                name = "Hauptstrom PV",
                meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
                meterNumber = "1ISK001234",
                rolloverDigits = 6,
                createdAtEpochMillis = 1000L,
            ),
            registers = listOf(
                MeterRegister(
                    id = 10L,
                    meterId = 1L,
                    role = RegisterRole.GRID_IMPORT,
                    obisCode = "1.8.0",
                    medium = UtilityMedium.ELECTRICITY,
                    unit = MeasurementUnit.KWH,
                    sortOrder = 0,
                ),
                MeterRegister(
                    id = 11L,
                    meterId = 1L,
                    role = RegisterRole.PV_FEED_IN,
                    obisCode = "2.8.0",
                    medium = UtilityMedium.PV_FEED_IN,
                    unit = MeasurementUnit.KWH,
                    sortOrder = 1,
                ),
            ),
        )

        val heatMeter = MeterWithRegisters(
            meter = Meter(
                id = 2L,
                supplyPointId = 2L,
                name = "Wärmezähler Wohnung",
                meterType = MeterType.HEAT_KWH,
                meterNumber = "QUN-998877",
                rolloverDigits = 6,
                createdAtEpochMillis = 2000L,
            ),
            registers = listOf(
                MeterRegister(
                    id = 20L,
                    meterId = 2L,
                    role = RegisterRole.HEAT_ENERGY,
                    obisCode = null,
                    medium = UtilityMedium.HEAT,
                    unit = MeasurementUnit.KWH,
                    sortOrder = 0,
                ),
            ),
        )
        return listOf(pvMeter, heatMeter)
    }

    @Test
    fun `detects DB and in-file duplicates, invalid rows with line numbers, and plausibility warnings`() {
        val meters = sampleMeters()
        val existing = listOf(
            Reading(
                id = 100L,
                registerId = 20L,
                readingDate = LocalDate.of(2026, 1, 1),
                recordedAtEpochMillis = 1000L,
                value = BigDecimal("12000.0"),
            ),
        )

        val csv = """
            Datum;Stand;Notiz;Gemeldet
            01.01.2026;12000,00;DB-Duplikat;ja
            01.02.2026;12350,5;Gültig 1;ja
            01.02.2026;12350.50;In-File-Duplikat;nein
            01.03.2026;12100,0;Rückwärts-Warnung;nein
            ungültig;12500;Kaputtes Datum;nein
            01.04.2026;-10;Negativ;nein
            01.05.2026;1000000;Überlauf-Kapazität;nein
        """.trimIndent()

        val doc = CsvStreamParser.parse(csv)
        val mapping = CsvStreamParser.autoDetectColumnMapping(doc)
        val preview = CsvImportPlanner.buildPreview(
            document = doc,
            mapping = mapping,
            targetMode = CsvTargetMode.SingleRegister(20L),
            metersWithRegisters = meters,
            existingReadings = existing,
            asOfDate = asOfDate,
        )

        assertEquals(7, preview.totalDataRows)
        assertEquals(2, preview.validReadings.size)
        assertEquals(1, preview.duplicateDbCount)
        assertEquals(1, preview.duplicateInFileCount)
        assertEquals(3, preview.invalidCount)
        assertEquals(
            listOf(
                CsvRowIssueCode.INVALID_DATE,
                CsvRowIssueCode.NEGATIVE_VALUE,
                CsvRowIssueCode.EXCEEDS_ROLLOVER_CAPACITY,
            ),
            preview.invalidRows.map { it.code },
        )
        assertEquals(listOf(6, 7, 8), preview.invalidRows.map { it.lineNumber })
        assertEquals(1, preview.plausibilityWarningCount)
        assertTrue(
            preview.plausibilityNotices.first().findings.any { it is PlausibilityFinding.BackwardsReading },
        )
        assertTrue(preview.validReadings.first().reportedToProvider)
    }

    @Test
    fun `neutralizes CSV formula injection including leading-whitespace payloads while leaving numeric values untouched`() {
        assertEquals("'=SUM(A1:A5)", CsvExporter.neutralizeFormulaInjection("=SUM(A1:A5)"))
        assertEquals("'+cmd|' /C calc'!A0", CsvExporter.neutralizeFormulaInjection("+cmd|' /C calc'!A0"))
        assertEquals("'-2+3", CsvExporter.neutralizeFormulaInjection("-2+3"))
        assertEquals("'@HYPERLINK(\"http://evil\")", CsvExporter.neutralizeFormulaInjection("@HYPERLINK(\"http://evil\")"))
        assertEquals("'\t=1+1", CsvExporter.neutralizeFormulaInjection("\t=1+1"))
        assertEquals("'\r=1+1", CsvExporter.neutralizeFormulaInjection("\r=1+1"))
        // Leading whitespace before formula trigger must ALSO be neutralized
        assertEquals("' =SUM(A1)", CsvExporter.neutralizeFormulaInjection(" =SUM(A1)"))
        assertEquals("'   +1+1", CsvExporter.neutralizeFormulaInjection("   +1+1"))
        assertEquals("'  -Note", CsvExporter.neutralizeFormulaInjection("  -Note"))
        assertEquals("Normal note", CsvExporter.neutralizeFormulaInjection("Normal note"))

        val exported = CsvExporter.exportToString(
            rows = listOf(
                CsvExportRow(
                    readingDate = LocalDate.of(2026, 4, 1),
                    meterName = "=EvilMeter",
                    meterNumber = " +1234",
                    obisCode = "1.8.0",
                    registerRole = RegisterRole.GRID_IMPORT,
                    value = BigDecimal("7412.50"),
                    unit = MeasurementUnit.KWH,
                    note = " =HYPERLINK(\"http://x\"); test",
                    reportedToProvider = true,
                ),
            ),
            options = CsvExportOptions(
                delimiter = CsvDelimiter.SEMICOLON,
                includeUtf8Bom = true,
            ),
        )

        assertTrue(exported.startsWith(CsvLimits.UTF8_BOM))
        val lines = exported.removePrefix("\uFEFF").trimEnd().split("\r\n")
        assertEquals(
            "date;meter_name;meter_number;obis_code;register_role;value;unit;note;reported_to_provider",
            lines[0],
        )
        val dataCells = CsvStreamParser.parse(exported).rows.first().fields
        assertEquals("'=EvilMeter", dataCells[1])
        assertEquals("' +1234", dataCells[2])
        assertEquals("7412.5", dataCells[5]) // Pure numeric untouched!
        assertEquals("' =HYPERLINK(\"http://x\"); test", dataCells[7])
    }

    @Test
    fun `lossless canonical export roundtrips cleanly via auto-match for PV and Heat meters`() {
        val meters = sampleMeters()
        val exportRows = listOf(
            CsvExportRow(
                readingDate = LocalDate.of(2026, 3, 1),
                meterName = "Hauptstrom PV",
                meterNumber = "1ISK001234",
                obisCode = "1.8.0",
                registerRole = RegisterRole.GRID_IMPORT,
                value = BigDecimal("7412.0"),
                unit = MeasurementUnit.KWH,
                note = "Strombezug März",
                reportedToProvider = false,
            ),
            CsvExportRow(
                readingDate = LocalDate.of(2026, 3, 1),
                meterName = "Hauptstrom PV",
                meterNumber = "1ISK001234",
                obisCode = "2.8.0",
                registerRole = RegisterRole.PV_FEED_IN,
                value = BigDecimal("3804.25"),
                unit = MeasurementUnit.KWH,
                note = "PV Einspeisung",
                reportedToProvider = true,
            ),
            CsvExportRow(
                readingDate = LocalDate.of(2026, 3, 1),
                meterName = "Wärmezähler Wohnung",
                meterNumber = "QUN-998877",
                obisCode = null,
                registerRole = RegisterRole.HEAT_ENERGY,
                value = BigDecimal("12717"),
                unit = MeasurementUnit.KWH,
                note = "QUNDIS Ablesung",
                reportedToProvider = false,
            ),
        )

        val csv = CsvExporter.exportToString(
            rows = exportRows,
            options = CsvExportOptions(
                delimiter = CsvDelimiter.SEMICOLON,
                includeUtf8Bom = true,
            ),
        )
        val parsed = CsvStreamParser.parse(csv)
        val autoMapping = CsvStreamParser.autoDetectColumnMapping(parsed)
        assertTrue(autoMapping.hasRequiredColumns)
        assertFalse(parsed.rows.any { it.structuralError != null })

        val preview = CsvImportPlanner.buildPreview(
            document = parsed,
            mapping = autoMapping,
            targetMode = CsvTargetMode.AutoMatchFromColumns,
            metersWithRegisters = meters,
            existingReadings = emptyList(),
            asOfDate = asOfDate,
        )

        assertEquals(3, preview.validReadings.size)
        assertEquals(0, preview.invalidCount)
        assertEquals(0, preview.duplicateTotalCount)
        assertEquals(listOf(10L, 11L, 20L), preview.validReadings.map { it.registerId })
        assertEquals(BigDecimal("12717"), preview.validReadings[2].value)
        assertTrue(preview.validReadings[1].reportedToProvider)
    }
}
