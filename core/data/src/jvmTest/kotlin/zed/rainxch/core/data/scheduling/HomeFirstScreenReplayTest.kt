package zed.rainxch.core.data.scheduling

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import zed.rainxch.core.data.network.CoilHttpClientProvider
import zed.rainxch.core.data.network.GatewayNetworkRunner
import zed.rainxch.core.domain.diagnostics.DiagnosticSeverity
import zed.rainxch.core.domain.scheduling.NetworkAdmissionOutcome
import zed.rainxch.core.domain.scheduling.TaskDemand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

// Replays the load shape captured in a real Explore cold-start diagnostics log: startup announcements
// and a 30-app update scan on the backend, the feed page, 80 avatars arriving in scroll waves (some
// scrolled away mid-flight) and a details page opened on top. Runs on a real clock with default caps.
class HomeFirstScreenReplayTest {
    private class RealClock : MonotonicClock {
        private val origin = System.nanoTime()
        override val sleepWakeGeneration: StateFlow<Long> = MutableStateFlow(0L)

        override fun nowMs(): Long = (System.nanoTime() - origin) / NANOS_PER_MS + CLOCK_BASE_MS

        override fun wallNowMs(): Long = System.currentTimeMillis()
    }

    private class Timed<T>(
        val value: T,
        val elapsedMs: Long,
    )

