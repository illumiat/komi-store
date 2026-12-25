package zed.rainxch.feed.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import zed.rainxch.core.domain.model.repository.DiscoveryPlatform
import zed.rainxch.core.domain.model.repository.FeedCategory
import zed.rainxch.core.presentation.components.GatewayAccessNoticeBanner
import zed.rainxch.core.presentation.components.adaptive.rememberIsWideShell
import zed.rainxch.core.presentation.components.bars.LocalTabCardSlot
import zed.rainxch.core.presentation.components.buttons.KomiButton
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.buttons.KomiIconButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiSegmented
import zed.rainxch.core.presentation.components.buttons.KomiSegmentedItem
import zed.rainxch.core.presentation.components.cards.DiscoveryRepoCard
import zed.rainxch.core.presentation.components.cards.KomiRepoCardFeed
import zed.rainxch.core.presentation.components.discovery.DiscoveryChip
import zed.rainxch.core.presentation.components.discovery.DiscoveryFeed
import zed.rainxch.core.presentation.components.discovery.DiscoveryFeedStatus
import zed.rainxch.core.presentation.components.discovery.DiscoveryPlatformButton
import zed.rainxch.core.presentation.components.discovery.DiscoveryPlatformPicker
import zed.rainxch.core.presentation.components.discovery.DiscoverySearchButton
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.overlays.KomiToastState
import zed.rainxch.core.presentation.components.overlays.rememberKomiToastState
import zed.rainxch.core.presentation.components.progress.KomiCircularProgress
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.components.surfaces.KomiSurface
import zed.rainxch.core.presentation.components.surfaces.KomiSurfaceElevation
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.layout.EXPLORE_GRID_HORIZONTAL_PAD
import zed.rainxch.core.presentation.layout.EXPLORE_STAGE_MAX_WIDTH
import zed.rainxch.core.presentation.layout.withoutBottom
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.locals.LocalSceneTicket
import zed.rainxch.core.presentation.model.toUi
import zed.rainxch.core.presentation.spacing.Spacing
import zed.rainxch.core.presentation.testing.KomiTestTags
import zed.rainxch.core.presentation.utils.ObserveAsEvents
import zed.rainxch.core.presentation.utils.formatIsoDateOrRaw
import zed.rainxch.core.presentation.utils.toLabel
import zed.rainxch.core.presentation.utils.toUi
import zed.rainxch.feed.domain.model.ReleaseFeedItem
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.explore_tab_charts
import zed.rainxch.githubstore.core.presentation.res.explore_tab_discover
import zed.rainxch.githubstore.core.presentation.res.explore_tab_following
import zed.rainxch.githubstore.core.presentation.res.feed_empty_reset
import zed.rainxch.githubstore.core.presentation.res.feed_empty_subtitle
import zed.rainxch.githubstore.core.presentation.res.feed_empty_title

private const val EXPLORE_SEG_DISCOVER = "discover"
private const val EXPLORE_SEG_CHARTS = "charts"
private const val EXPLORE_SEG_FOLLOWING = "following"
private const val FEED_KEY_PREFIX = "feed_"

@Composable
fun FeedRoot(
    onNavigateToDetails: (repoId: Long) -> Unit,
    onNavigateToSearch: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onNavigateToCharts: (() -> Unit)? = null,
    onNavigateToAuthentication: (() -> Unit)? = null,
    onOpenRoutingSettings: (() -> Unit)? = null,
    viewModel: FeedViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toastState = rememberKomiToastState()
    val listState = rememberLazyStaggeredGridState()
    val followingListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    DisposableEffect(viewModel) {
        viewModel.onSceneVisible()
        onDispose { viewModel.onSceneInvisible() }
    }

    ObserveFeedVisibleIds(listState = listState, onVisibleIds = { ids ->
        viewModel.onAction(FeedAction.OnVisibleRepoIdsChanged(ids))
    })

    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is FeedEvent.OnMessage -> toastState.show(event.message)
            FeedEvent.OnScrollToTop -> coroutineScope.launch { listState.scrollToItem(0) }
        }
    }

    CompositionLocalProvider(LocalSceneTicket provides viewModel.sceneTicket) {
        FeedScreen(
            state = state,
            toastState = toastState,
            listState = listState,
            followingListState = followingListState,
            onNavigateToCharts = onNavigateToCharts,
            onNavigateToAuthentication = onNavigateToAuthentication,
            onOpenRoutingSettings = onOpenRoutingSettings,
            onAction = { action ->
                when (action) {
                    FeedAction.OnSearchClick -> onNavigateToSearch()
                    FeedAction.OnProfileClick -> onNavigateToProfile()
                    is FeedAction.OnRepoClick -> onNavigateToDetails(action.repo.id)
                    else -> viewModel.onAction(action)
                }
            },
        )
    }
}

