package com.meterpulse.app.domain

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainArchitectureAndSchemaTest {

    private fun resolveAppDir(): File {
        val currentDir = File(".").canonicalFile
        return when {
            File(currentDir, "src/main/java/com/meterpulse/app/domain").isDirectory -> currentDir
            File(currentDir, "app/src/main/java/com/meterpulse/app/domain").isDirectory -> File(currentDir, "app")
            else -> error("Could not locate app/ module directory from working dir: ${currentDir.absolutePath}")
        }
    }

    @Test
    fun `domain package contains zero android or androidx imports`() {
        val domainDir = File(resolveAppDir(), "src/main/java/com/meterpulse/app/domain")
        assertTrue("Expected domain directory at ${domainDir.absolutePath}", domainDir.isDirectory)

        val ktFiles = domainDir
            .walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()
        assertTrue("Expected Kotlin source files inside domain/", ktFiles.isNotEmpty())

        val violations = mutableListOf<String>()
        for (file in ktFiles) {
            file.readLines().forEachIndexed { idx, line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("import android.") || trimmed.startsWith("import androidx.")) {
                    violations.add("${file.name}:${idx + 1}: $trimmed")
                }
            }
        }
        assertTrue(
            "Pure Kotlin domain boundary violated by Android imports:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun `room schema v1 JSON is exported and contains all required tables and columns`() {
        val schemaFile = File(
            resolveAppDir(),
            "schemas/com.meterpulse.app.data.local.MeterPulseDatabase/1.json",
        )
        assertTrue(
            "Expected KSP-exported Room schema JSON at ${schemaFile.absolutePath}",
            schemaFile.isFile,
        )

        val root = Json.parseToJsonElement(schemaFile.readText()).jsonObject
        val database = root.getValue("database").jsonObject
        assertEquals(1, database.getValue("version").jsonPrimitive.int)

        val entitiesByTable = database
            .getValue("entities")
            .jsonArray
            .associateBy { it.jsonObject.getValue("tableName").jsonPrimitive.content }

        val expectedTables = setOf(
            "supply_points",
            "meters",
            "meter_registers",
            "readings",
            "meter_replacements",
            "meter_replacement_registers",
            "contracts",
            "tariff_periods",
        )
        assertEquals(expectedTables, entitiesByTable.keys)

        fun columnsOf(tableName: String): Set<String> = entitiesByTable
            .getValue(tableName)
            .jsonObject
            .getValue("fields")
            .jsonArray
            .map { it.jsonObject.getValue("columnName").jsonPrimitive.content }
            .toSet()

        assertTrue(columnsOf("readings").containsAll(setOf("note", "reported_to_provider", "photo_path", "is_rollover", "reading_kind")))
        assertTrue(columnsOf("meters").containsAll(setOf("meter_type", "rollover_digits", "installed_on", "removed_on", "is_active")))
        assertTrue(columnsOf("meter_replacements").containsAll(setOf("old_meter_id", "new_meter_id", "removed_on", "installed_on")))
        assertTrue(
            columnsOf("tariff_periods").containsAll(
                setOf(
                    "valid_from",
                    "valid_until",
                    "base_price_eur_per_month",
                    "monthly_prepayment_eur",
                    "annual_bonus_eur",
                    "work_price_ct_per_kwh",
                    "work_price_ht_ct_per_kwh",
                    "work_price_nt_ct_per_kwh",
                    "feed_in_tariff_ct_per_kwh",
                    "gas_z_factor",
                    "gas_calorific_value_hs",
                    "water_price_eur_per_m3",
                    "wastewater_price_eur_per_m3",
                    "exclude_wastewater",
                ),
            ),
        )
    }
}
