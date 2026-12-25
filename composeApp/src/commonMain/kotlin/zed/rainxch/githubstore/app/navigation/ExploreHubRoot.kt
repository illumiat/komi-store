package zed.rainxch.githubstore.app.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import zed.rainxch.core.domain.model.appearance.ChromePlacement
import zed.rainxch.core.domain.model.repository.DiscoveryPlatform
import zed.rainxch.core.presentation.components.adaptive.rememberIsWideShell
import zed.rainxch.core.presentation.components.bars.KomiTopBar
import zed.rainxch.core.presentation.components.bars.LocalTabCardSlot
import zed.rainxch.core.presentation.components.buttons.KomiIconButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiSegmented
import zed.rainxch.core.presentation.components.buttons.KomiSegmentedItem
import zed.rainxch.core.presentation.components.discovery.DiscoveryPlatformButton
import zed.rainxch.core.presentation.components.discovery.DiscoverySearchButton
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.overlays.rememberKomiToastState
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.layout.EXPLORE_GRID_HORIZONTAL_PAD
import zed.rainxch.core.presentation.layout.EXPLORE_STAGE_MAX_WIDTH
import zed.rainxch.core.presentation.layout.withoutBottom
import zed.rainxch.core.presentation.locals.LocalChromePlacement
import zed.rainxch.core.presentation.locals.LocalIsContinuousResizing
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.locals.LocalSceneTicket
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.personality.model.KomiMotionSpecs
import zed.rainxch.core.presentation.spacing.Spacing
import zed.rainxch.core.presentation.testing.KomiTestTags
import zed.rainxch.core.presentation.utils.ObserveAsEvents
import zed.rainxch.feed.presentation.FeedAction
import zed.rainxch.feed.presentation.FeedEvent
import zed.rainxch.feed.presentation.FeedMode
import zed.rainxch.feed.presentation.FeedPaneContent
import zed.rainxch.feed.presentation.FeedState
import zed.rainxch.feed.presentation.FeedViewModel
import zed.rainxch.feed.presentation.ObserveFeedVisibleIds
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.explore_tab_charts
import zed.rainxch.githubstore.core.presentation.res.explore_tab_discover
import zed.rainxch.githubstore.core.presentation.res.explore_tab_following
import zed.rainxch.home.presentation.ChartsPaneContent
import zed.rainxch.home.presentation.HomeAction
import zed.rainxch.home.presentation.HomeEvent
import zed.rainxch.home.presentation.HomeState
import zed.rainxch.home.presentation.HomeViewModel

