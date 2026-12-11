package zed.rainxch.core.data.scheduling

import zed.rainxch.core.domain.scheduling.TaskDemand

// Decouples per-source concurrency limits from custom high global concurrency (1..32) and
// drives Least-Active-Source Fair Backfill without head-of-line blocking across saturated sources.
internal object SourceConcurrencyPolicy {
    data class SourceCapacityLookup(
        val activeCountOf: (String) -> Int,
        val effectiveCapOf: (String) -> Int,
    )

    @Suppress("LongParameterList")
    fun effectiveCap(
        sourceKey: String,
        host: String,
        config: NetworkGatewayConfig,
        dynamicRegistry: DynamicSourceRegistry,
        channelGate: ChannelGate,
        isCooldownBlocked: Boolean,
        nowMs: Long,
    ): Int {
        if (isCooldownBlocked) return 0
        val health = channelGate.readOnlyHealth(host, nowMs)
        val declaredSourceCap = dynamicRegistry.profileForSourceKey(sourceKey)?.maxConcurrent ?: config.sourceKeyCap(sourceKey)
        val hostHardCap = config.hostCap(host)
        val healthyCap = minOf(declaredSourceCap, hostHardCap)
        return when (health.state) {
            ChannelGate.HealthState.Suspended -> {
                0
            }

            ChannelGate.HealthState.Cautious -> {
                minOf(ChannelGate.CAUTIOUS_MAX_CONCURRENT, healthyCap)
            }

            ChannelGate.HealthState.Normal -> {
                if (health.activeZombies >= hostHardCap) 0 else healthyCap
            }
        }
    }

    @Suppress("LongParameterList")
    fun <T> selectFairCandidate(
        candidates: List<T>,
        demandOf: (T) -> TaskDemand,
        sourceKeyOf: (T) -> String?,
        sequenceOf: (T) -> Long,
        capacity: SourceCapacityLookup,
        isReady: (T) -> Boolean = { true },
    ): T? {
        val selector = CandidateSelector<T>()
        for (item in candidates) {
            if (isReady(item)) {
                selector.consider(
                    item = item,
                    priority = demandOf(item).priority,
                    seq = sequenceOf(item),
                    key = sourceKeyOf(item),
                    capacity = capacity,
                )
            }
        }
        return selector.result()
    }

    private class CandidateSelector<T> {
        private var bestRunnable: T? = null
        private var bestRunnablePriority = Int.MIN_VALUE
        private var bestRunnableActive = Int.MAX_VALUE
        private var bestRunnableSeq = Long.MAX_VALUE

        private var bestBlocked: T? = null
        private var bestBlockedPriority = Int.MIN_VALUE
        private var bestBlockedSeq = Long.MAX_VALUE

        fun consider(
            item: T,
            priority: Int,
            seq: Long,
            key: String?,
            capacity: SourceCapacityLookup,
        ) {
            if (key == null) {
                recordRunnableIfBetter(item, priority, 0, seq)
                return
            }
            val cap = capacity.effectiveCapOf(key)
            if (cap <= 0) {
                recordBlockedIfBetter(item, priority, seq)
                return
            }
            val active = capacity.activeCountOf(key)
            if (active < cap) {
                recordRunnableIfBetter(item, priority, active, seq)
            }
        }

        fun result(): T? = bestRunnable ?: bestBlocked

        private fun recordRunnableIfBetter(
            item: T,
            priority: Int,
            active: Int,
            seq: Long,
        ) {
            if (isBetterRunnable(priority, active, seq, bestRunnablePriority, bestRunnableActive, bestRunnableSeq)) {
                bestRunnable = item
                bestRunnablePriority = priority
                bestRunnableActive = active
                bestRunnableSeq = seq
            }
        }

        private fun recordBlockedIfBetter(
            item: T,
            priority: Int,
            seq: Long,
        ) {
            if (bestRunnable == null && isBetterBlocked(priority, seq, bestBlockedPriority, bestBlockedSeq)) {
                bestBlocked = item
                bestBlockedPriority = priority
                bestBlockedSeq = seq
            }
        }
    }

    @Suppress("LongParameterList")
    private fun isBetterRunnable(
        priority: Int,
        active: Int,
        seq: Long,
        bestPriority: Int,
        bestActive: Int,
        bestSeq: Long,
    ): Boolean =
        when {
            priority != bestPriority -> priority > bestPriority
            active != bestActive -> active < bestActive
            else -> seq < bestSeq
        }

    private fun isBetterBlocked(
        priority: Int,
        seq: Long,
        bestPriority: Int,
        bestSeq: Long,
    ): Boolean =
        when {
            priority != bestPriority -> priority > bestPriority
            else -> seq < bestSeq
        }
}
