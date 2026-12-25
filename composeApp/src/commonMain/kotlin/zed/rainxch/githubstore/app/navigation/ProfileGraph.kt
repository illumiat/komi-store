package zed.rainxch.githubstore.app.navigation

import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.navigation
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import zed.rainxch.core.domain.model.announcement.WhatsNewEntry
import zed.rainxch.core.domain.navigation.KomiResolvedTarget
import zed.rainxch.core.presentation.components.bars.KomiTabCardState
import zed.rainxch.core.presentation.components.bars.LocalTabCardSlot
import zed.rainxch.core.presentation.locals.LocalAnimatedVisibilityScope
import zed.rainxch.core.presentation.locals.LocalSharedTransitionScope
import zed.rainxch.core.presentation.navigation.GithubStoreGraph
import zed.rainxch.favourites.presentation.FavouritesRoot
import zed.rainxch.profile.presentation.ProfileRoot
import zed.rainxch.profile.presentation.ProfileWorkspaceSection
import zed.rainxch.profile.presentation.announcements.AnnouncementsAction
import zed.rainxch.profile.presentation.announcements.AnnouncementsScreen
import zed.rainxch.profile.presentation.announcements.AnnouncementsState
import zed.rainxch.profile.presentation.announcements.AnnouncementsViewModel
import zed.rainxch.profile.presentation.inbox.InboxWorkspacePane
import zed.rainxch.profile.presentation.whatsnew.WhatsNewHistoryScreen
import zed.rainxch.profile.presentation.whatsnew.WhatsNewViewModel
import zed.rainxch.recentlyviewed.presentation.RecentlyViewedRoot
import zed.rainxch.starred.presentation.StarredReposRoot
import zed.rainxch.tweaks.presentation.utils.TweaksDeepLinkBus

