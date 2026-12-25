package zed.rainxch.feed.domain.model

import zed.rainxch.core.domain.model.account.github.GithubRepoSummary

data class ReleaseFeedAsset(
    val name: String,
    val downloadUrl: String,
    val size: Long,
)

data class ReleaseFeedItem(
    val repository: GithubRepoSummary,
    val tagName: String,
    val releaseName: String?,
    val publishedAt: String,
    val isPrerelease: Boolean,
    val assets: List<ReleaseFeedAsset> = emptyList(),
)

data class ReleaseFeedPage(
    val items: List<ReleaseFeedItem>,
    val requiresSignIn: Boolean = false,
    val fromCache: Boolean = false,
)
