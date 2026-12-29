package zed.rainxch.details.presentation

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import zed.rainxch.core.presentation.icons.rounded.LinkOff
import zed.rainxch.core.presentation.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import zed.rainxch.core.presentation.icons.rounded.StarBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import zed.rainxch.core.domain.isDesktop
import zed.rainxch.core.domain.model.appearance.ChromePlacement
import zed.rainxch.core.domain.model.error.RefreshError
import zed.rainxch.core.domain.model.installation.isReallyInstalled
import zed.rainxch.core.domain.utils.applyThemeAwareImages
import zed.rainxch.core.presentation.components.GatewayAccessNoticeBanner
import zed.rainxch.core.presentation.components.markdown.MarkdownRenderBlock
import zed.rainxch.core.presentation.components.markdown.splitMarkdownIntoRenderBlocks
import zed.rainxch.core.presentation.model.toUi
import zed.rainxch.core.presentation.components.InstalledAppIcon
import zed.rainxch.core.presentation.components.ScrollbarContainer
import zed.rainxch.core.presentation.components.bars.KomiTopBar
import zed.rainxch.core.presentation.components.buttons.KomiButton
import zed.rainxch.core.presentation.components.buttons.KomiButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.overlays.KomiDialog
import zed.rainxch.core.presentation.components.overlays.KomiToastState
import zed.rainxch.core.presentation.components.overlays.rememberOverlayDismiss
import zed.rainxch.core.presentation.components.overlays.rememberOverlayDismissWithAction
import zed.rainxch.core.presentation.components.overlays.rememberKomiToastState
import zed.rainxch.core.presentation.components.refresh.KomiPullToRefresh
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalChromePlacement
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.locals.LocalScrollbarEnabled
import zed.rainxch.core.presentation.layout.withoutBottom
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.personality.utils.KomiSeededTheme
import zed.rainxch.core.presentation.personality.utils.PersonalityPreview
import zed.rainxch.core.presentation.utils.ObserveAsEvents
import zed.rainxch.core.presentation.utils.rememberNotificationPermissionRequester
import zed.rainxch.core.presentation.utils.arrowKeyScroll
import zed.rainxch.core.presentation.utils.contentWidthCap
import zed.rainxch.core.presentation.utils.isPullToRefreshSupported
import zed.rainxch.core.presentation.utils.rememberIconSeedColor
import zed.rainxch.details.presentation.components.ApkInspectSheet
import zed.rainxch.details.presentation.components.PlatformHandoffSheet
import zed.rainxch.details.presentation.components.sections.about
import zed.rainxch.details.presentation.components.sections.deferredSections
import zed.rainxch.details.presentation.components.sections.detailsSkeleton
import zed.rainxch.details.presentation.components.sections.header
import zed.rainxch.details.presentation.components.sections.logs
import zed.rainxch.core.presentation.components.adaptive.ADAPTIVE_DETAILS_MIN_CANVAS_WIDTH
import zed.rainxch.core.presentation.components.adaptive.KomiMasterDetailLayout
import zed.rainxch.core.presentation.components.adaptive.detailsMasterColumnWidth
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.update.UpdatePolicyCallbacks
import zed.rainxch.core.presentation.components.update.UpdatePolicyOverlay
import zed.rainxch.core.presentation.components.update.UpdatePolicyState
import zed.rainxch.details.presentation.components.sections.CompactStatsStrip
import zed.rainxch.details.presentation.components.sections.DetailsRailHeader
import zed.rainxch.details.presentation.components.sections.DetailsTabBar
import zed.rainxch.details.presentation.components.sections.DetailsTopBarActions
import zed.rainxch.details.presentation.components.sections.InlineDetailsContextTitle
import zed.rainxch.details.presentation.components.sections.reviews
import zed.rainxch.details.presentation.components.sections.stats
import zed.rainxch.details.presentation.components.sections.whatsNew
import zed.rainxch.details.presentation.components.states.ErrorState
import zed.rainxch.githubstore.core.presentation.res.*
import zed.rainxch.details.presentation.res.Res as DetailsRes
import zed.rainxch.details.presentation.res.details_remove_from_library_dialog_body
import zed.rainxch.details.presentation.res.details_remove_from_library_dialog_confirm
import zed.rainxch.details.presentation.res.details_remove_from_library_dialog_title
import zed.rainxch.details.presentation.res.details_remove_from_library_menu
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds

