package zed.rainxch.profile.presentation.inbox

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import zed.rainxch.core.domain.inbox.CrossRepoWorkItem
import zed.rainxch.core.domain.inbox.InboxSyncStatus
import zed.rainxch.core.domain.inbox.InboxThread
import zed.rainxch.core.domain.navigation.KomiLinkRouter
import zed.rainxch.core.domain.navigation.KomiResolvedTarget
import zed.rainxch.core.presentation.components.bars.KomiTopBar
import zed.rainxch.core.presentation.components.buttons.KomiButton
import zed.rainxch.core.presentation.components.buttons.KomiButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.buttons.KomiIconButton
import zed.rainxch.core.presentation.components.buttons.KomiIconButtonSize
import zed.rainxch.core.presentation.components.chips.KomiChip
import zed.rainxch.core.presentation.components.feedback.KomiStateSwitchMode
import zed.rainxch.core.presentation.components.feedback.KomiStateSwitchSlot
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.overlays.KomiDropdown
import zed.rainxch.core.presentation.components.overlays.KomiMenuDivider
import zed.rainxch.core.presentation.components.overlays.KomiMenuItem
import zed.rainxch.core.presentation.components.overlays.rememberKomiToastState
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.components.surfaces.KomiSurface
import zed.rainxch.core.presentation.components.surfaces.KomiSurfaceElevation
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.layout.withoutBottom
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.utils.ObserveAsEvents
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.inbox_action_archive
import zed.rainxch.githubstore.core.presentation.res.inbox_action_restore
import kotlin.math.roundToInt

private val INBOX_STAGE_MAX_WIDTH = 840.dp
private val INLINE_ARCHIVE_MIN_WIDTH = 480.dp
private const val SWIPE_ARCHIVE_THRESHOLD_FRACTION = 0.35f
private const val SWIPE_MAX_RESISTANCE_FACTOR = 1.35f
private const val SWIPE_TRIGGERED_ICON_SCALE = 1.15f

@Composable
fun InboxRoot(
    onNavigateBack: () -> Unit,
    onOpenTarget: (KomiResolvedTarget) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: InboxViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toastState = rememberKomiToastState()

    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is InboxEvent.Message -> toastState.show(event.text)
        }
    }

    KomiScaffold(
        modifier = modifier,
        topBar = {
            KomiTopBar(
                title = "收件箱",
                onBack = onNavigateBack,
                actions = {
                    KomiIconButton(
                        icon = Icons.Outlined.Refresh,
                        contentDescription = "刷新通知",
                        onClick = { viewModel.sync(force = true) },
                        size = KomiIconButtonSize.Sm,
                    )
                },
            )
        },
        toastState = toastState,
    ) { innerPadding ->
        InboxContent(
            state = state,
            onSelectTab = viewModel::selectTab,
            onRefresh = { viewModel.sync(force = true) },
            onArchiveLocally = { thread, archived -> viewModel.archiveLocally(thread, archived) },
            onToggleUnread = viewModel::toggleUnreadLocally,
            onTogglePin = viewModel::togglePinLocally,
            onMarkDoneRemotely = viewModel::markDoneRemotely,
            onMuteRemotely = viewModel::muteThreadRemotely,
            onOpenTarget = onOpenTarget,
            bottomInset = innerPadding.calculateBottomPadding(),
            modifier = Modifier.fillMaxSize().padding(innerPadding.withoutBottom()),
        )
    }
}

@Composable
fun InboxWorkspacePane(
    onOpenTarget: (KomiResolvedTarget) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: InboxViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val bottomInset =
        WindowInsets.systemBars
            .only(WindowInsetsSides.Bottom)
            .asPaddingValues()
            .calculateBottomPadding()
    InboxContent(
        state = state,
        onSelectTab = viewModel::selectTab,
        onRefresh = { viewModel.sync(force = true) },
        onArchiveLocally = { thread, archived -> viewModel.archiveLocally(thread, archived) },
        onToggleUnread = viewModel::toggleUnreadLocally,
        onTogglePin = viewModel::togglePinLocally,
        onMarkDoneRemotely = viewModel::markDoneRemotely,
        onMuteRemotely = viewModel::muteThreadRemotely,
        onOpenTarget = onOpenTarget,
        bottomInset = bottomInset,
        modifier = modifier.fillMaxSize(),
    )
}

