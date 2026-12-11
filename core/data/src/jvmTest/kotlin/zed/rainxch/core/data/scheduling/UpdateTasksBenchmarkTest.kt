package zed.rainxch.core.data.scheduling

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import zed.rainxch.core.data.repository.NoopLogger
import zed.rainxch.core.domain.model.update.UpdateAvailability
import zed.rainxch.core.domain.model.update.UpdateCheckResult
import zed.rainxch.core.domain.model.update.UpdateReason
import zed.rainxch.core.domain.scheduling.FailureCode
import zed.rainxch.core.domain.scheduling.TaskDemand
import zed.rainxch.core.domain.scheduling.TaskFailure
import zed.rainxch.core.domain.scheduling.TaskOutcome
import zed.rainxch.core.domain.scheduling.UpdateSummary
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.TimeSource

// Same-load comparison (3 sourceHosts, 12 packages including slow/failure/cancel samples):
// serial baseline vs v1 static chunked(4) vs v2 cross-sourceHost interleaved bounded window (cap=6).
class UpdateTasksBenchmarkTest {
    @Test
    fun same_load_comparison_serial_vs_static_chunked_vs_interleaved_bounded_window() =
        runBlocking {
            val targets = buildMixedLoad()

            val serial = runSerialBaseline(targets)
            val staticChunked = runStaticChunkedBaseline(targets, chunkSize = 4)
            val interleaved = runInterleavedBoundedWindow(targets, inFlightCap = 6)
            val cancelSampleMs = runCancelSample()

            println(
                buildString {
                    appendLine("=== SCHED-GK-PR1 AC8 Same-Load Benchmark (12 pkgs / 3 hosts / 1 slow + 2 fail) ===")
                    appendLine(
                        "mode                       | total | ok | fail | firstDoneMs | peakConc | totalMs",
                    )
                    appendLine(serial.formatRow())
                    appendLine(staticChunked.formatRow())
                    appendLine(interleaved.formatRow())
                    appendLine("cancel_sample_detach_ms    = $cancelSampleMs ms (outcome=Cancelled)")
                },
            )

            assertEquals(12, serial.total)
            assertEquals(10, serial.completed)
            assertEquals(2, serial.failed)
            assertEquals(1, serial.peakConcurrency)

            assertEquals(12, staticChunked.total)
            assertEquals(10, staticChunked.completed)
            assertEquals(2, staticChunked.failed)

            assertEquals(12, interleaved.total)
            assertEquals(10, interleaved.completed)
            assertEquals(2, interleaved.failed)
            assertTrue(interleaved.peakConcurrency in 2..6, "peakConcurrency=${interleaved.peakConcurrency}")
            assertTrue(
                interleaved.totalElapsedMs < serial.totalElapsedMs,
                "interleaved (${interleaved.totalElapsedMs}ms) must beat serial (${serial.totalElapsedMs}ms)",
            )
            assertTrue(
                interleaved.totalElapsedMs < staticChunked.totalElapsedMs,
                "interleaved (${interleaved.totalElapsedMs}ms) must beat static chunked (${staticChunked.totalElapsedMs}ms)",
            )
            assertTrue(cancelSampleMs < 500L, "cancel sample should detach immediately, was ${cancelSampleMs}ms")
        }

    private fun buildMixedLoad(): List<PackageTarget> =
        listOf(
            // 4 GitHub packages (includes 1 slow head-of-line package + 1 failure)
            PackageTarget("gh.slow", sourceHost = null),
            PackageTarget("gh.fast1", sourceHost = null),
            PackageTarget("gh.fail", sourceHost = null),
            PackageTarget("gh.fast2", sourceHost = null),
            // 4 Codeberg packages (includes 1 failure)
            PackageTarget("cb.fast1", sourceHost = "codeberg.org"),
            PackageTarget("cb.fast2", sourceHost = "codeberg.org"),
            PackageTarget("cb.fail", sourceHost = "codeberg.org"),
            PackageTarget("cb.fast3", sourceHost = "codeberg.org"),
            // 4 Forgejo custom host packages
            PackageTarget("fg.fast1", sourceHost = "git.custom.example"),
            PackageTarget("fg.fast2", sourceHost = "git.custom.example"),
            PackageTarget("fg.fast3", sourceHost = "git.custom.example"),
            PackageTarget("fg.fast4", sourceHost = "git.custom.example"),
        )

    private suspend fun simulatePackageWork(packageName: String): WindowCheckOutcome {
        val workMs =
            when {
                packageName.endsWith(".slow") -> 300L
                packageName.endsWith(".fail") -> 50L
                else -> 60L
            }
        delay(workMs)
        return if (packageName.endsWith(".fail")) {
            WindowCheckOutcome.Failed(TaskFailure(FailureCode.NetworkUnreachable))
        } else {
            WindowCheckOutcome.Completed(
                UpdateCheckResult(UpdateAvailability.UpToDate, UpdateReason.UP_TO_DATE),
            )
        }
    }

