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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.domain.model.installation.isReallyInstalled
import zed.rainxch.core.presentation.components.InstalledAppIcon
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.buttons.KomiIconButton
import zed.rainxch.core.presentation.components.buttons.KomiIconButtonSize
import zed.rainxch.core.presentation.components.icon.KomiIcon
import zed.rainxch.core.presentation.components.overlays.KomiDropdown
import zed.rainxch.core.presentation.components.overlays.KomiMenuDivider
import zed.rainxch.core.presentation.components.overlays.KomiMenuItem
import zed.rainxch.core.presentation.components.overlays.KomiMenuTone
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.icons.automirrored.outlined.MenuOpen
import zed.rainxch.core.presentation.icons.automirrored.outlined.ViewSidebar
import zed.rainxch.core.presentation.icons.rounded.DeleteOutline
import zed.rainxch.core.presentation.icons.rounded.LinkOff
import zed.rainxch.core.presentation.icons.rounded.OpenInBrowser
import zed.rainxch.core.presentation.icons.rounded.StarBorder
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.spacing.Spacing
import zed.rainxch.details.domain.model.RepoStats
import zed.rainxch.details.presentation.DetailsAction
import zed.rainxch.details.presentation.DetailsState
import zed.rainxch.details.presentation.DetailsTab
import zed.rainxch.details.presentation.res.details_remove_from_library_menu
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.add_to_favourites
import zed.rainxch.githubstore.core.presentation.res.cd_more_actions
import zed.rainxch.githubstore.core.presentation.res.details_refresh
import zed.rainxch.githubstore.core.presentation.res.details_refresh_cooldown
import zed.rainxch.githubstore.core.presentation.res.open_repository
import zed.rainxch.githubstore.core.presentation.res.remove_from_favourites
import zed.rainxch.githubstore.core.presentation.res.repository_not_starred
import zed.rainxch.githubstore.core.presentation.res.repository_starred
import zed.rainxch.githubstore.core.presentation.res.share_repository
import zed.rainxch.githubstore.core.presentation.res.uninstall
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import zed.rainxch.details.presentation.res.Res as DetailsRes

private const val MENU_TRANSLATE = "translate_page"
private const val MENU_SHARE = "share"
private const val MENU_REFRESH = "refresh"
private const val MENU_OPEN_BROWSER = "open_browser"
private const val MENU_POLICY = "update_policy"
private const val MENU_INSPECT_APK = "inspect_apk"
private const val MENU_REMOVE_LIBRARY = "remove_library"
private const val MENU_UNINSTALL = "uninstall"

