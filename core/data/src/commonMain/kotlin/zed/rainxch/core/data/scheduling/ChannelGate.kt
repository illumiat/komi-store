package zed.rainxch.core.data.scheduling

import zed.rainxch.core.domain.scheduling.TaskDemand
import kotlin.concurrent.Volatile

// Pure in-memory 3-state per-host health gate. Always cold-starts in Cautious(target=1) on a new
// process instance; SoftGlitch never increments hardFailures, TargetTerminal has zero penalty.
@Suppress("TooManyFunctions")
internal class ChannelGate {
    enum class HealthState(
        val wireName: String,
    ) {
        Normal("normal"),
        Cautious("cautious"),
        Suspended("suspended"),
    }

    enum class SuspendReason {
        Connectivity,
        ServerError,
    }

    data class Snapshot(
        val host: String,
        val state: HealthState,
        val hardFailures: Int,
        val cleanSuccesses: Int,
        val probeFailures: Int,
        val activeZombies: Int,
        val pendingProbeConfirmation: Boolean,
        val suspendedUntilMs: Long?,
        val lastTriedAtMs: Long?,
    )

    data class AdmitRequest(
        val host: String,
        val baseCap: Int,
        val nowMs: Long,
        val userInitiated: Boolean,
        val demand: TaskDemand,
        val source: NetworkSource,
    )

    sealed interface AdmitCheck {
        data class Allow(
            val effectiveHostCap: Int,
            val state: HealthState,
            val brokeIce: Boolean = false,
        ) : AdmitCheck

        data object SaturatedByZombies : AdmitCheck

        data object Suspended : AdmitCheck

        data object PrefetchBlocked : AdmitCheck
    }

    fun interface Prober {
        suspend fun probe(host: String): Boolean
    }

    data class ReadOnlyHealth(
        val state: HealthState,
        val activeZombies: Int,
    )

    private data class CapSnapshot(
        val state: HealthState,
        val activeZombies: Int,
        val suspendedAtMs: Long?,
    )

    private val entries = mutableMapOf<String, Entry>()
    private var suspendedCount: Int = 0

    @Volatile
    private var capSnapshots: Map<String, CapSnapshot> = emptyMap()

    // Pure side-effect-free read against immutable snapshot for lock-free source cap queries.
    fun readOnlyHealth(
        host: String,
        nowMs: Long,
    ): ReadOnlyHealth {
        val snap = capSnapshots[host] ?: return ReadOnlyHealth(HealthState.Cautious, 0)
        val effectiveState =
            if (snap.state == HealthState.Suspended &&
                snap.suspendedAtMs != null &&
                nowMs - snap.suspendedAtMs >= MAX_BAN_EXPIRY_MS
            ) {
                HealthState.Cautious
            } else {
                snap.state
            }
        return ReadOnlyHealth(effectiveState, snap.activeZombies)
    }

    fun snapshot(
        host: String,
        nowMs: Long,
    ): Snapshot {
        val entry = entries[host] ?: return coldSnapshot(host)
        if (expireBanIfDue(entry, nowMs)) {
            publishCapSnapshots()
        }
        return entry.toSnapshot(host)
    }

    @Suppress("ReturnCount")
    fun checkAdmit(request: AdmitRequest): AdmitCheck {
        val created = !entries.containsKey(request.host)
        val entry = entries.getOrPut(request.host) { Entry() }
        val expired = expireBanIfDue(entry, request.nowMs)
        if (created || expired) publishCapSnapshots()

        if (entry.activeZombies >= request.baseCap) {
            return AdmitCheck.SaturatedByZombies
        }

        val isPrefetch =
            request.demand == TaskDemand.SpareCapacityOnly || request.source == NetworkSource.Prefetch
        if (entry.state == HealthState.Suspended) {
            if (isPrefetch) return AdmitCheck.PrefetchBlocked
            if (!request.userInitiated) return AdmitCheck.Suspended
            // Single-shot user ice-break enters Cautious without clearing probeFailures until real wins.
            setState(entry, HealthState.Cautious)
            entry.pendingProbeConfirmation = true
            entry.cleanSuccesses = 0
            entry.hardFailures = 0
            entry.lastTriedAtMs = request.nowMs
            entry.suspendedUntilMs = null
            entry.suspendedAtMs = null
            publishCapSnapshots()
            return AdmitCheck.Allow(
                effectiveHostCap = minOf(request.baseCap, CAUTIOUS_MAX_CONCURRENT),
                state = entry.state,
                brokeIce = true,
            )
        }

        if (isPrefetch && entry.state != HealthState.Normal) {
            return AdmitCheck.PrefetchBlocked
        }

        val cap =
            if (entry.state == HealthState.Cautious) {
                minOf(request.baseCap, CAUTIOUS_MAX_CONCURRENT)
            } else {
                request.baseCap
            }
        return AdmitCheck.Allow(effectiveHostCap = cap, state = entry.state)
    }

