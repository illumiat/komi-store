package zed.rainxch.profile.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import zed.rainxch.core.domain.model.appearance.ChromePlacement
import zed.rainxch.core.presentation.components.adaptive.KomiMasterDetailLayout
import zed.rainxch.core.presentation.components.adaptive.defaultMasterColumnWidth
import zed.rainxch.core.presentation.components.adaptive.rememberIsWideShell
import zed.rainxch.core.presentation.components.bars.KomiTopBar
import zed.rainxch.core.presentation.components.buttons.KomiIconButton
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.overlays.KomiToastState
import zed.rainxch.core.presentation.components.overlays.rememberKomiToastState
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.layout.withoutBottom
import zed.rainxch.core.presentation.locals.LocalChromePlacement
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.personality.utils.PersonalityPreview
import zed.rainxch.core.presentation.utils.ObserveAsEvents
import zed.rainxch.core.presentation.utils.arrowKeyScroll
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.logout_success
import zed.rainxch.githubstore.core.presentation.res.profile_title
import zed.rainxch.githubstore.core.presentation.res.tweaks_title
import zed.rainxch.profile.presentation.components.AboutAndFeedbackSheet
import zed.rainxch.profile.presentation.components.AccountCredentialsSheet
import zed.rainxch.profile.presentation.components.LogoutDialog
import zed.rainxch.profile.presentation.components.SocialListSheet
import zed.rainxch.profile.presentation.components.profileSections

private val PROFILE_NARROW_STAGE_WIDTH = 680.dp
private val PROFILE_TWO_PANE_MIN_CANVAS_WIDTH = 612.dp

@Composable
fun ProfileRoot(
    onNavigateToDevProfile: (username: String) -> Unit,
    onNavigateToAuthentication: () -> Unit,
    onNavigateToStarredRepos: () -> Unit,
    onNavigateToFavouriteRepos: () -> Unit,
    onNavigateToRecentlyViewed: () -> Unit,
    onNavigateToWhatsNew: () -> Unit,
    onNavigateToAnnouncements: () -> Unit,
    onNavigateToTweaks: () -> Unit,
    onNavigateToAbout: () -> Unit,
    hasUnreadAnnouncements: Boolean,
    onNavigateToHostTokens: () -> Unit = {},
    onNavigateToInbox: () -> Unit = {},
    onNavigateToRepository: (owner: String, repo: String, sourceHost: String?) -> Unit = { _, _, _ -> },
    onNavigateToLicenses: () -> Unit = {},
    onNavigateToFeedback: () -> Unit = {},
    unreadInboxCount: Int = 0,
    workspaceContent: (@Composable (ProfileWorkspaceSection) -> Unit)? = null,
    viewModel: ProfileViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toastState = rememberKomiToastState()

    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            ProfileEvent.OnLogoutSuccessful -> {
                toastState.success(getString(Res.string.logout_success))
            }

            is ProfileEvent.OnLogoutError -> {
                toastState.danger(event.message)
            }
        }
    }

    ProfileScreen(
        state = state,
        hasUnreadAnnouncements = hasUnreadAnnouncements,
        unreadInboxCount = unreadInboxCount,
        workspaceContent = workspaceContent,
        onAction = { action ->
            dispatchProfileAction(
                action = action,
                hasWorkspace = workspaceContent != null,
                onNavigateToAuthentication = onNavigateToAuthentication,
                onNavigateToHostTokens = onNavigateToHostTokens,
                onNavigateToTweaks = onNavigateToTweaks,
                onNavigateToAbout = onNavigateToAbout,
                onNavigateToLicenses = onNavigateToLicenses,
                onNavigateToFeedback = onNavigateToFeedback,
                onNavigateToDevProfile = onNavigateToDevProfile,
                onNavigateToInbox = onNavigateToInbox,
                onNavigateToStarredRepos = onNavigateToStarredRepos,
                onNavigateToFavouriteRepos = onNavigateToFavouriteRepos,
                onNavigateToRecentlyViewed = onNavigateToRecentlyViewed,
                onNavigateToAnnouncements = onNavigateToAnnouncements,
                onNavigateToWhatsNew = onNavigateToWhatsNew,
                viewModel = viewModel,
            )
        },
        onNavigateToInbox = onNavigateToInbox,
        onNavigateToStarredRepos = onNavigateToStarredRepos,
        onNavigateToFavouriteRepos = onNavigateToFavouriteRepos,
        onNavigateToRecentlyViewed = onNavigateToRecentlyViewed,
        onNavigateToAnnouncements = onNavigateToAnnouncements,
        onNavigateToWhatsNew = onNavigateToWhatsNew,
        toastState = toastState,
    )

    ProfileDialogs(
        state = state,
        onAction = viewModel::onAction,
        onNavigateToAuthentication = onNavigateToAuthentication,
        onNavigateToHostTokens = onNavigateToHostTokens,
        onNavigateToWhatsNew = onNavigateToWhatsNew,
        onNavigateToAbout = onNavigateToAbout,
        onNavigateToLicenses = onNavigateToLicenses,
        onNavigateToFeedback = onNavigateToFeedback,
        onNavigateToRepository = onNavigateToRepository,
        onNavigateToDevProfile = onNavigateToDevProfile,
    )
}

