package zed.rainxch.core.data.scheduling

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import eu.anifantakis.lib.ksafe.KSafe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import zed.rainxch.core.data.di.coreModule
import zed.rainxch.core.data.di.networkModule
import zed.rainxch.core.data.repository.HostTokenRepositoryImpl
import zed.rainxch.core.data.repository.ProxyRepositoryImpl
import zed.rainxch.core.domain.diagnostics.DiagnosticReporter
import zed.rainxch.core.domain.diagnostics.NoOpDiagnosticReporter
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.settings.ProxyConfig
import zed.rainxch.core.domain.model.settings.ProxyScope
import zed.rainxch.core.domain.repository.HostTokenRepository
import zed.rainxch.core.domain.repository.ProxyRepository
import zed.rainxch.core.domain.repository.TweaksRepository
import zed.rainxch.core.domain.scheduling.FailureCode
import zed.rainxch.core.domain.scheduling.TaskDemand
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ControlAndSoftResetTest {
    @Test
    fun test_g_host_token_delete_immediately_cancels_in_flight_validation_for_that_host_only() =
        runBlocking {
            val tempDir = Files.createTempDirectory("host-token-cancel-test")
            val ksafe = KSafe(fileName = "tokens_test", baseDir = tempDir.toFile())
            val signals = ValidationSignals()
            val client = HttpClient(buildValidationMockEngine(signals))
            try {
                val clock = FakeMonotonicClock(initialMonotonicMs = 1_000L)
                val gateway = newGateway(clock)
                val repo = HostTokenRepositoryImpl(ksafe = ksafe, httpClientProvider = { client }, gateway = gateway)

                val codebergJob = async { repo.validate("codeberg.org", "tok-cb") }
                val giteaJob = async { repo.validate("gitea.test", "tok-gt") }
                withTimeout(3_000L) {
                    signals.codebergEntered.await()
                    signals.giteaEntered.await()
                }

                repo.delete("codeberg.org")
                assertTrue(withTimeout(3_000L) { signals.codebergCancelled.await() })
                var cancelledExceptionThrown = false
                try {
                    codebergJob.await()
                } catch (_: CancellationException) {
                    cancelledExceptionThrown = true
                }
                assertTrue(cancelledExceptionThrown)

                signals.releaseGitea.complete(Unit)
                val giteaResult = withTimeout(3_000L) { giteaJob.await() }
                assertTrue(giteaResult.isSuccess)
                assertEquals("gt", giteaResult.getOrNull()?.login)
            } finally {
                client.close()
                tempDir.toFile().deleteRecursively()
            }
        }

    private class ValidationSignals {
        val codebergEntered = CompletableDeferred<Unit>()
        val giteaEntered = CompletableDeferred<Unit>()
        val releaseGitea = CompletableDeferred<Unit>()
        val codebergCancelled = CompletableDeferred<Boolean>()
    }

    private fun buildValidationMockEngine(signals: ValidationSignals): MockEngine =
        MockEngine { request ->
            when (request.url.host) {
                "codeberg.org" -> {
                    signals.codebergEntered.complete(Unit)
                    try {
                        delay(60_000L)
                    } catch (e: CancellationException) {
                        signals.codebergCancelled.complete(true)
                        throw e
                    }
                    respond("""{"login":"cb"}""", HttpStatusCode.OK)
                }

                "gitea.test" -> {
                    signals.giteaEntered.complete(Unit)
                    signals.releaseGitea.await()
                    respond("""{"login":"gt"}""", HttpStatusCode.OK)
                }

                else -> {
                    respond("{}", HttpStatusCode.OK)
                }
            }
        }

    @Test
    fun test_g_proxy_repository_changes_advance_gateway_network_generation() =
        runBlocking {
            val tempDir = Files.createTempDirectory("proxy-repo-gen-test")
            val ksafe = KSafe(fileName = "proxy_test", baseDir = tempDir.toFile())
            val dataStore = InMemoryPreferencesDataStore()
            val clock = FakeMonotonicClock(initialMonotonicMs = 1_000L)
            val gateway = newGateway(clock)
            try {
                val repo =
                    ProxyRepositoryImpl(
                        ksafe = ksafe,
                        legacyDataStore = dataStore,
                        logger = NoOpLogger,
                        gateway = gateway,
                    )
                val gen0 = gateway.networkGeneration

                repo.setProxyConfig(ProxyScope.DISCOVERY, ProxyConfig.Http("127.0.0.1", 8080))
                val gen1 = gateway.networkGeneration
                assertTrue(gen1 > gen0, "setProxyConfig must advance networkGeneration")

                repo.setMasterProxyConfig(ProxyConfig.Socks("127.0.0.1", 1080))
                val gen2 = gateway.networkGeneration
                assertTrue(gen2 > gen1, "setMasterProxyConfig must advance networkGeneration")

                repo.setUseMaster(ProxyScope.DOWNLOAD, true)
                val gen3 = gateway.networkGeneration
                assertTrue(gen3 > gen2, "setUseMaster must advance networkGeneration")
                assertEquals(gen3, gateway.statusFlow.value.networkGeneration)
            } finally {
                tempDir.toFile().deleteRecursively()
            }
        }

    @Test
    fun test_g_gateway_ui_status_reflects_freeze_anon_restrict_trip_and_soft_reset() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 5_000L)
            val gateway = newGateway(clock)

            assertFalse(gateway.statusFlow.value.isAuthFrozen)
            assertFalse(gateway.statusFlow.value.isAnonymousDirectRestricted)
            assertEquals(0, gateway.statusFlow.value.trippedChannelCount)
            assertFalse(gateway.statusFlow.value.hasResettableSoftState)

            // 1. AuthFreeze activates isAuthFrozen while ControlPool AuthControl remains admitted.
            val freezeLease = gateway.acquireAuthFreeze()
            assertTrue(gateway.statusFlow.value.isAuthFrozen)
            val authCtrlAdmission =
                gateway.admit(
                    NetworkEgress(
                        host = "github.com",
                        credentialGroup = "auth:github.com",
                        trafficClass = NetworkTrafficClass.AuthControl,
                        source = NetworkSource.Auth,
                        sourceKey = "github.com",
                    ),
                    NetworkAttemptContext(operationId = "auth-ctrl-1", owner = "test", demand = TaskDemand.ForegroundNeeded),
                )
            gateway.release(assertIs<NetworkGateway.Admission.Grant>(authCtrlAdmission).lease)
            freezeLease.release()
            assertFalse(gateway.statusFlow.value.isAuthFrozen)

            // 2. Anonymous GitHub browse request flips isAnonymousDirectRestricted.
            val anonEgress =
                NetworkEgress(
                    host = "api.github.com",
                    credentialGroup = "github:anon",
                    trafficClass = NetworkTrafficClass.InteractiveUi,
                    source = NetworkSource.Browse,
                    sourceKey = "api.github.com",
                )
            val anonAdmission =
                gateway.admit(
                    anonEgress,
                    NetworkAttemptContext(operationId = "anon-1", owner = "test", demand = TaskDemand.ForegroundNeeded),
                )
            val failFast = assertIs<NetworkGateway.Admission.FailFast>(anonAdmission)
            assertEquals(FailureCode.AuthRequired, failFast.code)
            assertTrue(gateway.statusFlow.value.isAnonymousDirectRestricted)

            // 3. Repeated hard failures trip channel and mark hasResettableSoftState.
            val flakyEgress =
                NetworkEgress(
                    host = "flaky.example",
                    credentialGroup = "cg:flaky",
                    trafficClass = NetworkTrafficClass.BatchScan,
                    source = NetworkSource.UpdateCheck,
                    sourceKey = "flaky.example",
                )
            repeat(ChannelGate.HARD_FAIL_TRIP_THRESHOLD) {
                gateway.reportSignal(flakyEgress, AdapterSignal.HardFail("boom", isConnectivityError = false))
            }
            assertEquals(1, gateway.statusFlow.value.trippedChannelCount)
            assertTrue(gateway.statusFlow.value.hasResettableSoftState)

            // 4. resetSoftState clears tripped channels and anon restriction back to healthy status.
            gateway.resetSoftState()
            val afterReset = gateway.statusFlow.value
            assertEquals(0, afterReset.trippedChannelCount)
            assertFalse(afterReset.isAnonymousDirectRestricted)
            assertFalse(afterReset.hasResettableSoftState)
        }

    @Test
    fun koin_scheduling_graph_resolves_gateway_proxy_and_host_tokens_without_cycle() {
        val tempDir = Files.createTempDirectory("koin-cycle-check")
        val prefs = KSafe(fileName = "prefs_test", baseDir = tempDir.toFile())
        val tokens = KSafe(fileName = "tokens_test", baseDir = tempDir.toFile())
        val app =
            koinApplication {
                modules(
                    module {
                        single(named("prefs")) { prefs }
                        single(named("tokens")) { tokens }
                        single<DataStore<Preferences>> { InMemoryPreferencesDataStore() }
                        single<MonotonicClock> { FakeMonotonicClock() }
                        single<DiagnosticReporter> { NoOpDiagnosticReporter }
                    },
                    coreModule,
                    networkModule,
                )
            }
        try {
            val koin = app.koin
            val proxyRepo = koin.get<ProxyRepository>()
            val gateway = koin.get<NetworkGateway>()
            val hostTokens = koin.get<HostTokenRepository>()
            assertTrue(proxyRepo is ProxyRepositoryImpl)
            assertTrue(gateway is DefaultNetworkGateway)
            assertTrue(hostTokens is HostTokenRepositoryImpl)
        } finally {
            app.close()
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun tweaks_max_concurrent_requests_persists_clamped_range_and_hot_updates_gateway_and_pool_ledger() =
        runBlocking {
            val tempDir = Files.createTempDirectory("tweaks-max-channels-test")
            val prefs = KSafe(fileName = "prefs_test", baseDir = tempDir.toFile())
            val tokens = KSafe(fileName = "tokens_test", baseDir = tempDir.toFile())
            val app =
                koinApplication {
                    modules(
                        module {
                            single(named("prefs")) { prefs }
                            single(named("tokens")) { tokens }
                            single<DataStore<Preferences>> { InMemoryPreferencesDataStore() }
                            single<MonotonicClock> { FakeMonotonicClock() }
                            single<DiagnosticReporter> { NoOpDiagnosticReporter }
                        },
                        coreModule,
                        networkModule,
                    )
                }
            try {
                val tweaks = app.koin.get<TweaksRepository>()
                val gateway = app.koin.get<NetworkGateway>()
                assertEquals(12, tweaks.getMaxConcurrentRequests().first())

                tweaks.setMaxConcurrentRequests(0)
                assertEquals(1, tweaks.getMaxConcurrentRequests().first())
                awaitGatewayMaxConcurrent(gateway, 1)

                tweaks.setMaxConcurrentRequests(99)
                assertEquals(32, tweaks.getMaxConcurrentRequests().first())
                awaitGatewayMaxConcurrent(gateway, 32)
                assertEquals(32, gateway.config.trafficClassMaxConcurrent)

                tweaks.setMaxConcurrentRequests(2)
                awaitGatewayMaxConcurrent(gateway, 2)
                verifyPoolLedgerExpandsOnHotUpdate(tweaks, gateway)
            } finally {
                app.close()
                tempDir.toFile().deleteRecursively()
            }
        }

    private suspend fun awaitGatewayMaxConcurrent(
        gateway: NetworkGateway,
        expected: Int,
    ) {
        withTimeout(3_000L) {
            while (gateway.maxGlobalConcurrent != expected) {
                delay(10L)
            }
        }
        assertEquals(expected, gateway.maxGlobalConcurrent)
    }

    private suspend fun verifyPoolLedgerExpandsOnHotUpdate(
        tweaks: TweaksRepository,
        gateway: NetworkGateway,
    ) {
        val leases =
            (1..2).map { index ->
                val egress =
                    NetworkEgress(
                        host = "cap-host-$index.example",
                        credentialGroup = "cg:$index",
                        trafficClass = NetworkTrafficClass.InteractiveUi,
                        source = NetworkSource.Details,
                        sourceKey = "cap-host-$index.example",
                    )
                val ctx = NetworkAttemptContext(operationId = "cap-$index", owner = "test", demand = TaskDemand.ForegroundNeeded)
                assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress, ctx)).lease
            }
        try {
            val thirdEgress =
                NetworkEgress(
                    host = "cap-host-3.example",
                    credentialGroup = "cg:3",
                    trafficClass = NetworkTrafficClass.InteractiveUi,
                    source = NetworkSource.Details,
                    sourceKey = "cap-host-3.example",
                )
            val thirdCtx = NetworkAttemptContext(operationId = "cap-3", owner = "test", demand = TaskDemand.ForegroundNeeded)
            assertIs<NetworkGateway.Admission.WaitSignal>(
                gateway.admit(thirdEgress, thirdCtx),
                "Third concurrent channel must wait when globalMaxConcurrent=2",
            )

            tweaks.setMaxConcurrentRequests(4)
            awaitGatewayMaxConcurrent(gateway, 4)
            val thirdGrant = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(thirdEgress, thirdCtx))
            gateway.release(thirdGrant.lease)
        } finally {
            leases.forEach { gateway.release(it) }
        }
    }

    private fun newGateway(clock: FakeMonotonicClock): DefaultNetworkGateway {
        val credentials = CredentialGenerationTracker(FakeTokenStore(), FakeHostTokenRepository())
        return DefaultNetworkGateway(
            cooldownSource = DefaultEgressCooldownSource(FakeRateLimitRepository(), credentials, clock),
            monotonicClock = clock,
        )
    }

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }

    private object NoOpLogger : KomiStoreLogger {
        override fun debug(message: String) = Unit

        override fun info(message: String) = Unit

        override fun warn(
            message: String,
            throwable: Throwable?,
        ) = Unit

        override fun error(
            message: String,
            throwable: Throwable?,
        ) = Unit
    }
}
