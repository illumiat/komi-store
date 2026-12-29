package zed.rainxch.repopages.presentation.issuedetail

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import zed.rainxch.core.presentation.components.containers.KomiPresenceMode
import zed.rainxch.core.presentation.components.containers.KomiPresenceSlot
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
import zed.rainxch.githubstore.core.presentation.res.cancel
import zed.rainxch.githubstore.core.presentation.res.cd_thumbs_up
import zed.rainxch.githubstore.core.presentation.res.repo_pages_assets_repo_body
import zed.rainxch.githubstore.core.presentation.res.repo_pages_assets_repo_confirm
import zed.rainxch.githubstore.core.presentation.res.repo_pages_assets_repo_title
import zed.rainxch.githubstore.core.presentation.res.repo_pages_ci_failures_header
import zed.rainxch.githubstore.core.presentation.res.repo_pages_ci_failures_toggle_collapse
import zed.rainxch.githubstore.core.presentation.res.repo_pages_ci_failures_toggle_expand
import zed.rainxch.githubstore.core.presentation.res.repo_pages_comment_hint
import zed.rainxch.githubstore.core.presentation.res.repo_pages_comment_send
import zed.rainxch.githubstore.core.presentation.res.repo_pages_comment_sign_in
import zed.rainxch.githubstore.core.presentation.res.repo_pages_composer_edit
import zed.rainxch.githubstore.core.presentation.res.repo_pages_composer_env
import zed.rainxch.githubstore.core.presentation.res.repo_pages_composer_image
import zed.rainxch.githubstore.core.presentation.res.repo_pages_composer_preview
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issue_comments_section
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issue_no_body
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issue_opened_by
import zed.rainxch.githubstore.core.presentation.res.repo_pages_pending_attachment
import zed.rainxch.githubstore.core.presentation.res.repo_pages_preview_empty
import zed.rainxch.githubstore.core.presentation.res.repo_pages_retry_upload
import zed.rainxch.githubstore.core.presentation.res.repo_pages_state_closed
import zed.rainxch.githubstore.core.presentation.res.repo_pages_state_open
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
import zed.rainxch.repopages.presentation.components.RepoStatusPill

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
            title = { KomiText(text = stringResource(Res.string.repo_pages_assets_repo_title), role = KomiTextRole.CardTitle) },
            text = {
                KomiText(
                    text = stringResource(Res.string.repo_pages_assets_repo_body, state.assetsRepoOwner.ifBlank { "user" }),
                    role = KomiTextRole.Body,
                )
            },
            confirmButton = {
                KomiButton(
                    onClick = { viewModel.onAction(IssueDetailAction.OnConfirmCreateAssetsRepo) },
                    label = stringResource(Res.string.repo_pages_assets_repo_confirm),
                    variant = KomiButtonVariant.Primary,
                    size = KomiButtonSize.Sm,
                )
            },
            dismissButton = {
                KomiButton(
                    onClick = { viewModel.onAction(IssueDetailAction.OnDismissAssetsRepoConfirm) },
                    label = stringResource(Res.string.cancel),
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
            val statusColors = LocalStatusColors.current
            val isOpen = detail.state == IssueState.OPEN
            val stateColor = if (isOpen) statusColors.issueOpen else statusColors.issueClosed
            val stateLabel =
                stringResource(if (isOpen) Res.string.repo_pages_state_open else Res.string.repo_pages_state_closed)
            KomiStageRail(maxWidth = ISSUE_DETAIL_STAGE_WIDTH) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RepoStatusPill(label = stateLabel, dotColor = stateColor, textColor = stateColor)
                        KomiText(
                            text = "#${detail.number} · " + stringResource(Res.string.repo_pages_issue_opened_by, detail.authorLogin),
                            role = KomiTextRole.Caption,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    KomiText(text = detail.title, role = KomiTextRole.ScreenTitle, color = colors.onBackground)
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
                    KomiText(
                        text = stringResource(Res.string.repo_pages_issue_comments_section),
                        role = KomiTextRole.SectionTitle,
                        color = colors.primary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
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
    val colors = LocalPersonality.current.colors
    val shape = RoundedCornerShape(LocalPersonality.current.shape.corner)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.errorContainer)
                .clickable(onClick = onToggle)
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val hint =
            stringResource(
                if (expanded) Res.string.repo_pages_ci_failures_toggle_collapse else Res.string.repo_pages_ci_failures_toggle_expand,
            )
        KomiText(
            text = "${stringResource(Res.string.repo_pages_ci_failures_header, failures.size)} · $hint",
            role = KomiTextRole.Label,
            color = colors.onErrorContainer,
        )
        KomiPresenceSlot(
            visible = expanded,
            mode = KomiPresenceMode.VerticalExpand,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                failures.forEach { failure ->
                    KomiText(text = failure.checkName, role = KomiTextRole.LabelSmall, color = colors.onErrorContainer)
                    failure.failedSteps.forEach { step ->
                        KomiText(text = "  - $step", role = KomiTextRole.Caption, color = colors.onErrorContainer)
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
                            label = stringResource(Res.string.repo_pages_retry_upload),
                            variant = KomiButtonVariant.Text,
                            size = KomiButtonSize.Sm,
                        )
                    }
                }
                if (state.isPreviewMode) {
                    KomiSurface(modifier = Modifier.fillMaxWidth(), elevation = KomiSurfaceElevation.Card) {
                        RepoMarkdown(
                            content = state.commentText.ifBlank { stringResource(Res.string.repo_pages_preview_empty) },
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
                        text =
                            stringResource(
                                Res.string.repo_pages_pending_attachment,
                                attachment.fileName,
                                attachment.bytes.size / BYTES_PER_KIB,
                            ),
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
                            label = stringResource(Res.string.repo_pages_composer_image),
                            variant = KomiButtonVariant.Outline,
                            size = KomiButtonSize.Sm,
                            enabled = !state.isPostingComment,
                        )
                        if (state.deviceEnvInfo != null) {
                            KomiButton(
                                onClick = { onAction(IssueDetailAction.OnInsertDeviceEnvironment) },
                                label = stringResource(Res.string.repo_pages_composer_env),
                                variant = KomiButtonVariant.Outline,
                                size = KomiButtonSize.Sm,
                            )
                        }
                        val previewToggleRes =
                            if (state.isPreviewMode) {
                                Res.string.repo_pages_composer_edit
                            } else {
                                Res.string.repo_pages_composer_preview
                            }
                        KomiButton(
                            onClick = { onAction(IssueDetailAction.OnTogglePreview) },
                            label = stringResource(previewToggleRes),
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
