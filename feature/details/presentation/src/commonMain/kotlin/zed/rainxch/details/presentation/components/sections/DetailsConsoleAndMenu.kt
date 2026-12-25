package zed.rainxch.details.presentation.components.sections

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.domain.model.installation.isReallyInstalled
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.buttons.KomiIconButton
import zed.rainxch.core.presentation.components.buttons.KomiIconButtonSize
import zed.rainxch.core.presentation.components.overlays.KomiDropdown
import zed.rainxch.core.presentation.components.overlays.KomiMenuDivider
import zed.rainxch.core.presentation.components.overlays.KomiMenuItem
import zed.rainxch.core.presentation.components.overlays.KomiMenuTone
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.icons.automirrored.outlined.ViewSidebar
import zed.rainxch.core.presentation.icons.rounded.DeleteOutline
import zed.rainxch.core.presentation.icons.rounded.LinkOff
import zed.rainxch.core.presentation.icons.rounded.OpenInBrowser
import zed.rainxch.core.presentation.icons.rounded.StarBorder
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.spacing.Spacing
import zed.rainxch.details.domain.model.RepoStats
import zed.rainxch.details.presentation.DetailsAction
import zed.rainxch.details.presentation.DetailsState
import zed.rainxch.details.presentation.DetailsTab
import zed.rainxch.details.presentation.res.details_remove_from_library_menu
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.add_to_favourites
import zed.rainxch.githubstore.core.presentation.res.cd_more_actions
import zed.rainxch.githubstore.core.presentation.res.details_collapse_install_rail
import zed.rainxch.githubstore.core.presentation.res.details_expand_install_rail
import zed.rainxch.githubstore.core.presentation.res.details_install_rail_title
import zed.rainxch.githubstore.core.presentation.res.details_menu_inspect_apk
import zed.rainxch.githubstore.core.presentation.res.details_menu_show_original
import zed.rainxch.githubstore.core.presentation.res.details_menu_translate_page
import zed.rainxch.githubstore.core.presentation.res.details_menu_update_policy
import zed.rainxch.githubstore.core.presentation.res.details_refresh
import zed.rainxch.githubstore.core.presentation.res.details_refresh_cooldown
import zed.rainxch.githubstore.core.presentation.res.details_tab_code
import zed.rainxch.githubstore.core.presentation.res.details_tab_issues_and_pulls
import zed.rainxch.githubstore.core.presentation.res.details_tab_overview
import zed.rainxch.githubstore.core.presentation.res.details_tab_whats_new
import zed.rainxch.githubstore.core.presentation.res.open_repository
import zed.rainxch.githubstore.core.presentation.res.remove_from_favourites
import zed.rainxch.githubstore.core.presentation.res.repository_not_starred
import zed.rainxch.githubstore.core.presentation.res.repository_starred
import zed.rainxch.githubstore.core.presentation.res.share_repository
import zed.rainxch.githubstore.core.presentation.res.uninstall
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import zed.rainxch.details.presentation.res.Res as DetailsRes

private const val MENU_SHARE = "share_repository"
private const val MENU_REFRESH = "refresh_repository"
private const val MENU_TRANSLATE = "translate_page"
private const val MENU_OPEN_BROWSER = "open_browser"
private const val MENU_POLICY = "update_policy"
private const val MENU_INSPECT_APK = "inspect_apk"
private const val MENU_REMOVE_LIBRARY = "remove_library"
private const val MENU_UNINSTALL = "uninstall"

