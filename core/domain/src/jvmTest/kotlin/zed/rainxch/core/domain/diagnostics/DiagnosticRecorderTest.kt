package zed.rainxch.core.domain.diagnostics

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class DiagnosticRecorderTest {
    @Test
    fun default_warn_threshold_suppresses_debug_and_info_with_zero_drops_while_persisting_warn_error_and_always_record() =
        runBlocking<Unit> {
            val sink = RecordingSink()
            val clock = AtomicLong(1_700_000_000_000L)
            val recorder = DiagnosticRecorder(sink, CoroutineScope(Dispatchers.Unconfined), now = { clock.get() })

            recorder.report(event(DiagnosticSeverity.DEBUG, operationId = "op-debug"))
            recorder.report(event(DiagnosticSeverity.INFO, operationId = "op-info"))
            recorder.flush()

            assertEquals(0, sink.appendCount.get())
            assertEquals(
                0L,
                recorder.status.value.levels.values
                    .sumOf { it.droppedEvents },
            )
            assertEquals(DiagnosticSeverity.WARN, recorder.status.value.captureThreshold)
            assertNull(recorder.status.value.verboseCaptureUntilEpochMs)

            recorder.report(event(DiagnosticSeverity.WARN, operationId = "op-warn"))
            recorder.report(event(DiagnosticSeverity.ERROR, operationId = "op-error"))
            recorder.report(alwaysRecordInfoEvent("op-always"))
            recorder.flush()

            assertEquals(3, sink.appendCount.get())
            val page = recorder.query(DiagnosticFilter())
            assertEquals(
                setOf("op-warn", "op-error", "op-always"),
                page.records.map { it.operationId }.toSet(),
            )
            assertEquals(
                0L,
                recorder.status.value.levels.values
                    .sumOf { it.droppedEvents },
            )
        }

    @Test
    fun verbose_capture_window_records_all_levels_survives_clear_and_reverts_after_expiry() =
        runBlocking<Unit> {
            val sink = RecordingSink()
            val clock = AtomicLong(1_700_000_000_000L)
            val recorder = DiagnosticRecorder(sink, CoroutineScope(Dispatchers.Unconfined), now = { clock.get() })
            val until = clock.get() + 900_000L

            assertTrue(recorder.setVerboseCaptureUntil(until))
            assertEquals(DiagnosticSeverity.DEBUG, recorder.status.value.captureThreshold)
            assertEquals(until, recorder.status.value.verboseCaptureUntilEpochMs)

            DiagnosticSeverity.entries.forEach { level ->
                recorder.report(event(level, operationId = "verbose-${level.name.lowercase()}"))
            }
            recorder.flush()
            assertEquals(4, recorder.query(DiagnosticFilter()).records.size)

            assertTrue(recorder.clearHistory())
            assertEquals(0, recorder.query(DiagnosticFilter()).records.size)
            assertEquals(DiagnosticSeverity.DEBUG, recorder.status.value.captureThreshold)
            assertEquals(until, recorder.status.value.verboseCaptureUntilEpochMs)

            recorder.report(event(DiagnosticSeverity.INFO, operationId = "still-verbose"))
            recorder.flush()
            assertEquals(1, recorder.query(DiagnosticFilter()).records.size)

            clock.set(until)
            recorder.report(event(DiagnosticSeverity.INFO, operationId = "after-expiry-info"))
            recorder.report(event(DiagnosticSeverity.DEBUG, operationId = "after-expiry-debug"))
            recorder.report(event(DiagnosticSeverity.WARN, operationId = "after-expiry-warn"))
            recorder.flush()

            val afterExpiry = recorder.query(DiagnosticFilter())
            assertEquals(setOf("still-verbose", "after-expiry-warn"), afterExpiry.records.map { it.operationId }.toSet())
            assertEquals(DiagnosticSeverity.WARN, recorder.status.value.captureThreshold)
            assertNull(recorder.status.value.verboseCaptureUntilEpochMs)
        }

    @Test
    fun records_all_four_levels_in_verbose_mode_and_filters_without_changing_recording() =
        runBlocking<Unit> {
            val sink = RecordingSink()
            val recorder =
                DiagnosticRecorder(
                    sink = sink,
                    scope = CoroutineScope(Dispatchers.Unconfined),
                    defaultCaptureThreshold = DiagnosticSeverity.DEBUG,
                )

            DiagnosticSeverity.entries.forEach { level ->
                recorder.report(event(level))
            }
            awaitRecords(recorder, 4)

            val all = recorder.query(DiagnosticFilter())
            assertEquals(4, all.records.size)
            assertEquals(
                setOf(DiagnosticSeverity.DEBUG, DiagnosticSeverity.INFO, DiagnosticSeverity.WARN, DiagnosticSeverity.ERROR),
                all.records.map { it.level }.toSet(),
            )

            val visible = recorder.query(DiagnosticFilter(levels = setOf(DiagnosticSeverity.WARN, DiagnosticSeverity.ERROR)))
            assertEquals(2, visible.records.size)
            assertEquals(4, recorder.query(DiagnosticFilter()).records.size)
        }

    @Test
    fun one_shared_budget_clear_removes_every_level() =
        runBlocking<Unit> {
            val sink = RecordingSink()
            val recorder =
                DiagnosticRecorder(
                    sink = sink,
                    scope = CoroutineScope(Dispatchers.Unconfined),
                    defaultCaptureThreshold = DiagnosticSeverity.DEBUG,
                )

            assertTrue(recorder.setRetentionCapacity(DiagnosticCapacity(10)))
            assertEquals(10L * 1024L * 1024L, DiagnosticCapacity(10).bytes)

            DiagnosticSeverity.entries.forEach { recorder.report(event(it)) }
            awaitRecords(recorder, 4)
            assertTrue(recorder.clearHistory())
            assertEquals(0, recorder.query(DiagnosticFilter()).records.size)
            assertTrue(sink.content.isEmpty())
        }

    @Test
    fun operation_id_filter_is_exact() =
        runBlocking<Unit> {
            val recorder =
                DiagnosticRecorder(
                    sink = RecordingSink(),
                    scope = CoroutineScope(Dispatchers.Unconfined),
                    defaultCaptureThreshold = DiagnosticSeverity.DEBUG,
                )
            recorder.report(event(DiagnosticSeverity.INFO, operationId = "op-1"))
            recorder.report(event(DiagnosticSeverity.INFO, operationId = "op-2"))
            awaitRecords(recorder, 2)

            val page = recorder.query(DiagnosticFilter(operationId = "op-1"))
            assertEquals(1, page.records.size)
            assertTrue(
                page.records
                    .single()
                    .line
                    .contains("op-1"),
            )
            assertFalse(
                page.records
                    .single()
                    .line
                    .contains("op-2"),
            )
        }

    @Test
    fun flush_drains_every_level_queue_before_returning() =
        runBlocking<Unit> {
            val sink = RecordingSink()
            val recorder =
                DiagnosticRecorder(
                    sink = sink,
                    scope = CoroutineScope(Dispatchers.Unconfined),
                    defaultCaptureThreshold = DiagnosticSeverity.DEBUG,
                )

            DiagnosticSeverity.entries.forEach { level -> recorder.report(event(level)) }
            recorder.flush()

            assertEquals(4, recorder.query(DiagnosticFilter()).records.size)
            assertEquals(4, sink.content.lines().count { it.isNotBlank() })
        }

    @Test
    fun wire_jsonl_roundtrips_escaped_quotes_backslashes_newlines_structured_fields_and_export_metadata() =
        runBlocking<Unit> {
            val sink = RecordingSink()
            val clock = AtomicLong(1_700_000_000_000L)
            val recorder = DiagnosticRecorder(sink, CoroutineScope(Dispatchers.Unconfined), now = { clock.get() })
            val richEvent = escapedRichEvent()

            recorder.report(richEvent)
            recorder.flush()

            val line = sink.content.lines().single { it.isNotBlank() }
            val jsonObj = Json.parseToJsonElement(line).jsonObject
            assertEquals(EXPECTED_WIRE_KEYS, jsonObj.keys)
            assertEquals("custom.escaped", jsonObj["event"]?.jsonPrimitive?.content)
            assertEquals(
                "say \"hi\"\\C:\\temp\nnext",
                jsonObj["data"]
                    ?.jsonObject
                    ?.get("detail")
                    ?.jsonPrimitive
                    ?.content,
            )

            val page = recorder.query(DiagnosticFilter(operationId = richEvent.operationId, eventName = "custom.escaped"))
            assertEquals(1, page.records.size)
            assertStructuredRecord(page.records.single(), richEvent)

            val export = recorder.prepareExport(DiagnosticExportScope.ALL_RETAINED)
            assertEquals(DiagnosticRecorder.SCHEMA_VERSION, export.schemaVersion)
            assertEquals(DiagnosticSeverity.WARN, export.captureThreshold)
            assertNull(export.verboseCaptureUntilEpochMs)
            assertEquals(0L, export.droppedEvents)
            assertEquals(0L, export.writeFailures)
        }

    private fun assertStructuredRecord(
        record: DiagnosticRecord,
        expected: DiagnosticEvent,
    ) {
        assertEquals(expected.eventName, record.eventName)
        assertEquals(expected.operationId, record.operationId)
        assertEquals(expected.component.wireName, record.component)
        assertEquals(expected.outcome, record.outcome)
        assertEquals(expected.reasonCode, record.reasonCode)
        assertEquals(expected.stage, record.stage)
        assertEquals(expected.attemptId, record.attemptId)
        assertEquals(expected.parentOperationId, record.parentOperationId)
        assertEquals(expected.data, record.data)
    }

    @Test
    fun query_filters_by_closed_timestamp_window_with_record_order_fallback() =
        runBlocking<Unit> {
            val sink = RecordingSink()
            val t1 = Instant.parse("2026-10-01T10:00:00Z").toEpochMilliseconds()
            val t2 = Instant.parse("2026-10-01T10:05:00Z").toEpochMilliseconds()
            val t3 = Instant.parse("2026-10-01T10:10:00Z").toEpochMilliseconds()
            val t4 = Instant.parse("2026-10-01T10:15:00Z").toEpochMilliseconds()

            sink.content.appendLine(rawWireLine(op = "before", order = t1 * 1_000L, ts = "2026-10-01T10:00:00Z"))
            sink.content.appendLine(rawWireLine(op = "start-edge", order = t2 * 1_000L, ts = "2026-10-01T10:05:00Z"))
            sink.content.appendLine(rawWireLine(op = "fallback-order", order = (t2 + 60_000L) * 1_000L, ts = "invalid-ts"))
            sink.content.appendLine(rawWireLine(op = "end-edge", order = t3 * 1_000L, ts = "2026-10-01T10:10:00Z"))
            sink.content.appendLine(rawWireLine(op = "after", order = t4 * 1_000L, ts = "2026-10-01T10:15:00Z"))

            val recorder = DiagnosticRecorder(sink, CoroutineScope(Dispatchers.Unconfined))
            val page = recorder.query(DiagnosticFilter(sinceEpochMs = t2, untilEpochMs = t3))

            assertEquals(
                listOf("end-edge", "fallback-order", "start-edge"),
                page.records.map { it.operationId },
            )
        }

    private fun rawWireLine(
        op: String,
        order: Long,
        ts: String,
    ): String =
        """{"schemaVersion":1,"event":"db.migrationOutcome","severity":"INFO","component":"db","outcome":"ok",""" +
            """"operationId":"$op","processSessionId":"s1","sequence":$order,"recordOrder":$order,""" +
            """"timestamp":"$ts","data":{}}"""

    private suspend fun awaitRecords(
        recorder: DiagnosticRecorder,
        count: Int,
    ) {
        repeat(100) {
            if (recorder.query(DiagnosticFilter(), limit = 100).records.size >= count) return
            delay(5)
        }
        error("recorder did not flush $count records")
    }

    private fun event(
        level: DiagnosticSeverity,
        operationId: String = "op-${level.name.lowercase()}",
    ): DbMigrationOutcome =
        DbMigrationOutcome(
            outcome = level.name.lowercase(),
            severity = level,
            migrationKind = "upgrade",
            targetVersion = 26,
            sourceVersion = 25,
            backupAvailable = true,
            operationId = operationId,
        )

    private fun alwaysRecordInfoEvent(operationId: String): DiagnosticEvent =
        object : DiagnosticEvent {
            override val eventName: String = "scheduling.fallback"
            override val severity: DiagnosticSeverity = DiagnosticSeverity.INFO
            override val alwaysRecord: Boolean = true
            override val component: DiagnosticComponent = DiagnosticComponent.UPDATE
            override val outcome: String = "advanced"
            override val operationId: String = operationId
            override val parentOperationId: String? = null
            override val stage: String = "network-gateway"
            override val attemptId: String? = null
            override val reasonCode: String = "NetworkGenerationAdvanced"
            override val data: Map<String, String> = mapOf("fallbackKind" to "NetworkGenerationAdvanced")
        }

    private fun escapedRichEvent(): DiagnosticEvent =
        object : DiagnosticEvent {
            override val eventName: String = "custom.escaped"
            override val severity: DiagnosticSeverity = DiagnosticSeverity.WARN
            override val component: DiagnosticComponent = DiagnosticComponent.UPDATE
            override val outcome: String = "failed"
            override val operationId: String = "op-\"quoted\"\\path"
            override val parentOperationId: String = "parent-1"
            override val stage: String = "line1\nline2"
            override val attemptId: String = "attempt-7"
            override val reasonCode: String = "err\\quote\"nl\nend"
            override val data: Map<String, String> =
                mapOf(
                    "detail" to "say \"hi\"\\C:\\temp\nnext",
                    "extra" to "value",
                )
        }

    private companion object {
        val EXPECTED_WIRE_KEYS =
            setOf(
                "schemaVersion",
                "event",
                "severity",
                "component",
                "outcome",
                "reasonCode",
                "operationId",
                "parentOperationId",
                "stage",
                "attemptId",
                "processSessionId",
                "sequence",
                "recordOrder",
                "timestamp",
                "data",
            )
    }

    private class RecordingSink : DiagnosticSink {
        val content = StringBuilder()
        val appendCount = AtomicInteger(0)

        override suspend fun append(
            record: String,
            maxBytes: Long,
        ) {
            appendCount.incrementAndGet()
            content.append(record).append('\n')
        }

        override suspend fun read(): String = content.toString()

        override suspend fun usedBytes(): Long = content.length.toLong()

        override suspend fun trim(maxBytes: Long) {
            if (content.length <= maxBytes) return
            val retained = content.toString().takeLast(maxBytes.toInt())
            content.clear()
            content.append(retained)
        }

        override suspend fun clear() {
            content.clear()
        }
    }
}
