package zed.rainxch.core.data.scheduling

import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import zed.rainxch.core.domain.scheduling.TaskDemand

// Owns ControlPool/DataPool concurrency counters, credential-group request windows,
// and active leases with all-or-nothing multi-bucket reservation and rollback.
internal class GatewayBucketLedger {
    private val activeLeases = mutableMapOf<Long, LeaseRecord>()
    private val bucketCounts = mutableMapOf<BucketKey, Int>()
    private val requestWindows = mutableMapOf<String, ArrayDeque<Long>>()
    private var nextLeaseId = 1L
    var activeControlCount: Int = 0
        private set

    fun activeGlobalCount(): Int = bucketCounts[BucketKey.Global] ?: 0

    fun reserveControlPool(
        egress: NetworkEgress,
        context: NetworkAttemptContext,
        config: NetworkGatewayConfig,
        holderJob: Job?,
        onLeak: (Long) -> Unit,
    ): NetworkGateway.Admission {
        if (activeControlCount >= config.controlPoolMaxConcurrent) {
            return NetworkGateway.Admission.WaitSignal(
                bucketId = "pool:control",
                reason = "pool:control:$activeControlCount/${config.controlPoolMaxConcurrent}",
            )
        }
        activeControlCount += 1
        val lease = registerLease(LeaseSpec(egress, context, isControlPool = true, emptyList(), holderJob, onLeak))
        return NetworkGateway.Admission.Grant(lease)
    }

    fun applicableDataBuckets(
        egress: NetworkEgress,
        config: NetworkGatewayConfig,
        effectiveHostCap: Int,
        demand: TaskDemand,
    ): List<Pair<BucketKey, Int>> {
        val effectiveGlobalCap =
            if (config.globalMaxConcurrent >= FOREGROUND_RESERVE_MIN_GLOBAL &&
                demand != TaskDemand.ForegroundNeeded
            ) {
                config.globalMaxConcurrent - 1
            } else {
                config.globalMaxConcurrent
            }
        return listOf(
            BucketKey.Global to effectiveGlobalCap,
            BucketKey.Host(egress.host) to effectiveHostCap,
            BucketKey.CredentialGroup(egress.credentialGroup) to config.credentialGroupCap(egress.credentialGroup),
            BucketKey.TrafficClass(egress.trafficClass) to config.trafficClassCap(egress.trafficClass),
            BucketKey.Source(egress.source) to config.sourceCap(egress.source),
        )
    }

    fun findBlockedBucket(
        buckets: List<Pair<BucketKey, Int>>,
        host: String,
        channelGate: ChannelGate,
    ): BlockedBucket? {
        for ((key, cap) in buckets) {
            val zombieOffset =
                when (key) {
                    BucketKey.Global -> channelGate.totalActiveZombies()
                    is BucketKey.Host -> channelGate.activeZombiesFor(host)
                    else -> 0
                }
            val active = (bucketCounts[key] ?: 0) + zombieOffset
            if (active >= cap) return BlockedBucket(key.wireName, active, cap)
        }
        return null
    }

    fun peekRequestWindowDeferUntil(
        credentialGroup: String,
        nowMs: Long,
        config: NetworkGatewayConfig,
    ): Long? {
        val window = requestWindows[credentialGroup] ?: return null
        pruneWindow(window, nowMs, config.requestWindowMs)
        return if (window.size >= config.requestsPerWindow) window.first() + config.requestWindowMs else null
    }

