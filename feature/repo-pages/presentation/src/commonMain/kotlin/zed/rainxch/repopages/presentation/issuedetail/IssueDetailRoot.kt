package zed.rainxch.repopages.presentation.issuedetail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.PersistentSet
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.presentation.components.buttons.KomiButton
import zed.rainxch.core.presentation.components.buttons.KomiButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.chips.KomiChip
import zed.rainxch.core.presentation.components.dividers.KomiHorizontalDivider
import zed.rainxch.core.presentation.components.icon.KomiIcon
import zed.rainxch.core.presentation.components.inputs.KomiTextField
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.overlays.KomiDialog
import zed.rainxch.core.presentation.components.overlays.KomiImageLightbox
import zed.rainxch.core.presentation.components.overlays.KomiToastState
import zed.rainxch.core.presentation.components.overlays.rememberKomiToastState
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.components.surfaces.KomiSurface
import zed.rainxch.core.presentation.components.surfaces.KomiSurfaceElevation
import zed.rainxch.core.presentation.components.surfaces.KomiSurfacePaper
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.locals.LocalStatusColors
import zed.rainxch.core.presentation.personality.utils.PersonalityPreview
import zed.rainxch.core.presentation.utils.ObserveAsEvents
import zed.rainxch.core.presentation.utils.rememberImageAttachmentPicker
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.cd_thumbs_up
import zed.rainxch.githubstore.core.presentation.res.repo_pages_comment_hint
import zed.rainxch.githubstore.core.presentation.res.repo_pages_comment_send
import zed.rainxch.githubstore.core.presentation.res.repo_pages_comment_sign_in
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issue_comments_section
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issue_no_body
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issue_opened_by
import zed.rainxch.repopages.domain.model.AttachmentPayload
import zed.rainxch.repopages.domain.model.CiFailureSummary
import zed.rainxch.repopages.domain.model.IssueComment
import zed.rainxch.repopages.domain.model.IssueLabel
import zed.rainxch.repopages.domain.model.IssueState
import zed.rainxch.repopages.domain.model.ReactionKind
import zed.rainxch.repopages.domain.model.RepoIssueDetail
import zed.rainxch.repopages.presentation.components.RepoMarkdown
import zed.rainxch.repopages.presentation.components.RepoPagesError
import zed.rainxch.repopages.presentation.components.RepoPagesLoading
import zed.rainxch.repopages.presentation.components.RepoPagesTopBar

private val ISSUE_DETAIL_STAGE_WIDTH = 880.dp
private const val BYTES_PER_KIB = 1024

@Composable
fun IssueDetailRoot(
    onNavigateBack: () -> Unit,
    viewModel: IssueDetailViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toastState = rememberKomiToastState()

    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is IssueDetailEvent.OnMessage -> toastState.show(event.message)
        }
    }

    IssueDetailScreen(
        state = state,
        modifier = modifier,
        onAction = { action ->
            when (action) {
                IssueDetailAction.OnBackClick -> onNavigateBack()
                else -> viewModel.onAction(action)
            }
        },
        toastState = toastState,
    )

    state.lightboxImageUrl?.let { url ->
        KomiImageLightbox(
            imageUrl = url,
            onDismiss = { viewModel.onAction(IssueDetailAction.OnDismissLightbox) },
        )
    }

    if (state.showAssetsRepoConfirm) {
        KomiDialog(
            onDismissRequest = { viewModel.onAction(IssueDetailAction.OnDismissAssetsRepoConfirm) },
            title = { KomiText(text = "创建公开图片仓库", role = KomiTextRole.CardTitle) },
            text = {
                KomiText(
                    text = "无仓库推送权限时，将在 ${state.assetsRepoOwner.ifBlank { "您的账号" }}/komi-assets 创建公开仓用于托管回复截图。是否继续？",
                    role = KomiTextRole.Body,
                )
            },
            confirmButton = {
                KomiButton(
                    onClick = { viewModel.onAction(IssueDetailAction.OnConfirmCreateAssetsRepo) },
                    label = "创建并上传",
                    variant = KomiButtonVariant.Primary,
                    size = KomiButtonSize.Sm,
                )
            },
            dismissButton = {
                KomiButton(
                    onClick = { viewModel.onAction(IssueDetailAction.OnDismissAssetsRepoConfirm) },
                    label = "取消",
                    variant = KomiButtonVariant.Text,
                    size = KomiButtonSize.Sm,
                )
            },
        )
    }
}

