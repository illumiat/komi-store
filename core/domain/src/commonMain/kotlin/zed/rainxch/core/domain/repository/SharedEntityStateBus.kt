package zed.rainxch.core.domain.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import zed.rainxch.core.domain.model.account.HostNames
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch

data class RepoEntityKey(
    val sourceHost: String?,
    val owner: String,
    val repo: String,
) {
    companion object {
        fun of(
            sourceHost: String?,
            owner: String,
            repo: String,
        ): RepoEntityKey {
            val normalizedHost =
                sourceHost
                    ?.let(HostNames::normalize)
                    ?.takeIf { it.isNotEmpty() && it != "github.com" }
            return RepoEntityKey(
                sourceHost = normalizedHost,
                owner = owner.trim().lowercase(),
                repo = repo.trim().lowercase(),
            )
        }
    }
}

data class OptimisticStarOverride(
    val isStarred: Boolean,
    val stargazersCount: Int,
    val mutationSeq: Long,
)

@OptIn(ExperimentalAtomicApi::class)
class SharedEntityStateBus {
    private val seqCounter = AtomicLong(0L)
    private val _starOverrides = MutableStateFlow<Map<RepoEntityKey, OptimisticStarOverride>>(emptyMap())
    val starOverrides: StateFlow<Map<RepoEntityKey, OptimisticStarOverride>> = _starOverrides.asStateFlow()

    fun currentOverride(key: RepoEntityKey): OptimisticStarOverride? = _starOverrides.value[key]

    fun applyOptimisticStar(
        key: RepoEntityKey,
        isStarred: Boolean,
        stargazersCount: Int,
    ): OptimisticStarOverride {
        val next =
            OptimisticStarOverride(
                isStarred = isStarred,
                stargazersCount = stargazersCount.coerceAtLeast(0),
                mutationSeq = seqCounter.incrementAndFetch(),
            )
        _starOverrides.update { current -> current + (key to next) }
        return next
    }

    fun confirmStar(
        key: RepoEntityKey,
        mutationSeq: Long,
        isStarred: Boolean,
        stargazersCount: Int,
    ): Boolean {
        var confirmed = false
        _starOverrides.update { current ->
            val active = current[key]
            if (active != null && active.mutationSeq == mutationSeq) {
                confirmed = true
                current +
                    (
                        key to
                            active.copy(
                                isStarred = isStarred,
                                stargazersCount = stargazersCount.coerceAtLeast(0),
                            )
                    )
            } else {
                current
            }
        }
        return confirmed
    }

    fun rollbackIfLatest(
        key: RepoEntityKey,
        mutationSeq: Long,
        previous: OptimisticStarOverride?,
    ): Boolean {
        var rolledBack = false
        _starOverrides.update { current ->
            val active = current[key]
            if (active != null && active.mutationSeq == mutationSeq) {
                rolledBack = true
                if (previous != null) current + (key to previous) else current - key
            } else {
                current
            }
        }
        return rolledBack
    }

    fun clear() {
        _starOverrides.value = emptyMap()
    }
}