@Composable
private fun InboxContent(
    state: InboxState,
    onSelectTab: (InboxTab) -> Unit,
    onRefresh: () -> Unit,
    onArchiveLocally: (InboxThread, Boolean) -> Unit,
    onToggleUnread: (InboxThread) -> Unit,
    onTogglePin: (InboxThread) -> Unit,
    onMarkDoneRemotely: (InboxThread) -> Unit,
    onMuteRemotely: (InboxThread) -> Unit,
    onOpenTarget: (KomiResolvedTarget) -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val uriHandler = LocalUriHandler.current
    val openResolved: (KomiResolvedTarget) -> Unit = { resolved ->
        if (resolved is KomiResolvedTarget.ExternalBrowser) {
            val _ = runCatching { uriHandler.openUri(resolved.url) }
        } else {
            onOpenTarget(resolved)
        }
    }
    val openThread: (InboxThread) -> Unit = { thread ->
        val resolved =
            KomiLinkRouter.resolveInboxThread(
                host = thread.host,
                repoOwner = thread.repoOwner,
                repoName = thread.repoName,
                subjectType = thread.subjectType,
                subjectUrl = thread.subjectUrl,
                latestCommentUrl = thread.latestCommentUrl,
            )
        openResolved(resolved)
    }
    val openWorkItem: (CrossRepoWorkItem) -> Unit = { item ->
        val allowed =
            item.sourceHost
                ?.takeIf { it.isNotBlank() }
                ?.let(::setOf)
                .orEmpty()
        val resolved = KomiLinkRouter.resolve(rawUrl = item.htmlUrl, customForgeHosts = allowed)
        openResolved(resolved)
    }

    BoxWithConstraints(modifier = modifier) {
        val showInlineArchive = maxWidth >= INLINE_ARCHIVE_MIN_WIDTH
        val callbacks =
            InboxThreadCallbacks(
                onOpen = openThread,
                onArchiveLocally = onArchiveLocally,
                onToggleUnread = onToggleUnread,
                onTogglePin = onTogglePin,
                onMarkDoneRemotely = onMarkDoneRemotely,
                onMuteRemotely = onMuteRemotely,
            )
        Column(modifier = Modifier.fillMaxSize()) {
            KomiStageRail(
                maxWidth = INBOX_STAGE_MAX_WIDTH,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InboxTabStrip(state = state, onSelectTab = onSelectTab, onRefresh = onRefresh)
                    InboxStatusBanner(state = state)
                }
            }
            val tabHolder = remember { InboxTabDirectionHolder(state.selectedTab.ordinal, true) }
            if (tabHolder.lastOrdinal != state.selectedTab.ordinal) {
                tabHolder.forward = state.selectedTab.ordinal >= tabHolder.lastOrdinal
                tabHolder.lastOrdinal = state.selectedTab.ordinal
            }
            KomiStateSwitchSlot(
                targetState = state.selectedTab,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                mode = KomiStateSwitchMode.Segment(forward = tabHolder.forward),
            ) { tab ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding =
                        PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 16.dp + bottomInset,
                        ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when (tab) {
                        InboxTab.ACTIVE -> {
                            threadListItems(
                                threads = state.activeThreads,
                                isArchivedTab = false,
                                showInlineArchive = showInlineArchive,
                                callbacks = callbacks,
                            )
                        }

                        InboxTab.ARCHIVED -> {
                            threadListItems(
                                threads = state.archivedThreads,
                                isArchivedTab = true,
                                showInlineArchive = showInlineArchive,
                                callbacks = callbacks,
                            )
                        }

                        InboxTab.MY_ISSUES -> {
                            workListItems(state.myIssues, state.isLoadingWorkItems, onOpen = openWorkItem)
                        }

                        InboxTab.MY_PULLS -> {
                            workListItems(state.myPulls, state.isLoadingWorkItems, onOpen = openWorkItem)
                        }
                    }
                }
            }
        }
    }
}