    fun onOk(host: String) {
        val created = !entries.containsKey(host)
        val entry = entries.getOrPut(host) { Entry() }
        entry.hardFailures = 0
        entry.cleanSuccesses += 1
        var snapshotChanged = created
        if (entry.state == HealthState.Cautious &&
            entry.activeZombies == 0 &&
            entry.cleanSuccesses >= CLEAN_SUCCESSES_FOR_NORMAL
        ) {
            setState(entry, HealthState.Normal)
            entry.probeFailures = 0
            entry.pendingProbeConfirmation = false
            entry.suspendedReason = null
            entry.suspendedUntilMs = null
            entry.suspendedAtMs = null
            snapshotChanged = true
        }
        if (snapshotChanged) publishCapSnapshots()
    }

    fun onSoftGlitch(host: String) {
        val created = !entries.containsKey(host)
        val entry = entries.getOrPut(host) { Entry() }
        var snapshotChanged = created
        if (entry.state == HealthState.Normal) {
            setState(entry, HealthState.Cautious)
            snapshotChanged = true
        }
        entry.cleanSuccesses = 0
        if (snapshotChanged) publishCapSnapshots()
    }

    fun onHardFail(
        host: String,
        nowMs: Long,
        isConnectivityError: Boolean,
    ) {
        val created = !entries.containsKey(host)
        val entry = entries.getOrPut(host) { Entry() }
        entry.cleanSuccesses = 0
        val reason = if (isConnectivityError) SuspendReason.Connectivity else SuspendReason.ServerError

        if (entry.pendingProbeConfirmation) {
            entry.probeFailures += 1
            tripToBanPool(entry, nowMs, reason)
            publishCapSnapshots()
            return
        }

        var snapshotChanged = created
        entry.hardFailures += 1
        if (entry.hardFailures >= HARD_FAIL_TRIP_THRESHOLD) {
            tripToBanPool(entry, nowMs, reason)
            snapshotChanged = true
        } else if (entry.state == HealthState.Normal) {
            setState(entry, HealthState.Cautious)
            snapshotChanged = true
        }
        if (snapshotChanged) publishCapSnapshots()
    }

    fun onTargetTerminal(host: String) {
        entries[host]
    }

    fun onRateLimited(host: String) {
        val created = !entries.containsKey(host)
        val entry = entries.getOrPut(host) { Entry() }
        var snapshotChanged = created
        if (entry.state == HealthState.Normal) {
            setState(entry, HealthState.Cautious)
            snapshotChanged = true
        }
        entry.cleanSuccesses = 0
        entry.hardFailures = 0
        if (snapshotChanged) publishCapSnapshots()
    }

    fun onZombieChanged(
        host: String,
        delta: Int,
        crashed: Boolean,
        nowMs: Long,
    ) {
        val created = !entries.containsKey(host)
        val entry = entries.getOrPut(host) { Entry() }
        val prevZombies = entry.activeZombies
        val prevState = entry.state
        entry.activeZombies = (entry.activeZombies + delta).coerceAtLeast(0)
        if (entry.activeZombies > 0 && entry.state == HealthState.Normal) {
            setState(entry, HealthState.Cautious)
            entry.cleanSuccesses = 0
        }
        if (delta < 0 && crashed) {
            onHardFail(host, nowMs, isConnectivityError = false)
        } else if (created || entry.activeZombies != prevZombies || entry.state != prevState) {
            publishCapSnapshots()
        }
    }