@Suppress("LongParameterList")
fun NavGraphBuilder.profileGraph(
    navController: NavHostController,
    announcementsViewModel: AnnouncementsViewModel,
    whatsNewViewModel: WhatsNewViewModel,
    unreadInboxCount: Int,
    tabCard: KomiTabCardState?,
    sharedTransitionScope: SharedTransitionScope,
    onNavigateToTweaks: () -> Unit,
) {
    navigation<GithubStoreGraph.ProfileGraph>(
        startDestination = GithubStoreGraph.ProfileGraph.ProfileScreen,
    ) {
        composable<GithubStoreGraph.ProfileGraph.ProfileScreen> {
            val unreadCount by announcementsViewModel.unreadCount.collectAsStateWithLifecycle()
            val announcementsState by announcementsViewModel.state.collectAsStateWithLifecycle()
            val historyEntries by whatsNewViewModel.historyEntries.collectAsStateWithLifecycle()
            CompositionLocalProvider(
                LocalSharedTransitionScope provides sharedTransitionScope,
                LocalAnimatedVisibilityScope provides this@composable,
                LocalTabCardSlot provides tabCard?.slot(tabIdOf(GithubStoreGraph.ProfileGraph.ProfileScreen)),
            ) {
                ProfileRouteContent(
                    navController = navController,
                    announcementsState = announcementsState,
                    onAnnouncementsAction = announcementsViewModel::onAction,
                    whatsNewEntries = historyEntries.toImmutableList(),
                    hasUnreadAnnouncements = unreadCount > 0,
                    unreadInboxCount = unreadInboxCount,
                    onNavigateToTweaks = onNavigateToTweaks,
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun ProfileRouteContent(
    navController: NavHostController,
    announcementsState: AnnouncementsState,
    onAnnouncementsAction: (AnnouncementsAction) -> Unit,
    whatsNewEntries: ImmutableList<WhatsNewEntry>,
    hasUnreadAnnouncements: Boolean,
    unreadInboxCount: Int,
    onNavigateToTweaks: () -> Unit,
) {
    ProfileRoot(
        onNavigateToAuthentication = { navController.navigate(GithubStoreGraph.AuthenticationScreen) },
        onNavigateToStarredRepos = { navController.navigate(GithubStoreGraph.StarredReposScreen) },
        onNavigateToFavouriteRepos = { navController.navigate(GithubStoreGraph.FavouritesScreen) },
        onNavigateToRecentlyViewed = { navController.navigate(GithubStoreGraph.RecentlyViewedScreen) },
        onNavigateToDevProfile = { username -> navController.navigate(GithubStoreGraph.DeveloperProfileScreen(username)) },
        onNavigateToWhatsNew = { navController.navigate(GithubStoreGraph.WhatsNewHistoryScreen) },
        onNavigateToAnnouncements = { navController.navigate(GithubStoreGraph.AnnouncementsScreen) },
        onNavigateToTweaks = onNavigateToTweaks,
        onNavigateToAbout = { navController.navigate(GithubStoreGraph.AboutScreen) },
        onNavigateToHostTokens = { navController.navigate(GithubStoreGraph.HostTokensScreen) },
        onNavigateToInbox = { navController.navigate(GithubStoreGraph.InboxScreen) },
        onNavigateToLicenses = { navController.navigate(GithubStoreGraph.LicensesScreen) },
        onNavigateToFeedback = {
            TweaksDeepLinkBus.requestOpenFeedback()
            onNavigateToTweaks()
        },
        onNavigateToRepository = { owner, repo, sourceHost ->
            navController.navigate(GithubStoreGraph.DetailsScreen(owner = owner, repo = repo, sourceHost = sourceHost))
        },
        hasUnreadAnnouncements = hasUnreadAnnouncements,
        unreadInboxCount = unreadInboxCount,
        workspaceContent = { section ->
            ProfileWorkspaceSlot(
                section = section,
                navController = navController,
                announcementsState = announcementsState,
                onAnnouncementsAction = onAnnouncementsAction,
                whatsNewEntries = whatsNewEntries,
            )
        },
    )
}

@Composable
private fun ProfileWorkspaceSlot(
    section: ProfileWorkspaceSection,
    navController: NavHostController,
    announcementsState: AnnouncementsState,
    onAnnouncementsAction: (AnnouncementsAction) -> Unit,
    whatsNewEntries: ImmutableList<WhatsNewEntry>,
) {
    val uriHandler = LocalUriHandler.current
    when (section) {
        ProfileWorkspaceSection.INBOX -> {
            InboxWorkspacePane(
                onOpenTarget = { target -> navigateResolvedTarget(navController, target, uriHandler) },
            )
        }

        ProfileWorkspaceSection.ANNOUNCEMENTS -> {
            AnnouncementsScreen(
                state = announcementsState,
                onAction = onAnnouncementsAction,
                onNavigateBack = {},
                showBackButton = false,
            )
        }

        ProfileWorkspaceSection.STARS -> {
            StarredReposRoot(
                onNavigateBack = {},
                onNavigateToDetails = { repoId -> navController.navigate(GithubStoreGraph.DetailsScreen(repositoryId = repoId)) },
                onNavigateToDeveloperProfile = { username -> navController.navigate(GithubStoreGraph.DeveloperProfileScreen(username)) },
                onNavigateToAuthentication = { navController.navigate(GithubStoreGraph.AuthenticationScreen) },
                showBackButton = false,
            )
        }

        ProfileWorkspaceSection.FAVOURITES -> {
            FavouritesRoot(
                onNavigateBack = {},
                onNavigateToDetails = { repoId, owner, repo, sourceHost ->
                    navController.navigate(
                        GithubStoreGraph.DetailsScreen(repositoryId = repoId, owner = owner, repo = repo, sourceHost = sourceHost),
                    )
                },
                onNavigateToDeveloperProfile = { username -> navController.navigate(GithubStoreGraph.DeveloperProfileScreen(username)) },
                onNavigateToImportStars = { navController.navigate(GithubStoreGraph.ImportStarsScreen) },
                showBackButton = false,
            )
        }

        ProfileWorkspaceSection.RECENTLY_VIEWED -> {
            RecentlyViewedRoot(
                onNavigateBack = {},
                onNavigateToDetails = { repoId, owner, repo, sourceHost ->
                    navController.navigate(
                        GithubStoreGraph.DetailsScreen(repositoryId = repoId, owner = owner, repo = repo, sourceHost = sourceHost),
                    )
                },
                onNavigateToDeveloperProfile = { username -> navController.navigate(GithubStoreGraph.DeveloperProfileScreen(username)) },
                showBackButton = false,
            )
        }

        ProfileWorkspaceSection.WHATS_NEW -> {
            WhatsNewHistoryScreen(
                entries = whatsNewEntries,
                onNavigateBack = {},
                showBackButton = false,
            )
        }
    }
}

internal fun navigateResolvedTarget(
    navController: NavHostController,
    target: KomiResolvedTarget,
    uriHandler: UriHandler? = null,
) {
    when (target) {
        is KomiResolvedTarget.Repository -> {
            navController.navigate(GithubStoreGraph.DetailsScreen(owner = target.owner, repo = target.repo, sourceHost = target.sourceHost))
        }

        is KomiResolvedTarget.Release -> {
            navController.navigate(
                GithubStoreGraph.DetailsScreen(
                    owner = target.owner,
                    repo = target.repo,
                    sourceHost = target.sourceHost,
                    initialTab = "WHATS_NEW",
                ),
            )
        }

        is KomiResolvedTarget.Issue -> {
            navController.navigate(
                GithubStoreGraph.RepoIssueDetailScreen(
                    owner = target.owner,
                    repo = target.repo,
                    issueNumber = target.number,
                    sourceHost = target.sourceHost,
                ),
            )
        }

        is KomiResolvedTarget.PullRequest -> {
            navController.navigate(
                GithubStoreGraph.RepoIssueDetailScreen(
                    owner = target.owner,
                    repo = target.repo,
                    issueNumber = target.number,
                    sourceHost = target.sourceHost,
                ),
            )
        }

        is KomiResolvedTarget.CodePath -> {
            navController.navigate(GithubStoreGraph.DetailsScreen(owner = target.owner, repo = target.repo, sourceHost = target.sourceHost))
        }

        is KomiResolvedTarget.ExternalBrowser -> {
            val _ = uriHandler?.let { handler -> runCatching { handler.openUri(target.url) } }
        }
    }
}
