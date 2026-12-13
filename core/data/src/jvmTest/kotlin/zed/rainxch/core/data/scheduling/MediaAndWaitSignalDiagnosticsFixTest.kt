package zed.rainxch.core.data.scheduling

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import zed.rainxch.core.data.network.CoilHttpClientProvider
import zed.rainxch.core.domain.diagnostics.DiagnosticSeverity
import zed.rainxch.core.domain.scheduling.NetworkAdmissionOutcome
import zed.rainxch.core.domain.scheduling.SchedulingFallbackEvent
import zed.rainxch.core.domain.scheduling.TaskDemand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MediaAndWaitSignalDiagnosticsFixTest {
    @Test
    fun media_probe_skips_api_request_window_and_allows_8_concurrent_static_cdn_slots() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 1_000L)
            val reporter = RecordingDiagnosticReporter()
            val gateway = newGateway(clock = clock, reporter = reporter)
            val avatarEgress =
                NetworkEgress(
                    host = "avatars.githubusercontent.com",
                    credentialGroup = "media:avatars.githubusercontent.com",
                    trafficClass = NetworkTrafficClass.MediaProbe,
                    source = NetworkSource.Browse,
                    sourceKey = "media:avatars.githubusercontent.com",
                )
            val ctx = NetworkAttemptContext(operationId = "coil:avatar", owner = "CoilMedia", demand = TaskDemand.ForegroundNeeded)

            // Warm channel from Cautious(1) to Normal.
            repeat(ChannelGate.CLEAN_SUCCESSES_FOR_NORMAL) {
                val grant = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(avatarEgress, ctx))
                gateway.release(grant.lease)
                gateway.reportSignal(avatarEgress, AdapterSignal.Ok, ctx)
            }

            // Static media CDN lanes widen to the MediaProbe floor plus the whole shared elastic region.
            val mediaLane =
                GatewayPoolLedger.DEFAULT_MEDIA_MIN + NetworkGatewayConfig.DEFAULT_GLOBAL_MAX -
                    (
                        GatewayPoolLedger.DEFAULT_UI_MIN + GatewayPoolLedger.DEFAULT_MEDIA_MIN + GatewayPoolLedger.DEFAULT_BULK_MIN +
                            GatewayPoolLedger.DEFAULT_BATCH_MIN
                    )
            val leases =
                (1..mediaLane).map {
                    assertIs<NetworkGateway.Admission.Grant>(gateway.admit(avatarEgress, ctx)).lease
                }
            assertIs<NetworkGateway.Admission.WaitSignal>(gateway.admit(avatarEgress, ctx))
            leases.forEach { gateway.release(it) }

            // Exceeding 60 API requests/min on MediaProbe must never trigger DeferUntil(requestWindow).
            repeat(75) {
                val grant = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(avatarEgress, ctx))
                gateway.release(grant.lease)
            }

            // WaitSignal must never spam WARN admission diagnostics.
            val waitSignalEvents =
                reporter.events
                    .filterIsInstance<NetworkAdmissionOutcome>()
                    .filter { it.reasonCode == "waitSignal" }
            assertEquals(0, waitSignalEvents.size)
        }

    @Test
    fun coil_media_queue_waits_by_deadline_and_never_fails_under_thundering_herd_wakeups() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 1_000L)
            val gateway =
                newGateway(
                    clock = clock,
                    config =
                        NetworkGatewayConfig(
                            globalMaxConcurrent = 6,
                            hostMaxConcurrent = 2,
                            sourceMaxConcurrent = 2,
                            credentialGroupMaxConcurrent = 2,
                            poolBudgets =
                                mapOf(
                                    DataPoolKind.InteractiveUi to PoolBudget(minGuaranteed = 2, maxTotal = 6),
                                    DataPoolKind.MediaProbe to PoolBudget(minGuaranteed = 2, maxTotal = 2),
                                    DataPoolKind.BulkTransfer to PoolBudget(minGuaranteed = 1, maxTotal = 2),
                                    DataPoolKind.BatchScan to PoolBudget(minGuaranteed = 1, maxTotal = 2),
                                ),
                        ),
                )
            val mockClient =
                HttpClient(
                    MockEngine { request ->
                        delay(15L)
                        respond("img:${request.url.encodedPath}", HttpStatusCode.OK)
                    },
                )
            val releaseScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val provider = CoilHttpClientProvider.createForTesting(mockClient, gateway, releaseScope)
            try {
                // 18 concurrent images competing for 2 slots generate far more than 6 herd wakeups.
                val responses =
                    (1..18)
                        .map { idx ->
                            async {
                                provider.client.get("https://avatars.githubusercontent.com/u/$idx").bodyAsText()
                            }
                        }.awaitAll()
                assertEquals(18, responses.size)
                assertTrue(responses.all { it.startsWith("img:/u/") })
            } finally {
                provider.close()
                releaseScope.cancel()
            }
        }

    @Test
    fun cancelled_lease_holder_recovers_slot_silently_without_error_leak_diagnostic() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val reporter = RecordingDiagnosticReporter()
                val gateway =
                    newGateway(
                        clock = FakeMonotonicClock(initialMonotonicMs = 1_000L),
                        config = NetworkGatewayConfig(globalMaxConcurrent = 1, hostMaxConcurrent = 1),
                        reporter = reporter,
                        scope = scope,
                    )
                val egress =
                    NetworkEgress(
                        host = "avatars.githubusercontent.com",
                        credentialGroup = "media:avatars.githubusercontent.com",
                        trafficClass = NetworkTrafficClass.MediaProbe,
                        source = NetworkSource.Browse,
                        sourceKey = "media:avatars.githubusercontent.com",
                    )
                val ctx = NetworkAttemptContext(operationId = "coil:cancel", owner = "CoilMedia", demand = TaskDemand.ForegroundNeeded)
                val acquired = CompletableDeferred<Unit>()
                val cancelledHolder =
                    scope.launch {
                        assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress, ctx))
                        acquired.complete(Unit)
                        delay(60_000L)
                    }
                withTimeout(2_000L) { acquired.await() }
                cancelledHolder.cancel()
                cancelledHolder.join()

                val next = withTimeout(2_000L) { assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress, ctx)) }
                gateway.release(next.lease)

                val leakErrors =
                    reporter.events
                        .filterIsInstance<SchedulingFallbackEvent>()
                        .filter { it.fallbackKind == "LeaseLeakRecovered" && it.severity == DiagnosticSeverity.ERROR }
                assertEquals(0, leakErrors.size)
            } finally {
                scope.cancel()
            }
        }

    private fun newGateway(
        clock: FakeMonotonicClock,
        config: NetworkGatewayConfig = NetworkGatewayConfig(),
        reporter: RecordingDiagnosticReporter = RecordingDiagnosticReporter(),
        scope: CoroutineScope? = null,
    ): DefaultNetworkGateway {
        val credentials = CredentialGenerationTracker(FakeTokenStore(), FakeHostTokenRepository())
        return DefaultNetworkGateway(
            cooldownSource = DefaultEgressCooldownSource(FakeRateLimitRepository(), credentials, clock),
            monotonicClock = clock,
            reporter = reporter,
            initialConfig = config,
            scope = scope,
        )
    }
}
