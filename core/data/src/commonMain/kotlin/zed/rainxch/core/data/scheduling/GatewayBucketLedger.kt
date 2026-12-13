package zed.rainxch.core.data.scheduling

import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow

// Owns ControlPool + 4-pool elastic DataPool counters, same-host UI floor counters, per-source
// counters, credential-group request windows, and active leases with zero-wrapper flat accounting.
@Suppress("TooManyFunctions")
internal class GatewayBucketLedger {
    private val activeLeases = mutableMapOf<Long, LeaseRecord>()
    private var globalActiveCount = 0
    private val poolCounts = IntArray(DataPoolKind.entries.size)
    private val trafficClassCounts = IntArray(NetworkTrafficClass.entries.size)
    private val sourceEnumCounts = IntArray(NetworkSource.entries.size)
    private val hostUiCounts = mutableMapOf<String, Int>()
    private val hostNonUiCounts = mutableMapOf<String, Int>()
    private val sourceKeyCounts = mutableMapOf<String, Int>()
    private val credentialGroupCounts = mutableMapOf<String, Int>()
    private val sourceKeyActiveSnapshot = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val foregroundActiveSnapshot = MutableStateFlow(0)
    private val requestWindows = mutableMapOf<String, ArrayDeque<Long>>()
    private var cachedConfig: NetworkGatewayConfig? = null
    private var cachedBudgets: GatewayPoolLedger.ResolvedBudgets? = null
    private var nextLeaseId = 1L
    var activeControlCount: Int = 0
        private set

    fun activeGlobalCount(): Int = globalActiveCount

    fun activePoolCount(pool: DataPoolKind): Int = poolCounts[pool.ordinal]

    fun activeCountForSource(sourceKey: String): Int = sourceKeyActiveSnapshot.value[sourceKey] ?: 0

    fun hasActiveForegroundWork(): Boolean = foregroundActiveSnapshot.value > 0

    private fun refreshForegroundSnapshot() {
        foregroundActiveSnapshot.value = activeControlCount + poolCounts[DataPoolKind.InteractiveUi.ordinal]
    }

    private fun resolvedBudgetsFor(config: NetworkGatewayConfig): GatewayPoolLedger.ResolvedBudgets {
        val current = cachedBudgets
        if (current != null && cachedConfig === config) return current
        val compiled = GatewayPoolLedger.compileBudgets(config)
        cachedConfig = config
        cachedBudgets = compiled
        return compiled
    }

    fun reserveControlPool(
        egress: NetworkEgress,
        context: NetworkAttemptContext,
        config: NetworkGatewayConfig,
        holderJob: Job?,
        onHolderCompleted: (Long, Throwable?) -> Unit,
    ): NetworkGateway.Admission {
        if (activeControlCount >= config.controlPoolMaxConcurrent) {
            return NetworkGateway.Admission.WaitSignal(
                bucketId = "pool:control",
                reason = "pool:control:$activeControlCount/${config.controlPoolMaxConcurrent}",
            )
        }
        activeControlCount += 1
        refreshForegroundSnapshot()
        val lease =
            registerLease(
                LeaseSpec(
                    egress = egress,
                    context = context,
                    isControlPool = true,
                    pool = null,
                    holderJob = holderJob,
                    onHolderCompleted = onHolderCompleted,
                ),
            )
        return NetworkGateway.Admission.Grant(lease)
    }

    @Suppress("ReturnCount", "LongParameterList")
    fun checkDataCapacity(
        egress: NetworkEgress,
        pool: DataPoolKind,
        config: NetworkGatewayConfig,
        effectiveHostCap: Int,
        effectiveSourceCap: Int,
        channelGate: ChannelGate,
    ): BlockedBucket? {
        val budgets = resolvedBudgetsFor(config)
        GatewayPoolLedger
            .checkPoolAdmissionFast(
                pool = pool,
                budgets = budgets,
                poolActiveCounts = poolCounts,
                totalActive = globalActiveCount,
                totalZombies = channelGate.totalActiveZombies(),
            )?.let { return BlockedBucket(it.bucketId, it.active, it.cap) }

        GatewayPoolLedger
            .checkHostAdmission(
                host = egress.host,
                pool = pool,
                effectiveHostCap = effectiveHostCap,
                hostUiActive = hostUiCounts[egress.host] ?: 0,
                hostNonUiActive = hostNonUiCounts[egress.host] ?: 0,
                hostZombies = channelGate.activeZombiesFor(egress.host),
                skipSameHostUiReserve = NetworkGatewayConfig.isStaticMediaCdnRequest(egress.host, egress.trafficClass),
            )?.let { return BlockedBucket(it.bucketId, it.active, it.cap) }

        val sourceActive = sourceKeyCounts[egress.sourceKey] ?: 0
        if (sourceActive >= effectiveSourceCap) {
            return BlockedBucket("source:${egress.sourceKey}", sourceActive, effectiveSourceCap)
        }

        val groupCap = config.effectiveCredentialGroupCap(egress.credentialGroup, egress.host, egress.trafficClass)
        val groupActive = credentialGroupCounts[egress.credentialGroup] ?: 0
        if (groupActive >= groupCap) {
            return BlockedBucket("group:${egress.credentialGroup}", groupActive, groupCap)
        }

        return checkOverrideCaps(egress, config)
    }

