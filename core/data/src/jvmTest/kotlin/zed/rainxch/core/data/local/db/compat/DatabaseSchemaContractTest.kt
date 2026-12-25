package zed.rainxch.core.data.local.db.compat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.io.nameWithoutExtension
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DatabaseSchemaContractTest {
    @Test
    fun the_declared_current_version_matches_the_latest_exported_schema() {
        val exported =
            File(SCHEMA_PATH)
                .parentFile
                .listFiles { file -> file.extension == "json" }
                ?.mapNotNull { file -> file.nameWithoutExtension.toIntOrNull() }
                ?.maxOrNull()

        assertEquals(CURRENT_SCHEMA_VERSION, exported)
        assertTrue(27 in DEFAULT_MIGRATABLE_VERSIONS, "DB27 installs must upgrade via MIGRATION_27_28")
    }

    @Test
    fun the_contract_covers_the_exported_db28_schema() {
        val root =
            Json
                .parseToJsonElement(File(SCHEMA_PATH).readText())
                .jsonObject
                .getValue("database")
                .jsonObject
        val exported =
            root
                .getValue("entities")
                .jsonArray
                .associate { entity ->
                    val table =
                        entity.jsonObject
                            .getValue("tableName")
                            .jsonPrimitive.content
                    val columns =
                        entity.jsonObject
                            .getValue("fields")
                            .jsonArray
                            .map { field ->
                                field.jsonObject
                                    .getValue("columnName")
                                    .jsonPrimitive.content
                            }.toSet()
                    table to columns
                }

        val declared = DB28_CONTRACT.required.keys + DB28_CONTRACT.optional.keys
        assertTrue(
            exported.keys.all { it in declared },
            "Undeclared DB28 tables: ${exported.keys - declared}",
        )

        DB28_CONTRACT.required.forEach { (table, columns) ->
            val actual = exported[table]
            assertTrue(actual != null, "Missing required table: $table")
            assertTrue(
                actual.containsAll(columns),
                "Missing required columns in $table: ${columns - actual}",
            )
        }
        DB28_CONTRACT.optional.forEach { (table, columns) ->
            val actual = exported[table]
            assertTrue(actual != null, "Missing optional table: $table")
            assertTrue(
                actual.containsAll(columns),
                "Missing optional columns in $table: ${columns - actual}",
            )
        }
    }

    @Test
    fun table_copy_planner_copies_db28_optional_tables_when_present_and_skips_when_absent() {
        val targetCols =
            mapOf(
                "installed_apps" to setOf("packageName", "repoId"),
                "translation_cache" to setOf("textHash", "targetLang", "provider", "translatedText", "updatedAt"),
                "inbox_threads" to setOf("host", "threadId", "remoteUpdatedAtEpochMs"),
                "inbox_poll_cursors" to setOf("host", "pollIntervalSec", "lastPolledAt"),
            )
        val db27SourceCols = mapOf("installed_apps" to setOf("packageName", "repoId"))
        val db27Plan = TableCopyPlanner.plan(targetCols.keys, targetCols, db27SourceCols)
        assertEquals(setOf("installed_apps"), db27Plan.copiedTables)
        assertEquals(setOf("translation_cache", "inbox_threads", "inbox_poll_cursors"), db27Plan.skippedTables)

        val db28Plan = TableCopyPlanner.plan(targetCols.keys, targetCols, targetCols)
        assertEquals(targetCols.keys, db28Plan.copiedTables)
        assertTrue(db28Plan.skippedTables.isEmpty())
    }

    private companion object {
        const val SCHEMA_PATH = "schemas/zed.rainxch.core.data.local.db.AppDatabase/28.json"
    }
}