// Primary L0 actions across all chrome modes. When compactWithTitle is true (narrow TOP bar
// displaying app title), Share and Refresh fold into the overflow menu so title stays legible.
@Composable
internal fun DetailsTopBarActions(
    state: DetailsState,
    onAction: (DetailsAction) -> Unit,
    compactWithTitle: Boolean = false,
) {
    val entries = buildDetailsMenuEntries(state = state, includeShareAndRefresh = compactWithTitle)

    KomiIconButton(
        icon = if (state.isStarred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
        contentDescription = stringResource(if (state.isStarred) Res.string.repository_starred else Res.string.repository_not_starred),
        onClick = { onAction(DetailsAction.OnToggleStar) },
        variant = KomiButtonVariant.Text,
    )
    KomiIconButton(
        icon = if (state.isFavourite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        contentDescription = stringResource(if (state.isFavourite) Res.string.remove_from_favourites else Res.string.add_to_favourites),
        onClick = { onAction(DetailsAction.OnToggleFavorite) },
        variant = KomiButtonVariant.Text,
    )
    if (!compactWithTitle) {
        if (state.repository?.htmlUrl != null) {
            KomiIconButton(
                icon = Icons.Rounded.Share,
                contentDescription = stringResource(Res.string.share_repository),
                onClick = { onAction(DetailsAction.OnShareClick) },
                variant = KomiButtonVariant.Text,
            )
        }
        DetailsRefreshIconButton(
            cooldownUntilEpochMs = state.refreshCooldownUntilEpochMs,
            isRefreshing = state.isRefreshing,
            onClick = { onAction(DetailsAction.Refresh) },
        )
    }
    KomiDropdown(
        entries = entries,
        onSelect = { item -> detailsMenuAction(item.id)?.let(onAction) },
        trigger = { onClick ->
            KomiIconButton(
                icon = Icons.Rounded.MoreVert,
                contentDescription = stringResource(Res.string.cd_more_actions),
                onClick = onClick,
                variant = KomiButtonVariant.Text,
            )
        },
    )
}

@Composable
private fun DetailsRefreshIconButton(
    cooldownUntilEpochMs: Long?,
    isRefreshing: Boolean,
    onClick: () -> Unit,
) {
    var nowMs by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(cooldownUntilEpochMs) {
        if (cooldownUntilEpochMs == null) return@LaunchedEffect
        while (Clock.System.now().toEpochMilliseconds() < cooldownUntilEpochMs) {
            nowMs = Clock.System.now().toEpochMilliseconds()
            delay(500L.milliseconds)
        }
        nowMs = Clock.System.now().toEpochMilliseconds()
    }
    val cooldownSeconds =
        cooldownUntilEpochMs?.let { until ->
            ((until - nowMs + 999) / 1000).coerceAtLeast(0L).toInt()
        } ?: 0
    val disabled = cooldownSeconds > 0 || isRefreshing
    val label =
        if (cooldownSeconds > 0) {
            stringResource(Res.string.details_refresh_cooldown, cooldownSeconds)
        } else {
            stringResource(Res.string.details_refresh)
        }
    KomiIconButton(
        icon = Icons.Rounded.Refresh,
        contentDescription = label,
        onClick = onClick,
        enabled = !disabled,
        variant = KomiButtonVariant.Text,
    )
}

@Composable
private fun buildDetailsMenuEntries(
    state: DetailsState,
    includeShareAndRefresh: Boolean,
): ImmutableList<zed.rainxch.core.presentation.components.overlays.KomiMenuEntry> {
    val translateLabel =
        stringResource(
            if (state.isTranslatingPage || state.isPageTranslated) {
                Res.string.details_menu_show_original
            } else {
                Res.string.details_menu_translate_page
            },
        )
    val shareLabel = stringResource(Res.string.share_repository)
    val refreshLabel = stringResource(Res.string.details_refresh)
    val openRepoLabel = stringResource(Res.string.open_repository)
    val policyLabel = stringResource(Res.string.details_menu_update_policy)
    val inspectApkLabel = stringResource(Res.string.details_menu_inspect_apk)
    val removeLibraryLabel = stringResource(DetailsRes.string.details_remove_from_library_menu)
    val uninstallLabel = stringResource(Res.string.uninstall)
    val isInstalled = state.installedApp?.isReallyInstalled() == true
    return buildList {
        if (includeShareAndRefresh) {
            if (state.repository?.htmlUrl != null) {
                add(KomiMenuItem(id = MENU_SHARE, label = shareLabel, icon = Icons.Rounded.Share))
            }
            add(
                KomiMenuItem(
                    id = MENU_REFRESH,
                    label = refreshLabel,
                    icon = Icons.Rounded.Refresh,
                    enabled = !state.isRefreshing,
                ),
            )
            add(KomiMenuDivider)
        }
        add(KomiMenuItem(id = MENU_TRANSLATE, label = translateLabel))
        add(
            KomiMenuItem(
                id = MENU_OPEN_BROWSER,
                label = openRepoLabel,
                icon = Icons.Rounded.OpenInBrowser,
            ),
        )
        if (isInstalled) {
            add(KomiMenuDivider)
            add(KomiMenuItem(id = MENU_POLICY, label = policyLabel, icon = Icons.Rounded.Settings))
            add(KomiMenuItem(id = MENU_INSPECT_APK, label = inspectApkLabel))
            add(KomiMenuDivider)
            add(
                KomiMenuItem(
                    id = MENU_REMOVE_LIBRARY,
                    label = removeLibraryLabel,
                    icon = Icons.Rounded.LinkOff,
                ),
            )
            add(
                KomiMenuItem(
                    id = MENU_UNINSTALL,
                    label = uninstallLabel,
                    icon = Icons.Rounded.DeleteOutline,
                    tone = KomiMenuTone.Danger,
                ),
            )
        }
    }.toImmutableList()
}

private fun detailsMenuAction(id: String): DetailsAction? =
    when (id) {
        MENU_SHARE -> DetailsAction.OnShareClick
        MENU_REFRESH -> DetailsAction.Refresh
        MENU_TRANSLATE -> DetailsAction.TogglePageTranslation
        MENU_OPEN_BROWSER -> DetailsAction.OpenRepoInBrowser
        MENU_POLICY -> DetailsAction.OpenPolicySheet
        MENU_INSPECT_APK -> DetailsAction.OnInspectApk
        MENU_REMOVE_LIBRARY -> DetailsAction.OnUnlinkExternalApp
        MENU_UNINSTALL -> DetailsAction.OnRequestUninstall
        else -> null
    }

@Composable
internal fun DetailsRailHeader(
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KomiText(
                text = stringResource(Res.string.details_install_rail_title),
                role = KomiTextRole.Label,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            KomiIconButton(
                icon = Icons.AutoMirrored.Outlined.ViewSidebar,
                contentDescription = stringResource(Res.string.details_collapse_install_rail),
                onClick = onCollapse,
                variant = KomiButtonVariant.Text,
                size = KomiIconButtonSize.Sm,
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
    }
}

// Native MD 3E PrimaryTabRow for Classic (equal-width tabs + spring capsule indicator), keeping
// Manga's compact ink tab strip unchanged. Wide collapsed rail keeps its inline expand button.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailsTabBar(
    selectedTab: DetailsTab,
    onSelectTab: (DetailsTab) -> Unit,
    modifier: Modifier = Modifier,
    showExpandRail: Boolean = false,
    onExpandRail: () -> Unit = {},
) {
    val personality = LocalPersonality.current
    val colors = personality.colors
    val tabs =
        listOf(
            DetailsTab.OVERVIEW to stringResource(Res.string.details_tab_overview),
            DetailsTab.WHATS_NEW to stringResource(Res.string.details_tab_whats_new),
            DetailsTab.ISSUES to stringResource(Res.string.details_tab_issues_and_pulls),
            DetailsTab.CODE to stringResource(Res.string.details_tab_code),
        )
    if (personality is MangaPersonality) {
        MangaDetailsTabBar(
            tabs = tabs,
            selectedTab = selectedTab,
            onSelectTab = onSelectTab,
            showExpandRail = showExpandRail,
            onExpandRail = onExpandRail,
            modifier = modifier,
        )
        return
    }
    val selectedIndex = tabs.indexOfFirst { it.first == selectedTab }.coerceAtLeast(0)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showExpandRail) {
                Box(modifier = Modifier.padding(start = 8.dp)) {
                    KomiIconButton(
                        icon = Icons.AutoMirrored.Outlined.ViewSidebar,
                        contentDescription = stringResource(Res.string.details_expand_install_rail),
                        onClick = onExpandRail,
                        variant = KomiButtonVariant.Text,
                        size = KomiIconButtonSize.Sm,
                    )
                }
            }
            PrimaryTabRow(
                selectedTabIndex = selectedIndex,
                modifier = Modifier.weight(1f),
                containerColor = Color.Transparent,
                contentColor = colors.primary,
                indicator = {
                    TabRowDefaults.PrimaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(selectedIndex, matchContentSize = true),
                        width = Dp.Unspecified,
                        color = colors.primary,
                    )
                },
                divider = {},
            ) {
                tabs.forEach { (tab, label) ->
                    val active = tab == selectedTab
                    Tab(
                        selected = active,
                        onClick = { onSelectTab(tab) },
                        selectedContentColor = colors.primary,
                        unselectedContentColor = colors.onSurfaceVariant,
                        text = {
                            KomiText(
                                text = label,
                                role = KomiTextRole.Label,
                                color = if (active) colors.primary else colors.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
    }
}

@Composable
private fun MangaDetailsTabBar(
    tabs: List<Pair<DetailsTab, String>>,
    selectedTab: DetailsTab,
    onSelectTab: (DetailsTab) -> Unit,
    showExpandRail: Boolean,
    onExpandRail: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (showExpandRail) {
                KomiIconButton(
                    icon = Icons.AutoMirrored.Outlined.ViewSidebar,
                    contentDescription = stringResource(Res.string.details_expand_install_rail),
                    onClick = onExpandRail,
                    variant = KomiButtonVariant.Text,
                    size = KomiIconButtonSize.Sm,
                )
            }
            tabs.forEach { (tab, label) ->
                val active = tab == selectedTab
                Box(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) colors.primaryTint else colors.stageCanvas)
                            .clickable { onSelectTab(tab) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    KomiText(
                        text = label,
                        role = KomiTextRole.Label,
                        color = if (active) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
        }
        HorizontalDivider(color = colors.divider)
    }
}

@Composable
internal fun CompactStatsStrip(
    stats: RepoStats,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.elevatedCard)
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        KomiText(text = "★ ${stats.stars}", role = KomiTextRole.Caption, color = colors.onSurface)
        KomiText(text = "Fork ${stats.forks}", role = KomiTextRole.Caption, color = colors.onSurfaceVariant)
        KomiText(text = "Issue ${stats.openIssues}", role = KomiTextRole.Caption, color = colors.onSurfaceVariant)
    }
}

// Transparent inline context title for compact BOTTOM mode (where top bar collapses to status inset).
@Composable
internal fun InlineDetailsContextTitle(
    appName: String,
    versionLabel: String?,
    onBackToOverview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onBackToOverview)
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        KomiText(
            text = appName,
            role = KomiTextRole.ItemTitle,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        versionLabel?.let {
            KomiText(
                text = it,
                role = KomiTextRole.Caption,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
