package zed.rainxch.githubstore.app.navigation

import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.toRoute
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import zed.rainxch.apps.presentation.AppsAction
import zed.rainxch.apps.presentation.AppsRoot
import zed.rainxch.apps.presentation.AppsViewModel
import zed.rainxch.apps.presentation.import.EXTERNAL_IMPORT_OPEN_LINK_SHEET_KEY
import zed.rainxch.apps.presentation.import.ExternalImportRoot
import zed.rainxch.apps.presentation.starred.StarredPickerRoot
import zed.rainxch.apps.presentation.starred.StarredPickerViewModel
import zed.rainxch.auth.presentation.AuthenticationRoot
import zed.rainxch.core.domain.model.appearance.ChromePlacement
import zed.rainxch.core.domain.model.appearance.ContentWidth
import zed.rainxch.core.domain.model.repository.DiscoveryPlatform
import zed.rainxch.core.domain.repository.InstalledAppsRepository
import zed.rainxch.core.domain.scheduling.SceneRegistry
import zed.rainxch.core.domain.scheduling.SceneSlot
import zed.rainxch.core.domain.scheduling.SceneTicket
import zed.rainxch.core.presentation.components.adaptive.KomiAdaptiveShell
import zed.rainxch.core.presentation.components.adaptive.rememberPreferFadeNavigation
import zed.rainxch.core.presentation.components.bars.KomiNavItem
import zed.rainxch.core.presentation.components.bars.KomiTabCardState
import zed.rainxch.core.presentation.components.bars.LocalTabCardSlot
import zed.rainxch.core.presentation.components.navigation.KomiPredictiveBackFrame
import zed.rainxch.core.presentation.locals.LocalAnimatedVisibilityScope
import zed.rainxch.core.presentation.locals.LocalChromePlacement
import zed.rainxch.core.presentation.locals.LocalContentWidth
import zed.rainxch.core.presentation.locals.LocalIsContinuousResizing
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.locals.LocalScrollbarEnabled
import zed.rainxch.core.presentation.locals.LocalSharedTransitionScope
import zed.rainxch.core.presentation.locals.ProvideSceneTicket
import zed.rainxch.core.presentation.navigation.GithubStoreGraph
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import zed.rainxch.core.presentation.personality.model.KomiMotionSpecs
import zed.rainxch.core.presentation.personality.model.PersonalityMotion
import zed.rainxch.core.presentation.personality.model.isKeyboardNavigationInstantActive
import zed.rainxch.details.presentation.DetailsRoot
import zed.rainxch.details.presentation.DetailsViewModel
import zed.rainxch.details.presentation.about.AboutRoot
import zed.rainxch.details.presentation.about.DetailsAboutViewModel
import zed.rainxch.details.presentation.markdownviewer.MarkdownViewerRoot
import zed.rainxch.details.presentation.markdownviewer.MarkdownViewerViewModel
import zed.rainxch.details.presentation.whatsnew.DetailsWhatsNewViewModel
import zed.rainxch.details.presentation.whatsnew.WhatsNewRoot
import zed.rainxch.devprofile.presentation.DeveloperProfileRoot
import zed.rainxch.favourites.presentation.FavouritesRoot
import zed.rainxch.favourites.presentation.FavouritesViewModel
import zed.rainxch.favourites.presentation.import.ImportStarsRoot
import zed.rainxch.favourites.presentation.import.ImportStarsViewModel
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.app_icon
import zed.rainxch.githubstore.core.presentation.res.app_name
import zed.rainxch.githubstore.core.presentation.res.tweaks_title
import zed.rainxch.home.domain.model.HomeCategory
import zed.rainxch.home.presentation.categorylist.CategoryListRoot
import zed.rainxch.home.presentation.categorylist.CategoryListViewModel
import zed.rainxch.profile.presentation.announcements.AnnouncementsScreen
import zed.rainxch.profile.presentation.announcements.AnnouncementsViewModel
import zed.rainxch.profile.presentation.inbox.InboxRoot
import zed.rainxch.profile.presentation.whatsnew.WhatsNewHistoryScreen
import zed.rainxch.profile.presentation.whatsnew.WhatsNewViewModel
import zed.rainxch.recentlyviewed.presentation.RecentlyViewedRoot
import zed.rainxch.repopages.presentation.code.RepoCodePane
import zed.rainxch.repopages.presentation.code.RepoIssuesAndPullsPane
import zed.rainxch.repopages.presentation.issuedetail.IssueDetailRoot
import zed.rainxch.repopages.presentation.issuedetail.IssueDetailViewModel
import zed.rainxch.repopages.presentation.issues.IssuesRoot
import zed.rainxch.repopages.presentation.issues.IssuesViewModel
import zed.rainxch.repopages.presentation.pulls.PullsRoot
import zed.rainxch.repopages.presentation.pulls.PullsViewModel
import zed.rainxch.repopages.presentation.security.SecurityRoot
import zed.rainxch.repopages.presentation.security.SecurityViewModel
import zed.rainxch.reviews.presentation.ReviewsRoot
import zed.rainxch.reviews.presentation.ReviewsViewModel
import zed.rainxch.reviews.presentation.moderation.ModerationRoot
import zed.rainxch.reviews.presentation.moderation.ModerationViewModel
import zed.rainxch.search.presentation.SearchRoot
import zed.rainxch.search.presentation.SearchViewModel
import zed.rainxch.starred.presentation.StarredReposRoot
import zed.rainxch.starred.presentation.StarredReposViewModel
import zed.rainxch.tweaks.presentation.TweaksRoot
import zed.rainxch.tweaks.presentation.diagnostics.DiagnosticsRoot
import zed.rainxch.tweaks.presentation.appinfo.AppInfoRoot
import zed.rainxch.tweaks.presentation.hidden.HiddenRepositoriesRoot
import zed.rainxch.tweaks.presentation.hosttokens.HostTokensRoot
import zed.rainxch.tweaks.presentation.licenses.LicensesRoot
import zed.rainxch.tweaks.presentation.mirror.MirrorPickerRoot
import zed.rainxch.tweaks.presentation.skipped.SkippedUpdatesRoot
import zed.rainxch.tweaks.presentation.utils.TweaksDeepLinkBus

