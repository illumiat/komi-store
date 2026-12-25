package zed.rainxch.feed.domain.repository

import zed.rainxch.core.domain.model.repository.DiscoveryPlatform
import zed.rainxch.feed.domain.model.FeedPage
import zed.rainxch.feed.domain.model.ReleaseFeedPage

interface FeedRepository {
    suspend fun getFeed(
        platform: DiscoveryPlatform,
        page: Int,
        forceRefresh: Boolean = false,
    ): Result<FeedPage>

    suspend fun getFollowingReleaseFeed(forceRefresh: Boolean = false): Result<ReleaseFeedPage> =
        Result.success(ReleaseFeedPage(emptyList()))
}