    fun nextBanPoolCandidate(
        excludingHost: String?,
        nowMs: Long,
        isCooldownBlocked: (String) -> Boolean,
        hostCapOf: (String) -> Int,
    ): String? {
        if (suspendedCount == 0) return null
        var expiredAny = false
        var bestHost: String? = null
        var bestEntry: Entry? = null
        for ((host, entry) in entries) {
            if (expireBanIfDue(entry, nowMs)) {
                expiredAny = true
                continue
            }
            val eligible =
                entry.state == HealthState.Suspended &&
                    host != excludingHost &&
                    entry.activeZombies < hostCapOf(host) &&
                    !isCooldownBlocked(host) &&
                    (entry.suspendedUntilMs == null || nowMs >= entry.suspendedUntilMs!!)
            if (eligible && (bestEntry == null || isBetterBanCandidate(host, entry, bestHost!!, bestEntry))) {
                bestHost = host
                bestEntry = entry
            }
        }
        if (expiredAny) publishCapSnapshots()
        return bestHost
    }

    fun onProbeResult(
        host: String,
        succeeded: Boolean,
        nowMs: Long,
    ) {
        val entry = entries[host] ?: return
        if (succeeded) {
            setState(entry, HealthState.Cautious)
            entry.pendingProbeConfirmation = true
            entry.cleanSuccesses = 0
            entry.hardFailures = 0
            entry.lastTriedAtMs = nowMs
            entry.suspendedUntilMs = null
            entry.suspendedAtMs = null
        } else {
            entry.probeFailures += 1
            tripToBanPool(entry, nowMs, entry.suspendedReason ?: SuspendReason.Connectivity)
        }
        publishCapSnapshots()
    }

    fun onNetworkGenerationChanged() {
        for (entry in entries.values) {
            resetEntryToCautious(entry, clearProbeFailures = false)
        }
        publishCapSnapshots()
    }

    fun exonerateHosts(hosts: Set<String>) {
        for (host in hosts) {
            entries[host]?.let { resetEntryToCautious(it, clearProbeFailures = true) }
        }
        publishCapSnapshots()
    }

    fun resetSoftState() {
        for (entry in entries.values) {
            resetEntryToCautious(entry, clearProbeFailures = true)
        }
        publishCapSnapshots()
    }

    fun activeZombiesFor(host: String): Int = entries[host]?.activeZombies ?: 0

    fun totalActiveZombies(): Int = entries.values.sumOf { it.activeZombies }

    fun trippedChannelCount(nowMs: Long): Int {
        if (suspendedCount == 0) return 0
        var expiredAny = false
        for (entry in entries.values) {
            if (expireBanIfDue(entry, nowMs)) expiredAny = true
        }
        if (expiredAny) publishCapSnapshots()
        return suspendedCount
    }

    fun hasResettableSoftState(nowMs: Long): Boolean {
        var expiredAny = false
        var hasSoft = false
        for (entry in entries.values) {
            if (expireBanIfDue(entry, nowMs)) expiredAny = true
            if (entry.state == HealthState.Suspended || entry.hardFailures > 0 || entry.probeFailures > 0) {
                hasSoft = true
            }
        }
        if (expiredAny) publishCapSnapshots()
        return hasSoft
    }

    fun hasSuspendedChannels(): Boolean = suspendedCount > 0

    private fun setState(
        entry: Entry,
        next: HealthState,
    ) {
        if (entry.state == next) return
        if (entry.state == HealthState.Suspended) suspendedCount = (suspendedCount - 1).coerceAtLeast(0)
        if (next == HealthState.Suspended) suspendedCount += 1
        entry.state = next
    }

    private fun isBetterBanCandidate(
        host: String,
        entry: Entry,
        bestHost: String,
        bestEntry: Entry,
    ): Boolean {
        val tried = entry.lastTriedAtMs ?: Long.MIN_VALUE
        val bestTried = bestEntry.lastTriedAtMs ?: Long.MIN_VALUE
        return when {
            entry.probeFailures != bestEntry.probeFailures -> entry.probeFailures < bestEntry.probeFailures
            tried != bestTried -> tried < bestTried
            else -> host < bestHost
        }
    }