private const val SETTINGS_RAIL_ID = "TweaksScreen"
private val BrandMarkShape = RoundedCornerShape(8.dp)

@Composable
fun AppNavigation(
    navController: NavHostController,
    isScrollbarEnabled: Boolean,
    contentWidth: ContentWidth,
) {
    val installedAppsRepository: InstalledAppsRepository = koinInject()
    val hasUpdates by
        remember(installedAppsRepository) {
            installedAppsRepository.getUpdateCount().map { it > 0 }.distinctUntilChanged()
        }.collectAsStateWithLifecycle(initialValue = false)

    val whatsNewViewModel = koinViewModel<WhatsNewViewModel>()
    val announcementsViewModel = koinViewModel<AnnouncementsViewModel>()
    val announcementsUnreadCount by announcementsViewModel.unreadCount.collectAsStateWithLifecycle()
    val inboxRepository: zed.rainxch.core.domain.inbox.InboxRepository = koinInject()
    val unreadInboxCount by inboxRepository.observeUnreadCount().collectAsStateWithLifecycle(initialValue = 0)
    val sceneRegistry: SceneRegistry = koinInject()

    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentScreen = currentBackStackEntry.getCurrentScreen()
    var exploreTab by remember { mutableStateOf(ExploreHubTab.DISCOVER) }
    val railItems =
        rememberRailItems(
            hasUpdates = hasUpdates,
            unreadAnnouncements = announcementsUnreadCount,
            unreadInbox = unreadInboxCount,
        )
    val settingsItem =
        KomiNavItem(
            id = SETTINGS_RAIL_ID,
            label = stringResource(Res.string.tweaks_title),
            icon = Icons.Outlined.Settings,
            selectedIcon = Icons.Filled.Settings,
        )
    val tabCardState = remember { KomiTabCardState() }
    val density = LocalDensity.current
    var bottomBarHeight by remember { mutableStateOf(0.dp) }

    // Reset the compact tab card on frame 0 whenever leaving a primary tab or switching tabs.
    LaunchedEffect(currentScreen) {
        if (currentScreen != null) {
            tabCardState.unfold()
        }
    }

    val navigateFromShell: (GithubStoreGraph) -> Unit = { target ->
        tabCardState.unfold()
        if (target.isTopLevelDestination()) {
            navController.navigateTopLevel(target)
        } else {
            navController.navigate(target)
        }
    }
    val navigateToTweaks: () -> Unit = {
        tabCardState.unfold()
        navController.navigateTopLevel(GithubStoreGraph.TweaksScreen)
    }

    CompositionLocalProvider(
        LocalScrollbarEnabled provides isScrollbarEnabled,
        LocalContentWidth provides contentWidth,
    ) {
        KomiAdaptiveShell(
            items = railItems,
            selectedId = currentScreen?.let(::railSelectedId).orEmpty(),
            onSelect = { id ->
                tabCardState.unfold()
                val target = resolveRailTarget(id) ?: return@KomiAdaptiveShell
                navController.navigateTopLevel(target)
            },
            brandMark = {
                Image(
                    painter = painterResource(Res.drawable.app_icon),
                    contentDescription = stringResource(Res.string.app_name),
                    modifier = Modifier.size(28.dp).clip(BrandMarkShape),
                )
            },
            settingsItem = settingsItem,
            onSettingsClick = navigateToTweaks,
            settingsSelected = currentScreen is GithubStoreGraph.TweaksScreen,
        ) { isWideShell ->
            val chromePlacement = LocalChromePlacement.current
            val personality = LocalPersonality.current
            val isCompactClassic = personality is ClassicPersonality && !isWideShell
            val isCompactBottomClassic = isCompactClassic && chromePlacement == ChromePlacement.BOTTOM
            val navHostTabCard = tabCardState.takeIf { isCompactClassic }
            val bottomBarTabCard = tabCardState.takeIf { isCompactBottomClassic }
            val isPrimaryTab =
                currentScreen != null &&
                    BottomNavigationUtils.allowedScreens().any { it.screen::class == currentScreen::class }
            val showBottomBar = !isWideShell && isPrimaryTab
            val bottomInset = if (personality is MangaPersonality && showBottomBar) bottomBarHeight else 0.dp

            Box(modifier = Modifier.fillMaxSize()) {
                SharedTransitionLayout(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(bottom = bottomInset)
                            .consumeWindowInsets(PaddingValues(bottom = bottomInset)),
                ) {
                    AppNavHost(
                        navController = navController,
                        tabCard = navHostTabCard,
                        exploreTab = exploreTab,
                        onSelectExploreTab = { exploreTab = it },
                        whatsNewViewModel = whatsNewViewModel,
                        announcementsViewModel = announcementsViewModel,
                        unreadInboxCount = unreadInboxCount,
                        sceneRegistry = sceneRegistry,
                        navigateFromShell = navigateFromShell,
                        navigateToTweaks = navigateToTweaks,
                        unfoldTabCard = tabCardState::unfold,
                        sharedTransitionScope = this@SharedTransitionLayout,
                    )
                }

                if (showBottomBar) {
                    BottomNavigation(
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .onGloballyPositioned {
                                    bottomBarHeight = with(density) { it.size.height.toDp() }
                                },
                        currentScreen = currentScreen,
                        onNavigate = { target ->
                            tabCardState.unfold()
                            navController.navigateTopLevel(target)
                        },
                        isUpdateAvailable = hasUpdates,
                        onSearch = { navigateFromShell(GithubStoreGraph.SearchScreen()) },
                        hasUnreadAnnouncements = announcementsUnreadCount > 0,
                        unreadInboxCount = unreadInboxCount,
                        tabCard = bottomBarTabCard,
                    )
                }
            }
        }
    }
}