private class InboxTabDirectionHolder(
    var lastOrdinal: Int,
    var forward: Boolean,
)

@Composable
private fun InboxTabStrip(
    state: InboxState,
    onSelectTab: (InboxTab) -> Unit,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KomiChip(
            label = if (state.unreadCount > 0) "通知 (${state.unreadCount})" else "通知",
            selected = state.selectedTab == InboxTab.ACTIVE,
            onClick = { onSelectTab(InboxTab.ACTIVE) },
        )
        KomiChip(label = "已归档", selected = state.selectedTab == InboxTab.ARCHIVED, onClick = { onSelectTab(InboxTab.ARCHIVED) })
        KomiChip(label = "My Issues", selected = state.selectedTab == InboxTab.MY_ISSUES, onClick = { onSelectTab(InboxTab.MY_ISSUES) })
        KomiChip(label = "My PRs", selected = state.selectedTab == InboxTab.MY_PULLS, onClick = { onSelectTab(InboxTab.MY_PULLS) })
        KomiIconButton(
            icon = Icons.Outlined.Refresh,
            contentDescription = "刷新",
            onClick = onRefresh,
            size = KomiIconButtonSize.Sm,
        )
    }
}

@Composable
private fun InboxStatusBanner(state: InboxState) {
    val colors = LocalPersonality.current.colors
    val notice =
        when (state.syncStatus) {
            InboxSyncStatus.MISSING_NOTIFICATION_SCOPE -> "当前访问令牌缺少 notifications 权限，已保留本机缓存与 My Issues / PRs"
            InboxSyncStatus.NOT_SIGNED_IN -> "登录 GitHub 或配置 Forgejo 令牌后可同步通知"
            else -> state.errorMessage
        }
    if (!notice.isNullOrBlank()) {
        KomiSurface(modifier = Modifier.fillMaxWidth(), elevation = KomiSurfaceElevation.Card) {
            KomiText(
                text = notice,
                role = KomiTextRole.Caption,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(10.dp),
            )
        }
    }
}

private data class InboxThreadCallbacks(
    val onOpen: (InboxThread) -> Unit,
    val onArchiveLocally: (InboxThread, Boolean) -> Unit,
    val onToggleUnread: (InboxThread) -> Unit,
    val onTogglePin: (InboxThread) -> Unit,
    val onMarkDoneRemotely: (InboxThread) -> Unit,
    val onMuteRemotely: (InboxThread) -> Unit,
)