    private fun checkOverrideCaps(
        egress: NetworkEgress,
        config: NetworkGatewayConfig,
    ): BlockedBucket? {
        val trafficBlocked =
            config.trafficClassOverrides[egress.trafficClass]?.let { cap ->
                val active = trafficClassCounts[egress.trafficClass.ordinal]
                if (active >= cap) BlockedBucket("traffic:${egress.trafficClass.name}", active, cap) else null
            }
        val sourceBlocked =
            config.sourceOverrides[egress.source]?.let { cap ->
                val active = sourceEnumCounts[egress.source.ordinal]
                if (active >= cap) BlockedBucket("source:${egress.source.name}", active, cap) else null
            }
        return trafficBlocked ?: sourceBlocked
    }

    fun peekRequestWindowDeferUntil(
        windowKey: String,
        nowMs: Long,
        requestsPerWindow: Int,
        requestWindowMs: Long,
    ): Long? {
        val window = requestWindows[windowKey] ?: return null
        pruneWindow(window, nowMs, requestWindowMs)
        return if (window.size >= requestsPerWindow) window.first() + requestWindowMs else null
    }

    @Suppress("TooGenericExceptionCaught")
    fun reserveDataBucketsAndWindow(request: DataReserveRequest): DataReservation {
        val window =
            if (request.enforceRequestWindow) {
                val deque = requestWindows.getOrPut(request.windowKey) { ArrayDeque() }
                pruneWindow(deque, request.nowMs, request.requestWindowMs)
                if (deque.size >= request.requestsPerWindow) {
                    val earliestExpiryMs = deque.first() + request.requestWindowMs
                    return DataReservation(
                        admission =
                            NetworkGateway.Admission.DeferUntil(
                                monotonicAtMs = earliestExpiryMs,
                                reason = "${request.windowKey}:window ${deque.size}/${request.requestsPerWindow}",
                            ),
                        rolledBack = true,
                    )
                }
                deque
            } else {
                null
            }
        incrementDataBuckets(request.egress, request.pool)
        try {
            window?.addLast(request.nowMs)
            val lease =
                registerLease(
                    LeaseSpec(
                        egress = request.egress,
                        context = request.context,
                        isControlPool = false,
                        pool = request.pool,
                        holderJob = request.holderJob,
                        onHolderCompleted = request.onHolderCompleted,
                    ),
                )
            return DataReservation(admission = NetworkGateway.Admission.Grant(lease), rolledBack = false)
        } catch (error: Exception) {
            decrementDataBuckets(
                host = request.egress.host,
                sourceKey = request.egress.sourceKey,
                credentialGroup = request.egress.credentialGroup,
                trafficClass = request.egress.trafficClass,
                source = request.egress.source,
                pool = request.pool,
            )
            throw error
        }
    }

    fun releaseLease(
        leaseId: Long,
        disposeHandle: Boolean,
    ): LeaseRecord? {
        val record = activeLeases.remove(leaseId) ?: return null
        if (disposeHandle) record.completionHandle?.dispose()
        if (record.isControlPool) {
            activeControlCount = maxOf(0, activeControlCount - 1)
            refreshForegroundSnapshot()
        } else {
            record.pool?.let { pool ->
                decrementDataBuckets(
                    host = record.host,
                    sourceKey = record.sourceKey,
                    credentialGroup = record.credentialGroup,
                    trafficClass = record.trafficClass,
                    source = record.source,
                    pool = pool,
                )
            }
        }
        return record
    }

    private fun incrementDataBuckets(
        egress: NetworkEgress,
        pool: DataPoolKind,
    ) {
        globalActiveCount += 1
        trafficClassCounts[egress.trafficClass.ordinal] += 1
        sourceEnumCounts[egress.source.ordinal] += 1
        val nextSource = (sourceKeyCounts[egress.sourceKey] ?: 0) + 1
        sourceKeyCounts[egress.sourceKey] = nextSource
        sourceKeyActiveSnapshot.value = sourceKeyActiveSnapshot.value + (egress.sourceKey to nextSource)
        credentialGroupCounts[egress.credentialGroup] = (credentialGroupCounts[egress.credentialGroup] ?: 0) + 1
        poolCounts[pool.ordinal] += 1
        if (pool == DataPoolKind.InteractiveUi) {
            hostUiCounts[egress.host] = (hostUiCounts[egress.host] ?: 0) + 1
            refreshForegroundSnapshot()
        } else {
            hostNonUiCounts[egress.host] = (hostNonUiCounts[egress.host] ?: 0) + 1
        }
    }

