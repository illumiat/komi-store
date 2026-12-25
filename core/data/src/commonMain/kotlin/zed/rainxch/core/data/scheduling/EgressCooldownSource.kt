package zed.rainxch.core.data.scheduling

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import zed.rainxch.core.data.network.BackendRateLimitTracker
import zed.rainxch.core.domain.model.error.RateLimitInfo
import zed.rainxch.core.domain.model.error.RateLimitResource
import zed.rainxch.core.domain.repository.RateLimitRepository

internal data class ActiveCooldown(
    val untilMonotonicMs: Long,
    val remainingMs: Long,
    val isAccountScoped: Boolean,
    val wasClamped: Boolean,
    val clampReason: String?,
    val newlyObservedClamp: Boolean,
)

// Read-only aggregate view over existing rate-limit owners (RateLimitRepository and
// BackendRateLimitTracker) projected onto MonotonicClock and isolated by credential generation.
internal interface EgressCooldownSource {
    fun activeCooldownFor(
        egress: NetworkEgress,
        nowMonotonicMs: Long,
    ): ActiveCooldown?

    fun isHostCoolingDown(
        host: String,
        nowMonotonicMs: Long,
    ): Boolean = hostCooldownUntilMs(host, nowMonotonicMs) > nowMonotonicMs

    fun hostCooldownUntilMs(
        host: String,
        nowMonotonicMs: Long,
    ): Long = 0L

    fun githubCredentialGroup(): String = "github-core:anon"

    fun githubCredentialGroup(resource: RateLimitResource): String =
        if (resource == RateLimitResource.CORE) {
            githubCredentialGroup()
        } else {
            val suffix = CredentialGenerationTracker.credentialGenerationSuffix(githubCredentialGroup())
            "${CredentialGenerationTracker.githubPrefixFor(resource)}:$suffix"
        }

    fun forgejoCredentialGroup(host: String): String = "forgejo:${host.trim().lowercase()}:anon"

    val credentialChangeGeneration: StateFlow<Long>? get() = null

    fun activeCooldownExpiriesMs(nowMonotonicMs: Long): List<Long> = emptyList()

    fun clearNonAccountCooldowns() {}
}

