package zed.rainxch.core.data.scheduling

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import zed.rainxch.core.data.network.BackendRateLimitTracker
import zed.rainxch.core.domain.diagnostics.DiagnosticSeverity
import zed.rainxch.core.domain.model.error.RateLimitInfo
import zed.rainxch.core.domain.model.update.UpdateAvailability
import zed.rainxch.core.domain.model.update.UpdateCheckResult
import zed.rainxch.core.domain.model.update.UpdateReason
import zed.rainxch.core.domain.scheduling.FailureCode
import zed.rainxch.core.domain.scheduling.NetworkAdmissionOutcome
import zed.rainxch.core.domain.scheduling.PackageCheckResult
import zed.rainxch.core.domain.scheduling.SchedulingFallbackEvent
import zed.rainxch.core.domain.scheduling.TaskDemand
import zed.rainxch.core.domain.scheduling.TaskFailure
import zed.rainxch.core.domain.scheduling.TaskOutcome
import zed.rainxch.core.domain.scheduling.UpdateSummary
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NetworkGatewayTest {
    @AfterTest
    fun tearDown() {
        BackendRateLimitTracker.resetForTest()
    }

    @Test
    fun cross_host_admissions_still_share_the_global_cap() =
        runBlocking {
            val gateway = gateway(NetworkGatewayConfig(globalMaxConcurrent = 2, hostMaxConcurrent = 3))
            val fgContext = CONTEXT.copy(demand = TaskDemand.ForegroundNeeded)

            assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "a.example"), fgContext))
            assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "b.example"), fgContext))

            val wait = assertIs<NetworkGateway.Admission.WaitSignal>(gateway.admit(egress(host = "c.example"), fgContext))
            assertEquals("global", wait.bucketId)
        }

    @Test
    fun host_and_credential_group_caps_are_checked_independently() =
        runBlocking {
            val gateway = gateway(NetworkGatewayConfig(hostMaxConcurrent = 1, credentialGroupMaxConcurrent = 1))

            assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "a", group = "g1"), CONTEXT))

            val groupWait = assertIs<NetworkGateway.Admission.WaitSignal>(gateway.admit(egress(host = "b", group = "g1"), CONTEXT))
            assertEquals("group:g1", groupWait.bucketId)

            val hostWait = assertIs<NetworkGateway.Admission.WaitSignal>(gateway.admit(egress(host = "a", group = "g2"), CONTEXT))
            assertEquals("host:a", hostWait.bucketId)
        }

    @Test
    fun a_request_window_refusal_rolls_back_all_buckets_and_returns_exact_defer_until() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 1_000L)
            val reporter = RecordingDiagnosticReporter()
            val gateway =
                gateway(
                    config =
                        NetworkGatewayConfig(
                            globalMaxConcurrent = 1,
                            requestsPerWindow = 1,
                            requestWindowMs = 60_000L,
                        ),
                    clock = clock,
                    reporter = reporter,
                )
            val first = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "a", group = "g1"), CONTEXT))
            gateway.release(first.lease)

            clock.advanceMs(5_000L)
            val defer = assertIs<NetworkGateway.Admission.DeferUntil>(gateway.admit(egress(host = "a", group = "g1"), CONTEXT))
            assertEquals(61_000L, defer.monotonicAtMs)

            // Confirm rolledBack = true and global cap = 1 is still completely free for another group.
            val refusalEvent = reporter.events.filterIsInstance<NetworkAdmissionOutcome>().last()
            assertTrue(refusalEvent.rolledBack)
            assertEquals("deferUntil", refusalEvent.decision)
            assertEquals(61_000L, refusalEvent.deferUntilMonotonicMs)

            val other = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "b", group = "g2"), CONTEXT))
            gateway.release(other.lease)
        }

    @Test
    fun control_pool_is_isolated_from_full_data_pool_and_business_zombies() =
        runBlocking {
            val gateway =
                gateway(
                    NetworkGatewayConfig(
                        controlPoolMaxConcurrent = 2,
                        globalMaxConcurrent = 1,
                        hostMaxConcurrent = 1,
                    ),
                )
            // Saturate DataPool completely with a real zombie.
            gateway.reportSignal(egress(host = "api.github.com"), AdapterSignal.ZombieChanged(delta = 1))

            val dataRefused = assertIs<NetworkGateway.Admission.FailFast>(gateway.admit(egress(host = "other.example"), CONTEXT))
            assertEquals(FailureCode.ResourceStuck, dataRefused.code)

            // ControlPool (AuthControl) still grants up to 2 slots without being blocked by DataPool zombies!
            val authEgress =
                NetworkEgress(
                    host = "api.github.com",
                    credentialGroup = "github-core:anon",
                    trafficClass = NetworkTrafficClass.AuthControl,
                    source = NetworkSource.Auth,
                )
            val c1 = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(authEgress, CONTEXT))
            val c2 = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(authEgress, CONTEXT))
            val c3 = assertIs<NetworkGateway.Admission.WaitSignal>(gateway.admit(authEgress, CONTEXT))
            assertEquals("pool:control", c3.bucketId)

            gateway.release(c1.lease)
            gateway.release(c2.lease)
        }

    @Test
    fun auth_freeze_lease_freezes_github_metadata_only_never_auth_or_bulk_and_auto_releases_on_timeout() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 10_000L)
            val reporter = RecordingDiagnosticReporter()
            val gateway =
                gateway(
                    config = NetworkGatewayConfig(globalMaxConcurrent = 4, hostMaxConcurrent = 4),
                    clock = clock,
                    reporter = reporter,
                )
            val freeze = gateway.acquireAuthFreeze(AuthFreezeLease.Scope.GitHubApi, timeoutMs = 5_000L)
            assertTrue(freeze.isActive)

            val ghMetadata = egress(host = "api.github.com", group = "github-core:auth#1", source = NetworkSource.UpdateCheck)
            val frozen = assertIs<NetworkGateway.Admission.WaitSignal>(gateway.admit(ghMetadata, CONTEXT))
            assertEquals(DefaultNetworkGateway.AUTH_FREEZE_BUCKET_ID, frozen.bucketId)

            // BulkTransfer and AuthControl are NEVER frozen.
            val bulk =
                NetworkEgress(
                    host = "api.github.com",
                    credentialGroup = "github-core:auth#1",
                    trafficClass = NetworkTrafficClass.BulkTransfer,
                    source = NetworkSource.UpdateCheck,
                )
            val auth =
                NetworkEgress(
                    host = "api.github.com",
                    credentialGroup = "github-core:anon",
                    trafficClass = NetworkTrafficClass.AuthControl,
                    source = NetworkSource.Auth,
                )
            val bulkGrant = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(bulk, CONTEXT))
            val authGrant = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(auth, CONTEXT))
            gateway.release(bulkGrant.lease)
            gateway.release(authGrant.lease)

            // Advance monotonic clock past timeout -> fence auto-releases with WARN AuthFreezeTimeoutReleased.
            clock.advanceMs(5_001L)
            val afterTimeout = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(ghMetadata, CONTEXT))
            gateway.release(afterTimeout.lease)
            assertFalse(freeze.isActive)
            assertTrue(
                reporter.events
                    .filterIsInstance<SchedulingFallbackEvent>()
                    .any { it.fallbackKind == "AuthFreezeTimeoutReleased" && it.severity == DiagnosticSeverity.WARN },
            )
        }

    @Test
    fun anonymous_direct_github_api_allows_only_update_check_and_rejects_other_sources_with_auth_required() =
        runBlocking {
            val gateway = gateway(NetworkGatewayConfig())
            val updateCheck = egress(host = "api.github.com", group = "github-core:anon", source = NetworkSource.UpdateCheck)
            val grant = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(updateCheck, CONTEXT))
            gateway.release(grant.lease)

            for (source in listOf(NetworkSource.Browse, NetworkSource.Search, NetworkSource.Details, NetworkSource.Prefetch)) {
                val blocked = egress(host = "api.github.com", group = "github-core:anon", source = source)
                val refusal = assertIs<NetworkGateway.Admission.FailFast>(gateway.admit(blocked, CONTEXT))
                assertEquals(FailureCode.AuthRequired, refusal.code, "source=$source must fail fast with AuthRequired")
            }
        }

    @Test
    fun lease_bound_to_coroutine_job_recovers_on_leak_and_reports_error() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val reporter = RecordingDiagnosticReporter()
                val gateway =
                    gateway(
                        config = NetworkGatewayConfig(globalMaxConcurrent = 1, hostMaxConcurrent = 1),
                        reporter = reporter,
                        scope = scope,
                    )

                // Coroutine acquires a lease and finishes WITHOUT calling release(lease).
                val leaker =
                    scope.launch {
                        assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "a"), CONTEXT))
                    }
                leaker.join()

                // Slot must already be recovered and ERROR LeaseLeakRecovered emitted.
                val next = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "a"), CONTEXT))
                gateway.release(next.lease)

                val leakEvent =
                    reporter.events
                        .filterIsInstance<SchedulingFallbackEvent>()
                        .single { it.fallbackKind == "LeaseLeakRecovered" }
                assertEquals(DiagnosticSeverity.ERROR, leakEvent.severity)
                assertEquals(CONTEXT.operationId, leakEvent.operationId)
                assertEquals(CONTEXT.parentOperationId, leakEvent.parentOperationId)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun releasing_a_lease_twice_is_idempotent(): Unit =
        runBlocking {
            val gateway = gateway(NetworkGatewayConfig(globalMaxConcurrent = 3, hostMaxConcurrent = 3))
            val fgContext = CONTEXT.copy(demand = TaskDemand.ForegroundNeeded)
            // Promote host "a" from cold-start Cautious(1) to Normal(3) via 2 clean Ok signals.
            gateway.reportSignal(egress(host = "a"), AdapterSignal.Ok)
            gateway.reportSignal(egress(host = "a"), AdapterSignal.Ok)

            val first = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "a"), fgContext))
            assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "a"), fgContext))

            gateway.release(first.lease)
            gateway.release(first.lease)

            assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "a"), fgContext))
            assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "a"), fgContext))
            assertIs<NetworkGateway.Admission.WaitSignal>(gateway.admit(egress(host = "a"), fgContext))
        }

    @Test
    fun invalid_config_is_rejected_as_a_whole_retains_previous_and_reports_warn() =
        runBlocking {
            val reporter = RecordingDiagnosticReporter()
            val gateway = gateway(NetworkGatewayConfig(globalMaxConcurrent = 1), reporter = reporter)

            assertFalse(gateway.updateConfig(NetworkGatewayConfig(globalMaxConcurrent = 0, version = 2)))
            assertFalse(gateway.updateConfig(NetworkGatewayConfig(controlPoolMaxConcurrent = 999, version = 3)))
            assertEquals(1, gateway.config.globalMaxConcurrent)
            assertEquals(1, gateway.config.version)
            assertTrue(
                reporter.events
                    .filterIsInstance<SchedulingFallbackEvent>()
                    .count { it.fallbackKind == "ConfigRejected" && it.severity == DiagnosticSeverity.WARN } == 2,
            )
        }

    @Test
    fun missing_context_is_refused_with_fail_fast_and_reported_as_error() =
        runBlocking {
            val reporter = RecordingDiagnosticReporter()
            val gateway = gateway(NetworkGatewayConfig(), reporter = reporter)

            val refused =
                assertIs<NetworkGateway.Admission.FailFast>(
                    gateway.admit(egress(), NetworkAttemptContext(operationId = "", owner = "")),
                )
            assertEquals("missingContext", refused.reason)
            val event = assertIs<NetworkAdmissionOutcome>(reporter.events.single())
            assertEquals(DiagnosticSeverity.ERROR, event.severity)
        }

    @Test
    fun short_remaining_cooldown_on_last_hop_returns_defer_until_and_long_returns_fail_fast() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 10_000L, initialWallMs = 1_760_000_000_000L)
            val rateLimit =
                FakeRateLimitRepository(
                    RateLimitInfo(
                        limit = 60,
                        remaining = 0,
                        resetTimestamp = 0L,
                        resource = "core",
                        retryAfterSeconds = 60L,
                    ),
                )
            val gateway = gateway(NetworkGatewayConfig(), rateLimit = rateLimit, clock = clock)
            val ghEgress = egress(host = "api.github.com", group = "github-core:anon")

            // 60s remaining > 10s threshold -> FailFast(CooldownActive) on last hop.
            val longCooldown = assertIs<NetworkGateway.Admission.FailFast>(gateway.admit(ghEgress, CONTEXT))
            assertEquals(FailureCode.CooldownActive, longCooldown.code)

            // Advance 55s -> only 5s left (<= 10s threshold) -> DeferUntil!
            clock.advanceMs(55_000L)
            val shortCooldown = assertIs<NetworkGateway.Admission.DeferUntil>(gateway.admit(ghEgress, CONTEXT))
            assertEquals(70_000L, shortCooldown.monotonicAtMs)

            // Advance another 5s -> cooldown expired -> Grant!
            clock.advanceMs(5_000L)
            val grant = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(ghEgress, CONTEXT))
            gateway.release(grant.lease)
        }

    @Test
    fun update_check_worker_retry_policy_retries_only_on_zero_success_all_network_unreachable() {
        val okResult =
            PackageCheckResult(
                "pkg.ok",
                TaskOutcome.Completed(UpdateCheckResult(UpdateAvailability.UpToDate, UpdateReason.UP_TO_DATE)),
            )
        val unreachable =
            PackageCheckResult("pkg.net", TaskOutcome.Failed(TaskFailure(FailureCode.NetworkUnreachable)))
        val notFound =
            PackageCheckResult("pkg.404", TaskOutcome.Failed(TaskFailure(FailureCode.TargetNotFound)))

        assertTrue(shouldRetryUpdateCheck(TaskOutcome.Failed(TaskFailure(FailureCode.NetworkUnreachable))))
        assertTrue(shouldRetryUpdateCheck(TaskOutcome.Completed(UpdateSummary(listOf(unreachable)))))
        assertFalse(shouldRetryUpdateCheck(TaskOutcome.Completed(UpdateSummary(listOf(okResult, unreachable)))))
        assertFalse(shouldRetryUpdateCheck(TaskOutcome.Completed(UpdateSummary(listOf(notFound)))))
        assertFalse(shouldRetryUpdateCheck(TaskOutcome.Completed(UpdateSummary(emptyList()))))
        assertFalse(shouldRetryUpdateCheck(TaskOutcome.Failed(TaskFailure(FailureCode.CooldownActive))))
        assertFalse(shouldRetryUpdateCheck(TaskOutcome.Cancelled))
    }

    @Test
    fun data_pool_global_bucket_reserves_one_slot_for_foreground_when_cap_at_least_two_and_avoids_deadlock_at_one() =
        runBlocking {
            val gateway = gateway(NetworkGatewayConfig(globalMaxConcurrent = 2, hostMaxConcurrent = 3))
            val normalCtx = CONTEXT.copy(demand = TaskDemand.NormalProgress)
            val fgCtx = CONTEXT.copy(demand = TaskDemand.ForegroundNeeded)

            // First non-foreground request uses slot 1 of effective cap (2 - 1 = 1).
            val g1 = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "a.example"), normalCtx))
            // Second non-foreground request is held back so slot 2 stays reserved for ForegroundNeeded.
            val bgWait = assertIs<NetworkGateway.Admission.WaitSignal>(gateway.admit(egress(host = "b.example"), normalCtx))
            assertEquals("global", bgWait.bucketId)
            // ForegroundNeeded immediately claims the reserved 2nd slot.
            val fgGrant = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress(host = "c.example"), fgCtx))
            gateway.release(fgGrant.lease)
            gateway.release(g1.lease)

            // globalMaxConcurrent == 1 must still admit non-foreground to avoid deadlock.
            val singleSlotGateway = gateway(NetworkGatewayConfig(globalMaxConcurrent = 1, hostMaxConcurrent = 1))
            val onlySlot = assertIs<NetworkGateway.Admission.Grant>(singleSlotGateway.admit(egress(host = "a.example"), normalCtx))
            singleSlotGateway.release(onlySlot.lease)
        }

    @Test
    fun user_initiated_penetrates_non_account_soft_cooldown_once_but_never_account_scoped_429() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 1_000L)
            val gateway = gateway(NetworkGatewayConfig(), clock = clock)

            val nonAccount = egress(host = "api.backend", group = "backend")
            gateway.reportSignal(nonAccount, AdapterSignal.RateLimited(retryAfterSeconds = 120L))

            val autoBlocked = assertIs<NetworkGateway.Admission.FailFast>(gateway.admit(nonAccount, CONTEXT))
            assertEquals(FailureCode.CooldownActive, autoBlocked.code)

            val manualBypass =
                assertIs<NetworkGateway.Admission.Grant>(
                    gateway.admit(nonAccount, CONTEXT.copy(parentOperationId = null, userInitiated = true)),
                )
            gateway.release(manualBypass.lease)

            // Account-scoped 429 must NEVER be penetrated even when userInitiated = true.
            val authedGithub = egress(host = "api.github.com", group = "github-core:auth#1")
            gateway.reportSignal(authedGithub, AdapterSignal.RateLimited(retryAfterSeconds = 120L))
            val accountRefused =
                assertIs<NetworkGateway.Admission.FailFast>(
                    gateway.admit(authedGithub, CONTEXT.copy(parentOperationId = null, userInitiated = true)),
                )
            assertEquals(FailureCode.CooldownActive, accountRefused.code)
        }

    @Test
    fun check_all_parent_operation_id_limits_user_ice_break_and_soft_cooldown_bypass_to_once_per_host() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 1_000L)
            val gateway = gateway(NetworkGatewayConfig(), clock = clock)
            val round1 = CONTEXT.copy(parentOperationId = "check-all-1", userInitiated = true)
            val round2 = CONTEXT.copy(parentOperationId = "check-all-2", userInitiated = true)

            // Host 1 is Suspended: child 1 breaks ice once; after HardFail re-bans it, children 2..N cannot re-break.
            val banned1 = egress(host = "banned-1.example", group = "g:b1")
            repeat(3) { gateway.reportSignal(banned1, AdapterSignal.HardFail("503")) }
            val iceBreak1 = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(banned1, round1.copy(operationId = "op-1")))
            gateway.release(iceBreak1.lease)
            gateway.reportSignal(banned1, AdapterSignal.HardFail("503"))
            assertEquals(ChannelGate.HealthState.Suspended, gateway.channelSnapshot("banned-1.example").state)

            val blocked2 =
                assertIs<NetworkGateway.Admission.FailFast>(gateway.admit(banned1, round1.copy(operationId = "op-2")))
            assertEquals(FailureCode.NetworkUnreachable, blocked2.code)

            // A different host in the same round still gets its own 1 ice-break.
            val banned2 = egress(host = "banned-2.example", group = "g:b2")
            repeat(3) { gateway.reportSignal(banned2, AdapterSignal.HardFail("503")) }
            val otherHostBreak = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(banned2, round1.copy(operationId = "op-3")))
            gateway.release(otherHostBreak.lease)

            // A soft-cooled host in the same round allows at most 1 bypass, then child 2 is refused with CooldownActive.
            val softCool = egress(host = "cool.example", group = "g:cool")
            gateway.reportSignal(softCool, AdapterSignal.RateLimited(retryAfterSeconds = 120L))
            val coolBypass = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(softCool, round1.copy(operationId = "op-4")))
            gateway.release(coolBypass.lease)
            val coolRefused =
                assertIs<NetworkGateway.Admission.FailFast>(gateway.admit(softCool, round1.copy(operationId = "op-5")))
            assertEquals(FailureCode.CooldownActive, coolRefused.code)

            // A fresh checkAll round (new parentOperationId) receives a fresh single ice-break allowance.
            val round2Break = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(banned1, round2.copy(operationId = "op-6")))
            gateway.release(round2Break.lease)
        }

    private fun gateway(
        config: NetworkGatewayConfig = NetworkGatewayConfig(),
        rateLimit: FakeRateLimitRepository = FakeRateLimitRepository(),
        reporter: RecordingDiagnosticReporter = RecordingDiagnosticReporter(),
        clock: FakeMonotonicClock = FakeMonotonicClock(),
        scope: CoroutineScope? = null,
    ): DefaultNetworkGateway {
        val tracker = CredentialGenerationTracker(FakeTokenStore(), FakeHostTokenRepository())
        val cooldownSource = DefaultEgressCooldownSource(rateLimit, tracker, clock)
        return DefaultNetworkGateway(
            cooldownSource = cooldownSource,
            monotonicClock = clock,
            reporter = reporter,
            scope = scope,
            initialConfig = config,
        )
    }

    private fun egress(
        host: String = "api.github.com",
        group: String = "github-core:anon",
        source: NetworkSource = NetworkSource.UpdateCheck,
    ): NetworkEgress =
        NetworkEgress(
            host = host,
            credentialGroup = group,
            trafficClass = NetworkTrafficClass.Metadata,
            source = source,
        )

    private companion object {
        val CONTEXT =
            NetworkAttemptContext(
                operationId = "op-1",
                owner = "tests",
                attemptId = "a1",
                parentOperationId = "parent-1",
            )
    }
}
