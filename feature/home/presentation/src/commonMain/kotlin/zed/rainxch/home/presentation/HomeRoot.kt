package zed.rainxch.home.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import zed.rainxch.core.presentation.components.GatewayAccessNoticeBanner
import zed.rainxch.core.presentation.components.adaptive.rememberIsWideShell
import zed.rainxch.core.presentation.components.bars.LocalTabCardSlot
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
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.layout.EXPLORE_GRID_HORIZONTAL_PAD
import zed.rainxch.core.presentation.layout.EXPLORE_STAGE_MAX_WIDTH
import zed.rainxch.core.presentation.layout.withoutBottom
import zed.rainxch.core.presentation.locals.LocalSceneTicket
import zed.rainxch.core.presentation.model.toUi
import zed.rainxch.core.presentation.spacing.Spacing
import zed.rainxch.core.presentation.utils.ObserveAsEvents
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.explore_tab_charts
import zed.rainxch.githubstore.core.presentation.res.explore_tab_discover
import zed.rainxch.githubstore.core.presentation.res.explore_tab_following
import zed.rainxch.githubstore.core.presentation.res.home_chart_popular
import zed.rainxch.githubstore.core.presentation.res.home_chart_releases
import zed.rainxch.githubstore.core.presentation.res.home_chart_trending
import zed.rainxch.home.presentation.components.RepositoryActionsSheet
import zed.rainxch.home.presentation.model.ChartTab
import zed.rainxch.home.presentation.model.toDiscoveryUi

private const val HOME_SEG_DISCOVER = "discover"
private const val HOME_SEG_CHARTS = "charts"
private const val HOME_SEG_FOLLOWING = "following"

@Composable
fun HomeRoot(
    onNavigateToSearch: () -> Unit,
    onNavigateToDetails: (repoId: Long) -> Unit,
    onNavigateToExplore: (() -> Unit)? = null,
    onNavigateToAuthentication: (() -> Unit)? = null,
    onOpenRoutingSettings: (() -> Unit)? = null,
    viewModel: HomeViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyStaggeredGridState()
    val coroutineScope = rememberCoroutineScope()
    val toastState = rememberKomiToastState()

    DisposableEffect(viewModel) {
        viewModel.onSceneVisible()
        onDispose { viewModel.onSceneInvisible() }
    }

    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            HomeEvent.OnScrollToListTop -> {
                coroutineScope.launch {
                    listState.animateScrollToItem(0)
                }
            }

            is HomeEvent.OnMessage -> {
                toastState.show(event.message)
            }
        }
    }

    CompositionLocalProvider(LocalSceneTicket provides viewModel.sceneTicket) {
        HomeScreen(
            state = state,
            toastState = toastState,
            listState = listState,
            onNavigateToExplore = onNavigateToExplore,
            onNavigateToAuthentication = onNavigateToAuthentication,
            onOpenRoutingSettings = onOpenRoutingSettings,
            onAction = { action ->
                when (action) {
                    HomeAction.OnSearchClick -> onNavigateToSearch()
                    is HomeAction.OnRepoClick -> onNavigateToDetails(action.repo.id)
                    else -> viewModel.onAction(action)
                }
            },
        )
    }
}

