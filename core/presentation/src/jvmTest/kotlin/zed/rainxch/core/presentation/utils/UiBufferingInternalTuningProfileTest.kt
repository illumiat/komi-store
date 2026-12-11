package zed.rainxch.core.presentation.utils

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import zed.rainxch.core.presentation.components.defaultCoilDecodeParallelism
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.TimeSource

// Deterministic offline profiling suite for UI arrival buffering, progress coalescing, and Coil decode bounds.
class UiBufferingInternalTuningProfileTest {
    private val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @AfterTest
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun cache_hit_and_fast_response_publish_synchronously_with_zero_timer_suspension() {
        val timerInvocations = AtomicInteger(0)
        val controller =
            UiLoadBufferController(
                scope = testScope,
                delayFn = {
                    timerInvocations.incrementAndGet()
                    CompletableDeferred<Unit>().await()
                },
            )

        // Warm up coroutine cancel path so first-classload overhead does not skew timing.
        repeat(3) {
            controller.beginLoad(hasExistingContent = false)
            controller.completeWithContent(isEmpty = false)
            controller.reset()
        }

        // Pure cache hit path: 0ms synchronous publish, 0 timer coroutines launched.
        val beforeCacheTimers = timerInvocations.get()
        val cacheMark = TimeSource.Monotonic.markNow()
        controller.completeFromCache(isEmpty = false)
        val cacheUs = cacheMark.elapsedNow().inWholeMicroseconds
        assertEquals(UiLoadPhase.Content, controller.state.value.phase)
        assertFalse(controller.state.value.showSkeleton)
        assertTrue(controller.state.value.hasContent)
        assertEquals(beforeCacheTimers, timerInvocations.get())

        // Fast response (< 15ms, below 125ms quiet window): immediate Content publish, 0 skeleton flash.
        val fastSamplesUs = LongArray(11)
        for (i in fastSamplesUs.indices) {
            controller.reset()
            controller.beginLoad(hasExistingContent = false)
            val fastMark = TimeSource.Monotonic.markNow()
            controller.completeWithContent(isEmpty = false)
            fastSamplesUs[i] = fastMark.elapsedNow().inWholeMicroseconds
            assertEquals(UiLoadPhase.Content, controller.state.value.phase)
            assertFalse(controller.state.value.showSkeleton)
        }
        fastSamplesUs.sort()
        val fastP50Us = fastSamplesUs[fastSamplesUs.size / 2]
        assertEquals(125L, DEFAULT_SKELETON_DELAY_MS)
        assertEquals(250L, DEFAULT_MIN_SKELETON_DWELL_MS)

        println(
            "TUNING_PROFILE_UI_CACHE cache_hit_us=$cacheUs fast_complete_p50_us=$fastP50Us " +
                "skeleton_delay_ms=$DEFAULT_SKELETON_DELAY_MS min_dwell_ms=$DEFAULT_MIN_SKELETON_DWELL_MS",
        )
        assertTrue(cacheUs < 5_000L, "Cache hit direct publish must be synchronous (<5ms), was ${cacheUs}us")
        assertTrue(fastP50Us < 5_000L, "Fast response publish P50 must be synchronous (<5ms), was ${fastP50Us}us")
    }

    @Test
    fun high_frequency_progress_coalescing_achieves_high_compression_and_zero_delay_terminal() =
        runBlocking {
            val nowMs = AtomicLong(0L)
            val pendingTimers = CopyOnWriteArrayList<Pair<Long, CompletableDeferred<Unit>>>()
            val dispatcher =
                CoalescedProgressDispatcher<String, Int>(
                    scope = testScope,
                    delayFn = { durationMs ->
                        val gate = CompletableDeferred<Unit>()
                        pendingTimers += (nowMs.get() + durationMs) to gate
                        gate.await()
                    },
                )

            val emissions = mutableListOf<Map<String, Int>>()
            val collectJob = testScope.launch { dispatcher.values.collect { emissions += it } }
            val initialEmissions = emissions.size

            // Simulate 3 concurrent downloads emitting 300 raw byte-progress ticks across 300ms (3 x 100ms windows).
            val rawUpdates = 300
            for (tick in 1..rawUpdates) {
                val pkg = "com.demo.app${tick % 3}"
                val pct = ((tick * 100) / rawUpdates).coerceIn(1, 99)
                dispatcher.submitProgress(pkg, pct)
                if (tick % 100 == 0) {
                    val target = nowMs.addAndGet(DEFAULT_PROGRESS_COALESCE_WINDOW_MS)
                    val ready = pendingTimers.filter { it.first <= target && !it.second.isCompleted }
                    ready.forEach { entry ->
                        pendingTimers.remove(entry)
                        entry.second.complete(Unit)
                    }
                }
            }
            val coalescedEmissions = emissions.size - initialEmissions
            val compressionPct = ((rawUpdates - coalescedEmissions) * 100.0) / rawUpdates

            // Terminal must emit synchronously at 0ms without waiting for window expiry.
            val termMark = TimeSource.Monotonic.markNow()
            dispatcher.submitTerminal("com.demo.app0", 100)
            val termUs = termMark.elapsedNow().inWholeMicroseconds
            assertEquals(100, dispatcher.values.value["com.demo.app0"])

            println(
                "TUNING_PROFILE_PROGRESS window_ms=$DEFAULT_PROGRESS_COALESCE_WINDOW_MS raw_updates=$rawUpdates " +
                    "coalesced_emissions=$coalescedEmissions compression_pct=${"%.2f".format(compressionPct)} " +
                    "terminal_us=$termUs",
            )
            assertEquals(100L, DEFAULT_PROGRESS_COALESCE_WINDOW_MS)
            assertEquals(3, coalescedEmissions)
            assertTrue(compressionPct >= 98.0, "Expected >=98% coalescing compression, got $compressionPct%")
            assertTrue(termUs < 2_000L, "Terminal emission must be immediate, was ${termUs}us")

            collectJob.cancel()
        }

    @Test
    fun desktop_coil_decode_parallelism_scales_within_bounded_range() {
        val parallelism = defaultCoilDecodeParallelism()
        println("TUNING_PROFILE_COIL desktop_decode_parallelism=$parallelism")
        assertTrue(parallelism in 3..6, "Desktop Coil decode parallelism must stay in 3..6, got $parallelism")
    }
}