    private fun resetEntryToCautious(
        entry: Entry,
        clearProbeFailures: Boolean,
    ) {
        setState(entry, HealthState.Cautious)
        entry.hardFailures = 0
        if (clearProbeFailures) entry.probeFailures = 0
        entry.cleanSuccesses = 0
        entry.pendingProbeConfirmation = false
        entry.suspendedUntilMs = null
        entry.suspendedAtMs = null
        entry.suspendedReason = null
    }

    private fun tripToBanPool(
        entry: Entry,
        nowMs: Long,
        reason: SuspendReason,
    ) {
        setState(entry, HealthState.Suspended)
        entry.hardFailures = 0
        entry.cleanSuccesses = 0
        entry.pendingProbeConfirmation = false
        entry.lastTriedAtMs = nowMs
        entry.suspendedAtMs = nowMs
        entry.suspendedUntilMs = nowMs + banCooldownMs(entry.probeFailures)
        entry.suspendedReason = reason
    }

    private fun expireBanIfDue(
        entry: Entry,
        nowMs: Long,
    ): Boolean {
        val suspendedAt = entry.suspendedAtMs
        val expired =
            suspendedAt != null &&
                entry.state == HealthState.Suspended &&
                nowMs - suspendedAt >= MAX_BAN_EXPIRY_MS
        if (expired) {
            resetEntryToCautious(entry, clearProbeFailures = false)
        }
        return expired
    }

    private fun publishCapSnapshots() {
        capSnapshots =
            entries.mapValues { (_, entry) ->
                CapSnapshot(
                    state = entry.state,
                    activeZombies = entry.activeZombies,
                    suspendedAtMs = entry.suspendedAtMs,
                )
            }
    }

    private fun coldSnapshot(host: String): Snapshot =
        Snapshot(
            host = host,
            state = HealthState.Cautious,
            hardFailures = 0,
            cleanSuccesses = 0,
            probeFailures = 0,
            activeZombies = 0,
            pendingProbeConfirmation = false,
            suspendedUntilMs = null,
            lastTriedAtMs = null,
        )

    private class Entry {
        var state: HealthState = HealthState.Cautious
        var hardFailures: Int = 0
        var cleanSuccesses: Int = 0
        var probeFailures: Int = 0
        var activeZombies: Int = 0
        var pendingProbeConfirmation: Boolean = false
        var suspendedUntilMs: Long? = null
        var suspendedAtMs: Long? = null
        var lastTriedAtMs: Long? = null
        var suspendedReason: SuspendReason? = null

        fun toSnapshot(host: String): Snapshot =
            Snapshot(
                host = host,
                state = state,
                hardFailures = hardFailures,
                cleanSuccesses = cleanSuccesses,
                probeFailures = probeFailures,
                activeZombies = activeZombies,
                pendingProbeConfirmation = pendingProbeConfirmation,
                suspendedUntilMs = suspendedUntilMs,
                lastTriedAtMs = lastTriedAtMs,
            )
    }

    companion object {
        const val CAUTIOUS_MAX_CONCURRENT = 1
        const val HARD_FAIL_TRIP_THRESHOLD = 3
        const val CLEAN_SUCCESSES_FOR_NORMAL = 2
        const val BAN_COOLDOWN_TIER_0_MS = 15_000L
        const val BAN_COOLDOWN_TIER_1_MS = 60_000L
        const val BAN_COOLDOWN_TIER_2_MS = 180_000L
        const val MAX_BAN_EXPIRY_MS = 20 * 60_000L
        const val PROBE_TIMEOUT_MS = 2_500L

        fun banCooldownMs(probeFailures: Int): Long =
            when {
                probeFailures <= 0 -> BAN_COOLDOWN_TIER_0_MS
                probeFailures == 1 -> BAN_COOLDOWN_TIER_1_MS
                else -> BAN_COOLDOWN_TIER_2_MS
            }
    }
}