@Suppress("LongParameterList", "CyclomaticComplexMethod")
private fun dispatchProfileAction(
    action: ProfileAction,
    hasWorkspace: Boolean,
    onNavigateToAuthentication: () -> Unit,
    onNavigateToHostTokens: () -> Unit,
    onNavigateToTweaks: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onNavigateToLicenses: () -> Unit,
    onNavigateToFeedback: () -> Unit,
    onNavigateToDevProfile: (String) -> Unit,
    onNavigateToInbox: () -> Unit,
    onNavigateToStarredRepos: () -> Unit,
    onNavigateToFavouriteRepos: () -> Unit,
    onNavigateToRecentlyViewed: () -> Unit,
    onNavigateToAnnouncements: () -> Unit,
    onNavigateToWhatsNew: () -> Unit,
    viewModel: ProfileViewModel,
) {
    val workspaceTarget: Pair<ProfileWorkspaceSection, () -> Unit>? =
        when (action) {
            ProfileAction.OnInboxClick -> ProfileWorkspaceSection.INBOX to onNavigateToInbox
            ProfileAction.OnStarredReposClick -> ProfileWorkspaceSection.STARS to onNavigateToStarredRepos
            ProfileAction.OnFavouriteReposClick -> ProfileWorkspaceSection.FAVOURITES to onNavigateToFavouriteRepos
            ProfileAction.OnRecentlyViewedClick -> ProfileWorkspaceSection.RECENTLY_VIEWED to onNavigateToRecentlyViewed
            ProfileAction.OnAnnouncementsClick -> ProfileWorkspaceSection.ANNOUNCEMENTS to onNavigateToAnnouncements
            ProfileAction.OnWhatsNewClick -> ProfileWorkspaceSection.WHATS_NEW to onNavigateToWhatsNew
            else -> null
        }
    if (workspaceTarget != null) {
        viewModel.onAction(ProfileAction.OnWorkspaceSelected(workspaceTarget.first))
        if (!hasWorkspace) workspaceTarget.second()
        return
    }
    when (action) {
        ProfileAction.OnLoginClick -> onNavigateToAuthentication()
        ProfileAction.OnHostTokensClick -> onNavigateToHostTokens()
        ProfileAction.OnTweaksClick -> onNavigateToTweaks()
        ProfileAction.OnAboutClick -> onNavigateToAbout()
        ProfileAction.OnLicensesClick -> onNavigateToLicenses()
        ProfileAction.OnFeedbackClick -> onNavigateToFeedback()
        is ProfileAction.OnRepositoriesClick -> onNavigateToDevProfile(action.username)
        else -> viewModel.onAction(action)
    }
}

@Suppress("LongParameterList")
@Composable
private fun ProfileDialogs(
    state: ProfileState,
    onAction: (ProfileAction) -> Unit,
    onNavigateToAuthentication: () -> Unit,
    onNavigateToHostTokens: () -> Unit,
    onNavigateToWhatsNew: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onNavigateToLicenses: () -> Unit,
    onNavigateToFeedback: () -> Unit,
    onNavigateToRepository: (owner: String, repo: String, sourceHost: String?) -> Unit,
    onNavigateToDevProfile: (username: String) -> Unit,
) {
    if (state.isAccountSheetVisible) {
        AccountCredentialsSheet(
            state = state,
            onAction = { action ->
                when (action) {
                    ProfileAction.OnLoginClick -> onNavigateToAuthentication()
                    ProfileAction.OnHostTokensClick -> onNavigateToHostTokens()
                    else -> onAction(action)
                }
            },
        )
    }

    if (state.isAboutSheetVisible) {
        AboutAndFeedbackSheet(
            onAction = { action ->
                when (action) {
                    ProfileAction.OnWhatsNewClick -> onNavigateToWhatsNew()
                    ProfileAction.OnAboutClick -> onNavigateToAbout()
                    ProfileAction.OnLicensesClick -> onNavigateToLicenses()
                    ProfileAction.OnFeedbackClick -> onNavigateToFeedback()
                    else -> onAction(action)
                }
            },
        )
    }

    state.activeSocialTab?.let { tab ->
        SocialListSheet(
            state = state,
            tab = tab,
            onDismiss = { onAction(ProfileAction.OnSocialSheetDismiss) },
            onRepoClick = onNavigateToRepository,
            onUserClick = onNavigateToDevProfile,
        )
    }

    if (state.isLogoutDialogVisible) {
        LogoutDialog(
            onDismissRequest = { onAction(ProfileAction.OnLogoutDismiss) },
            onLogout = { onAction(ProfileAction.OnLogoutConfirmClick) },
        )
    }
}

