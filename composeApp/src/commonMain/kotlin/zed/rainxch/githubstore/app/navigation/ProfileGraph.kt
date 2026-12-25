package zed.rainxch.githubstore.app.navigation

import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.navigation
import kotlinx.coroutines.flow.StateFlow
import zed.rainxch.core.domain.navigation.KomiResolvedTarget
import zed.rainxch.core.presentation.components.bars.KomiTabCardState
import zed.rainxch.core.presentation.components.bars.LocalTabCardSlot
import zed.rainxch.core.presentation.components.buttons.KomiButton
import zed.rainxch.core.presentation.components.buttons.KomiButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalAnimatedVisibilityScope
import zed.rainxch.core.presentation.locals.LocalSharedTransitionScope
import zed.rainxch.core.presentation.navigation.GithubStoreGraph
import zed.rainxch.profile.presentation.ProfileRoot
import zed.rainxch.profile.presentation.ProfileWorkspaceSection
import zed.rainxch.profile.presentation.inbox.InboxWorkspacePane
import zed.rainxch.tweaks.presentation.utils.TweaksDeepLinkBus

fun NavGraphBuilder.profileGraph(
    navController: NavHostController,
    unreadAnnouncementsCount: StateFlow<Int>,
    unreadInboxCount: Int,
    tabCard: KomiTabCardState?,
    sharedTransitionScope: SharedTransitionScope,
) {
    navigation<GithubStoreGraph.ProfileGraph>(
        startDestination = GithubStoreGraph.ProfileGraph.ProfileScreen,
    ) {
        composable<GithubStoreGraph.ProfileGraph.ProfileScreen> {
            val unreadCount by unreadAnnouncementsCount.collectAsStateWithLifecycle()
            CompositionLocalProvider(
                LocalSharedTransitionScope provides sharedTransitionScope,
                LocalAnimatedVisibilityScope provides this@composable,
                LocalTabCardSlot provides tabCard?.slot(tabIdOf(GithubStoreGraph.ProfileGraph.ProfileScreen)),
            ) {
                ProfileRouteContent(
                    navController = navController,
                    hasUnreadAnnouncements = unreadCount > 0,
                    unreadInboxCount = unreadInboxCount,
                )
            }
        }
    }
}

@Composable
private fun ProfileRouteContent(
    navController: NavHostController,
    hasUnreadAnnouncements: Boolean,
    unreadInboxCount: Int,
) {
    ProfileRoot(
        onNavigateToAuthentication = { navController.navigate(GithubStoreGraph.AuthenticationScreen) },
        onNavigateToStarredRepos = { navController.navigate(GithubStoreGraph.StarredReposScreen) },
        onNavigateToFavouriteRepos = { navController.navigate(GithubStoreGraph.FavouritesScreen) },
        onNavigateToRecentlyViewed = { navController.navigate(GithubStoreGraph.RecentlyViewedScreen) },
        onNavigateToDevProfile = { username -> navController.navigate(GithubStoreGraph.DeveloperProfileScreen(username)) },
        onNavigateToWhatsNew = { navController.navigate(GithubStoreGraph.WhatsNewHistoryScreen) },
        onNavigateToAnnouncements = { navController.navigate(GithubStoreGraph.AnnouncementsScreen) },
        onNavigateToTweaks = { navController.navigate(GithubStoreGraph.TweaksScreen) },
        onNavigateToAbout = { navController.navigate(GithubStoreGraph.AboutScreen) },
        onNavigateToHostTokens = { navController.navigate(GithubStoreGraph.HostTokensScreen) },
        onNavigateToInbox = { navController.navigate(GithubStoreGraph.InboxScreen) },
        onNavigateToLicenses = { navController.navigate(GithubStoreGraph.LicensesScreen) },
        onNavigateToFeedback = {
            TweaksDeepLinkBus.requestOpenFeedback()
            navController.navigate(GithubStoreGraph.TweaksScreen)
        },
        onNavigateToRepository = { owner, repo, sourceHost ->
            navController.navigate(GithubStoreGraph.DetailsScreen(owner = owner, repo = repo, sourceHost = sourceHost))
        },
        hasUnreadAnnouncements = hasUnreadAnnouncements,
        unreadInboxCount = unreadInboxCount,
        workspaceContent = { section ->
            ProfileWorkspaceSlot(section = section, navController = navController)
        },
    )
}

@Composable
private fun ProfileWorkspaceSlot(
    section: ProfileWorkspaceSection,
    navController: NavHostController,
) {
    if (section == ProfileWorkspaceSection.INBOX) {
        InboxWorkspacePane(
            onOpenTarget = { target -> navigateResolvedTarget(navController, target) },
        )
        return
    }
    val (label, target) =
        when (section) {
            ProfileWorkspaceSection.STARS -> "打开已加星标的仓库" to GithubStoreGraph.StarredReposScreen
            ProfileWorkspaceSection.FAVOURITES -> "打开本机收藏夹" to GithubStoreGraph.FavouritesScreen
            ProfileWorkspaceSection.RECENTLY_VIEWED -> "打开最近浏览" to GithubStoreGraph.RecentlyViewedScreen
            ProfileWorkspaceSection.ANNOUNCEMENTS -> "打开公告动态" to GithubStoreGraph.AnnouncementsScreen
            ProfileWorkspaceSection.WHATS_NEW -> "查看版本新特性" to GithubStoreGraph.WhatsNewHistoryScreen
            ProfileWorkspaceSection.INBOX -> return
        }
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KomiText(text = label, role = KomiTextRole.SectionTitle)
        KomiButton(
            onClick = { navController.navigate(target) },
            label = label,
            variant = KomiButtonVariant.Tonal,
            size = KomiButtonSize.Sm,
        )
    }
}

internal fun navigateResolvedTarget(
    navController: NavHostController,
    target: KomiResolvedTarget,
) {
    when (target) {
        is KomiResolvedTarget.Repository -> {
            navController.navigate(GithubStoreGraph.DetailsScreen(owner = target.owner, repo = target.repo, sourceHost = target.sourceHost))
        }

        is KomiResolvedTarget.Release -> {
            navController.navigate(GithubStoreGraph.DetailsScreen(owner = target.owner, repo = target.repo, sourceHost = target.sourceHost))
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

        is KomiResolvedTarget.ExternalBrowser -> {}
    }
}