@Composable
private fun IssueDetailScreen(
    state: IssueDetailUiState,
    toastState: KomiToastState,
    onAction: (IssueDetailAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    KomiScaffold(
        modifier = modifier,
        topBar = {
            RepoPagesTopBar(
                title = "#${state.issueNumber}",
                onBack = { onAction(IssueDetailAction.OnBackClick) },
            )
        },
        toastState = toastState,
        bottomBar = {
            if (state.detail != null) {
                CommentComposer(state = state, onAction = onAction)
            }
        },
    ) { innerPadding ->
        val content = Modifier.fillMaxWidth().padding(innerPadding)
        when {
            state.isLoading -> {
                RepoPagesLoading(content)
            }

            state.errorMessage != null -> {
                RepoPagesError(
                    message = state.errorMessage,
                    onRetry = { onAction(IssueDetailAction.OnRetryClick) },
                    modifier = content,
                )
            }

            state.detail != null -> {
                IssueDetailContent(
                    detail = state.detail,
                    state = state,
                    onAction = onAction,
                    modifier = content,
                )
            }
        }
    }
}

@Composable
private fun IssueDetailContent(
    detail: RepoIssueDetail,
    state: IssueDetailUiState,
    onAction: (IssueDetailAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            KomiStageRail(maxWidth = ISSUE_DETAIL_STAGE_WIDTH) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    KomiText(text = detail.title, role = KomiTextRole.CardTitle, color = colors.onBackground)
                    KomiText(
                        text = "#${detail.number} · " + stringResource(Res.string.repo_pages_issue_opened_by, detail.authorLogin),
                        role = KomiTextRole.Body,
                        color = colors.onSurfaceVariant,
                    )
                    if (state.ciFailures.isNotEmpty()) {
                        CiFailuresCard(
                            failures = state.ciFailures,
                            expanded = state.ciExpanded,
                            onToggle = { onAction(IssueDetailAction.OnToggleCiExpanded) },
                        )
                    }
                }
            }
        }

        item(key = "body") {
            KomiStageRail(maxWidth = ISSUE_DETAIL_STAGE_WIDTH) {
                KomiSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (detail.bodyMarkdown.isBlank()) {
                            KomiText(
                                text = stringResource(Res.string.repo_pages_issue_no_body),
                                role = KomiTextRole.Body,
                                color = colors.onSurfaceVariant,
                            )
                        } else {
                            RepoMarkdown(content = detail.bodyMarkdown, modifier = Modifier.fillMaxWidth())
                        }
                        ReactionEmojiBar(
                            selected = state.selectedReactions,
                            counts = state.reactionCounts,
                            thumbsUpFallback = detail.reactionThumbsUp,
                            onToggle = { kind -> onAction(IssueDetailAction.OnToggleReaction(kind)) },
                        )
                    }
                }
            }
        }

        if (detail.comments.isNotEmpty()) {
            item(key = "comments_header") {
                KomiStageRail(maxWidth = ISSUE_DETAIL_STAGE_WIDTH) {
                    Column {
                        KomiHorizontalDivider()
                        KomiText(
                            text = stringResource(Res.string.repo_pages_issue_comments_section),
                            role = KomiTextRole.CardTitle,
                            color = colors.onBackground,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            items(detail.comments, key = { it.id }) { comment ->
                KomiStageRail(maxWidth = ISSUE_DETAIL_STAGE_WIDTH) {
                    CommentCard(
                        comment = comment,
                        isReacting = comment.id in state.reactingCommentIds,
                        onReact = { onAction(IssueDetailAction.OnReactComment(comment.id)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CiFailuresCard(
    failures: List<CiFailureSummary>,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    val colors = LocalPersonality.current.colors
    KomiSurface(modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle), elevation = KomiSurfaceElevation.Card) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            KomiText(
                text = "${failures.size} 个失败的 CI 检查（点击${if (expanded) "收起" else "展开"}步骤）",
                role = KomiTextRole.Label,
                color = statusColors.statusError,
            )
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    failures.forEach { failure ->
                        KomiText(text = failure.checkName, role = KomiTextRole.Caption, color = colors.onSurface)
                        failure.failedSteps.forEach { step ->
                            KomiText(text = "  - $step", role = KomiTextRole.Caption, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionEmojiBar(
    selected: PersistentSet<ReactionKind>,
    counts: PersistentMap<ReactionKind, Int>,
    thumbsUpFallback: Int,
    onToggle: (ReactionKind) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ReactionKind.entries.forEach { kind ->
            val count = counts[kind] ?: if (kind == ReactionKind.THUMBS_UP) thumbsUpFallback else 0
            val label = if (count > 0) "${kind.emoji} $count" else kind.emoji
            KomiChip(
                label = label,
                selected = kind in selected,
                onClick = { onToggle(kind) },
            )
        }
    }
}

@Composable
private fun CommentCard(
    comment: IssueComment,
    isReacting: Boolean,
    onReact: () -> Unit,
) {
    val colors = LocalPersonality.current.colors
    KomiSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            KomiText(text = comment.authorLogin, role = KomiTextRole.LabelSmall, color = colors.onSurface)
            RepoMarkdown(content = comment.bodyMarkdown, modifier = Modifier.fillMaxWidth())
            ThumbChip(count = comment.reactionThumbsUp, enabled = !isReacting, onClick = onReact)
        }
    }
}

@Composable
private fun ThumbChip(
    count: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalPersonality.current.colors
    KomiSurface(elevation = KomiSurfaceElevation.Raised, onClick = if (enabled) onClick else null) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KomiIcon(
                imageVector = Icons.Filled.ThumbUp,
                contentDescription = stringResource(Res.string.cd_thumbs_up),
                tint = colors.onSurface,
                modifier = Modifier.size(14.dp),
            )
            if (count > 0) {
                KomiText(text = count.toString(), role = KomiTextRole.Caption, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CommentComposer(
    state: IssueDetailUiState,
    onAction: (IssueDetailAction) -> Unit,
) {
    val colors = LocalPersonality.current.colors
    KomiSurface(
        modifier = Modifier.fillMaxWidth(),
        paper = KomiSurfacePaper.Background,
        elevation = KomiSurfaceElevation.Raised,
    ) {
        KomiStageRail(maxWidth = ISSUE_DETAIL_STAGE_WIDTH) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!state.isLoggedIn) {
                    KomiText(
                        text = stringResource(Res.string.repo_pages_comment_sign_in),
                        role = KomiTextRole.Body,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp),
                    )
                    return@Column
                }
                state.attachmentError?.let { err ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KomiText(text = err, role = KomiTextRole.Caption, color = colors.error, modifier = Modifier.weight(1f))
                        KomiButton(
                            onClick = { onAction(IssueDetailAction.OnRetryAttachmentUpload) },
                            label = "重试上传",
                            variant = KomiButtonVariant.Text,
                            size = KomiButtonSize.Sm,
                        )
                    }
                }
                if (state.isPreviewMode) {
                    KomiSurface(modifier = Modifier.fillMaxWidth(), elevation = KomiSurfaceElevation.Card) {
                        RepoMarkdown(
                            content = state.commentText.ifBlank { "_暂无预览内容_" },
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                        )
                    }
                } else {
                    KomiTextField(
                        value = state.commentText,
                        onValueChange = { onAction(IssueDetailAction.OnCommentChange(it)) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = stringResource(Res.string.repo_pages_comment_hint),
                        multiline = true,
                        rows = 3,
                        enabled = !state.isPostingComment,
                    )
                }
                val pickImage =
                    rememberImageAttachmentPicker { fileName, mimeType, bytes ->
                        onAction(
                            IssueDetailAction.OnAttachmentSelected(
                                AttachmentPayload(
                                    fileName = fileName,
                                    mimeType = mimeType,
                                    bytes = bytes,
                                ),
                            ),
                        )
                    }
                state.pendingAttachment?.let { attachment ->
                    KomiText(
                        text = "待上传附件: ${attachment.fileName} (${attachment.bytes.size / BYTES_PER_KIB} KB)",
                        role = KomiTextRole.Caption,
                        color = colors.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        KomiButton(
                            onClick = pickImage,
                            label = "图片",
                            variant = KomiButtonVariant.Outline,
                            size = KomiButtonSize.Sm,
                            enabled = !state.isPostingComment,
                        )
                        if (state.deviceEnvInfo != null) {
                            KomiButton(
                                onClick = { onAction(IssueDetailAction.OnInsertDeviceEnvironment) },
                                label = "插入环境",
                                variant = KomiButtonVariant.Outline,
                                size = KomiButtonSize.Sm,
                            )
                        }
                        KomiButton(
                            onClick = { onAction(IssueDetailAction.OnTogglePreview) },
                            label = if (state.isPreviewMode) "编辑" else "预览",
                            variant = KomiButtonVariant.Text,
                            size = KomiButtonSize.Sm,
                        )
                    }
                    KomiButton(
                        onClick = { onAction(IssueDetailAction.OnPostComment) },
                        label = stringResource(Res.string.repo_pages_comment_send),
                        variant = KomiButtonVariant.Primary,
                        size = KomiButtonSize.Sm,
                        enabled = !state.isPostingComment && state.commentText.isNotBlank(),
                        loading = state.isPostingComment,
                    )
                }
            }
        }
    }
}

@Preview
@Composable
private fun IssueDetailScreenPreview() {
    PersonalityPreview {
        IssueDetailScreen(
            state =
                IssueDetailUiState(
                    issueNumber = 123,
                    detail =
                        RepoIssueDetail(
                            number = 123,
                            title = "Sample Issue Title",
                            state = IssueState.OPEN,
                            authorLogin = "sampleuser",
                            authorAvatarUrl = null,
                            bodyMarkdown = "This is a sample issue body with **markdown** support.",
                            createdAt = "2023-10-27T10:00:00Z",
                            labels = listOf(IssueLabel(name = "bug", color = "ff0000")),
                            comments =
                                listOf(
                                    IssueComment(
                                        id = 1,
                                        authorLogin = "commenter1",
                                        authorAvatarUrl = null,
                                        bodyMarkdown = "This is a comment.",
                                        createdAt = "2023-10-27T11:00:00Z",
                                        reactionThumbsUp = 5,
                                    ),
                                ),
                            reactionThumbsUp = 10,
                        ),
                    isLoggedIn = true,
                ),
            toastState = rememberKomiToastState(),
            onAction = {},
        )
    }
}
