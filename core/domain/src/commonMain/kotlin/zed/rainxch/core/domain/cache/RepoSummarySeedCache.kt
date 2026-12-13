package zed.rainxch.core.domain.cache

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import zed.rainxch.core.domain.model.account.github.GithubRepoSummary

// Bounded in-memory seed handoff so navigating from Feed/Charts/Search into Details renders
// the full header on frame 0 without waiting for a repository summary round-trip.
object RepoSummarySeedCache {
    private const val MAX_ENTRIES = 128

    private data class Snapshot(
        val byId: LinkedHashMap<Long, GithubRepoSummary> = LinkedHashMap(),
        val bySlug: LinkedHashMap<String, GithubRepoSummary> = LinkedHashMap(),
    )

    private val state = MutableStateFlow(Snapshot())

    fun put(repo: GithubRepoSummary) {
        val slug = slugKey(repo.owner.login, repo.name, repo.sourceHost)
        state.update { current ->
            val nextById = LinkedHashMap(current.byId)
            val nextBySlug = LinkedHashMap(current.bySlug)
            if (repo.id > 0L) {
                nextById.remove(repo.id)
                nextById[repo.id] = repo
                trimToLimit(nextById)
            }
            if (slug != null) {
                nextBySlug.remove(slug)
                nextBySlug[slug] = repo
                trimToLimit(nextBySlug)
            }
            Snapshot(byId = nextById, bySlug = nextBySlug)
        }
    }

    fun peek(
        id: Long,
        owner: String?,
        name: String?,
        sourceHost: String? = null,
    ): GithubRepoSummary? {
        val current = state.value
        val bySlug = slugKey(owner, name, sourceHost)?.let { current.bySlug[it] }
        return bySlug ?: current.byId[id].takeIf { id > 0L }
    }

    fun clear() {
        state.value = Snapshot()
    }

    private fun slugKey(
        owner: String?,
        name: String?,
        sourceHost: String?,
    ): String? {
        val o = owner?.trim()?.lowercase().orEmpty()
        val n = name?.trim()?.lowercase().orEmpty()
        if (o.isEmpty() || n.isEmpty()) return null
        val host = sourceHost?.trim()?.lowercase().orEmpty()
        return "$host:$o/$n"
    }

    private fun <K> trimToLimit(map: LinkedHashMap<K, GithubRepoSummary>) {
        while (map.size > MAX_ENTRIES) {
            val oldest =
                map.entries
                    .iterator()
                    .next()
                    .key
            map.remove(oldest)
        }
    }
}