@Composable
fun ObserveFeedVisibleIds(
    listState: LazyStaggeredGridState,
    onVisibleIds: (Set<Long>) -> Unit,
) {
    LaunchedEffect(listState) {
        snapshotFlow {
            if (listState.isScrollInProgress) {
                emptySet()
            } else {
                listState.layoutInfo.visibleItemsInfo
                    .mapNotNull { info ->
                        (info.key as? String)?.removePrefix(FEED_KEY_PREFIX)?.toLongOrNull()
                    }.toSet()
            }
        }.distinctUntilChanged().collect { ids ->
            if (ids.isNotEmpty()) {
                onVisibleIds(ids)
            }
        }
    }
}

// Scaffold-free feed pane hosted inside ExploreHubRoot so switching between Discover, Charts,
// and Following preserves each tab's independent scroll state without tearing down KomiScaffold.
@Suppress("LongParameterList")
@Composable
fun FeedPaneContent(
    state: FeedState,
    mode: FeedMode,
    listState: LazyStaggeredGridState,
    followingListState: LazyListState,
    bottomInset: Dp,
    onNavigateToAuthentication: (() -> Unit)?,
    onOpenRoutingSettings: (() -> Unit)?,
    onAction: (FeedAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chips = state.categories.map { DiscoveryChip(id = it.name, label = it.toLabel()) }.toImmutableList()

    Column(modifier = modifier.fillMaxSize()) {
        state.accessNotice?.let { notice ->
            KomiStageRail(maxWidth = EXPLORE_STAGE_MAX_WIDTH, horizontalPadding = EXPLORE_GRID_HORIZONTAL_PAD) {
                GatewayAccessNoticeBanner(
                    notice = notice.toUi(),
                    onSignInClick = onNavigateToAuthentication,
                    onRetryClick = { onAction(FeedAction.OnRetry) },
                    onOpenRoutingSettingsClick = onOpenRoutingSettings,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }

        if (mode == FeedMode.FOLLOWING) {
            ReleaseFeedList(
                items = state.releaseFeedItems,
                listState = followingListState,
                isLoading = state.releaseFeedLoading,
                requiresSignIn = state.releaseFeedRequiresSignIn,
                errorMessage = state.releaseFeedError,
                bottomInset = bottomInset,
                onSignIn = onNavigateToAuthentication,
                onRetry = { onAction(FeedAction.OnRetry) },
                onOpenRepo = { item -> onAction(FeedAction.OnRepoClick(item.repository.toUi())) },
                modifier = Modifier.weight(1f),
            )
        } else {
            DiscoveryFeed(
                chips = chips,
                selectedChip = state.selectedCategory.name,
                status =
                    DiscoveryFeedStatus(
                        isLoading = state.isLoading,
                        isRefreshing = state.isRefreshing,
                        isLoadingMore = state.isLoadingMore,
                        hasMore = state.hasMore,
                        isEmpty = state.repos.isEmpty(),
                        errorMessage = state.errorMessage,
                        isOffline = state.isOffline,
                    ),
                listState = listState,
                gridLayout = state.isGridLayout,
                bottomInset = bottomInset,
                onSelectChip = { id -> onAction(FeedAction.OnCategorySelected(FeedCategory.valueOf(id))) },
                onRefresh = { onAction(FeedAction.OnRefresh) },
                onRetry = { onAction(FeedAction.OnRetry) },
                onLoadMore = { onAction(FeedAction.OnLoadMore) },
                modifier = Modifier.weight(1f),
                empty = {
                    FeedEmpty(
                        category = state.selectedCategory,
                        platform = state.selectedPlatform,
                        onReset = { onAction(FeedAction.OnResetFilters) },
                    )
                },
            ) {
                items(
                    state.repos,
                    key = { card -> "$FEED_KEY_PREFIX${card.repository.id}" },
                ) { card ->
                    DiscoveryRepoCard(
                        discoveryRepositoryUi = card,
                        descriptionOverride = state.translatedDescriptions[card.repository.id],
                        onClick = { onAction(FeedAction.OnRepoClick(card.repository)) },
                        onShareClick = { onAction(FeedAction.OnShareClick(card.repository)) },
                        onToggleFavourite = { onAction(FeedAction.OnToggleFavourite(card.repository)) },
                        onToggleStar = { onAction(FeedAction.OnToggleStar(card.repository)) },
                        onHideClick = { onAction(FeedAction.OnHideRepository(card.repository)) },
                        onToggleSeen = {
                            if (card.isSeen) {
                                onAction(FeedAction.OnMarkAsUnseen(card.repository.id))
                            } else {
                                onAction(FeedAction.OnMarkAsSeen(card.repository))
                            }
                        },
                        feed = if (state.isGridLayout) KomiRepoCardFeed.Plain else KomiRepoCardFeed.Release,
                        compact = state.isGridLayout,
                        modifier = Modifier.fillMaxWidth().animateItem(),
                    )
                }
            }
        }
    }

    if (state.isPlatformPickerVisible) {
        DiscoveryPlatformPicker(
            selected = state.selectedPlatform,
            onSelect = { onAction(FeedAction.OnPlatformSelected(it)) },
            onDismiss = { onAction(FeedAction.OnPlatformPickerDismiss) },
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun FeedScreen(
    state: FeedState,
    toastState: KomiToastState,
    listState: LazyStaggeredGridState,
    followingListState: LazyListState,
    onNavigateToCharts: (() -> Unit)?,
    onNavigateToAuthentication: (() -> Unit)?,
    onOpenRoutingSettings: (() -> Unit)?,
    onAction: (FeedAction) -> Unit,
) {
    val isWideShell = rememberIsWideShell()
    val selectedSegment = if (state.mode == FeedMode.FOLLOWING) EXPLORE_SEG_FOLLOWING else EXPLORE_SEG_DISCOVER
    val segments =
        persistentListOf(
            KomiSegmentedItem(value = EXPLORE_SEG_DISCOVER, title = stringResource(Res.string.explore_tab_discover)),
            KomiSegmentedItem(value = EXPLORE_SEG_CHARTS, title = stringResource(Res.string.explore_tab_charts)),
            KomiSegmentedItem(value = EXPLORE_SEG_FOLLOWING, title = stringResource(Res.string.explore_tab_following)),
        )

    KomiScaffold(
        modifier = Modifier.testTag(KomiTestTags.SCREEN_EXPLORE),
        topBar = {
            KomiStageRail(
                maxWidth = EXPLORE_STAGE_MAX_WIDTH,
                horizontalPadding = EXPLORE_GRID_HORIZONTAL_PAD,
                modifier = Modifier.statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    KomiSegmented(
                        selected = selectedSegment,
                        items = segments,
                        size = KomiIconButtonSize.Sm,
                        onSelect = { seg ->
                            when (seg) {
                                EXPLORE_SEG_DISCOVER -> onAction(FeedAction.OnModeSelected(FeedMode.DISCOVER))
                                EXPLORE_SEG_CHARTS -> onNavigateToCharts?.invoke()
                                EXPLORE_SEG_FOLLOWING -> onAction(FeedAction.OnModeSelected(FeedMode.FOLLOWING))
                            }
                        },
                    )
                    Spacer(Modifier.weight(1f))
                    if (!isWideShell && LocalTabCardSlot.current == null) {
                        DiscoverySearchButton(onClick = { onAction(FeedAction.OnSearchClick) })
                    }
                    DiscoveryPlatformButton(
                        platform = state.selectedPlatform,
                        onClick = { onAction(FeedAction.OnPlatformPickerOpen) },
                    )
                }
            }
        },
        toastState = toastState,
    ) { innerPadding ->
        FeedPaneContent(
            state = state,
            mode = state.mode,
            listState = listState,
            followingListState = followingListState,
            bottomInset = innerPadding.calculateBottomPadding(),
            onNavigateToAuthentication = onNavigateToAuthentication,
            onOpenRoutingSettings = onOpenRoutingSettings,
            onAction = onAction,
            modifier = Modifier.padding(innerPadding.withoutBottom()),
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun ReleaseFeedList(
    items: ImmutableList<ReleaseFeedItem>,
    listState: LazyListState,
    isLoading: Boolean,
    requiresSignIn: Boolean,
    errorMessage: String?,
    bottomInset: Dp,
    onSignIn: (() -> Unit)?,
    onRetry: () -> Unit,
    onOpenRepo: (ReleaseFeedItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    when {
        isLoading && items.isEmpty() -> {
            Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                KomiCircularProgress(modifier = Modifier.size(28.dp))
            }
        }

        requiresSignIn -> {
            Box(modifier = modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    KomiText(text = "登录后查看星标仓库最新发版", role = KomiTextRole.SectionTitle, textAlign = TextAlign.Center)
                    if (onSignIn != null) {
                        KomiButton(onClick = onSignIn, label = "去登录", variant = KomiButtonVariant.Primary)
                    }
                }
            }
        }

        errorMessage != null && items.isEmpty() -> {
            Box(modifier = modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    KomiText(text = errorMessage, role = KomiTextRole.Body, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                    KomiButton(onClick = onRetry, label = "重试", variant = KomiButtonVariant.Outline)
                }
            }
        }

        items.isEmpty() -> {
            Box(modifier = modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                KomiText(text = "暂无关注仓库发版动态", role = KomiTextRole.Body, color = colors.onSurfaceVariant)
            }
        }

        else -> {
            LazyColumn(
                state = listState,
                modifier = modifier.fillMaxWidth(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp + bottomInset),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items, key = { "rel_${it.repository.id}_${it.tagName}" }) { item ->
                    KomiStageRail(maxWidth = EXPLORE_STAGE_MAX_WIDTH, horizontalPadding = EXPLORE_GRID_HORIZONTAL_PAD) {
                        KomiSurface(
                            elevation = KomiSurfaceElevation.Card,
                            onClick = { onOpenRepo(item) },
                            contentPadding = PaddingValues(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    KomiText(
                                        text = item.repository.fullName,
                                        role = KomiTextRole.CardTitle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    KomiText(text = item.tagName, role = KomiTextRole.Label, color = colors.primary)
                                }
                                item.releaseName?.takeIf { it.isNotBlank() }?.let { title ->
                                    KomiText(text = title, role = KomiTextRole.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                KomiText(
                                    text = formatIsoDateOrRaw(item.publishedAt),
                                    role = KomiTextRole.Caption,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedEmpty(
    category: FeedCategory,
    platform: DiscoveryPlatform,
    onReset: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KomiText(
                text = stringResource(Res.string.feed_empty_title),
                role = KomiTextRole.SectionTitle,
                textAlign = TextAlign.Center,
            )

            KomiText(
                text =
                    stringResource(
                        Res.string.feed_empty_subtitle,
                        category.toLabel(),
                        platform.toLabel(),
                    ),
                role = KomiTextRole.Body,
                color = LocalPersonality.current.colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            KomiButton(
                onClick = onReset,
                label = stringResource(Res.string.feed_empty_reset),
                variant = KomiButtonVariant.Outline,
            )
        }
    }
}