private fun resolveNavEnter(
    isTabSwitch: Boolean,
    isPop: Boolean,
    motion: PersonalityMotion,
    isResizing: Boolean,
    preferFade: Boolean,
): EnterTransition =
    when {
        isKeyboardNavigationInstantActive() -> EnterTransition.None
        isTabSwitch -> KomiMotionSpecs.topLevelTabEnter(motion)
        isPop -> KomiMotionSpecs.drillOutEnter(motion, isResizing, preferFade)
        else -> KomiMotionSpecs.drillInEnter(motion, isResizing, preferFade)
    }

private fun resolveNavExit(
    isTabSwitch: Boolean,
    isPop: Boolean,
    motion: PersonalityMotion,
    isResizing: Boolean,
    preferFade: Boolean,
): ExitTransition =
    when {
        isKeyboardNavigationInstantActive() -> ExitTransition.None
        isTabSwitch -> KomiMotionSpecs.topLevelTabExit(motion)
        isPop -> KomiMotionSpecs.drillOutExit(motion, isResizing, preferFade)
        else -> KomiMotionSpecs.drillInExit(motion)
    }

private fun GithubStoreGraph.isTopLevelDestination(): Boolean =
    this is GithubStoreGraph.ExploreScreen ||
        this is GithubStoreGraph.AppsScreen ||
        this is GithubStoreGraph.ProfileGraph.ProfileScreen ||
        this is GithubStoreGraph.TweaksScreen

@Composable
private fun rememberRailItems(
    hasUpdates: Boolean,
    unreadAnnouncements: Int,
    unreadInbox: Int = 0,
): ImmutableList<KomiNavItem> =
    BottomNavigationUtils
        .items()
        .map { item ->
            KomiNavItem(
                id = tabIdOf(item.screen),
                label = stringResource(item.titleRes),
                icon = item.iconOutlined,
                selectedIcon = item.iconFilled,
                badgeCount =
                    when {
                        item.screen == GithubStoreGraph.AppsScreen && hasUpdates -> 1
                        item.screen == GithubStoreGraph.ProfileGraph.ProfileScreen ->
                            unreadInbox + if (unreadAnnouncements > 0) 1 else 0
                        else -> 0
                    },
            )
        }.toImmutableList()

private fun railSelectedId(screen: GithubStoreGraph): String =
    if (screen is GithubStoreGraph.ChartsScreen) {
        tabIdOf(GithubStoreGraph.ExploreScreen)
    } else {
        tabIdOf(screen)
    }

private fun resolveRailTarget(id: String): GithubStoreGraph? =
    BottomNavigationUtils
        .items()
        .firstOrNull { tabIdOf(it.screen) == id }
        ?.screen

private fun NavHostController.navigateTopLevel(target: GithubStoreGraph) {
    navigate(target) {
        popUpTo(GithubStoreGraph.ExploreScreen) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = target != GithubStoreGraph.ExploreScreen
    }
}

private fun NavBackStackEntry.isMainTabSwitchTo(target: NavBackStackEntry): Boolean {
    val from = bottomNavIndex()
    val to = target.bottomNavIndex()
    return from != null && to != null && from != to
}

