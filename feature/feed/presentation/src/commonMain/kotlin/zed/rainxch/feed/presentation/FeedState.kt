package zed.rainxch.feed.presentation

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import zed.rainxch.core.domain.model.repository.DiscoveryPlatform
import zed.rainxch.core.domain.model.repository.FeedCategory
import zed.rainxch.core.domain.scheduling.GatewayAccessNotice
import zed.rainxch.core.presentation.model.DiscoveryRepositoryUi
import zed.rainxch.feed.domain.model.ReleaseFeedItem

enum class FeedMode {
    DISCOVER,
    FOLLOWING,
}

@Immutable
data class FeedState(
    val mode: FeedMode = FeedMode.DISCOVER,
    val repos: ImmutableList<DiscoveryRepositoryUi> = persistentListOf(),
    val categories: ImmutableList<FeedCategory> = FeedCategory.entries.toImmutableList(),
    val selectedCategory: FeedCategory = FeedCategory.All,
    val selectedPlatform: DiscoveryPlatform = DiscoveryPlatform.All,
    val isPlatformPickerVisible: Boolean = false,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val isOffline: Boolean = false,
    val errorMessage: String? = null,
    val accessNotice: GatewayAccessNotice? = null,
    val isGridLayout: Boolean = false,
    val releaseFeedItems: ImmutableList<ReleaseFeedItem> = persistentListOf(),
    val releaseFeedLoading: Boolean = false,
    val releaseFeedRequiresSignIn: Boolean = false,
    val releaseFeedError: String? = null,
    val translatedDescriptions: ImmutableMap<Long, String> = persistentMapOf(),
)