    @Test
    fun cold_start_home_scroll_with_details_open_loads_every_avatar_and_keeps_ui_lane_fast() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val reporter = RecordingDiagnosticReporter()
            val gateway = newGateway(reporter, scope)
            val runner = GatewayNetworkRunner(gateway)
            val media = newMediaProvider(gateway, scope)
            try {
                val background = launchStartupBackgroundWork(scope, runner)
                delay(FEED_START_DELAY_MS)
                val feed =
                    scope.async { timed { backendCall(runner, "feed:android:1", NetworkSource.Browse, BACKEND_LATENCY_MS) } }

                val kept = mutableListOf<Deferred<Timed<String>>>()
                val scrolledAway = mutableListOf<Deferred<Timed<String>>>()
                var details: List<Deferred<Timed<Boolean>>> = emptyList()
                for (wave in 0 until AVATAR_WAVES) {
                    val batch = (0 until AVATARS_PER_WAVE).map { i -> launchAvatar(scope, media, wave * AVATARS_PER_WAVE + i) }
                    if (wave == SCROLL_AWAY_WAVE) scrolledAway += batch.take(SCROLLED_AWAY_COUNT)
                    kept += if (wave == SCROLL_AWAY_WAVE) batch.drop(SCROLLED_AWAY_COUNT) else batch
                    if (wave == DETAILS_OPEN_WAVE) details = launchDetailsPage(scope, runner)
                    delay(SCROLL_WAVE_INTERVAL_MS)
                    if (wave == SCROLL_AWAY_WAVE) scrolledAway.forEach { it.cancel() }
                }

                val feedResult = withTimeout(SCENARIO_TIMEOUT_MS) { feed.await() }
                val avatarResults = withTimeout(SCENARIO_TIMEOUT_MS) { kept.awaitAll() }
                val detailResults = withTimeout(SCENARIO_TIMEOUT_MS) { details.awaitAll() }
                withTimeout(SCENARIO_TIMEOUT_MS) { background.awaitAll() }

                assertTrue(feedResult.value, "feed page must load")
                assertTrue(feedResult.elapsedMs < FEED_BUDGET_MS, "feed waited ${feedResult.elapsedMs}ms behind startup work")
                assertEquals(kept.size, avatarResults.count { it.value.startsWith("img:/u/") }, "every visible avatar must load")
                val slowestAvatar = avatarResults.maxOf { it.elapsedMs }
                assertTrue(slowestAvatar < AVATAR_BUDGET_MS, "slowest avatar took ${slowestAvatar}ms")
                assertTrue(detailResults.all { it.value }, "details requests must all succeed")
                val firstTier = detailResults.take(DETAILS_FIRST_TIER).maxOf { it.elapsedMs }
                assertTrue(firstTier < DETAILS_FIRST_TIER_BUDGET_MS, "details header/latest waited ${firstTier}ms")

                assertNoErrorsOrMediaRefusals(reporter)
                assertNoLeakedCapacity(gateway)
            } finally {
                media.close()
                scope.cancel()
            }
        }

    private fun launchStartupBackgroundWork(
        scope: CoroutineScope,
        runner: GatewayNetworkRunner,
    ): List<Deferred<Boolean>> {
        val announcements =
            scope.async {
                backendCall(runner, "announcements-refresh", NetworkSource.Browse, BACKEND_LATENCY_MS, NetworkTrafficClass.BatchScan)
            }
        val updates =
            (1..UPDATE_SCAN_APPS).map { i ->
                scope.async {
                    backendCall(runner, "update-task-$i", NetworkSource.UpdateCheck, UPDATE_LATENCY_MS, NetworkTrafficClass.Metadata)
                }
            }
        return listOf(announcements) + updates
    }

    private fun launchDetailsPage(
        scope: CoroutineScope,
        runner: GatewayNetworkRunner,
    ): List<Deferred<Timed<Boolean>>> {
        val firstTier =
            listOf("details-repo", "details-latest").map { op ->
                scope.async { timed { backendCall(runner, op, NetworkSource.Details, BACKEND_LATENCY_MS) } }
            }
        val secondary =
            listOf("details-stats", "details-profile", "details-readme", "details-releases").map { op ->
                scope.async {
                    timed { backendCall(runner, op, NetworkSource.Details, BACKEND_LATENCY_MS, NetworkTrafficClass.BatchScan) }
                }
            }
        return firstTier + secondary
    }

    private fun launchAvatar(
        scope: CoroutineScope,
        media: CoilHttpClientProvider,
        index: Int,
    ): Deferred<Timed<String>> =
        scope.async {
            timed { media.client.get("https://avatars.githubusercontent.com/u/$index").bodyAsText() }
        }

    private suspend fun backendCall(
        runner: GatewayNetworkRunner,
        operationId: String,
        source: NetworkSource,
        latencyMs: Long,
        trafficClass: NetworkTrafficClass = NetworkTrafficClass.InteractiveUi,
    ): Boolean =
        runner
            .runBackendResult(
                owner = "Replay",
                operationId = operationId,
                source = source,
                trafficClass = trafficClass,
                demand = if (trafficClass == NetworkTrafficClass.InteractiveUi) TaskDemand.ForegroundNeeded else TaskDemand.NormalProgress,
            ) {
                delay(latencyMs)
                Result.success(Unit)
            }.isSuccess

    private suspend fun <T> timed(block: suspend () -> T): Timed<T> {
        val start = System.nanoTime()
        val value = block()
        return Timed(value, (System.nanoTime() - start) / NANOS_PER_MS)
    }

    private fun assertNoErrorsOrMediaRefusals(reporter: RecordingDiagnosticReporter) {
        val errors = reporter.events.filter { it.severity == DiagnosticSeverity.ERROR }
        assertEquals(emptyList(), errors.map { "${it.eventName}:${it.reasonCode}:${it.operationId}" }, "no ERROR diagnostics")
        val mediaRefusals =
            reporter.events
                .filterIsInstance<NetworkAdmissionOutcome>()
                .filter { it.operationId.orEmpty().startsWith("coil:") && it.reasonCode in HARD_REFUSAL_CODES }
        assertEquals(0, mediaRefusals.size, "media must never be hard-refused: ${mediaRefusals.map { it.reasonCode }}")
    }

    private suspend fun assertNoLeakedCapacity(gateway: DefaultNetworkGateway) {
        val egress =
            NetworkEgress(
                host = AVATAR_HOST,
                credentialGroup = "media:$AVATAR_HOST",
                trafficClass = NetworkTrafficClass.MediaProbe,
                source = NetworkSource.Browse,
                sourceKey = "media:$AVATAR_HOST",
            )
        val ctx = NetworkAttemptContext(operationId = "coil:leak-check", owner = "CoilMedia", demand = TaskDemand.ForegroundNeeded)
        val mediaLane =
            GatewayPoolLedger.DEFAULT_MEDIA_MIN + NetworkGatewayConfig.DEFAULT_GLOBAL_MAX -
                (
                    GatewayPoolLedger.DEFAULT_UI_MIN + GatewayPoolLedger.DEFAULT_MEDIA_MIN + GatewayPoolLedger.DEFAULT_BULK_MIN +
                        GatewayPoolLedger.DEFAULT_BATCH_MIN
                )
        val leases =
            (1..mediaLane).map {
                assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress, ctx)).lease
            }
        leases.forEach { gateway.release(it) }
    }

    private fun newMediaProvider(
        gateway: DefaultNetworkGateway,
        scope: CoroutineScope,
    ): CoilHttpClientProvider {
        val engine =
            MockEngine { request ->
                val id =
                    request.url.encodedPath
                        .substringAfterLast('/')
                        .toIntOrNull() ?: 0
                delay(AVATAR_MIN_LATENCY_MS + (id * AVATAR_LATENCY_STRIDE) % AVATAR_LATENCY_SPREAD_MS)
                respond("img:${request.url.encodedPath}", HttpStatusCode.OK)
            }
        return CoilHttpClientProvider.createForTesting(HttpClient(engine), gateway, scope)
    }

    private fun newGateway(
        reporter: RecordingDiagnosticReporter,
        scope: CoroutineScope,
    ): DefaultNetworkGateway {
        val clock = RealClock()
        val credentials = CredentialGenerationTracker(FakeTokenStore(), FakeHostTokenRepository())
        return DefaultNetworkGateway(
            cooldownSource = DefaultEgressCooldownSource(FakeRateLimitRepository(), credentials, clock),
            monotonicClock = clock,
            reporter = reporter,
            initialConfig = NetworkGatewayConfig(),
            scope = scope,
        )
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
        const val CLOCK_BASE_MS = 1_000L
        const val AVATAR_HOST = "avatars.githubusercontent.com"
        const val AVATAR_WAVES = 4
        const val AVATARS_PER_WAVE = 20
        const val SCROLL_AWAY_WAVE = 1
        const val SCROLLED_AWAY_COUNT = 15
        const val DETAILS_OPEN_WAVE = 2
        const val DETAILS_FIRST_TIER = 2
        const val SCROLL_WAVE_INTERVAL_MS = 300L
        const val FEED_START_DELAY_MS = 50L
        const val UPDATE_SCAN_APPS = 30
        const val BACKEND_LATENCY_MS = 220L
        const val UPDATE_LATENCY_MS = 180L
        const val AVATAR_MIN_LATENCY_MS = 40L
        const val AVATAR_LATENCY_STRIDE = 37L
        const val AVATAR_LATENCY_SPREAD_MS = 310L
        const val FEED_BUDGET_MS = 2_000L
        const val DETAILS_FIRST_TIER_BUDGET_MS = 2_500L
        const val AVATAR_BUDGET_MS = 8_000L
        const val SCENARIO_TIMEOUT_MS = 20_000L
        val HARD_REFUSAL_CODES =
            setOf("failFast", "switchHop", "deferUntil", "resourceStuck", "channelSuspended", "prefetchBlockedInDegradedChannel")
    }
}