@Suppress("TooManyFunctions")
internal class DefaultEgressCooldownSource(
    private val rateLimitRepository: RateLimitRepository,
    private val credentialTracker: CredentialGenerationTracker,
    private val monotonicClock: MonotonicClock,
    private val backendSnapshotProvider: () -> BackendRateLimitTracker.Snapshot = { BackendRateLimitTracker.snapshot() },
    private val onClearBackendTracker: () -> Unit = { BackendRateLimitTracker.clear() },
    scope: CoroutineScope? = null,
) : EgressCooldownSource {
    private val lock = Any()
    private val githubRepoSlots: Map<RateLimitResource, CachedCooldownSlot> =
        GITHUB_SLOT_RESOURCES.associateWith { CachedCooldownSlot() }
    private val backendRepoSlot = CachedCooldownSlot()
    private val backendTrackerSlot = CachedCooldownSlot()
    private var lastBackendSnapshot: BackendRateLimitTracker.Snapshot? = null

    init {
        if (scope != null) {
            scope.launch {
                rateLimitRepository.rateLimitByResource.collect {
                    synchronized(lock) {
                        syncAllRepoProjectionsLocked(monotonicClock.nowMs())
                    }
                }
            }
            scope.launch {
                rateLimitRepository.rateLimitState.collect {
                    synchronized(lock) {
                        syncAllRepoProjectionsLocked(monotonicClock.nowMs())
                    }
                }
            }
        }
    }

    override fun activeCooldownFor(
        egress: NetworkEgress,
        nowMonotonicMs: Long,
    ): ActiveCooldown? =
        synchronized(lock) {
            cooldownForLocked(egress, nowMonotonicMs, consumeClampReport = true)
        }

    override fun clearNonAccountCooldowns() {
        synchronized(lock) {
            onClearBackendTracker()
            lastBackendSnapshot = null
            backendTrackerSlot.clear()
            backendRepoSlot.clear()
            rateLimitRepository.clearResource(RateLimitResource.BACKEND)
            val isAnonGithub = credentialTracker.githubCredentialSuffix() == ANON_TOKEN
            if (isAnonGithub) {
                GITHUB_SLOT_RESOURCES.forEach { resource ->
                    rateLimitRepository.clearResource(resource)
                    githubRepoSlots.getValue(resource).clear()
                }
            }
        }
    }

    private fun cooldownForLocked(
        egress: NetworkEgress,
        nowMonotonicMs: Long,
        consumeClampReport: Boolean,
    ): ActiveCooldown? {
        val githubResource = githubResourceForCredentialGroup(egress.credentialGroup)
        return when {
            githubResource != null -> {
                githubCooldownLocked(githubResource, egress.credentialGroup, nowMonotonicMs, consumeClampReport)
            }

            egress.credentialGroup == BACKEND_GROUP -> {
                backendCooldownLocked(nowMonotonicMs, consumeClampReport)
            }

            else -> {
                null
            }
        }
    }

    override fun hostCooldownUntilMs(
        host: String,
        nowMonotonicMs: Long,
    ): Long =
        synchronized(lock) {
            when (host) {
                GITHUB_API_HOST -> {
                    syncGithubSlotLocked(RateLimitResource.CORE, nowMonotonicMs)
                    val slot = githubRepoSlots.getValue(RateLimitResource.CORE)
                    if (slot.originGenerationSuffix == credentialTracker.githubCredentialSuffix()) {
                        slot.untilMonotonicMs?.takeIf { nowMonotonicMs < it } ?: 0L
                    } else {
                        0L
                    }
                }

                UpdateEgress.BACKEND_HOST -> {
                    syncBackendTrackerProjectionLocked(backendSnapshotProvider(), nowMonotonicMs)
                    syncBackendRepoSlotLocked(nowMonotonicMs)
                    val trackerUntil = backendTrackerSlot.untilMonotonicMs?.takeIf { nowMonotonicMs < it } ?: 0L
                    val repoUntil = backendRepoSlot.untilMonotonicMs?.takeIf { nowMonotonicMs < it } ?: 0L
                    maxOf(trackerUntil, repoUntil)
                }

                else -> {
                    0L
                }
            }
        }

    override fun githubCredentialGroup(): String = credentialTracker.githubCredentialGroup(RateLimitResource.CORE)

    override fun githubCredentialGroup(resource: RateLimitResource): String = credentialTracker.githubCredentialGroup(resource)

    override fun forgejoCredentialGroup(host: String): String = credentialTracker.forgejoCredentialGroup(host)

    override val credentialChangeGeneration: StateFlow<Long>
        get() = credentialTracker.changeGeneration

    override fun activeCooldownExpiriesMs(nowMonotonicMs: Long): List<Long> =
        synchronized(lock) {
            syncAllRepoProjectionsLocked(nowMonotonicMs)
            syncBackendTrackerProjectionLocked(backendSnapshotProvider(), nowMonotonicMs)
            val currentSuffix = credentialTracker.githubCredentialSuffix()
            val githubUntils =
                GITHUB_SLOT_RESOURCES.mapNotNull { resource ->
                    val slot = githubRepoSlots.getValue(resource)
                    if (slot.originGenerationSuffix == currentSuffix) {
                        slot.untilMonotonicMs?.takeIf { nowMonotonicMs < it }
                    } else {
                        null
                    }
                }
            val backendRepoUntil = backendRepoSlot.untilMonotonicMs?.takeIf { nowMonotonicMs < it }
            val backendTrackerUntil = backendTrackerSlot.untilMonotonicMs?.takeIf { nowMonotonicMs < it }
            val backendUntil = listOfNotNull(backendRepoUntil, backendTrackerUntil).maxOrNull()
            githubUntils + listOfNotNull(backendUntil)
        }

    @Suppress("ReturnCount")
    private fun githubCooldownLocked(
        resource: RateLimitResource,
        credentialGroup: String,
        nowMonotonicMs: Long,
        consumeClampReport: Boolean,
    ): ActiveCooldown? {
        syncGithubSlotLocked(resource, nowMonotonicMs)
        val slot = githubRepoSlots.getValue(resource)
        // Compare pure credential generation suffix (anon / auth#N) so SEARCH and GRAPHQL
        // slots isolate on token rotation without colliding on the github-core: prefix.
        val groupSuffix = CredentialGenerationTracker.credentialGenerationSuffix(credentialGroup)
        if (slot.originGenerationSuffix != groupSuffix) return null
        return slot.toActiveCooldown(
            nowMonotonicMs = nowMonotonicMs,
            isAccountScoped = credentialGroup.contains(AUTH_MARKER),
            consumeClampReport = consumeClampReport,
        )
    }

    private fun backendCooldownLocked(
        nowMonotonicMs: Long,
        consumeClampReport: Boolean,
    ): ActiveCooldown? {
        syncBackendTrackerProjectionLocked(backendSnapshotProvider(), nowMonotonicMs)
        val trackerCooldown =
            backendTrackerSlot.toActiveCooldown(
                nowMonotonicMs,
                isAccountScoped = false,
                consumeClampReport = consumeClampReport,
            )

        syncBackendRepoSlotLocked(nowMonotonicMs)
        val repoCooldown =
            backendRepoSlot.toActiveCooldown(
                nowMonotonicMs,
                isAccountScoped = false,
                consumeClampReport = consumeClampReport,
            )

        return listOfNotNull(trackerCooldown, repoCooldown).maxByOrNull { it.untilMonotonicMs }
    }

    private fun syncAllRepoProjectionsLocked(nowMonotonicMs: Long) {
        GITHUB_SLOT_RESOURCES.forEach { resource ->
            syncGithubSlotLocked(resource, nowMonotonicMs)
        }
        syncBackendRepoSlotLocked(nowMonotonicMs)
    }

    private fun syncGithubSlotLocked(
        resource: RateLimitResource,
        nowMonotonicMs: Long,
    ) {
        val current = rateLimitRepository.getRateLimit(resource)
        val slot = githubRepoSlots.getValue(resource)
        if (current == null) {
            slot.clear()
        } else {
            syncRepoSlotLocked(
                slot = slot,
                current = current,
                originGenerationSuffix = credentialTracker.githubCredentialSuffix(),
                maxCooldownMs = RateLimitDurationResolver.GITHUB_MAX_COOLDOWN_MS,
                nowMonotonicMs = nowMonotonicMs,
            )
        }
    }

    private fun syncBackendRepoSlotLocked(nowMonotonicMs: Long) {
        val current = rateLimitRepository.getRateLimit(RateLimitResource.BACKEND)
        if (current == null) {
            backendRepoSlot.clear()
        } else {
            syncRepoSlotLocked(
                slot = backendRepoSlot,
                current = current,
                originGenerationSuffix = BACKEND_GROUP,
                maxCooldownMs = RateLimitDurationResolver.OTHER_MAX_COOLDOWN_MS,
                nowMonotonicMs = nowMonotonicMs,
            )
        }
    }

    private fun syncRepoSlotLocked(
        slot: CachedCooldownSlot,
        current: RateLimitInfo,
        originGenerationSuffix: String,
        maxCooldownMs: Long,
        nowMonotonicMs: Long,
    ) {
        if (current == slot.lastInfo) return
        slot.lastInfo = current
        slot.originGenerationSuffix = originGenerationSuffix
        slot.clampReported = false
        if (!current.isExhausted) {
            slot.untilMonotonicMs = null
            slot.wasClamped = false
            slot.clampReason = null
            return
        }
        val resolved =
            RateLimitDurationResolver.resolve(
                retryAfterHeader = current.retryAfterHeader,
                retryAfterSeconds = current.retryAfterSeconds,
                resetEpochSeconds = current.resetTimestamp.takeIf { it > 0L },
                httpDateHeader = current.serverDateHeader,
                localWallNowMs = monotonicClock.wallNowMs(),
                maxCooldownMs = maxCooldownMs,
            )
        slot.untilMonotonicMs = nowMonotonicMs + resolved.durationMs
        slot.wasClamped = resolved.wasClamped
        slot.clampReason = resolved.clampReason
    }

    private fun syncBackendTrackerProjectionLocked(
        snapshot: BackendRateLimitTracker.Snapshot,
        nowMonotonicMs: Long,
    ) {
        if (snapshot == lastBackendSnapshot) return
        lastBackendSnapshot = snapshot
        backendTrackerSlot.clampReported = false
        val limited = snapshot.isRateLimited || (snapshot.remaining != null && snapshot.remaining <= 0)
        if (!limited) {
            backendTrackerSlot.untilMonotonicMs = null
            backendTrackerSlot.wasClamped = false
            backendTrackerSlot.clampReason = null
            return
        }
        val wallNow = monotonicClock.wallNowMs()
        val recordedWall = snapshot.recordedAtEpochMs ?: wallNow
        val resolved =
            RateLimitDurationResolver.resolve(
                retryAfterHeader = snapshot.retryAfterHeader,
                resetEpochSeconds = snapshot.resetEpochSec,
                httpDateHeader = snapshot.httpDateHeader,
                localWallNowMs = recordedWall,
                maxCooldownMs = RateLimitDurationResolver.OTHER_MAX_COOLDOWN_MS,
            )
        val elapsedSinceRecord = (wallNow - recordedWall).coerceAtLeast(0L)
        val remaining = (resolved.durationMs - elapsedSinceRecord).coerceAtLeast(0L)
        backendTrackerSlot.untilMonotonicMs = if (remaining > 0L) nowMonotonicMs + remaining else null
        backendTrackerSlot.wasClamped = resolved.wasClamped
        backendTrackerSlot.clampReason = resolved.clampReason
    }

    private fun githubResourceForCredentialGroup(credentialGroup: String): RateLimitResource? =
        when {
            credentialGroup.startsWith(GITHUB_CORE_PREFIX) -> RateLimitResource.CORE
            credentialGroup.startsWith(GITHUB_SEARCH_PREFIX) -> RateLimitResource.SEARCH
            credentialGroup.startsWith(GITHUB_GRAPHQL_PREFIX) -> RateLimitResource.GRAPHQL
            else -> null
        }

    private class CachedCooldownSlot {
        var lastInfo: RateLimitInfo? = null
        var originGenerationSuffix: String? = null
        var untilMonotonicMs: Long? = null
        var wasClamped: Boolean = false
        var clampReason: String? = null
        var clampReported: Boolean = false

        fun clear() {
            lastInfo = null
            originGenerationSuffix = null
            untilMonotonicMs = null
            wasClamped = false
            clampReason = null
            clampReported = false
        }

        fun toActiveCooldown(
            nowMonotonicMs: Long,
            isAccountScoped: Boolean,
            consumeClampReport: Boolean = true,
        ): ActiveCooldown? =
            untilMonotonicMs?.takeIf { nowMonotonicMs < it }?.let { until ->
                val newlyClamped = wasClamped && !clampReported
                if (newlyClamped && consumeClampReport) clampReported = true
                ActiveCooldown(
                    untilMonotonicMs = until,
                    remainingMs = until - nowMonotonicMs,
                    isAccountScoped = isAccountScoped,
                    wasClamped = wasClamped,
                    clampReason = clampReason,
                    newlyObservedClamp = newlyClamped && consumeClampReport,
                )
            }
    }

    private companion object {
        const val GITHUB_API_HOST = "api.github.com"
        const val GITHUB_CORE_PREFIX = "github-core:"
        const val GITHUB_SEARCH_PREFIX = "github-search:"
        const val GITHUB_GRAPHQL_PREFIX = "github-graphql:"
        const val BACKEND_GROUP = "backend"
        const val AUTH_MARKER = ":auth#"
        const val ANON_TOKEN = "anon"
        val GITHUB_SLOT_RESOURCES =
            listOf(
                RateLimitResource.CORE,
                RateLimitResource.SEARCH,
                RateLimitResource.GRAPHQL,
            )
    }
}