// Scaffold-free charts pane hosted inside ExploreHubRoot so scroll state survives segment switches.
@Suppress("LongParameterList")
@Composable
fun ChartsPaneContent(
    state: HomeState,
    listState: LazyStaggeredGridState,
    bottomInset: Dp,
    onNavigateToAuthentication: (() -> Unit)?,
    onOpenRoutingSettings: (() -> Unit)?,
    onAction: (HomeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    val chips = ChartTab.entries.map { DiscoveryChip(id = it.name, label = it.label()) }.toImmutableList()

    Column(modifier = modifier.fillMaxSize()) {
        state.accessNotice?.let { notice ->
            KomiStageRail(maxWidth = EXPLORE_STAGE_MAX_WIDTH, horizontalPadding = EXPLORE_GRID_HORIZONTAL_PAD) {
                GatewayAccessNoticeBanner(
                    notice = notice.toUi(),
                    onSignInClick = onNavigateToAuthentication,
                    onRetryClick = { onAction(HomeAction.OnRetry) },
                    onOpenRoutingSettingsClick = onOpenRoutingSettings,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
        DiscoveryFeed(
            chips = chips,
            selectedChip = state.selectedChart.name,
            status =
                DiscoveryFeedStatus(
                    isLoading = state.isLoading,
                    isRefreshing = state.isRefreshing,
                    isLoadingMore = state.isLoadingMore,
                    hasMore = state.hasMore,
                    isEmpty = state.repos.isEmpty(),
                    errorMessage = state.errorMessage,
                ),
            listState = listState,
            gridLayout = state.isGridLayout,
            bottomInset = bottomInset,
            onSelectChip = { id -> onAction(HomeAction.OnChartSelected(ChartTab.valueOf(id))) },
            onRefresh = { onAction(HomeAction.OnRefresh) },
            onRetry = { onAction(HomeAction.OnRetry) },
            onLoadMore = { onAction(HomeAction.OnLoadMore) },
            modifier = Modifier.weight(1f),
        ) {
            itemsIndexed(
                items = state.repos,
                key = { _, card -> "chart_${card.id}" },
            ) { index, card ->
                DiscoveryRepoCard(
                    discoveryRepositoryUi = card.toDiscoveryUi(),
                    onClick = { onAction(HomeAction.OnRepoClick(card.rawRepository)) },
                    onShareClick = { onAction(HomeAction.OnShareClick(card.rawRepository)) },
                    onLongPress = { onAction(HomeAction.OnRepoLongClick(card.id)) },
                    rank = if (state.selectedChart == ChartTab.Popular) index + 1 else 1,
                    feed = state.selectedChart.toFeed(),
                    compact = state.isGridLayout,
                    modifier = Modifier.fillMaxWidth().animateItem(),
                )
            }
        }
    }

    if (state.isPlatformPopupVisible) {
        DiscoveryPlatformPicker(
            selected = state.selectedPlatform,
            onSelect = { onAction(HomeAction.OnPlatformSelected(it)) },
            onDismiss = { onAction(HomeAction.OnPlatformPopupDismiss) },
        )
    }

    state.actionSheetCard?.let { card ->
        RepositoryActionsSheet(
            repository = card.rawRepository,
            isSeen = card.isSeen,
            onDismiss = { onAction(HomeAction.OnActionSheetDismiss) },
            onShare = {
                onAction(HomeAction.OnActionSheetDismiss)
                onAction(HomeAction.OnShareClick(card.rawRepository))
            },
            onOpenOnGithub = {
                onAction(HomeAction.OnActionSheetDismiss)
                uriHandler.openUri(card.rawRepository.htmlUrl)
            },
            onToggleSeen = {
                onAction(HomeAction.OnActionSheetDismiss)
                if (card.isSeen) {
                    onAction(HomeAction.OnMarkAsUnseen(card.id))
                } else {
                    onAction(HomeAction.OnMarkAsSeen(card.rawRepository))
                }
            },
            onHide = {
                onAction(HomeAction.OnActionSheetDismiss)
                onAction(HomeAction.OnHideRepository(card.rawRepository))
            },
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun HomeScreen(
    state: HomeState,
    toastState: KomiToastState,
    listState: LazyStaggeredGridState,
    onNavigateToExplore: (() -> Unit)?,
    onNavigateToAuthentication: (() -> Unit)?,
    onOpenRoutingSettings: (() -> Unit)?,
    onAction: (HomeAction) -> Unit,
) {
    val isWideShell = rememberIsWideShell()
    val segments =
        persistentListOf(
            KomiSegmentedItem(value = HOME_SEG_DISCOVER, title = stringResource(Res.string.explore_tab_discover)),
            KomiSegmentedItem(value = HOME_SEG_CHARTS, title = stringResource(Res.string.explore_tab_charts)),
            KomiSegmentedItem(value = HOME_SEG_FOLLOWING, title = stringResource(Res.string.explore_tab_following)),
        )

    KomiScaffold(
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
                        selected = HOME_SEG_CHARTS,
                        items = segments,
                        size = KomiIconButtonSize.Sm,
                        onSelect = { seg ->
                            if (seg != HOME_SEG_CHARTS) onNavigateToExplore?.invoke()
                        },
                    )
                    Spacer(Modifier.weight(1f))
                    if (!isWideShell && LocalTabCardSlot.current == null) {
                        DiscoverySearchButton(onClick = { onAction(HomeAction.OnSearchClick) })
                    }
                    DiscoveryPlatformButton(
                        platform = state.selectedPlatform,
                        onClick = { onAction(HomeAction.OnPlatformPopupOpen) },
                    )
                }
            }
        },
        toastState = toastState,
    ) { innerPadding ->
        ChartsPaneContent(
            state = state,
            listState = listState,
            bottomInset = innerPadding.calculateBottomPadding(),
            onNavigateToAuthentication = onNavigateToAuthentication,
            onOpenRoutingSettings = onOpenRoutingSettings,
            onAction = onAction,
            modifier = Modifier.padding(innerPadding.withoutBottom()),
        )
    }
}

@Composable
private fun ChartTab.label(): String =
    stringResource(
        when (this) {
            ChartTab.Trending -> Res.string.home_chart_trending
            ChartTab.Releases -> Res.string.home_chart_releases
            ChartTab.Popular -> Res.string.home_chart_popular
        },
    )

private fun ChartTab.toFeed(): KomiRepoCardFeed =
    when (this) {
        ChartTab.Trending -> KomiRepoCardFeed.Trending
        ChartTab.Releases -> KomiRepoCardFeed.Release
        ChartTab.Popular -> KomiRepoCardFeed.Popular
    }