@Composable
fun ProfileScreen(
    state: ProfileState,
    onAction: (ProfileAction) -> Unit,
    toastState: KomiToastState,
    hasUnreadAnnouncements: Boolean = false,
    unreadInboxCount: Int = 0,
    workspaceContent: (@Composable (ProfileWorkspaceSection) -> Unit)? = null,
    onNavigateToInbox: () -> Unit = {},
    onNavigateToStarredRepos: () -> Unit = {},
    onNavigateToFavouriteRepos: () -> Unit = {},
    onNavigateToRecentlyViewed: () -> Unit = {},
    onNavigateToAnnouncements: () -> Unit = {},
    onNavigateToWhatsNew: () -> Unit = {},
) {
    val isWideShell = rememberIsWideShell()
    KomiScaffold(
        topBar =
            if (isWideShell) {
                null
            } else {
                {
                    ProfileCompactTopBar(
                        onTweaksClick = { onAction(ProfileAction.OnTweaksClick) },
                    )
                }
            },
        toastState = toastState,
    ) { innerPadding ->
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding.withoutBottom())
                    .consumeWindowInsets(innerPadding.withoutBottom()),
        ) {
            val isTwoPane = maxWidth >= PROFILE_TWO_PANE_MIN_CANVAS_WIDTH && workspaceContent != null
            val bottomPadding = innerPadding.calculateBottomPadding()
            val dispatchAction: (ProfileAction) -> Unit = { action ->
                if (!isTwoPane) {
                    when (action) {
                        ProfileAction.OnInboxClick -> onNavigateToInbox()
                        ProfileAction.OnStarredReposClick -> onNavigateToStarredRepos()
                        ProfileAction.OnFavouriteReposClick -> onNavigateToFavouriteRepos()
                        ProfileAction.OnRecentlyViewedClick -> onNavigateToRecentlyViewed()
                        ProfileAction.OnAnnouncementsClick -> onNavigateToAnnouncements()
                        ProfileAction.OnWhatsNewClick -> onNavigateToWhatsNew()
                        else -> onAction(action)
                    }
                } else {
                    onAction(action)
                }
            }

            if (isTwoPane) {
                val personality = LocalPersonality.current
                val isManga = personality is MangaPersonality
                val dividerColor = if (isManga) personality.colors.outline else personality.colors.outlineVariant
                val dividerWidth = if (isManga) 2.dp else 1.dp
                KomiMasterDetailLayout(
                    activeDetailKey = state.activeWorkspace,
                    onBackFromDetail = {},
                    minCanvasWidth = PROFILE_TWO_PANE_MIN_CANVAS_WIDTH,
                    masterWidthFor = ::defaultMasterColumnWidth,
                    masterPane = {
                        val listState = rememberLazyListState()
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 16.dp + bottomPadding),
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .drawBehind {
                                        val stroke = dividerWidth.toPx()
                                        drawLine(
                                            color = dividerColor,
                                            start = Offset(size.width - stroke / 2f, 0f),
                                            end = Offset(size.width - stroke / 2f, size.height),
                                            strokeWidth = stroke,
                                        )
                                    }.arrowKeyScroll(listState, autoFocus = true),
                        ) {
                            profileSections(
                                state = state,
                                hasUnreadAnnouncements = hasUnreadAnnouncements,
                                unreadInboxCount = unreadInboxCount,
                                isTwoPane = true,
                                onAction = dispatchAction,
                            )
                        }
                    },
                    detailPane = { section ->
                        Box(modifier = Modifier.fillMaxSize()) {
                            workspaceContent(section)
                        }
                    },
                )
            } else {
                val listState = rememberLazyListState()
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    KomiStageRail(maxWidth = PROFILE_NARROW_STAGE_WIDTH, modifier = Modifier.fillMaxHeight()) {
                        LazyColumn(
                            state = listState,
                            contentPadding =
                                PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + bottomPadding),
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .arrowKeyScroll(listState, autoFocus = true),
                        ) {
                            profileSections(
                                state = state,
                                hasUnreadAnnouncements = hasUnreadAnnouncements,
                                unreadInboxCount = unreadInboxCount,
                                isTwoPane = false,
                                onAction = dispatchAction,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileCompactTopBar(onTweaksClick: () -> Unit) {
    val isCompactBottomClassic =
        LocalPersonality.current is ClassicPersonality &&
            LocalChromePlacement.current == ChromePlacement.BOTTOM
    KomiTopBar(
        title = if (isCompactBottomClassic) "" else stringResource(Res.string.profile_title),
        actions = {
            KomiIconButton(
                icon = Icons.Outlined.Settings,
                contentDescription = stringResource(Res.string.tweaks_title),
                onClick = onTweaksClick,
            )
        },
    )
}

@Preview
@Composable
private fun Preview() {
    PersonalityPreview {
        ProfileScreen(
            state = ProfileState(),
            onAction = {},
            toastState = rememberKomiToastState(),
        )
    }
}