@Suppress("CyclomaticComplexMethod")
@Composable
fun DetailsRoot(
    onNavigateBack: () -> Unit,
    onNavigateToDeveloperProfile: (username: String) -> Unit,
    onOpenRepositoryInApp: (repoId: Long) -> Unit,
    onNavigateToAbout: (repoId: Long, owner: String, repo: String, sourceHost: String?, translateTo: String?) -> Unit,
    onNavigateToWhatsNew: (repoId: Long, owner: String, repo: String, sourceHost: String?) -> Unit,
    onNavigateToIssues: (owner: String, repo: String) -> Unit,
    onNavigateToSecurity: (owner: String, repo: String) -> Unit,
    onNavigateToMarkdownViewer: (url: String) -> Unit,
    onNavigateToReviews: (
        owner: String,
        repo: String,
        sourceHost: String?,
        openComposer: Boolean,
        composerRating: Int,
        version: String?,
        appLabel: String?,
    ) -> Unit,
    onNavigateToAuthentication: (() -> Unit)? = null,
    onOpenRoutingSettings: (() -> Unit)? = null,
    onNavigateToIssuesWithHost: ((owner: String, repo: String, sourceHost: String?) -> Unit)? = null,
    onNavigateToSecurityWithHost: ((owner: String, repo: String, sourceHost: String?) -> Unit)? = null,
    codeTabContent: (@Composable (DetailsCodeTabArgs) -> Unit)? = null,
    issuesAndPullsTabContent: (
        @Composable (owner: String, repo: String, sourceHost: String?, openIssuesCount: Int?, bottomInset: Dp) -> Unit
    )? = null,
    viewModel: DetailsViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toastState = rememberKomiToastState()
    val coroutineScope = rememberCoroutineScope()
    val requestNotificationPermission = rememberNotificationPermissionRequester()

    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is DetailsEvent.OnOpenRepositoryInApp -> {
                onOpenRepositoryInApp(event.repositoryId)
            }

            is DetailsEvent.OnMessage -> {
                coroutineScope.launch {
                    toastState.show(event.message)
                }
            }

            is DetailsEvent.OnRefreshError -> {
                coroutineScope.launch {
                    val seconds = event.retryAfterSeconds?.toInt() ?: 0
                    val text = when (event.kind) {
                        RefreshError.COOLDOWN -> getString(
                            Res.string.details_refresh_snackbar_cooldown,
                            seconds.coerceAtLeast(1),
                        )

                        RefreshError.BUDGET_EXHAUSTED -> getString(
                            Res.string.details_refresh_snackbar_budget_exhausted,
                            seconds.coerceAtLeast(1),
                        )

                        RefreshError.ARCHIVED -> getString(Res.string.details_refresh_snackbar_archived)
                        RefreshError.NOT_FOUND -> getString(Res.string.details_refresh_snackbar_not_found)
                        RefreshError.UPSTREAM -> getString(Res.string.details_refresh_snackbar_upstream)
                        RefreshError.GENERIC -> getString(Res.string.details_refresh_snackbar_generic)
                    }
                    toastState.show(text)
                }
            }
        }
    }

    // Classic takes the page's colors from the app's icon, sheets and dialogs included.
    val seed =
        if (LocalPersonality.current is MangaPersonality) {
            null
        } else {
            rememberIconSeedColor(
                packageName = state.installedApp?.takeIf { it.isReallyInstalled() }?.packageName,
                imageUrl = state.userProfile?.avatarUrl ?: state.repository?.owner?.avatarUrl,
            )
        }
    KomiSeededTheme(seed = seed) {
        DetailsScreen(
            state = state,
            toastState = toastState,
            onNavigateToAuthentication = onNavigateToAuthentication,
            onOpenRoutingSettings = onOpenRoutingSettings,
            onAction = { action ->
                when (action) {
                    DetailsAction.OnNavigateBackClick -> {
                        onNavigateBack()
                    }

                    is DetailsAction.OpenDeveloperProfile -> {
                        onNavigateToDeveloperProfile(action.username)
                    }

                    is DetailsAction.OnMessage -> {
                        coroutineScope.launch {
                            toastState.show(getString(action.messageText))
                        }
                    }

                    DetailsAction.InstallPrimary,
                    DetailsAction.UpdateApp,
                    is DetailsAction.DownloadAsset,
                    is DetailsAction.OnDownloadForTransfer,
                    DetailsAction.ResumeDownload,
                    -> {
                        requestNotificationPermission()
                        viewModel.onAction(action)
                    }

                    else -> {
                        viewModel.onAction(action)
                    }
                }
            },
            onTranslateLanguage = state.repository?.let { repo ->
                { code ->
                    onNavigateToAbout(
                        repo.id,
                        repo.owner.login,
                        repo.name,
                        repo.sourceHost,
                        code,
                    )
                }
            },
            onReadMoreWhatsNew = state.repository?.let { repo ->
                {
                    onNavigateToWhatsNew(
                        repo.id,
                        repo.owner.login,
                        repo.name,
                        repo.sourceHost,
                    )
                }
            },
            onOpenIssues =
                state.repository?.let { repo ->
                    {
                        if (onNavigateToIssuesWithHost != null) {
                            onNavigateToIssuesWithHost(repo.owner.login, repo.name, repo.sourceHost)
                        } else if (repo.sourceHost == null) {
                            onNavigateToIssues(repo.owner.login, repo.name)
                        }
                    }
                },
            onOpenSecurity =
                state.repository?.let { repo ->
                    {
                        if (onNavigateToSecurityWithHost != null) {
                            onNavigateToSecurityWithHost(repo.owner.login, repo.name, repo.sourceHost)
                        } else if (repo.sourceHost == null) {
                            onNavigateToSecurity(repo.owner.login, repo.name)
                        }
                    }
                },
            codeTabContent = codeTabContent,
            issuesAndPullsTabContent = issuesAndPullsTabContent,
            onOpenReviews = state.repository?.let { repo ->
                { composerRating ->
                    onNavigateToReviews(
                        repo.owner.login,
                        repo.name,
                        repo.sourceHost,
                        composerRating != null,
                        composerRating ?: 0,
                        state.installedApp?.installedVersion ?: state.selectedRelease?.tagName,
                        state.selectedAppLabel,
                    )
                }
            },
        )

        state.handoff?.let { handoff ->
            PlatformHandoffSheet(handoff = handoff, onAction = viewModel::onAction)
        }

        state.downgradeWarning?.let { warning ->
            KomiDialog(
                onDismissRequest = {
                    viewModel.onAction(DetailsAction.OnDismissDowngradeWarning)
                },
                title = {
                    KomiText(
                        text = stringResource(Res.string.downgrade_warning_title),
                        role = KomiTextRole.CardTitle,
                    )
                },
                text = {
                    val personality = LocalPersonality.current
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val targetName =
                            state.installedApps.firstOrNull { it.packageName == warning.packageName }
                                ?.appName
                                ?: warning.packageName
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            InstalledAppIcon(
                                packageName = warning.packageName,
                                appName = targetName,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(personality.shape.cornerSmall)),
                            )
                            Column {
                                KomiText(
                                    text = targetName,
                                    role = KomiTextRole.ItemTitle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                KomiText(
                                    text = warning.packageName,
                                    role = KomiTextRole.Caption,
                                    color = personality.colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        KomiText(
                            text =
                                stringResource(
                                    Res.string.downgrade_warning_message,
                                    warning.targetVersion,
                                    warning.currentVersion,
                                ),
                            role = KomiTextRole.Body,
                        )
                        KomiText(
                            text =
                                stringResource(
                                    Res.string.downgrade_warning_uninstall_note,
                                    warning.currentVersion,
                                ),
                            role = KomiTextRole.Body,
                            color = personality.colors.error,
                        )
                    }
                },
                confirmButton = {
                    val personality = LocalPersonality.current
                    val dialogSurfaceIsDark = personality.colors.surfaceContainerHigh.luminance() < 0.5f
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        KomiButton(
                            onClick = {
                                viewModel.onAction(DetailsAction.OnDismissDowngradeWarning)
                            },
                            label = stringResource(Res.string.cancel),
                            variant = KomiButtonVariant.Text,
                            size = KomiButtonSize.Sm,
                            containerColor = Color.Transparent,
                            contentColor =
                                if (dialogSurfaceIsDark) {
                                    Color(0xFFBCBCBC)
                                } else {
                                    Color(0xFF747474)
                                },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val dismissWithAction =
                                rememberOverlayDismissWithAction {
                                    viewModel.onAction(DetailsAction.OnDismissDowngradeWarning)
                                }
                            KomiButton(
                                onClick = {
                                    dismissWithAction { viewModel.onAction(DetailsAction.OnConfirmDowngradeUninstall) }
                                },
                                label = stringResource(Res.string.uninstall_first),
                                variant = KomiButtonVariant.Text,
                                size = KomiButtonSize.Sm,
                                containerColor = Color.Transparent,
                                contentColor = personality.colors.error,
                            )
                            KomiButton(
                                onClick = {
                                    dismissWithAction { viewModel.onAction(DetailsAction.OnConfirmDowngradeInstall) }
                                },
                                label = stringResource(Res.string.install_anyway),
                                variant = KomiButtonVariant.Text,
                                size = KomiButtonSize.Sm,
                                containerColor = Color.Transparent,
                                contentColor =
                                    if (dialogSurfaceIsDark) {
                                        Color(0xFFB6C4FF)
                                    } else {
                                        Color(0xFF3B5BDB)
                                    },
                            )
                        }
                    }
                },
            )
        }

        state.signingKeyWarning?.let { warning ->
            KomiDialog(
                onDismissRequest = {
                    viewModel.onAction(DetailsAction.OnDismissSigningKeyWarning)
                },
                title = {
                    KomiText(
                        text = stringResource(Res.string.signing_key_changed_title),
                        role = KomiTextRole.CardTitle,
                    )
                },
                text = {
                    KomiText(
                        text =
                            stringResource(
                                Res.string.signing_key_changed_message,
                                warning.expectedFingerprint.take(19),
                                warning.actualFingerprint.take(19),
                            ),
                        role = KomiTextRole.Body,
                    )
                },
                confirmButton = {
                    val dismissWithAction =
                        rememberOverlayDismissWithAction {
                            viewModel.onAction(DetailsAction.OnDismissSigningKeyWarning)
                        }
                    KomiButton(
                        onClick = {
                            dismissWithAction { viewModel.onAction(DetailsAction.OnOverrideSigningKeyWarning) }
                        },
                        label = stringResource(Res.string.install_anyway),
                        variant = KomiButtonVariant.Text,
                        size = KomiButtonSize.Sm,
                    )
                },
                dismissButton = {
                    val dismiss = rememberOverlayDismiss { viewModel.onAction(DetailsAction.OnDismissSigningKeyWarning) }
                    KomiButton(
                        onClick = dismiss,
                        label = stringResource(Res.string.cancel),
                        variant = KomiButtonVariant.Text,
                        size = KomiButtonSize.Sm,
                    )
                },
            )
        }

        if (state.showUninstallConfirmation) {
            val appName = state.installedApp?.appName ?: ""
            KomiDialog(
                onDismissRequest = {
                    viewModel.onAction(DetailsAction.OnDismissUninstallConfirmation)
                },
                title = {
                    KomiText(
                        text = stringResource(Res.string.confirm_uninstall_title),
                        role = KomiTextRole.CardTitle,
                    )
                },
                text = {
                    KomiText(
                        text = stringResource(Res.string.confirm_uninstall_message, appName),
                        role = KomiTextRole.Body,
                    )
                },
                confirmButton = {
                    val dismissWithAction =
                        rememberOverlayDismissWithAction {
                            viewModel.onAction(DetailsAction.OnDismissUninstallConfirmation)
                        }
                    KomiButton(
                        onClick = {
                            dismissWithAction { viewModel.onAction(DetailsAction.OnConfirmUninstall) }
                        },
                        label = stringResource(Res.string.uninstall),
                        variant = KomiButtonVariant.Text,
                        size = KomiButtonSize.Sm,
                    )
                },
                dismissButton = {
                    val dismiss = rememberOverlayDismiss { viewModel.onAction(DetailsAction.OnDismissUninstallConfirmation) }
                    KomiButton(
                        onClick = dismiss,
                        label = stringResource(Res.string.cancel),
                        variant = KomiButtonVariant.Text,
                        size = KomiButtonSize.Sm,
                    )
                },
            )
        }

        if (state.showUnlinkConfirmation) {
            val appName = state.installedApp?.appName ?: ""
            KomiDialog(
                onDismissRequest = {
                    viewModel.onAction(DetailsAction.OnDismissUnlinkConfirmation)
                },
                title = {
                    KomiText(
          text = stringResource(DetailsRes.string.details_remove_from_library_dialog_title),
                        role = KomiTextRole.CardTitle,
                    )
                },
                text = {
                    KomiText(
                        text = stringResource(
              DetailsRes.string.details_remove_from_library_dialog_body,
                            appName
                        ),
                        role = KomiTextRole.Body,
                    )
                },
                confirmButton = {
                    val dismissWithAction =
                        rememberOverlayDismissWithAction {
                            viewModel.onAction(DetailsAction.OnDismissUnlinkConfirmation)
                        }
                    KomiButton(
                        onClick = {
                            dismissWithAction { viewModel.onAction(DetailsAction.OnConfirmUnlinkExternalApp) }
                        },
          label = stringResource(DetailsRes.string.details_remove_from_library_dialog_confirm),
                        variant = KomiButtonVariant.Text,
                        size = KomiButtonSize.Sm,
                    )
                },
                dismissButton = {
                    val dismiss = rememberOverlayDismiss { viewModel.onAction(DetailsAction.OnDismissUnlinkConfirmation) }
                    KomiButton(
                        onClick = dismiss,
                        label = stringResource(Res.string.cancel),
                        variant = KomiButtonVariant.Text,
                        size = KomiButtonSize.Sm,
                    )
                },
            )
        }

        if (state.showExternalInstallerPrompt) {
            KomiDialog(
                onDismissRequest = {
                    viewModel.onAction(DetailsAction.DismissExternalInstallerPrompt)
                },
                title = {
                    KomiText(
                        text = stringResource(Res.string.install_permission_unavailable),
                        role = KomiTextRole.CardTitle,
                    )
                },
                text = {
                    KomiText(
                        text = stringResource(Res.string.install_permission_blocked_message),
                        role = KomiTextRole.Body,
                    )
                },
                confirmButton = {
                    val dismissWithAction =
                        rememberOverlayDismissWithAction {
                            viewModel.onAction(DetailsAction.DismissExternalInstallerPrompt)
                        }
                    KomiButton(
                        onClick = {
                            dismissWithAction { viewModel.onAction(DetailsAction.OpenWithExternalInstaller) }
                        },
                        label = stringResource(Res.string.open_with_external_installer),
                        variant = KomiButtonVariant.Text,
                        size = KomiButtonSize.Sm,
                    )
                },
                dismissButton = {
                    val dismiss = rememberOverlayDismiss { viewModel.onAction(DetailsAction.DismissExternalInstallerPrompt) }
                    KomiButton(
                        onClick = dismiss,
                        label = stringResource(Res.string.dismiss),
                        variant = KomiButtonVariant.Text,
                        size = KomiButtonSize.Sm,
                    )
                },
            )
        }

        if (state.isApkInspectSheetVisible) {
            ApkInspectSheet(
                inspection = state.apkInspection,
                isLoading = state.isApkInspectLoading,
                onDismiss = { viewModel.onAction(DetailsAction.OnDismissApkInspect) },
            )
        }

        if (state.isPolicySheetVisible) {
            state.installedApp?.let { app ->
                UpdatePolicyOverlay(
                    policy =
                        UpdatePolicyState(
                            appName = app.appName,
                            packageName = app.packageName,
                            updateCheckEnabled = app.updateCheckEnabled,
                            includePreReleases = app.includePreReleases,
                            detectAssetRebuilds = app.detectAssetRebuildsInRelease,
                            preferredVariant = app.preferredAssetVariant,
                            assetFilter = state.assetFilterDraft,
                            assetFilterFallbackEnabled = state.assetFilterFallbackDraft,
                        ),
                    callbacks =
                        UpdatePolicyCallbacks(
                            onDismiss = { viewModel.onAction(DetailsAction.DismissPolicySheet) },
                            onToggleUpdateCheck = { viewModel.onAction(DetailsAction.ToggleUpdateCheckEnabled(it)) },
                            onTogglePreReleases = { viewModel.onAction(DetailsAction.ToggleIncludeBetas) },
                            onToggleDetectRebuilds = { viewModel.onAction(DetailsAction.ToggleDetectAssetRebuilds(it)) },
                            onResetVariant = { viewModel.onAction(DetailsAction.ResetPreferredVariant) },
                            onAssetFilterChanged = { viewModel.onAction(DetailsAction.UpdateAssetFilterDraft(it)) },
                            onToggleAssetFilterFallback = { viewModel.onAction(DetailsAction.ToggleAssetFilterFallback(it)) },
                            onSaveAssetFilter = { viewModel.onAction(DetailsAction.SaveAssetFilter) },
                            onClearAssetFilter = { viewModel.onAction(DetailsAction.ClearAssetFilter) },
                        ),
                )
            }
        }
    }
}