// Top bar actions: L0 exposes only Star and Bookmark; overflow menu holds L1-L3 groups (UI-06).
@Composable
internal fun DetailsTopBarActions(
    state: DetailsState,
    onAction: (DetailsAction) -> Unit,
) {
    val cooldownUntilMs = state.refreshCooldownUntilEpochMs
    var nowMs by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }

    LaunchedEffect(cooldownUntilMs) {
        if (cooldownUntilMs == null) return@LaunchedEffect
        while (Clock.System.now().toEpochMilliseconds() < cooldownUntilMs) {
            nowMs = Clock.System.now().toEpochMilliseconds()
            delay(500L.milliseconds)
        }
        nowMs = Clock.System.now().toEpochMilliseconds()
    }

    val cooldownSeconds =
        cooldownUntilMs?.let { until ->
            ((until - nowMs + 999) / 1000).coerceAtLeast(0L).toInt()
        } ?: 0
    val refreshDisabled = cooldownSeconds > 0 || state.isRefreshing
    val refreshLabel =
        if (cooldownSeconds > 0) {
            stringResource(Res.string.details_refresh_cooldown, cooldownSeconds)
        } else {
            stringResource(Res.string.details_refresh)
        }
    val entries = buildDetailsMenuEntries(state = state, refreshLabel = refreshLabel, refreshDisabled = refreshDisabled)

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
private fun buildDetailsMenuEntries(
    state: DetailsState,
    refreshLabel: String,
    refreshDisabled: Boolean,
): ImmutableList<zed.rainxch.core.presentation.components.overlays.KomiMenuEntry> {
    val translateLabel = if (state.isTranslatingPage || state.isPageTranslated) "显示原文" else "翻译此页"
    val isInstalled = state.installedApp?.isReallyInstalled() == true
    return buildList {
        add(KomiMenuItem(id = MENU_TRANSLATE, label = translateLabel))
        if (state.repository?.htmlUrl != null) {
            add(KomiMenuItem(id = MENU_SHARE, label = stringResource(Res.string.share_repository), icon = Icons.Rounded.Share))
        }
        add(
            KomiMenuItem(
                id = MENU_REFRESH,
                label = refreshLabel,
                icon = Icons.Rounded.Refresh,
                enabled = !refreshDisabled,
            ),
        )
        add(
            KomiMenuItem(
                id = MENU_OPEN_BROWSER,
                label = stringResource(Res.string.open_repository),
                icon = Icons.Rounded.OpenInBrowser,
            ),
        )
        if (isInstalled) {
            add(KomiMenuDivider)
            add(KomiMenuItem(id = MENU_POLICY, label = "更新与选包设置", icon = Icons.Rounded.Settings))
            add(KomiMenuItem(id = MENU_INSPECT_APK, label = "检视已装 APK 签名与权限"))
            add(KomiMenuDivider)
            add(
                KomiMenuItem(
                    id = MENU_REMOVE_LIBRARY,
                    label = stringResource(DetailsRes.string.details_remove_from_library_menu),
                    icon = Icons.Rounded.LinkOff,
                ),
            )
            add(
                KomiMenuItem(
                    id = MENU_UNINSTALL,
                    label = stringResource(Res.string.uninstall),
                    icon = Icons.Rounded.DeleteOutline,
                    tone = KomiMenuTone.Danger,
                ),
            )
        }
    }.toImmutableList()
}

private fun detailsMenuAction(id: String): DetailsAction? =
    when (id) {
        MENU_TRANSLATE -> DetailsAction.TogglePageTranslation
        MENU_SHARE -> DetailsAction.OnShareClick
        MENU_REFRESH -> DetailsAction.Refresh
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
            modifier = Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KomiText(
                text = "安装包与版本",
                role = KomiTextRole.Label,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            KomiIconButton(
                icon = Icons.AutoMirrored.Outlined.ViewSidebar,
                contentDescription = "收起安装包列",
                onClick = onCollapse,
                variant = KomiButtonVariant.Text,
                size = KomiIconButtonSize.Sm,
            )
        }
        HorizontalDivider(color = colors.divider)
    }
}

@Composable
internal fun DetailsCollapsedLeadingPill(
    appName: String,
    packageName: String?,
    onExpand: () -> Unit,
) {
    val colors = LocalPersonality.current.colors
    Row(
        modifier =
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(colors.surfaceContainer)
                .clickable(onClick = onExpand)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        KomiIcon(
            imageVector = Icons.AutoMirrored.Outlined.MenuOpen,
            contentDescription = "展开安装包列",
            tint = colors.onSurface,
            modifier = Modifier.size(16.dp),
        )
        if (!packageName.isNullOrBlank()) {
            InstalledAppIcon(
                packageName = packageName,
                appName = appName,
                modifier = Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)),
            )
        }
        KomiText(
            text = appName,
            role = KomiTextRole.Label,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// Aligned 42dp tab strip sharing the bottom rule with DetailsRailHeader (VG-03 / VG-06).
@Composable
internal fun DetailsTabBar(
    selectedTab: DetailsTab,
    onSelectTab: (DetailsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    val tabs =
        listOf(
            DetailsTab.OVERVIEW to "概览",
            DetailsTab.WHATS_NEW to "更新日志",
            DetailsTab.ISSUES to "议题&PR",
            DetailsTab.CODE to "代码",
        )
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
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

@Composable
internal fun StickyMiniAppBar(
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
                .height(52.dp)
                .background(colors.elevatedCard)
                .clickable(onClick = onBackToOverview)
                .padding(horizontal = Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        KomiText(
            text = appName,
            role = KomiTextRole.ItemTitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        versionLabel?.let {
            KomiText(text = it, role = KomiTextRole.Caption, color = colors.primary)
        }
    }
}