    private suspend fun runSerialBaseline(targets: List<PackageTarget>): BenchmarkRow {
        val mark = TimeSource.Monotonic.markNow()
        var firstDoneMs = -1L
        var completed = 0
        var failed = 0
        for (target in targets) {
            when (simulatePackageWork(target.packageName)) {
                is WindowCheckOutcome.Completed -> completed += 1
                else -> failed += 1
            }
            if (firstDoneMs < 0L) firstDoneMs = mark.elapsedNow().inWholeMilliseconds
        }
        return BenchmarkRow(
            mode = "serial (cap=1)",
            total = targets.size,
            completed = completed,
            failed = failed,
            firstDoneMs = firstDoneMs,
            peakConcurrency = 1,
            totalElapsedMs = mark.elapsedNow().inWholeMilliseconds,
        )
    }

    private suspend fun runStaticChunkedBaseline(
        targets: List<PackageTarget>,
        chunkSize: Int,
    ): BenchmarkRow {
        val mark = TimeSource.Monotonic.markNow()
        val running = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val firstDone = AtomicLong(-1L)
        var completed = 0
        var failed = 0
        for (chunk in targets.chunked(chunkSize)) {
            val outcomes =
                coroutineScope {
                    chunk
                        .map { target ->
                            async(Dispatchers.IO) {
                                val cur = running.incrementAndGet()
                                peak.accumulateAndGet(cur, ::maxOf)
                                try {
                                    simulatePackageWork(target.packageName).also {
                                        firstDone.compareAndSet(-1L, mark.elapsedNow().inWholeMilliseconds)
                                    }
                                } finally {
                                    running.decrementAndGet()
                                }
                            }
                        }.awaitAll()
                }
            for (outcome in outcomes) {
                if (outcome is WindowCheckOutcome.Completed) completed += 1 else failed += 1
            }
        }
        return BenchmarkRow(
            mode = "static_chunked (chunk=$chunkSize)",
            total = targets.size,
            completed = completed,
            failed = failed,
            firstDoneMs = firstDone.get(),
            peakConcurrency = peak.get(),
            totalElapsedMs = mark.elapsedNow().inWholeMilliseconds,
        )
    }

    private suspend fun runInterleavedBoundedWindow(
        targets: List<PackageTarget>,
        inFlightCap: Int,
    ): BenchmarkRow {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val running = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val firstDone = AtomicLong(-1L)
        var mark = TimeSource.Monotonic.markNow()
        try {
            val tasks =
                UpdateTasksImpl(
                    scope = scope,
                    checker =
                        UpdateWindowChecker { request ->
                            val cur = running.incrementAndGet()
                            peak.accumulateAndGet(cur, ::maxOf)
                            try {
                                simulatePackageWork(request.packageName).also {
                                    firstDone.compareAndSet(-1L, mark.elapsedNow().inWholeMilliseconds)
                                }
                            } finally {
                                running.decrementAndGet()
                            }
                        },
                    enabledPackages = { targets },
                    logger = NoopLogger,
                    monotonicClock = FakeMonotonicClock(),
                    inFlightCap = inFlightCap,
                    deferJitterMs = { 0L },
                )
            mark = TimeSource.Monotonic.markNow()
            val summary =
                assertIs<TaskOutcome.Completed<UpdateSummary>>(
                    tasks.checkAll(TaskDemand.ForegroundNeeded, userInitiated = true).await(),
                ).value
            return BenchmarkRow(
                mode = "interleaved_window (cap=$inFlightCap)",
                total = summary.total,
                completed = summary.completed,
                failed = summary.failed,
                firstDoneMs = firstDone.get(),
                peakConcurrency = peak.get(),
                totalElapsedMs = mark.elapsedNow().inWholeMilliseconds,
            )
        } finally {
            scope.cancel()
        }
    }

    private suspend fun runCancelSample(): Long {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val tasks =
                UpdateTasksImpl(
                    scope = scope,
                    checker =
                        UpdateWindowChecker {
                            delay(2_000L)
                            WindowCheckOutcome.Completed(
                                UpdateCheckResult(UpdateAvailability.UpToDate, UpdateReason.UP_TO_DATE),
                            )
                        },
                    enabledPackages = { buildMixedLoad() },
                    logger = NoopLogger,
                    monotonicClock = FakeMonotonicClock(),
                    inFlightCap = 6,
                    deferJitterMs = { 0L },
                )
            val handle = tasks.checkAll(TaskDemand.ForegroundNeeded, userInitiated = true)
            delay(30L)
            val cancelMark = TimeSource.Monotonic.markNow()
            tasks.cancelAll()
            val outcome = handle.await()
            assertIs<TaskOutcome.Cancelled>(outcome)
            return cancelMark.elapsedNow().inWholeMilliseconds
        } finally {
            scope.cancel()
        }
    }

    private data class BenchmarkRow(
        val mode: String,
        val total: Int,
        val completed: Int,
        val failed: Int,
        val firstDoneMs: Long,
        val peakConcurrency: Int,
        val totalElapsedMs: Long,
    ) {
        fun formatRow(): String =
            "${mode.padEnd(26)} | ${total.toString().padStart(5)} | ${completed.toString().padStart(2)} | " +
                "${failed.toString().padStart(4)} | ${firstDoneMs.toString().padStart(11)} | " +
                "${peakConcurrency.toString().padStart(8)} | ${totalElapsedMs.toString().padStart(7)}"
    }
}