@Suppress("CyclomaticComplexMethod", "LongMethod")
@Composable
fun DetailsScreen(
    state: DetailsState,
    onAction: (DetailsAction) -> Unit,
    toastState: KomiToastState,
    onTranslateLanguage: ((String) -> Unit)? = null,
    onReadMoreWhatsNew: (() -> Unit)? = null,
    onOpenIssues: (() -> Unit)? = null,
    onOpenSecurity: (() -> Unit)? = null,
    onOpenReviews: ((composerRating: Int?) -> Unit)? = null,
    onNavigateToAuthentication: (() -> Unit)? = null,
    onOpenRoutingSettings: (() -> Unit)? = null,
    codeTabContent: (@Composable (DetailsCodeTabArgs) -> Unit)? = null,
    issuesAndPullsTabContent: (
        @Composable (owner: String, repo: String, sourceHost: String?, openIssuesCount: Int?, bottomInset: Dp) -> Unit
    )? = null,
) {
    val activeReadme =
        if (state.aboutTranslation.isShowingTranslation && !state.aboutTranslation.translatedText.isNullOrBlank()) {
            state.aboutTranslation.translatedText
        } else {
            state.readmeMarkdown
        }
    val activeRelease =
        state.selectedRelease?.let { release ->
            if (state.whatsNewTranslation.isShowingTranslation && !state.whatsNewTranslation.translatedText.isNullOrBlank()) {
                release.copy(description = state.whatsNewTranslation.translatedText)
            } else {
                release
            }
        }
    val displayState =
        if (state.isPageTranslated && !state.translatedDescription.isNullOrBlank() && state.repository != null) {
            state.copy(repository = state.repository.copy(description = state.translatedDescription))
        } else {
            state
        }

    val isManga = LocalPersonality.current is MangaPersonality
    val chromePlacement = LocalChromePlacement.current
    val contextAppName = state.installedApp?.appName ?: state.repository?.name.orEmpty()
    val contextVersionLabel = state.selectedRelease?.tagName

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val canvasWidth = maxWidth
        val isWideDetail = canvasWidth >= ADAPTIVE_DETAILS_MIN_CANVAS_WIDTH
        val isNonOverviewLoaded = !isWideDetail && state.selectedTab != DetailsTab.OVERVIEW && state.repository != null
        val hasTopBarChrome = chromePlacement == ChromePlacement.TOP || isManga
        val showTopBarContextTitle = isNonOverviewLoaded && hasTopBarChrome
        val showInlineBottomContextHeader = isNonOverviewLoaded && !hasTopBarChrome

        KomiScaffold(
            topBar = {
                KomiStageRail(maxWidth = 960.dp) {
                    KomiTopBar(
                        title = if (showTopBarContextTitle) contextAppName else "",
                        subtitle = if (showTopBarContextTitle) contextVersionLabel else null,
                        onBack = { onAction(DetailsAction.OnNavigateBackClick) },
                        actions =
                            if (state.repository != null) {
                                {
                                    DetailsTopBarActions(
                                        state = state,
                                        onAction = onAction,
                                        compactWithTitle = showTopBarContextTitle,
                                    )
                                }
                            } else {
                                null
                            },
                    )
                }
            },
            toastState = toastState,
        ) { innerPadding ->
            val bottomInset = innerPadding.calculateBottomPadding()
            if (state.repository == null && state.accessNotice != null) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(innerPadding.withoutBottom())
                            .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 24.dp + bottomInset),
                    contentAlignment = Alignment.Center,
                ) {
                    GatewayAccessNoticeBanner(
                        notice = state.accessNotice.toUi(),
                        onSignInClick = onNavigateToAuthentication,
                        onRetryClick = { onAction(DetailsAction.Retry) },
                        onOpenRoutingSettingsClick = onOpenRoutingSettings,
                        modifier = Modifier.widthIn(max = 480.dp),
                    )
                }
                return@KomiScaffold
            }

            if (state.errorMessage != null) {
                ErrorState(state.errorMessage, onAction)
                return@KomiScaffold
            }

            val density = LocalDensity.current
            var containerHeightDp by remember { mutableStateOf(0.dp) }
            val collapsedSectionHeight = containerHeightDp * 0.4f
            val listState = rememberLazyListState()
            val leftListState = rememberLazyListState()
            val isScrollbarEnabled = LocalScrollbarEnabled.current
            val readingWidthDp = contentWidthCap()
            val pullEnabled = remember { isPullToRefreshSupported() }
            val isDark = isSystemInDarkTheme()
            var readmeBlocks by remember(activeReadme, isDark) {
                mutableStateOf<ImmutableList<MarkdownRenderBlock>?>(null)
            }
            LaunchedEffect(activeReadme, isDark) {
                val raw = activeReadme
                readmeBlocks =
                    if (raw.isNullOrBlank()) {
                        null
                    } else {
                        withContext(Dispatchers.Default) {
                            val themed = applyThemeAwareImages(raw, isDark = isDark)
                            splitMarkdownIntoRenderBlocks(themed)
                        }
                    }
            }
            // Keep the first visible Markdown block anchored across rail collapse toggles (VG-06).
            LaunchedEffect(state.isMasterRailCollapsed) {
                val anchorIdx = listState.firstVisibleItemIndex
                val anchorOffset = listState.firstVisibleItemScrollOffset
                if (anchorIdx > 0 || anchorOffset > 0) {
                    listState.scrollToItem(anchorIdx, anchorOffset)
                }
            }

            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding.withoutBottom())
                        .onSizeChanged { size ->
                            val newHeight = with(density) { size.height.toDp() }
                            if (newHeight != containerHeightDp) containerHeightDp = newHeight
                        },
            ) {
                val rightHPad = if (isWideDetail) 16.dp else 12.dp
                val compactStats = containerHeightDp < 750.dp || detailsMasterColumnWidth(canvasWidth) < 268.dp

                val rightBody: @Composable () -> Unit = {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (showInlineBottomContextHeader) {
                            InlineDetailsContextTitle(
                                appName = contextAppName,
                                versionLabel = contextVersionLabel,
                                onBackToOverview = { onAction(DetailsAction.SelectDetailsTab(DetailsTab.OVERVIEW)) },
                            )
                        }
                    DetailsTabBar(
                        selectedTab = state.selectedTab,
                        onSelectTab = { onAction(DetailsAction.SelectDetailsTab(it)) },
                        showExpandRail = isWideDetail && state.isMasterRailCollapsed && state.repository != null,
                        onExpandRail = { onAction(DetailsAction.ToggleMasterRail) },
                    )
                    val repoForTab = state.repository
                    if (repoForTab != null && state.selectedTab == DetailsTab.ISSUES) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            if (issuesAndPullsTabContent != null) {
                                issuesAndPullsTabContent(
                                    repoForTab.owner.login,
                                    repoForTab.name,
                                    repoForTab.sourceHost,
                                    state.stats?.openIssues,
                                    bottomInset,
                                )
                            } else {
                                KomiStageRail(
                                    maxWidth = readingWidthDp,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + bottomInset),
                                ) {
                                    KomiButton(
                                        onClick = { onOpenIssues?.invoke() },
                                        label = stringResource(Res.string.details_open_issues_fallback),
                                        variant = KomiButtonVariant.Tonal,
                                        enabled = onOpenIssues != null,
                                    )
                                }
                            }
                        }
                    } else if (repoForTab != null && state.selectedTab == DetailsTab.CODE) {
                        Box(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .verticalScroll(androidx.compose.foundation.rememberScrollState())
                                    .padding(bottom = 16.dp + bottomInset),
                        ) {
                            if (codeTabContent != null) {
                                codeTabContent(
                                    DetailsCodeTabArgs(
                                        owner = repoForTab.owner.login,
                                        repo = repoForTab.name,
                                        sourceHost = repoForTab.sourceHost,
                                        defaultBranch = repoForTab.defaultBranch.ifBlank { "main" },
                                        installedVersionTag =
                                            state.installedApp
                                                ?.takeIf { it.isReallyInstalled() }
                                                ?.installedVersion,
                                        compareBaseTag = state.compareBaseTag,
                                        compareHeadTag = state.compareHeadTag,
                                    ),
                                )
                            } else {
                                KomiStageRail(maxWidth = readingWidthDp, modifier = Modifier.padding(16.dp)) {
                                    KomiButton(
                                        onClick = { onAction(DetailsAction.OpenRepoInBrowser) },
                                        label = stringResource(Res.string.details_browse_code_fallback),
                                        variant = KomiButtonVariant.Outline,
                                    )
                                }
                            }
                        }
                    } else {
                    val isDesktopPlatform = remember { isDesktop() }
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .scrollable(
                                    state = listState,
                                    orientation = Orientation.Vertical,
                                    reverseDirection = true,
                                    enabled = isDesktopPlatform,
                                ),
                    ) {
                        ScrollbarContainer(
                            listState = listState,
                            enabled = isScrollbarEnabled,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            PullToRefreshHost(
                                enabled = pullEnabled,
                                isRefreshing = state.isRefreshing,
                                onRefresh = { onAction(DetailsAction.Refresh) },
                            ) {
                                LazyColumn(
                                    state = listState,
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .arrowKeyScroll(listState, autoFocus = true)
                                            .onPreviewKeyEvent { event ->
                                                if (event.type == KeyEventType.KeyDown &&
                                                    (event.isMetaPressed || event.isCtrlPressed) &&
                                                    event.key == Key.R
                                                ) {
                                                    onAction(DetailsAction.Refresh)
                                                    true
                                                } else {
                                                    false
                                                }
                                            },
                                    contentPadding =
                                        PaddingValues(
                                            start = rightHPad,
                                            end = rightHPad,
                                            top = 12.dp,
                                            bottom = 16.dp + bottomInset,
                                        ),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (state.repository == null) {
                                        detailsSkeleton()
                                    } else {
                                        if (!isWideDetail && state.selectedTab == DetailsTab.OVERVIEW) {
                                            header(state = displayState, onAction = onAction)
                                            if (state.sectionsLoad.showsCard) {
                                                deferredSections(
                                                    load = state.sectionsLoad,
                                                    onLoad = { onAction(DetailsAction.LoadDeferredSections) },
                                                )
                                            }
                                            state.stats?.let { stats ->
                                                stats(
                                                    repoStats = stats,
                                                    onOpenIssues = onOpenIssues,
                                                    onOpenSecurity = onOpenSecurity,
                                                    topPadding = 4.dp,
                                                )
                                            }
                                        }

                                        when (state.selectedTab) {
                                            DetailsTab.OVERVIEW -> {
                                                var hasPrev = !isWideDetail
                                                val nextGap = { (if (hasPrev) 8.dp else 0.dp).also { hasPrev = true } }
                                                state.accessNotice?.let { notice ->
                                                    item(key = "overview_axis_start") {
                                                        KomiStageRail(maxWidth = 960.dp) {
                                                            GatewayAccessNoticeBanner(
                                                                notice = notice.toUi(),
                                                                onSignInClick = onNavigateToAuthentication,
                                                                onRetryClick = { onAction(DetailsAction.Refresh) },
                                                                onOpenRoutingSettingsClick = onOpenRoutingSettings,
                                                            )
                                                        }
                                                    }
                                                    hasPrev = true
                                                }
                                                activeRelease?.let { release ->
                                                    whatsNew(
                                                        release = release,
                                                        isExpanded = state.isWhatsNewExpanded,
                                                        onToggleExpanded = { onAction(DetailsAction.ToggleWhatsNewExpanded) },
                                                        collapsedHeight = collapsedSectionHeight,
                                                        measuredHeightPx = state.whatsNewMeasuredHeightPx,
                                                        onMeasured = { onAction(DetailsAction.OnWhatsNewMeasured(it)) },
                                                        onReadMore = onReadMoreWhatsNew,
                                                        topPadding = nextGap(),
                                                    )
                                                }
                                                state.reviewSummary?.takeIf { onOpenReviews != null }?.let { summary ->
                                                    reviews(
                                                        summary = summary,
                                                        topReviews = state.topReviews,
                                                        canWrite = !state.isCurrentUserOwner,
                                                        onRate = { onOpenReviews?.invoke(it) },
                                                        onSeeAll = { onOpenReviews?.invoke(null) },
                                                        topPadding = nextGap(),
                                                    )
                                                }
                                                activeReadme?.let { rawReadme ->
                                                    about(
                                                        readmeBlocks = readmeBlocks,
                                                        readmeLanguage = state.readmeLanguage,
                                                        readmeKey = rawReadme,
                                                        onTranslateLanguage = onTranslateLanguage,
                                                        topPadding = nextGap(),
                                                    )
                                                }
                                                if (state.installLogs.isNotEmpty()) {
                                                    logs(state, topPadding = nextGap())
                                                }
                                            }

                                            DetailsTab.WHATS_NEW -> {
                                                activeRelease?.let { release ->
                                                    whatsNew(
                                                        release = release,
                                                        isExpanded = true,
                                                        onToggleExpanded = { onAction(DetailsAction.ToggleWhatsNewExpanded) },
                                                        collapsedHeight = collapsedSectionHeight,
                                                        measuredHeightPx = state.whatsNewMeasuredHeightPx,
                                                        onMeasured = { onAction(DetailsAction.OnWhatsNewMeasured(it)) },
                                                        onReadMore = onReadMoreWhatsNew,
                                                    )
                                                }
                                            }

                                            DetailsTab.ISSUES, DetailsTab.CODE -> Unit
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }
                }
            }

            val currentRightBody by rememberUpdatedState(rightBody)
            val movableRightBody = remember { movableContentOf { currentRightBody() } }

            // KomiMasterDetailLayout handles the 720dp single/two-pane switch directly for Details.
            KomiMasterDetailLayout(
                activeDetailKey = Unit,
                onBackFromDetail = { onAction(DetailsAction.OnNavigateBackClick) },
                minCanvasWidth = ADAPTIVE_DETAILS_MIN_CANVAS_WIDTH,
                masterWidthFor = ::detailsMasterColumnWidth,
                masterCollapsed = state.isMasterRailCollapsed,
                masterPane = {
                    Column(modifier = Modifier.fillMaxSize()) {
                        DetailsRailHeader(onCollapse = { onAction(DetailsAction.ToggleMasterRail) })
                        LazyColumn(
                            state = leftListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding =
                                PaddingValues(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = 12.dp,
                                    bottom = 12.dp + bottomInset,
                                ),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (state.repository != null) {
                                header(state = displayState, onAction = onAction)
                                if (state.sectionsLoad.showsCard) {
                                    deferredSections(
                                        load = state.sectionsLoad,
                                        onLoad = { onAction(DetailsAction.LoadDeferredSections) },
                                    )
                                }
                                state.stats?.let { stats ->
                                    if (compactStats) {
                                        item(key = "compact_stats") { CompactStatsStrip(stats = stats) }
                                    } else {
                                        stats(
                                            repoStats = stats,
                                            onOpenIssues = onOpenIssues,
                                            onOpenSecurity = onOpenSecurity,
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                detailPane = { movableRightBody() },
            )
            }
        }
    }
}

@Composable
private fun PullToRefreshHost(
    enabled: Boolean,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    content: @Composable () -> Unit,
) {
    val currentContent by rememberUpdatedState(content)
    val movableBody = remember { movableContentOf { currentContent() } }
    if (enabled) {
        KomiPullToRefresh(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            movableBody()
        }
    } else {
        movableBody()
    }
}

@Preview
@Composable
private fun Preview() {
    PersonalityPreview {
        DetailsScreen(
            state = DetailsState(isLoading = false),
            onAction = {},
            toastState = KomiToastState(),
        )
    }
}