private fun androidx.compose.foundation.lazy.LazyListScope.threadListItems(
    threads: List<InboxThread>,
    isArchivedTab: Boolean,
    showInlineArchive: Boolean,
    callbacks: InboxThreadCallbacks,
) {
    if (threads.isEmpty()) {
        item(key = "empty_threads") {
            KomiStageRail(maxWidth = INBOX_STAGE_MAX_WIDTH) {
                KomiText(
                    text = if (isArchivedTab) "暂无本机归档通知" else "暂无活跃通知",
                    role = KomiTextRole.Body,
                    color = LocalPersonality.current.colors.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
        return
    }
    items(items = threads, key = { "${it.host}:${it.threadId}" }) { thread ->
        KomiStageRail(maxWidth = INBOX_STAGE_MAX_WIDTH) {
            SwipeableInboxThreadRow(
                thread = thread,
                isArchivedTab = isArchivedTab,
                showInlineArchive = showInlineArchive,
                onOpen = { callbacks.onOpen(thread) },
                onArchiveLocally = { callbacks.onArchiveLocally(thread, !isArchivedTab) },
                onToggleUnread = { callbacks.onToggleUnread(thread) },
                onTogglePin = { callbacks.onTogglePin(thread) },
                onMarkDoneRemotely = { callbacks.onMarkDoneRemotely(thread) },
                onMuteRemotely = { callbacks.onMuteRemotely(thread) },
            )
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.workListItems(
    itemsList: List<CrossRepoWorkItem>,
    isLoading: Boolean,
    onOpen: (CrossRepoWorkItem) -> Unit,
) {
    if (itemsList.isEmpty()) {
        item(key = "empty_work") {
            KomiStageRail(maxWidth = INBOX_STAGE_MAX_WIDTH) {
                KomiText(
                    text = if (isLoading) "正在加载..." else "暂无记录",
                    role = KomiTextRole.Body,
                    color = LocalPersonality.current.colors.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
        return
    }
    items(items = itemsList, key = { "${it.sourceHost.orEmpty()}/${it.owner}/${it.repo}#${it.number}" }) { item ->
        KomiStageRail(maxWidth = INBOX_STAGE_MAX_WIDTH) {
            WorkItemRow(item = item, onClick = { onOpen(item) })
        }
    }
}

@Composable
private fun SwipeableInboxThreadRow(
    thread: InboxThread,
    isArchivedTab: Boolean,
    showInlineArchive: Boolean,
    onOpen: () -> Unit,
    onArchiveLocally: () -> Unit,
    onToggleUnread: () -> Unit,
    onTogglePin: () -> Unit,
    onMarkDoneRemotely: () -> Unit,
    onMuteRemotely: () -> Unit,
) {
    val personality = LocalPersonality.current
    val colors = personality.colors
    val classicScheme = (personality as? ClassicPersonality)?.colorScheme
    val motion = personality.motion
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dragOffset = remember(thread.host, thread.threadId) { Animatable(0f) }
    var triggeredHaptic by remember(thread.host, thread.threadId) { mutableStateOf(false) }
    val rowCorner = RoundedCornerShape(personality.shape.corner)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val thresholdPx = with(density) { maxWidth.toPx() * SWIPE_ARCHIVE_THRESHOLD_FRACTION }
        val maxDragPx = thresholdPx * SWIPE_MAX_RESISTANCE_FACTOR
        val isGithub = thread.host.equals("github.com", ignoreCase = true)
        val iconScaleState =
            animateFloatAsState(
                targetValue = if (triggeredHaptic) SWIPE_TRIGGERED_ICON_SCALE else 1f,
                animationSpec = motion.fastSpatial(),
                label = "inbox-swipe-icon-scale",
            )
        val rightContainer = classicScheme?.secondaryContainer ?: colors.primaryContainer
        val rightInk = classicScheme?.onSecondaryContainer ?: colors.onPrimaryContainer
        val leftContainer = colors.surfaceContainerHigh
        val leftInk = colors.primary

        Box(modifier = Modifier.fillMaxWidth().clip(rowCorner)) {
            InboxSwipeBackground(
                isUnread = thread.effectiveUnread,
                isArchivedTab = isArchivedTab,
                dragOffsetPx = { dragOffset.value },
                thresholdPx = thresholdPx,
                iconScale = { iconScaleState.value },
                rightContainer = rightContainer,
                rightInk = rightInk,
                leftContainer = leftContainer,
                leftInk = leftInk,
                modifier = Modifier.matchParentSize(),
            )

            KomiSurface(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .offset { IntOffset(dragOffset.value.roundToInt(), 0) }
                        .inboxSwipeGesture(
                            key = "${thread.host}:${thread.threadId}",
                            dragOffset = dragOffset,
                            thresholdPx = thresholdPx,
                            maxDragPx = maxDragPx,
                            motion = motion,
                            scope = scope,
                            haptic = haptic,
                            hasCrossedThreshold = { triggeredHaptic },
                            onCrossedChanged = { triggeredHaptic = it },
                            onArchiveLocally = onArchiveLocally,
                            onToggleUnread = onToggleUnread,
                        ).clickable(onClick = onOpen),
                elevation = KomiSurfaceElevation.Card,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (thread.effectiveUnread) {
                        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(colors.primary))
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        KomiText(
                            text = thread.subjectTitle,
                            role = KomiTextRole.Label,
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        KomiText(
                            text = "${thread.repoOwner}/${thread.repoName} · ${thread.subjectType} · ${thread.reason}",
                            role = KomiTextRole.Caption,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (showInlineArchive) {
                        KomiButton(
                            onClick = onArchiveLocally,
                            label = stringResource(if (isArchivedTab) Res.string.inbox_action_restore else Res.string.inbox_action_archive),
                            variant = KomiButtonVariant.Text,
                            size = KomiButtonSize.Sm,
                        )
                    }
                    InboxThreadMenu(
                        isArchivedTab = isArchivedTab,
                        isUnread = thread.effectiveUnread,
                        isPinned = thread.localPinned,
                        showRemoteMute = isGithub,
                        onArchiveLocally = onArchiveLocally,
                        onToggleUnread = onToggleUnread,
                        onTogglePin = onTogglePin,
                        onMarkDoneRemotely = onMarkDoneRemotely,
                        onMuteRemotely = onMuteRemotely,
                    )
                }
            }
        }
    }
}

@Composable
private fun InboxThreadMenu(
    isArchivedTab: Boolean,
    isUnread: Boolean,
    isPinned: Boolean,
    showRemoteMute: Boolean,
    onArchiveLocally: () -> Unit,
    onToggleUnread: () -> Unit,
    onTogglePin: () -> Unit,
    onMarkDoneRemotely: () -> Unit,
    onMuteRemotely: () -> Unit,
) {
    val entries =
        buildList {
            add(KomiMenuItem(id = "read", label = if (isUnread) "标记为已读 (本机)" else "标记为未读 (本机)"))
            add(KomiMenuItem(id = "pin", label = if (isPinned) "取消置顶 (本机)" else "置顶 (本机)"))
            add(KomiMenuItem(id = "archive", label = if (isArchivedTab) "移回通知 (本机)" else "归档 (本机)"))
            add(KomiMenuDivider)
            add(KomiMenuItem(id = "remote_done", label = "[云端] 标为已完成"))
            if (showRemoteMute) {
                add(KomiMenuItem(id = "remote_mute", label = "[云端] 静默"))
            }
        }
    KomiDropdown(
        entries = entries.toImmutableList(),
        onSelect = { item ->
            when (item.id) {
                "read" -> onToggleUnread()
                "pin" -> onTogglePin()
                "archive" -> onArchiveLocally()
                "remote_done" -> onMarkDoneRemotely()
                "remote_mute" -> onMuteRemotely()
            }
        },
        trigger = { onClick ->
            KomiIconButton(
                icon = Icons.Outlined.MoreVert,
                contentDescription = "更多操作",
                onClick = onClick,
                size = KomiIconButtonSize.Sm,
            )
        },
    )
}

@Composable
private fun WorkItemRow(
    item: CrossRepoWorkItem,
    onClick: () -> Unit,
) {
    val colors = LocalPersonality.current.colors
    KomiSurface(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(
                    RoundedCornerShape(LocalPersonality.current.shape.cornerSmall),
                ).clickable(onClick = onClick),
        elevation = KomiSurfaceElevation.Card,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            KomiText(
                text = "#${item.number} ${item.title}",
                role = KomiTextRole.Label,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            KomiText(
                text = "${item.owner}/${item.repo} · ${item.state.name} · ${item.commentsCount} 评论",
                role = KomiTextRole.Caption,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
