package zed.rainxch.core.data.scheduling

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import zed.rainxch.core.data.repository.NoopLogger
import zed.rainxch.core.domain.model.update.UpdateAvailability
import zed.rainxch.core.domain.model.update.UpdateCheckResult
import zed.rainxch.core.domain.model.update.UpdateReason
import zed.rainxch.core.domain.scheduling.DynamicSourceProfile
import zed.rainxch.core.domain.scheduling.DynamicSourceRegistrationResult
import zed.rainxch.core.domain.scheduling.TaskDemand
import zed.rainxch.core.domain.scheduling.TaskOutcome
import zed.rainxch.core.domain.scheduling.UpdateSummary
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.TimeSource

// Deterministic offline profiling suite locking fine-tuned scheduling hot-path invariants.
class SchedulingInternalTuningProfileTest {
    @Test
    fun interactive_ui_admission_tail_latency_stays_near_zero_under_saturated_background_mix() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 1_000L)
            val gateway = newGateway(clock = clock, config = NetworkGatewayConfig())
            val sharedHost = "api.github.com"

            repeat(ChannelGate.CLEAN_SUCCESSES_FOR_NORMAL) {
                gateway.reportSignal(egress(sharedHost, NetworkTrafficClass.BatchScan, sharedHost), AdapterSignal.Ok)
            }
            assertEquals(ChannelGate.HealthState.Normal, gateway.channelSnapshot(sharedHost).state)
            assertEquals(4, gateway.effectiveCapForSource(sharedHost, sharedHost))

            val bgLeases = saturateBackgroundPools(gateway, sharedHost)
            val latenciesUs = measureInteractiveUiAdmissionsUs(gateway, sharedHost, sampleCount = 200)
            bgLeases.forEach { gateway.release(it) }

            latenciesUs.sort()
            val p50Us = latenciesUs[latenciesUs.size / 2]
            val p99Us = latenciesUs[(latenciesUs.size * 99) / 100]
            println(
                "TUNING_PROFILE_UI_ADMIT p50_us=$p50Us p99_us=$p99Us samples=${latenciesUs.size} " +
                    "default_host_max=${NetworkGatewayConfig.DEFAULT_HOST_MAX}",
            )
            assertTrue(p50Us < 2_000L, "InteractiveUi P50 admission must stay < 2ms, was ${p50Us}us")
            assertTrue(p99Us < 25_000L, "InteractiveUi P99 admission must stay < 25ms, was ${p99Us}us")
        }

    private suspend fun saturateBackgroundPools(
        gateway: DefaultNetworkGateway,
        sharedHost: String,
    ): List<NetworkGateway.Lease> {
        val bgLeases = mutableListOf<NetworkGateway.Lease>()
        repeat(3) { i ->
            bgLeases +=
                grant(
                    gateway,
                    egress(sharedHost, NetworkTrafficClass.BatchScan, sharedHost, "bg:gh:$i"),
                    TaskDemand.NormalProgress,
                    "bg-gh-$i",
                )
        }
        assertIs<NetworkGateway.Admission.WaitSignal>(
            gateway.admit(
                egress(sharedHost, NetworkTrafficClass.BatchScan, sharedHost, "bg:gh:overflow"),
                ctx("bg-gh-overflow", TaskDemand.NormalProgress),
            ),
        )
        repeat(3) { i ->
            bgLeases +=
                grant(
                    gateway,
                    egress("media-$i.test", NetworkTrafficClass.MediaProbe, "media-$i.test", "media:$i"),
                    TaskDemand.NormalProgress,
                    "media-$i",
                )
        }
        bgLeases +=
            grant(
                gateway,
                egress("dl-0.test", NetworkTrafficClass.BulkTransfer, "dl-0.test", "bulk:0"),
                TaskDemand.NormalProgress,
                "bulk-0",
            )
        repeat(2) { i ->
            bgLeases +=
                grant(
                    gateway,
                    egress("scan-$i.test", NetworkTrafficClass.BatchScan, "scan-$i.test", "scan:$i"),
                    TaskDemand.NormalProgress,
                    "scan-$i",
                )
        }
        assertEquals(9, bgLeases.size)
        assertIs<NetworkGateway.Admission.WaitSignal>(
            gateway.admit(
                egress("extra-bg.test", NetworkTrafficClass.BatchScan, "extra-bg.test", "scan:extra"),
                ctx("bg-extra", TaskDemand.NormalProgress),
            ),
        )
        return bgLeases
    }

    private suspend fun measureInteractiveUiAdmissionsUs(
        gateway: DefaultNetworkGateway,
        sharedHost: String,
        sampleCount: Int,
    ): LongArray {
        repeat(20) { i ->
            val lease =
                grant(
                    gateway,
                    egress(sharedHost, NetworkTrafficClass.InteractiveUi, sharedHost, "ui:warm:$i"),
                    TaskDemand.ForegroundNeeded,
                    "ui-warm-$i",
                )
            gateway.release(lease)
        }
        val latenciesUs = LongArray(sampleCount)
        for (i in 0 until sampleCount) {
            val mark = TimeSource.Monotonic.markNow()
            val admission =
                gateway.admit(
                    egress(sharedHost, NetworkTrafficClass.InteractiveUi, sharedHost, "ui:hot:$i"),
                    ctx("ui-hot-$i", TaskDemand.ForegroundNeeded),
                )
            latenciesUs[i] = mark.elapsedNow().inWholeMicroseconds
            gateway.release(assertIs<NetworkGateway.Admission.Grant>(admission).lease)
        }
        return latenciesUs
    }

    @Test
    fun cautious_to_normal_ramp_opens_tuned_per_source_cap_in_two_clean_hops() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 5_000L)
            val gateway = newGateway(clock = clock, config = NetworkGatewayConfig())
            val host = "backend.example"
            val sampleEgress = egress(host, NetworkTrafficClass.InteractiveUi, host, "cg:$host")

            assertEquals(ChannelGate.HealthState.Cautious, gateway.channelSnapshot(host).state)
            assertEquals(1, gateway.effectiveCapForSource(host, host))

            var hopsToNormal = 0
            while (gateway.channelSnapshot(host).state != ChannelGate.HealthState.Normal && hopsToNormal < 10) {
                hopsToNormal += 1
                gateway.reportSignal(sampleEgress, AdapterSignal.Ok)
            }

            assertEquals(ChannelGate.CLEAN_SUCCESSES_FOR_NORMAL, hopsToNormal)
            assertEquals(ChannelGate.HealthState.Normal, gateway.channelSnapshot(host).state)
            assertEquals(NetworkGatewayConfig.DEFAULT_HOST_MAX, gateway.effectiveCapForSource(host, host))

            // Verify 3 concurrent non-UI + 1 concurrent UI = 4 concurrent slots on the warmed host.
            val leases = mutableListOf<NetworkGateway.Lease>()
            repeat(3) { i ->
                leases += grant(gateway, egress(host, NetworkTrafficClass.BatchScan, host, "cg:bg:$i"), TaskDemand.NormalProgress, "bg-$i")
            }
            leases += grant(gateway, sampleEgress, TaskDemand.ForegroundNeeded, "ui-floor")
            assertEquals(4, leases.size)
            leases.forEach { gateway.release(it) }

            println(
                "TUNING_PROFILE_RAMP hops_to_normal=$hopsToNormal cautious_cap=1 " +
                    "normal_host_cap=${NetworkGatewayConfig.DEFAULT_HOST_MAX} bg_same_host_slots=3 ui_floor_slots=1",
            )
        }

    @Test
    fun burst_dispatch_across_multi_source_high_concurrency_backfills_without_wait_signal_storms() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 10_000L)
            val sources = backfillSources()
            val gateway = prepareBackfillGateway(clock, sources)
            val targets = buildSkewedTargets(sources)
            val sourceByPkg = targets.associate { it.packageName to (it.sourceHost ?: "api.github.com") }
            val stats = BackfillStats()
            val workScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val tasks =
                    UpdateTasksImpl(
                        scope = workScope,
                        checker = backfillChecker(gateway, sourceByPkg, stats),
                        enabledPackages = { targets },
                        logger = NoopLogger,
                        monotonicClock = clock,
                        gateway = gateway,
                        inFlightCap = 24,
                        maxWaitSignalRetries = 100,
                        zeroProgressTimeoutMs = 20_000L,
                        deferJitterMs = { 0L },
                    )
                val outcome = withTimeout(20_000L) { tasks.checkAll(TaskDemand.NormalProgress, false).await() }
                val summary = assertIs<TaskOutcome.Completed<UpdateSummary>>(outcome).value
                assertEquals(targets.size, summary.completed)
                assertEquals(0, summary.failed)

                val ghPeak = stats.peakBySource["api.github.com"]?.get() ?: 0
                val utilizationPct = (stats.peakGlobal.get() * 100) / 22
                println(
                    "TUNING_PROFILE_BACKFILL total=${summary.completed} peak_global=${stats.peakGlobal.get()}/22 " +
                        "utilization_pct=$utilizationPct gh_peak=$ghPeak wait_signals=${stats.waitSignals.get()} " +
                        "queue_peak=${tasks.peakQueuedCount}",
                )
                assertTrue(ghPeak in 1..4, "Saturated source must stay <= hostCap(4), got $ghPeak")
                assertTrue(
                    stats.peakGlobal.get() >= 14,
                    "Multi-source backfill peak must utilize slots >= 14, got ${stats.peakGlobal.get()}",
                )
                assertTrue(tasks.peakQueuedCount <= 24, "Queue peak must stay bounded <= 24, got ${tasks.peakQueuedCount}")
            } finally {
                workScope.cancel()
            }
        }

    private fun backfillSources(): List<String> =
        listOf(
            "api.github.com",
            "backend.test",
            "codeberg.org",
            "gitea.test",
            "mirror-a.test",
            "mirror-b.test",
            "js:source-1",
            "js:source-2",
        )

    private suspend fun prepareBackfillGateway(
        clock: FakeMonotonicClock,
        sources: List<String>,
    ): DefaultNetworkGateway {
        val gateway =
            newGateway(
                clock = clock,
                config =
                    NetworkGatewayConfig(
                        globalMaxConcurrent = 24,
                        hostMaxConcurrent = 4,
                        credentialGroupMaxConcurrent = 24,
                        trafficClassMaxConcurrent = 24,
                        sourceMaxConcurrent = 4,
                        requestsPerWindow = 2_000,
                        poolBudgets =
                            mapOf(
                                DataPoolKind.InteractiveUi to PoolBudget(2, 24),
                                DataPoolKind.MediaProbe to PoolBudget(0, 24),
                                DataPoolKind.BulkTransfer to PoolBudget(0, 24),
                                DataPoolKind.BatchScan to PoolBudget(4, 24),
                            ),
                    ),
            )
        listOf("source-1", "source-2").forEach { id ->
            assertIs<DynamicSourceRegistrationResult.Registered>(
                gateway.registerDynamicSource(DynamicSourceProfile(sourceId = id, maxConcurrent = 3)),
            )
        }
        sources.forEach { src ->
            val host = if (src.startsWith("js:")) "$src.invalid" else src
            val warm = egress(host, NetworkTrafficClass.BatchScan, src, "cg:$src")
            repeat(ChannelGate.CLEAN_SUCCESSES_FOR_NORMAL) { gateway.reportSignal(warm, AdapterSignal.Ok) }
        }
        return gateway
    }

    private fun buildSkewedTargets(sources: List<String>): List<PackageTarget> =
        buildList {
            repeat(48) { i -> add(PackageTarget("pkg.gh.$i", "api.github.com")) }
            sources.drop(1).forEach { src ->
                repeat(16) { i -> add(PackageTarget("pkg.$src.$i", src)) }
            }
        }

    private fun backfillChecker(
        gateway: DefaultNetworkGateway,
        sourceByPkg: Map<String, String>,
        stats: BackfillStats,
    ): UpdateWindowChecker =
        UpdateWindowChecker { req ->
            val src = sourceByPkg.getValue(req.packageName)
            val host = if (src.startsWith("js:")) "$src.invalid" else src
            req.onHostSelected(host)
            val reqEgress = egress(host, NetworkTrafficClass.BatchScan, src, "cg:$src")
            when (val admission = gateway.admit(reqEgress, ctx(req.operationId, req.demand))) {
                is NetworkGateway.Admission.Grant -> {
                    updatePeak(stats.peakGlobal, stats.activeGlobal.incrementAndGet())
                    val srcActive = stats.activeBySource.computeIfAbsent(src) { AtomicInteger(0) }
                    val srcPeak = stats.peakBySource.computeIfAbsent(src) { AtomicInteger(0) }
                    updatePeak(srcPeak, srcActive.incrementAndGet())
                    try {
                        delay(if (src == "api.github.com") 15L else 8L)
                    } finally {
                        srcActive.decrementAndGet()
                        stats.activeGlobal.decrementAndGet()
                        gateway.release(admission.lease)
                    }
                    gateway.reportSignal(reqEgress, AdapterSignal.Ok)
                    WindowCheckOutcome.Completed(UpdateCheckResult(UpdateAvailability.UpToDate, UpdateReason.UP_TO_DATE))
                }

                is NetworkGateway.Admission.WaitSignal -> {
                    stats.waitSignals.incrementAndGet()
                    WindowCheckOutcome.WaitSignal(admission.bucketId, admission.reason)
                }

                else -> {
                    error("Unexpected admission $admission")
                }
            }
        }

    private class BackfillStats {
        val activeGlobal = AtomicInteger(0)
        val peakGlobal = AtomicInteger(0)
        val waitSignals = AtomicInteger(0)
        val activeBySource = ConcurrentHashMap<String, AtomicInteger>()
        val peakBySource = ConcurrentHashMap<String, AtomicInteger>()
    }

    @Test
    fun availability_epoch_prevents_missed_wakeup_delay_under_high_contention() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 2_000L)
            val gateway =
                newGateway(
                    clock = clock,
                    config =
                        NetworkGatewayConfig(
                            globalMaxConcurrent = 1,
                            hostMaxConcurrent = 1,
                            credentialGroupMaxConcurrent = 1,
                            sourceMaxConcurrent = 1,
                        ),
                )
            val targetEgress = egress("media.test", NetworkTrafficClass.MediaProbe, "media.test", "media:test")
            val firstLease = grant(gateway, targetEgress, TaskDemand.ForegroundNeeded, "first")
            val epochFlow = requireNotNull(gateway.availabilityEpoch)

            val epochBefore = epochFlow.value
            assertIs<NetworkGateway.Admission.WaitSignal>(
                gateway.admit(targetEgress, ctx("second", TaskDemand.ForegroundNeeded)),
            )

            // Release BEFORE the waiter starts observing the epoch (reproducing the SharedFlow missed-signal race).
            gateway.release(firstLease)

            val mark = TimeSource.Monotonic.markNow()
            withTimeout(500L) {
                epochFlow.first { it != epochBefore }
            }
            val wakeupMs = mark.elapsedNow().inWholeMilliseconds
            val secondLease = grant(gateway, targetEgress, TaskDemand.ForegroundNeeded, "second-retry")
            gateway.release(secondLease)

            println("TUNING_PROFILE_EPOCH_WAKEUP missed_signal_recovery_ms=$wakeupMs")
            assertTrue(wakeupMs < 50L, "Epoch wakeup must recover immediately without timeout stall, was ${wakeupMs}ms")
        }

    @Test
    fun concurrent_high_contention_admissions_sustain_throughput_with_zero_leaks() =
        runBlocking {
            val clock = FakeMonotonicClock(initialMonotonicMs = 3_000L)
            val gateway = newGateway(clock = clock, config = NetworkGatewayConfig(requestsPerWindow = 5_000))
            val hosts = (0 until 6).map { "host-$it.test" }
            hosts.forEach { host ->
                val e = egress(host, NetworkTrafficClass.InteractiveUi, host, "cg:$host")
                repeat(ChannelGate.CLEAN_SUCCESSES_FOR_NORMAL) { gateway.reportSignal(e, AdapterSignal.Ok) }
            }

            val totalOps = 120
            val mark = TimeSource.Monotonic.markNow()
            coroutineScope {
                (0 until totalOps)
                    .map { idx ->
                        async(Dispatchers.Default) {
                            val host = hosts[idx % hosts.size]
                            val traffic =
                                if (idx % 3 == 0) NetworkTrafficClass.InteractiveUi else NetworkTrafficClass.BatchScan
                            val demand =
                                if (idx % 3 == 0) TaskDemand.ForegroundNeeded else TaskDemand.NormalProgress
                            val e = egress(host, traffic, host, "cg:$host")
                            val epochFlow = requireNotNull(gateway.availabilityEpoch)
                            var acquired: NetworkGateway.Lease? = null
                            while (acquired == null) {
                                val before = epochFlow.value
                                when (val adm = gateway.admit(e, ctx("op-$idx", demand))) {
                                    is NetworkGateway.Admission.Grant -> acquired = adm.lease
                                    is NetworkGateway.Admission.WaitSignal -> withTimeout(500L) { epochFlow.first { it != before } }
                                    else -> error("Unexpected admission $adm")
                                }
                            }
                            gateway.release(acquired)
                            gateway.reportSignal(e, AdapterSignal.Ok)
                        }
                    }.awaitAll()
            }
            val elapsedMs = mark.elapsedNow().inWholeMilliseconds
            hosts.forEach { host -> assertEquals(0, gateway.activeCountForSource(host)) }
            println("TUNING_PROFILE_CONTENTION ops=$totalOps elapsed_ms=$elapsedMs leaks=0")
            assertTrue(elapsedMs < 5_000L, "120 high-contention gateway ops took ${elapsedMs}ms")
        }

    private fun newGateway(
        clock: FakeMonotonicClock,
        config: NetworkGatewayConfig,
    ): DefaultNetworkGateway {
        val creds = CredentialGenerationTracker(FakeTokenStore(), FakeHostTokenRepository())
        return DefaultNetworkGateway(
            cooldownSource = DefaultEgressCooldownSource(FakeRateLimitRepository(), creds, clock),
            monotonicClock = clock,
            initialConfig = config,
        )
    }

    private suspend fun grant(
        gateway: DefaultNetworkGateway,
        egress: NetworkEgress,
        demand: TaskDemand,
        id: String,
    ): NetworkGateway.Lease = assertIs<NetworkGateway.Admission.Grant>(gateway.admit(egress, ctx(id, demand))).lease

    private fun egress(
        host: String,
        trafficClass: NetworkTrafficClass,
        sourceKey: String,
        group: String = "cg:$sourceKey",
    ): NetworkEgress =
        NetworkEgress(
            host = host,
            credentialGroup = group,
            trafficClass = trafficClass,
            source = NetworkSource.Browse,
            sourceKey = sourceKey,
        )

    private fun ctx(
        id: String,
        demand: TaskDemand,
    ): NetworkAttemptContext =
        NetworkAttemptContext(
            operationId = id,
            owner = "SchedulingInternalTuningProfileTest",
            demand = demand,
        )

    private fun updatePeak(
        peak: AtomicInteger,
        candidate: Int,
    ) {
        while (true) {
            val prev = peak.get()
            if (candidate <= prev) return
            if (peak.compareAndSet(prev, candidate)) return
        }
    }
}