    @Suppress("TooGenericExceptionCaught")
    fun reserveDataBucketsAndWindow(request: DataReserveRequest): DataReservation {
        val reserved = ArrayList<BucketKey>(request.buckets.size)
        try {
            for ((key, _) in request.buckets) {
                bucketCounts[key] = (bucketCounts[key] ?: 0) + 1
                reserved.add(key)
            }
            val window = requestWindows.getOrPut(request.egress.credentialGroup) { ArrayDeque() }
            pruneWindow(window, request.nowMs, request.config.requestWindowMs)
            if (window.size >= request.config.requestsPerWindow) {
                val earliestExpiryMs = window.first() + request.config.requestWindowMs
                for (key in reserved) decrement(key)
                return DataReservation(
                    admission =
                        NetworkGateway.Admission.DeferUntil(
                            monotonicAtMs = earliestExpiryMs,
                            reason = "${request.egress.credentialGroup}:window ${window.size}/${request.config.requestsPerWindow}",
                        ),
                    rolledBack = true,
                )
            }
            window.addLast(request.nowMs)
            val lease =
                registerLease(
                    LeaseSpec(
                        egress = request.egress,
                        context = request.context,
                        isControlPool = false,
                        bucketKeys = reserved,
                        holderJob = request.holderJob,
                        onLeak = request.onLeak,
                    ),
                )
            return DataReservation(admission = NetworkGateway.Admission.Grant(lease), rolledBack = false)
        } catch (error: Exception) {
            for (key in reserved) decrement(key)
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
        } else {
            for (key in record.bucketKeys) decrement(key)
        }
        return record
    }

    private fun registerLease(spec: LeaseSpec): NetworkGateway.Lease {
        val leaseId = nextLeaseId++
        val record =
            LeaseRecord(
                id = leaseId,
                host = spec.egress.host,
                operationId = spec.context.operationId,
                parentOperationId = spec.context.parentOperationId,
                isControlPool = spec.isControlPool,
                bucketKeys = spec.bucketKeys,
            )
        activeLeases[leaseId] = record
        // Hardware-bind lease cleanup to the holding coroutine Job so forgotten releases never leak slots.
        record.completionHandle = spec.holderJob?.invokeOnCompletion { spec.onLeak(leaseId) }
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

    private fun decrement(key: BucketKey) {
        val count = bucketCounts[key] ?: return
        if (count <= 1) bucketCounts.remove(key) else bucketCounts[key] = count - 1
    }

    data class DataReserveRequest(
        val egress: NetworkEgress,
        val context: NetworkAttemptContext,
        val config: NetworkGatewayConfig,
        val buckets: List<Pair<BucketKey, Int>>,
        val nowMs: Long,
        val holderJob: Job?,
        val onLeak: (Long) -> Unit,
    )

    private class LeaseSpec(
        val egress: NetworkEgress,
        val context: NetworkAttemptContext,
        val isControlPool: Boolean,
        val bucketKeys: List<BucketKey>,
        val holderJob: Job?,
        val onLeak: (Long) -> Unit,
    )

    data class BlockedBucket(
        val wireName: String,
        val active: Int,
        val cap: Int,
    )

    data class DataReservation(
        val admission: NetworkGateway.Admission,
        val rolledBack: Boolean,
    )

    class LeaseRecord(
        val id: Long,
        val host: String,
        val operationId: String,
        val parentOperationId: String?,
        val isControlPool: Boolean,
        val bucketKeys: List<BucketKey>,
        var completionHandle: DisposableHandle? = null,
    )

    sealed interface BucketKey {
        val wireName: String

        data object Global : BucketKey {
            override val wireName: String = "global"
        }

        data class Host(
            val host: String,
        ) : BucketKey {
            override val wireName: String get() = "host:$host"
        }

        data class CredentialGroup(
            val group: String,
        ) : BucketKey {
            override val wireName: String get() = "group:$group"
        }

        data class TrafficClass(
            val value: NetworkTrafficClass,
        ) : BucketKey {
            override val wireName: String get() = "traffic:${value.name}"
        }

        data class Source(
            val value: NetworkSource,
        ) : BucketKey {
            override val wireName: String get() = "source:${value.name}"
        }
    }

    private companion object {
        const val FOREGROUND_RESERVE_MIN_GLOBAL = 2
    }
}