@Suppress("LongMethod", "LongParameterList")
@Composable
private fun AppNavHost(
    navController: NavHostController,
    tabCard: KomiTabCardState?,
    exploreTab: ExploreHubTab,
    onSelectExploreTab: (ExploreHubTab) -> Unit,
    whatsNewViewModel: WhatsNewViewModel,
    announcementsViewModel: AnnouncementsViewModel,
    unreadInboxCount: Int,
    sceneRegistry: SceneRegistry,
    navigateFromShell: (GithubStoreGraph) -> Unit,
    navigateToTweaks: () -> Unit,
    unfoldTabCard: () -> Unit,
    sharedTransitionScope: androidx.compose.animation.SharedTransitionScope,
) {
    val motion = LocalPersonality.current.motion
    val isResizing = LocalIsContinuousResizing.current
    val preferFade = rememberPreferFadeNavigation()

    NavHost(
        navController = navController,
        startDestination = GithubStoreGraph.ExploreScreen,
        modifier = Modifier.fillMaxSize(),
        enterTransition = {
            resolveNavEnter(initialState.isMainTabSwitchTo(targetState), isPop = false, motion, isResizing, preferFade)
        },
        exitTransition = {
            resolveNavExit(initialState.isMainTabSwitchTo(targetState), isPop = false, motion, isResizing, preferFade)
        },
        popEnterTransition = {
            resolveNavEnter(initialState.isMainTabSwitchTo(targetState), isPop = true, motion, isResizing, preferFade)
        },
        popExitTransition = {
            resolveNavExit(initialState.isMainTabSwitchTo(targetState), isPop = true, motion, isResizing, preferFade)
        },
        predictivePopEnterTransition = {
            KomiMotionSpecs.predictiveBackEnter(motion, isResizing, preferFade)
        },
        predictivePopExitTransition = {
            KomiMotionSpecs.predictiveBackExit(motion, isResizing, preferFade)
        },
    ) {
        composable<GithubStoreGraph.ExploreScreen> {
            val tabKey = tabIdOf(GithubStoreGraph.ExploreScreen)
            CompositionLocalProvider(
                LocalSharedTransitionScope provides sharedTransitionScope,
                LocalAnimatedVisibilityScope provides this@composable,
                LocalTabCardSlot provides tabCard?.slot(tabKey),
            ) {
                ExploreHubRoot(
                    selectedTab = exploreTab,
                    onSelectTab = onSelectExploreTab,
                    onNavigateToDetails = { repoId ->
                        navigateFromShell(GithubStoreGraph.DetailsScreen(repositoryId = repoId))
                    },
                    onNavigateToSearch = { navigateFromShell(GithubStoreGraph.SearchScreen()) },
                    onNavigateToProfile = { navigateFromShell(GithubStoreGraph.ProfileGraph.ProfileScreen) },
                    onNavigateToAuthentication = { navigateFromShell(GithubStoreGraph.AuthenticationScreen) },
                    onOpenRoutingSettings = { navigateFromShell(GithubStoreGraph.MirrorPickerScreen) },
                )
            }
        }

        composable<GithubStoreGraph.ChartsScreen> {
            LaunchedEffect(Unit) {
                onSelectExploreTab(ExploreHubTab.CHARTS)
                navController.navigateTopLevel(GithubStoreGraph.ExploreScreen)
            }
        }

        composable<GithubStoreGraph.CategoryListScreen> {
            val categoryViewModel: CategoryListViewModel = koinViewModel()
            val category =
                runCatching {
                    HomeCategory.valueOf(it.toRoute<GithubStoreGraph.CategoryListScreen>().category)
                }.getOrDefault(HomeCategory.HOT_RELEASE)
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(sceneRegistry = sceneRegistry, ticket = categoryViewModel.sceneTicket) {
                        CategoryListRoot(
                            category = category,
                            onNavigateBack = { navController.navigateUp() },
                            onNavigateToDetails = { repoId ->
                                navigateFromShell(GithubStoreGraph.DetailsScreen(repositoryId = repoId))
                            },
                            viewModel = categoryViewModel,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.SearchScreen> { backStackEntry ->
            val args = backStackEntry.toRoute<GithubStoreGraph.SearchScreen>()
            val initialPlatform =
                args.initialPlatform?.let { name ->
                    runCatching { DiscoveryPlatform.valueOf(name) }.getOrNull()
                }
            val searchViewModel: SearchViewModel = koinViewModel { parametersOf(initialPlatform) }
            CompositionLocalProvider(
                LocalSharedTransitionScope provides sharedTransitionScope,
                LocalAnimatedVisibilityScope provides this@composable,
            ) {
                KomiPredictiveBackFrame {
                    SearchRoot(
                        onNavigateBack = { navController.navigateUp() },
                        onNavigateToDetails = { repoId, owner, repo, sourceHost ->
                            navigateFromShell(
                                GithubStoreGraph.DetailsScreen(
                                    repositoryId = repoId,
                                    owner = owner.orEmpty(),
                                    repo = repo.orEmpty(),
                                    sourceHost = sourceHost,
                                ),
                            )
                        },
                        onNavigateToDetailsFromLink = { owner, repo ->
                            navigateFromShell(GithubStoreGraph.DetailsScreen(owner = owner, repo = repo))
                        },
                        onNavigateToDeveloperProfile = { username ->
                            navigateFromShell(GithubStoreGraph.DeveloperProfileScreen(username = username))
                        },
                        onNavigateToAuthentication = { navigateFromShell(GithubStoreGraph.AuthenticationScreen) },
                        onOpenRoutingSettings = { navigateFromShell(GithubStoreGraph.MirrorPickerScreen) },
                        viewModel = searchViewModel,
                    )
                }
            }
        }

        composable<GithubStoreGraph.DetailsScreen> { backStackEntry ->
            val args = backStackEntry.toRoute<GithubStoreGraph.DetailsScreen>()
            val detailsViewModel: DetailsViewModel = koinViewModel { parametersOf(args) }
            LaunchedEffect(detailsViewModel) {
                zed.rainxch.githubstore.app.desktop.KeyboardNavigation.detailRailToggleEvents.collect {
                    detailsViewModel.onAction(zed.rainxch.details.presentation.DetailsAction.ToggleMasterRail)
                }
            }
            CompositionLocalProvider(
                LocalSharedTransitionScope provides sharedTransitionScope,
                LocalAnimatedVisibilityScope provides this@composable,
            ) {
                KomiPredictiveBackFrame {
                    // Keep closeOnDispose = false so pushing sub-pages keeps this back-stack ticket alive;
                    // true destruction releases the ticket inside DetailsViewModel.onCleared().
                    ProvideSceneTicket(
                        sceneRegistry = sceneRegistry,
                        ticket = detailsViewModel.sceneTicket,
                        onEnter = { detailsViewModel.onSceneEntered() },
                        onCancel = { detailsViewModel.cancelExclusiveReads() },
                        closeOnDispose = false,
                    ) {
                        DetailsRoot(
                            onNavigateBack = { navController.navigateUp() },
                            onOpenRepositoryInApp = { repoId ->
                                navigateFromShell(GithubStoreGraph.DetailsScreen(repositoryId = repoId))
                            },
                            onNavigateToDeveloperProfile = { username ->
                                navigateFromShell(GithubStoreGraph.DeveloperProfileScreen(username = username))
                            },
                            onNavigateToAbout = { repoId, owner, repo, sourceHost, translateTo ->
                                navigateFromShell(
                                    GithubStoreGraph.DetailsAboutScreen(
                                        repositoryId = repoId,
                                        owner = owner,
                                        repo = repo,
                                        sourceHost = sourceHost,
                                        translateTo = translateTo,
                                    ),
                                )
                            },
                            onNavigateToWhatsNew = { repoId, owner, repo, sourceHost ->
                                navigateFromShell(
                                    GithubStoreGraph.DetailsWhatsNewScreen(
                                        repositoryId = repoId,
                                        owner = owner,
                                        repo = repo,
                                        sourceHost = sourceHost,
                                    ),
                                )
                            },
                            onNavigateToIssues = { owner, repo ->
                                navigateFromShell(GithubStoreGraph.RepoIssuesScreen(owner = owner, repo = repo))
                            },
                            onNavigateToSecurity = { owner, repo ->
                                navigateFromShell(GithubStoreGraph.RepoSecurityScreen(owner = owner, repo = repo))
                            },
                            onNavigateToReviews = { owner, repo, sourceHost, openComposer, composerRating, version, appLabel ->
                                navigateFromShell(
                                    GithubStoreGraph.ReviewsScreen(
                                        owner = owner,
                                        repo = repo,
                                        sourceHost = sourceHost,
                                        openComposer = openComposer,
                                        composerRating = composerRating,
                                        version = version,
                                        appLabel = appLabel,
                                    ),
                                )
                            },
                            onNavigateToMarkdownViewer = { url ->
                                navigateFromShell(GithubStoreGraph.MarkdownViewerScreen(url))
                            },
                            onNavigateToAuthentication = { navigateFromShell(GithubStoreGraph.AuthenticationScreen) },
                            onOpenRoutingSettings = { navigateFromShell(GithubStoreGraph.MirrorPickerScreen) },
                            onNavigateToIssuesWithHost = { owner, repo, sourceHost ->
                                navigateFromShell(GithubStoreGraph.RepoIssuesScreen(owner = owner, repo = repo, sourceHost = sourceHost))
                            },
                            onNavigateToSecurityWithHost = { owner, repo, sourceHost ->
                                navigateFromShell(GithubStoreGraph.RepoSecurityScreen(owner = owner, repo = repo, sourceHost = sourceHost))
                            },
                            codeTabContent = { codeArgs ->
                                RepoCodePane(
                                    owner = codeArgs.owner,
                                    repo = codeArgs.repo,
                                    sourceHost = codeArgs.sourceHost,
                                    defaultBranch = codeArgs.defaultBranch,
                                    installedVersionTag = codeArgs.installedVersionTag,
                                    initialCompareBase = codeArgs.compareBaseTag,
                                    initialCompareHead = codeArgs.compareHeadTag,
                                )
                            },
                            issuesAndPullsTabContent = { owner, repo, sourceHost, openIssuesCount, bottomInset ->
                                RepoIssuesAndPullsPane(
                                    owner = owner,
                                    repo = repo,
                                    sourceHost = sourceHost,
                                    openIssuesCount = openIssuesCount,
                                    bottomContentPadding = 16.dp + bottomInset,
                                    onOpenIssueDetail = { o, r, number, h ->
                                        navigateFromShell(
                                            GithubStoreGraph.RepoIssueDetailScreen(
                                                owner = o,
                                                repo = r,
                                                issueNumber = number,
                                                sourceHost = h,
                                            ),
                                        )
                                    },
                                )
                            },
                            viewModel = detailsViewModel,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.DetailsAboutScreen> { backStackEntry ->
            val args = backStackEntry.toRoute<GithubStoreGraph.DetailsAboutScreen>()
            val aboutViewModel: DetailsAboutViewModel = koinViewModel { parametersOf(args) }
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(
                        sceneRegistry = sceneRegistry,
                        ticket = aboutViewModel.sceneTicket,
                        onEnter = { aboutViewModel.onSceneEntered() },
                        onCancel = { aboutViewModel.cancelExclusiveReads() },
                    ) {
                        AboutRoot(
                            repositoryId = args.repositoryId,
                            owner = args.owner,
                            repo = args.repo,
                            sourceHost = args.sourceHost,
                            translateTo = args.translateTo,
                            onNavigateBack = { navController.navigateUp() },
                            onNavigateToMarkdownViewer = { url ->
                                navigateFromShell(GithubStoreGraph.MarkdownViewerScreen(url))
                            },
                            viewModel = aboutViewModel,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.DetailsWhatsNewScreen> { backStackEntry ->
            val args = backStackEntry.toRoute<GithubStoreGraph.DetailsWhatsNewScreen>()
            val whatsNewVm: DetailsWhatsNewViewModel = koinViewModel { parametersOf(args) }
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(
                        sceneRegistry = sceneRegistry,
                        ticket = whatsNewVm.sceneTicket,
                        onEnter = { whatsNewVm.onSceneEntered() },
                        onCancel = { whatsNewVm.cancelExclusiveReads() },
                    ) {
                        WhatsNewRoot(
                            repositoryId = args.repositoryId,
                            owner = args.owner,
                            repo = args.repo,
                            sourceHost = args.sourceHost,
                            onNavigateBack = { navController.navigateUp() },
                            viewModel = whatsNewVm,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.ReviewsScreen> {
            val vm: ReviewsViewModel = koinViewModel()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(sceneRegistry = sceneRegistry, ticket = vm.sceneTicket) {
                        ReviewsRoot(
                            onNavigateBack = { navController.navigateUp() },
                            onNavigateToAuthentication = { navigateFromShell(GithubStoreGraph.AuthenticationScreen) },
                            onNavigateToModeration = { navigateFromShell(GithubStoreGraph.ReviewModerationScreen) },
                            viewModel = vm,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.ReviewModerationScreen> {
            val vm: ModerationViewModel = koinViewModel()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(sceneRegistry = sceneRegistry, ticket = vm.sceneTicket) {
                        ModerationRoot(
                            onNavigateBack = { navController.navigateUp() },
                            onOpenRepo = { repo ->
                                navigateFromShell(
                                    GithubStoreGraph.ReviewsScreen(owner = repo.owner, repo = repo.name, sourceHost = repo.host),
                                )
                            },
                            viewModel = vm,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.RepoIssuesScreen> { backStackEntry ->
            val args = backStackEntry.toRoute<GithubStoreGraph.RepoIssuesScreen>()
            val vm: IssuesViewModel = koinViewModel()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(sceneRegistry = sceneRegistry, ticket = vm.sceneTicket) {
                        IssuesRoot(
                            onNavigateBack = { navController.navigateUp() },
                            onOpenIssue = { issueNumber ->
                                navigateFromShell(
                                    GithubStoreGraph.RepoIssueDetailScreen(
                                        owner = args.owner,
                                        repo = args.repo,
                                        issueNumber = issueNumber,
                                        sourceHost = args.sourceHost,
                                    ),
                                )
                            },
                            viewModel = vm,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.RepoIssueDetailScreen> {
            val vm: IssueDetailViewModel = koinViewModel()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(sceneRegistry = sceneRegistry, ticket = vm.sceneTicket) {
                        IssueDetailRoot(
                            onNavigateBack = { navController.navigateUp() },
                            viewModel = vm,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.RepoSecurityScreen> {
            val vm: SecurityViewModel = koinViewModel()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(sceneRegistry = sceneRegistry, ticket = vm.sceneTicket) {
                        SecurityRoot(
                            onNavigateBack = { navController.navigateUp() },
                            viewModel = vm,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.RepoPullsScreen> { backStackEntry ->
            val args = backStackEntry.toRoute<GithubStoreGraph.RepoPullsScreen>()
            val vm: PullsViewModel = koinViewModel()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(sceneRegistry = sceneRegistry, ticket = vm.sceneTicket) {
                        PullsRoot(
                            onNavigateBack = { navController.navigateUp() },
                            onOpenPull = { number ->
                                navigateFromShell(
                                    GithubStoreGraph.RepoIssueDetailScreen(
                                        owner = args.owner,
                                        repo = args.repo,
                                        issueNumber = number,
                                        sourceHost = args.sourceHost,
                                    ),
                                )
                            },
                            viewModel = vm,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.MarkdownViewerScreen> {
            val vm: MarkdownViewerViewModel = koinViewModel()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(sceneRegistry = sceneRegistry, ticket = vm.sceneTicket) {
                        MarkdownViewerRoot(
                            onNavigateBack = { navController.navigateUp() },
                            onNavigateToMarkdownViewer = { url ->
                                navigateFromShell(GithubStoreGraph.MarkdownViewerScreen(url))
                            },
                            viewModel = vm,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.DeveloperProfileScreen> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    DeveloperProfileRoot(
                        onNavigateBack = { navController.navigateUp() },
                        onNavigateToDetails = { repoId ->
                            navigateFromShell(GithubStoreGraph.DetailsScreen(repositoryId = repoId))
                        },
                        onNavigateToUser = { username ->
                            navigateFromShell(GithubStoreGraph.DeveloperProfileScreen(username = username))
                        },
                        onNavigateToAuthentication = { navigateFromShell(GithubStoreGraph.AuthenticationScreen) },
                        onOpenRoutingSettings = { navigateFromShell(GithubStoreGraph.MirrorPickerScreen) },
                    )
                }
            }
        }

        composable<GithubStoreGraph.AuthenticationScreen> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    AuthenticationRoot(
                        onNavigateToHome = {
                            val fromReviews =
                                navController.previousBackStackEntry
                                    ?.destination
                                    ?.hasRoute<GithubStoreGraph.ReviewsScreen>() == true
                            if (fromReviews) {
                                navController.navigateUp()
                            } else {
                                unfoldTabCard()
                                navController.navigate(GithubStoreGraph.ExploreScreen) {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        },
                    )
                }
            }
        }

        composable<GithubStoreGraph.FavouritesScreen> {
            val vm: FavouritesViewModel = koinViewModel()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(sceneRegistry = sceneRegistry, ticket = vm.sceneTicket) {
                        FavouritesRoot(
                            onNavigateBack = { navController.navigateUp() },
                            onNavigateToDetails = { repoId, owner, repo, sourceHost ->
                                navigateFromShell(
                                    GithubStoreGraph.DetailsScreen(
                                        repositoryId = repoId,
                                        owner = owner,
                                        repo = repo,
                                        sourceHost = sourceHost,
                                    ),
                                )
                            },
                            onNavigateToDeveloperProfile = { username ->
                                navigateFromShell(GithubStoreGraph.DeveloperProfileScreen(username = username))
                            },
                            onNavigateToImportStars = { navigateFromShell(GithubStoreGraph.ImportStarsScreen) },
                            viewModel = vm,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.StarredReposScreen> {
            val vm: StarredReposViewModel = koinViewModel()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(sceneRegistry = sceneRegistry, ticket = vm.sceneTicket) {
                        StarredReposRoot(
                            onNavigateBack = { navController.navigateUp() },
                            onNavigateToDetails = { repoId ->
                                navigateFromShell(GithubStoreGraph.DetailsScreen(repositoryId = repoId))
                            },
                            onNavigateToAuthentication = { navigateFromShell(GithubStoreGraph.AuthenticationScreen) },
                            onNavigateToDeveloperProfile = { username ->
                                navigateFromShell(GithubStoreGraph.DeveloperProfileScreen(username = username))
                            },
                            viewModel = vm,
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.StarredPickerScreen> {
            val vm: StarredPickerViewModel = koinViewModel()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(sceneRegistry = sceneRegistry, ticket = vm.sceneTicket) {
                        StarredPickerRoot(
                            viewModel = vm,
                            onNavigateBack = { navController.navigateUp() },
                            onNavigateToDetails = { repoId, owner, repo ->
                                navigateFromShell(GithubStoreGraph.DetailsScreen(repositoryId = repoId, owner = owner, repo = repo))
                            },
                        )
                    }
                }
            }
        }

        composable<GithubStoreGraph.ImportStarsScreen> {
            val vm: ImportStarsViewModel = koinViewModel()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ProvideSceneTicket(sceneRegistry = sceneRegistry, ticket = vm.sceneTicket) {
                        ImportStarsRoot(
                            viewModel = vm,
                            onNavigateBack = { navController.navigateUp() },
                            onNavigateToDetails = { repoId, owner, repo ->
                                navigateFromShell(GithubStoreGraph.DetailsScreen(repositoryId = repoId, owner = owner, repo = repo))
                            },
                        )
                    }
                }
            }
        }

        profileGraph(
            navController = navController,
            announcementsViewModel = announcementsViewModel,
            whatsNewViewModel = whatsNewViewModel,
            unreadInboxCount = unreadInboxCount,
            tabCard = tabCard,
            sharedTransitionScope = sharedTransitionScope,
            onNavigateToTweaks = navigateToTweaks,
        )

        composable<GithubStoreGraph.InboxScreen> {
            val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    InboxRoot(
                        onNavigateBack = { navController.navigateUp() },
                        onOpenTarget = { target -> navigateResolvedTarget(navController, target, uriHandler) },
                    )
                }
            }
        }

        composable<GithubStoreGraph.RecentlyViewedScreen> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    RecentlyViewedRoot(
                        onNavigateBack = { navController.navigateUp() },
                        onNavigateToDetails = { repoId, owner, repo, sourceHost ->
                            navigateFromShell(
                                GithubStoreGraph.DetailsScreen(
                                    repositoryId = repoId,
                                    owner = owner.orEmpty(),
                                    repo = repo.orEmpty(),
                                    sourceHost = sourceHost,
                                ),
                            )
                        },
                        onNavigateToDeveloperProfile = { username ->
                            navigateFromShell(GithubStoreGraph.DeveloperProfileScreen(username = username))
                        },
                    )
                }
            }
        }

        composable<GithubStoreGraph.MirrorPickerScreen> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    MirrorPickerRoot(
                        onNavigateBack = { navController.popBackStack() },
                        onOpenConnectivitySettings = {
                            TweaksDeepLinkBus.requestConnectivitySection()
                            navigateToTweaks()
                        },
                    )
                }
            }
        }

        composable<GithubStoreGraph.WhatsNewHistoryScreen> {
            val historyEntries by whatsNewViewModel.historyEntries.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    WhatsNewHistoryScreen(
                        entries = historyEntries,
                        onNavigateBack = { navController.navigateUp() },
                    )
                }
            }
        }

        composable<GithubStoreGraph.AnnouncementsScreen> {
            val announcementsState by announcementsViewModel.state.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    AnnouncementsScreen(
                        state = announcementsState,
                        onAction = announcementsViewModel::onAction,
                        onNavigateBack = { navController.navigateUp() },
                    )
                }
            }
        }

        composable<GithubStoreGraph.TweaksScreen> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    TweaksRoot(
                        onNavigateBack = { navController.popBackStack() },
                        onNavigateToHostTokens = {
                            unfoldTabCard()
                            navController.navigate(GithubStoreGraph.HostTokensScreen) { launchSingleTop = true }
                        },
                        onNavigateToMirrorPicker = {
                            unfoldTabCard()
                            navController.navigate(GithubStoreGraph.MirrorPickerScreen) { launchSingleTop = true }
                        },
                        onNavigateToSkippedUpdates = {
                            unfoldTabCard()
                            navController.navigate(GithubStoreGraph.SkippedUpdatesScreen) { launchSingleTop = true }
                        },
                        onNavigateToHiddenRepositories = {
                            unfoldTabCard()
                            navController.navigate(GithubStoreGraph.HiddenRepositoriesScreen) { launchSingleTop = true }
                        },
                        onNavigateToDiagnostics = {
                            unfoldTabCard()
                            navController.navigate(GithubStoreGraph.DiagnosticsScreen) { launchSingleTop = true }
                        },
                    )
                }
            }
        }

        composable<GithubStoreGraph.DiagnosticsScreen> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    DiagnosticsRoot(onNavigateBack = { navController.popBackStack() })
                }
            }
        }

        composable<GithubStoreGraph.AboutScreen> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    AppInfoRoot(
                        onNavigateBack = { navController.popBackStack() },
                        onNavigateToLicenses = {
                            unfoldTabCard()
                            navController.navigate(GithubStoreGraph.LicensesScreen) { launchSingleTop = true }
                        },
                    )
                }
            }
        }

        composable<GithubStoreGraph.LicensesScreen> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    LicensesRoot(onNavigateBack = { navController.popBackStack() })
                }
            }
        }

        composable<GithubStoreGraph.SkippedUpdatesScreen> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    SkippedUpdatesRoot(onNavigateBack = { navController.popBackStack() })
                }
            }
        }

        composable<GithubStoreGraph.HiddenRepositoriesScreen> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    HiddenRepositoriesRoot(onNavigateBack = { navController.popBackStack() })
                }
            }
        }

        composable<GithubStoreGraph.HostTokensScreen> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    HostTokensRoot(onNavigateBack = { navController.popBackStack() })
                }
            }
        }

        composable<GithubStoreGraph.AppsScreen> { backStackEntry ->
            val appsViewModel = koinViewModel<AppsViewModel>()
            val appsState by appsViewModel.state.collectAsStateWithLifecycle()
            LaunchedEffect(backStackEntry) {
                val handle = backStackEntry.savedStateHandle
                if (handle.get<Boolean>(EXTERNAL_IMPORT_OPEN_LINK_SHEET_KEY) == true) {
                    handle.remove<Boolean>(EXTERNAL_IMPORT_OPEN_LINK_SHEET_KEY)
                    appsViewModel.onAction(AppsAction.OnAddByLinkClick)
                }
            }
            val tabKey = tabIdOf(GithubStoreGraph.AppsScreen)
            CompositionLocalProvider(
                LocalSharedTransitionScope provides sharedTransitionScope,
                LocalAnimatedVisibilityScope provides this@composable,
                LocalTabCardSlot provides tabCard?.slot(tabKey),
            ) {
                ProvideSceneTicket(
                    sceneRegistry = sceneRegistry,
                    ticket = SceneTicket(SceneSlot.AppsTab, "apps"),
                ) {
                    AppsRoot(
                        onNavigateBack = { navController.navigateUp() },
                        onNavigateToRepo = { repoId, sourceHost, owner, repo, packageName ->
                            navigateFromShell(
                                GithubStoreGraph.DetailsScreen(
                                    repositoryId = repoId,
                                    isComingFromUpdate = true,
                                    sourceHost = sourceHost,
                                    owner = owner.orEmpty(),
                                    repo = repo.orEmpty(),
                                    packageName = packageName,
                                ),
                            )
                        },
                        onNavigateToExternalImport = { navigateFromShell(GithubStoreGraph.ExternalImportScreen) },
                        onNavigateToStarredPicker = { navigateFromShell(GithubStoreGraph.StarredPickerScreen) },
                        viewModel = appsViewModel,
                        state = appsState,
                    )
                }
            }
        }

        composable<GithubStoreGraph.ExternalImportScreen> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@composable) {
                KomiPredictiveBackFrame {
                    ExternalImportRoot(
                        onNavigateBack = { navController.navigateUp() },
                        onNavigateToDetails = { repoId ->
                            navigateFromShell(
                                GithubStoreGraph.DetailsScreen(
                                    repositoryId = repoId,
                                    isComingFromUpdate = true,
                                ),
                            )
                        },
                        onAddManually = {
                            navController.previousBackStackEntry
                                ?.savedStateHandle
                                ?.set(EXTERNAL_IMPORT_OPEN_LINK_SHEET_KEY, true)
                            navController.navigateUp()
                        },
                    )
                }
            }
        }
    }
}
