package zed.rainxch.core.domain.navigation

data class KomiLinkContext(
    val sourceHost: String? = null,
    val owner: String,
    val repo: String,
    val defaultBranch: String = "main",
)

sealed interface KomiResolvedTarget {
    data class Repository(
        val sourceHost: String?,
        val owner: String,
        val repo: String,
    ) : KomiResolvedTarget

    data class Release(
        val sourceHost: String?,
        val owner: String,
        val repo: String,
        val tag: String,
    ) : KomiResolvedTarget

    data class Issue(
        val sourceHost: String?,
        val owner: String,
        val repo: String,
        val number: Int,
    ) : KomiResolvedTarget

    data class PullRequest(
        val sourceHost: String?,
        val owner: String,
        val repo: String,
        val number: Int,
    ) : KomiResolvedTarget

    data class CodePath(
        val sourceHost: String?,
        val owner: String,
        val repo: String,
        val ref: String,
        val path: String,
        val isTree: Boolean,
    ) : KomiResolvedTarget

    data class ExternalBrowser(
        val url: String,
    ) : KomiResolvedTarget
}