    @Suppress("LongParameterList")
    private fun decrementDataBuckets(
        host: String,
        sourceKey: String,
        credentialGroup: String,
        trafficClass: NetworkTrafficClass,
        source: NetworkSource,
        pool: DataPoolKind,
    ) {
        globalActiveCount = maxOf(0, globalActiveCount - 1)
        trafficClassCounts[trafficClass.ordinal] = maxOf(0, trafficClassCounts[trafficClass.ordinal] - 1)
        sourceEnumCounts[source.ordinal] = maxOf(0, sourceEnumCounts[source.ordinal] - 1)

        val nextSource = (sourceKeyCounts[sourceKey] ?: 0) - 1
        if (nextSource <= 0) {
            sourceKeyCounts.remove(sourceKey)
            sourceKeyActiveSnapshot.value = sourceKeyActiveSnapshot.value - sourceKey
        } else {
            sourceKeyCounts[sourceKey] = nextSource
            sourceKeyActiveSnapshot.value = sourceKeyActiveSnapshot.value + (sourceKey to nextSource)
        }

        val nextGroup = (credentialGroupCounts[credentialGroup] ?: 0) - 1
        if (nextGroup <= 0) {
            credentialGroupCounts.remove(credentialGroup)
        } else {
            credentialGroupCounts[credentialGroup] = nextGroup
        }

        poolCounts[pool.ordinal] = maxOf(0, poolCounts[pool.ordinal] - 1)
        val hostMap = if (pool == DataPoolKind.InteractiveUi) hostUiCounts else hostNonUiCounts
        val nextHost = (hostMap[host] ?: 0) - 1
        if (nextHost <= 0) hostMap.remove(host) else hostMap[host] = nextHost
        if (pool == DataPoolKind.InteractiveUi) {
            refreshForegroundSnapshot()
        }
    }

    private fun registerLease(spec: LeaseSpec): NetworkGateway.Lease {
        val leaseId = nextLeaseId++
        val record =
            LeaseRecord(
                id = leaseId,
                host = spec.egress.host,
                sourceKey = spec.egress.sourceKey,
                credentialGroup = spec.egress.credentialGroup,
                trafficClass = spec.egress.trafficClass,
                source = spec.egress.source,
                operationId = spec.context.operationId,
                parentOperationId = spec.context.parentOperationId,
                isControlPool = spec.isControlPool,
                pool = spec.pool,
            )
        activeLeases[leaseId] = record
        // Hardware-bind lease cleanup to the holding coroutine Job so forgotten releases never leak slots.
        record.completionHandle = spec.holderJob?.invokeOnCompletion { cause -> spec.onHolderCompleted(leaseId, cause) }
        return NetworkGateway.Lease(leaseId)
    }

    private fun pruneWindow(
        window: ArrayDeque<Long>,
        nowMs: Long,
        windowMs: Long,
    ) {
        while (true) {
            val first = window.firstOrNull() ?: return
            if (nowMs - first < windowMs) return
            window.removeFirst()
        }
    }

    @Suppress("LongParameterList")
    data class DataReserveRequest(
        val egress: NetworkEgress,
        val pool: DataPoolKind,
        val context: NetworkAttemptContext,
        val windowKey: String,
        val requestsPerWindow: Int,
        val requestWindowMs: Long,
        val nowMs: Long,
        val holderJob: Job?,
        val onHolderCompleted: (Long, Throwable?) -> Unit,
        val enforceRequestWindow: Boolean = true,
    )

    @Suppress("LongParameterList")
    private class LeaseSpec(
        val egress: NetworkEgress,
        val context: NetworkAttemptContext,
        val isControlPool: Boolean,
        val pool: DataPoolKind?,
        val holderJob: Job?,
        val onHolderCompleted: (Long, Throwable?) -> Unit,
    )

    data class BlockedBucket(
        val wireName: String,
        val active: Int,
        val cap: Int,
    ) {
        fun toRefusal(deferUntilMs: Long?): NetworkGateway.Admission =
            if (deferUntilMs != null) {
                NetworkGateway.Admission.DeferUntil(monotonicAtMs = deferUntilMs, reason = "requestWindow")
            } else {
                NetworkGateway.Admission.WaitSignal(wireName, "$wireName:$active/$cap")
            }
    }

    data class DataReservation(
        val admission: NetworkGateway.Admission,
        val rolledBack: Boolean,
    )

    @Suppress("LongParameterList")
    class LeaseRecord(
        val id: Long,
        val host: String,
        val sourceKey: String,
        val credentialGroup: String,
        val trafficClass: NetworkTrafficClass,
        val source: NetworkSource,
        val operationId: String,
        val parentOperationId: String?,
        val isControlPool: Boolean,
        val pool: DataPoolKind?,
        var completionHandle: DisposableHandle? = null,
    )
}