// Single top-level container uniting Discover, Charts, and Following under one persistent
// KomiScaffold with three independent scroll states and zero duplicate chrome across all modes.
@Suppress("LongParameterList")
@Composable
fun ExploreHubRoot(
    selectedTab: ExploreHubTab,
    onSelectTab: (ExploreHubTab) -> Unit,
    onNavigateToDetails: (repoId: Long) -> Unit,
    onNavigateToSearch: () -> Unit,
    onNavigateToProfile: () -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToAuthentication: (() -> Unit)? = null,
    onOpenRoutingSettings: (() -> Unit)? = null,
    feedViewModel: FeedViewModel = koinViewModel(),
    homeViewModel: HomeViewModel = koinViewModel(),
) {
    val feedState by feedViewModel.state.collectAsStateWithLifecycle()
    val homeState by homeViewModel.state.collectAsStateWithLifecycle()
    val toastState = rememberKomiToastState()
    val discoverGridState = rememberLazyStaggeredGridState()
    val chartsGridState = rememberLazyStaggeredGridState()
    val followingListState = rememberLazyListState()
    ObserveExploreHubEffects(
        selectedTab = selectedTab,
        feedEvents = feedViewModel.events,
        homeEvents = homeViewModel.events,
        discoverGridState = discoverGridState,
        chartsGridState = chartsGridState,
        toastState = toastState,
        onFeedAction = feedViewModel::onAction,
        onSetVisibleScene = { tab ->
            if (tab == ExploreHubTab.CHARTS) {
                homeViewModel.onSceneVisible()
            } else {
                feedViewModel.onSceneVisible()
            }
        },
        onScenesInvisible = {
            feedViewModel.onSceneInvisible()
            homeViewModel.onSceneInvisible()
        },
    )

    val isWideShell = rememberIsWideShell()
    val isBottomTabCard =
        LocalPersonality.current is ClassicPersonality &&
            !isWideShell &&
            LocalChromePlacement.current == ChromePlacement.BOTTOM &&
            LocalTabCardSlot.current != null
    val activePlatform = if (selectedTab == ExploreHubTab.CHARTS) homeState.selectedPlatform else feedState.selectedPlatform
    val onOpenPlatformPicker: () -> Unit = {
        if (selectedTab == ExploreHubTab.CHARTS) {
            homeViewModel.onAction(HomeAction.OnPlatformPopupOpen)
        } else {
            feedViewModel.onAction(FeedAction.OnPlatformPickerOpen)
        }
    }
    val activeTicket = if (selectedTab == ExploreHubTab.CHARTS) homeViewModel.sceneTicket else feedViewModel.sceneTicket

    CompositionLocalProvider(LocalSceneTicket provides activeTicket) {
        KomiScaffold(
            modifier = modifier.testTag(KomiTestTags.SCREEN_EXPLORE),
            topBar = {
                ExploreHubTopBar(
                    selectedTab = selectedTab,
                    onSelectTab = onSelectTab,
                    activePlatform = activePlatform,
                    isWideShell = isWideShell,
                    isBottomTabCard = isBottomTabCard,
                    onOpenPlatformPicker = onOpenPlatformPicker,
                    onNavigateToSearch = onNavigateToSearch,
                )
            },
            toastState = toastState,
        ) { innerPadding ->
            ExploreHubBody(
                selectedTab = selectedTab,
                feedState = feedState,
                homeState = homeState,
                discoverGridState = discoverGridState,
                chartsGridState = chartsGridState,
                followingListState = followingListState,
                bottomInset = innerPadding.calculateBottomPadding(),
                onNavigateToDetails = onNavigateToDetails,
                onNavigateToSearch = onNavigateToSearch,
                onNavigateToProfile = onNavigateToProfile,
                onNavigateToAuthentication = onNavigateToAuthentication,
                onOpenRoutingSettings = onOpenRoutingSettings,
                onFeedAction = feedViewModel::onAction,
                onHomeAction = homeViewModel::onAction,
                modifier = Modifier.fillMaxSize().padding(innerPadding.withoutBottom()),
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ObserveExploreHubEffects(
    selectedTab: ExploreHubTab,
    feedEvents: kotlinx.coroutines.flow.Flow<FeedEvent>,
    homeEvents: kotlinx.coroutines.flow.Flow<HomeEvent>,
    discoverGridState: LazyStaggeredGridState,
    chartsGridState: LazyStaggeredGridState,
    toastState: zed.rainxch.core.presentation.components.overlays.KomiToastState,
    onFeedAction: (FeedAction) -> Unit,
    onSetVisibleScene: (ExploreHubTab) -> Unit,
    onScenesInvisible: () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val currentOnFeedAction by rememberUpdatedState(onFeedAction)
    val currentOnSetVisibleScene by rememberUpdatedState(onSetVisibleScene)
    val currentOnScenesInvisible by rememberUpdatedState(onScenesInvisible)

    LaunchedEffect(selectedTab) {
        when (selectedTab) {
            ExploreHubTab.DISCOVER -> currentOnFeedAction(FeedAction.OnModeSelected(FeedMode.DISCOVER))
            ExploreHubTab.FOLLOWING -> currentOnFeedAction(FeedAction.OnModeSelected(FeedMode.FOLLOWING))
            ExploreHubTab.CHARTS -> Unit
        }
    }

    DisposableEffect(selectedTab) {
        currentOnSetVisibleScene(selectedTab)
        onDispose {
            currentOnScenesInvisible()
        }
    }

    ObserveFeedVisibleIds(
        listState = discoverGridState,
        onVisibleIds = { ids ->
            if (selectedTab == ExploreHubTab.DISCOVER) {
                currentOnFeedAction(FeedAction.OnVisibleRepoIdsChanged(ids))
            }
        },
    )

    ObserveAsEvents(feedEvents) { event ->
        when (event) {
            is FeedEvent.OnMessage -> toastState.show(event.message)
            FeedEvent.OnScrollToTop -> coroutineScope.launch { discoverGridState.scrollToItem(0) }
        }
    }

    ObserveAsEvents(homeEvents) { event ->
        when (event) {
            is HomeEvent.OnMessage -> toastState.show(event.message)
            HomeEvent.OnScrollToListTop -> coroutineScope.launch { chartsGridState.animateScrollToItem(0) }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ExploreHubTopBar(
    selectedTab: ExploreHubTab,
    onSelectTab: (ExploreHubTab) -> Unit,
    activePlatform: DiscoveryPlatform,
    isWideShell: Boolean,
    isBottomTabCard: Boolean,
    onOpenPlatformPicker: () -> Unit,
    onNavigateToSearch: () -> Unit,
) {
    val segments =
        persistentListOf(
            KomiSegmentedItem(value = ExploreHubTab.DISCOVER, title = stringResource(Res.string.explore_tab_discover)),
            KomiSegmentedItem(value = ExploreHubTab.CHARTS, title = stringResource(Res.string.explore_tab_charts)),
            KomiSegmentedItem(value = ExploreHubTab.FOLLOWING, title = stringResource(Res.string.explore_tab_following)),
        )
    if (isBottomTabCard) {
        KomiTopBar(
            title = "",
            search = {
                KomiSegmented(
                    selected = selectedTab,
                    items = segments,
                    size = KomiIconButtonSize.Sm,
                    onSelect = onSelectTab,
                )
            },
            actions = {
                DiscoveryPlatformButton(
                    platform = activePlatform,
                    onClick = onOpenPlatformPicker,
                    compact = true,
                )
                DiscoverySearchButton(onClick = onNavigateToSearch)
            },
        )
    } else {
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
                    selected = selectedTab,
                    items = segments,
                    size = KomiIconButtonSize.Sm,
                    onSelect = onSelectTab,
                )
                Spacer(Modifier.weight(1f))
                if (!isWideShell) {
                    DiscoverySearchButton(onClick = onNavigateToSearch)
                }
                DiscoveryPlatformButton(
                    platform = activePlatform,
                    onClick = onOpenPlatformPicker,
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ExploreHubBody(
    selectedTab: ExploreHubTab,
    feedState: FeedState,
    homeState: HomeState,
    discoverGridState: LazyStaggeredGridState,
    chartsGridState: LazyStaggeredGridState,
    followingListState: LazyListState,
    bottomInset: Dp,
    onNavigateToDetails: (Long) -> Unit,
    onNavigateToSearch: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onNavigateToAuthentication: (() -> Unit)?,
    onOpenRoutingSettings: (() -> Unit)?,
    onFeedAction: (FeedAction) -> Unit,
    onHomeAction: (HomeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalPersonality.current.motion
    val isResizing = LocalIsContinuousResizing.current
    val dispatchFeedAction: (FeedAction) -> Unit = { action ->
        when (action) {
            FeedAction.OnSearchClick -> onNavigateToSearch()
            FeedAction.OnProfileClick -> onNavigateToProfile()
            is FeedAction.OnRepoClick -> onNavigateToDetails(action.repo.id)
            else -> onFeedAction(action)
        }
    }
    val dispatchHomeAction: (HomeAction) -> Unit = { action ->
        when (action) {
            HomeAction.OnSearchClick -> onNavigateToSearch()
            is HomeAction.OnRepoClick -> onNavigateToDetails(action.repo.id)
            else -> onHomeAction(action)
        }
    }

    AnimatedContent(
        targetState = selectedTab,
        modifier = modifier,
        transitionSpec = {
            KomiMotionSpecs.segmentedSwitch(
                motion = motion,
                forward = targetState.ordinal >= initialState.ordinal,
                resizing = isResizing,
            )
        },
        label = "explore-hub-segment",
    ) { tab ->
        when (tab) {
            ExploreHubTab.DISCOVER -> {
                FeedPaneContent(
                    state = feedState,
                    mode = FeedMode.DISCOVER,
                    listState = discoverGridState,
                    followingListState = followingListState,
                    bottomInset = bottomInset,
                    onNavigateToAuthentication = onNavigateToAuthentication,
                    onOpenRoutingSettings = onOpenRoutingSettings,
                    onAction = dispatchFeedAction,
                )
            }

            ExploreHubTab.CHARTS -> {
                ChartsPaneContent(
                    state = homeState,
                    listState = chartsGridState,
                    bottomInset = bottomInset,
                    onNavigateToAuthentication = onNavigateToAuthentication,
                    onOpenRoutingSettings = onOpenRoutingSettings,
                    onAction = dispatchHomeAction,
                )
            }

            ExploreHubTab.FOLLOWING -> {
                FeedPaneContent(
                    state = feedState,
                    mode = FeedMode.FOLLOWING,
                    listState = discoverGridState,
                    followingListState = followingListState,
                    bottomInset = bottomInset,
                    onNavigateToAuthentication = onNavigateToAuthentication,
                    onOpenRoutingSettings = onOpenRoutingSettings,
                    onAction = dispatchFeedAction,
                )
            }
        }
    }
}
