package zed.rainxch.repopages.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.presentation.components.buttons.KomiButton
import zed.rainxch.core.presentation.components.inputs.KomiTextField
import zed.rainxch.core.presentation.components.overlays.KomiSheet
import zed.rainxch.core.presentation.components.surfaces.KomiSurface
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.locals.LocalStatusColors
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.utils.formatIsoDateOrRaw
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issue_opened_by
import zed.rainxch.githubstore.core.presentation.res.repo_pages_new_issue
import zed.rainxch.githubstore.core.presentation.res.repo_pages_new_issue_body_hint
import zed.rainxch.githubstore.core.presentation.res.repo_pages_new_issue_submit
import zed.rainxch.githubstore.core.presentation.res.repo_pages_new_issue_title_hint
import zed.rainxch.githubstore.core.presentation.res.repo_pages_pr_draft
import zed.rainxch.githubstore.core.presentation.res.repo_pages_severity_critical
import zed.rainxch.githubstore.core.presentation.res.repo_pages_severity_high
import zed.rainxch.githubstore.core.presentation.res.repo_pages_severity_low
import zed.rainxch.githubstore.core.presentation.res.repo_pages_severity_medium
import zed.rainxch.githubstore.core.presentation.res.repo_pages_severity_unknown
import zed.rainxch.githubstore.core.presentation.res.repo_pages_state_closed
import zed.rainxch.githubstore.core.presentation.res.repo_pages_state_merged
import zed.rainxch.githubstore.core.presentation.res.repo_pages_state_open
import zed.rainxch.repopages.domain.model.AdvisorySeverity
import zed.rainxch.repopages.domain.model.IssueState
import zed.rainxch.repopages.domain.model.PullRequestState
import zed.rainxch.repopages.domain.model.RepoIssue
import zed.rainxch.repopages.domain.model.RepoPullRequest
import zed.rainxch.repopages.domain.model.SecurityAdvisory

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SegmentedCollabTile(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val personality = LocalPersonality.current
    if (personality is ClassicPersonality) {
        ClassicSegmentedCollabTile(
            personality = personality,
            index = index,
            count = count,
            onClick = onClick,
            modifier = modifier,
            content = content,
        )
    } else {
        KomiSurface(onClick = onClick, modifier = modifier.fillMaxWidth(), content = content)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ClassicSegmentedCollabTile(
    personality: ClassicPersonality,
    index: Int,
    count: Int,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val safeCount = count.coerceAtLeast(1)
    val safeIndex = index.coerceIn(0, safeCount - 1)
    val shape = ListItemDefaults.segmentedShapes(safeIndex, safeCount).shape
    val pressModifier =
        Modifier
            .clip(shape)
            .background(personality.colors.surfaceContainer)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
    Box(modifier = modifier.fillMaxWidth().then(pressModifier)) {
        content()
    }
}

@Composable
fun RepoStatusPill(
    label: String,
    dotColor: Color,
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    textColor: Color? = null,
) {
    val colors = LocalPersonality.current.colors
    val resolvedContainer = containerColor ?: colors.surfaceContainerHigh
    val resolvedText = textColor ?: colors.onSurfaceVariant
    Row(
        modifier =
            modifier
                .clip(CircleShape)
                .background(resolvedContainer)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor),
        )
        KomiText(
            text = label,
            role = KomiTextRole.LabelSmall,
            color = resolvedText,
            maxLines = 1,
        )
    }
}

@Composable
fun IssueTileRow(
    issue: RepoIssue,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    val statusColors = LocalStatusColors.current
    val isOpen = issue.state == IssueState.OPEN
    val stateColor = if (isOpen) statusColors.issueOpen else statusColors.issueClosed
    val stateLabel =
        stringResource(if (isOpen) Res.string.repo_pages_state_open else Res.string.repo_pages_state_closed)

    SegmentedCollabTile(index = index, count = count, modifier = modifier, onClick = onClick) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RepoStatusPill(label = stateLabel, dotColor = stateColor, textColor = stateColor)
                KomiText(
                    text = "#${issue.issueId}",
                    role = KomiTextRole.LabelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            KomiText(
                text = issue.title,
                role = KomiTextRole.ItemTitle,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            KomiText(
                text = stringResource(Res.string.repo_pages_issue_opened_by, issue.authorLogin),
                role = KomiTextRole.Caption,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (issue.labels.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    issue.labels.take(6).forEach { label -> LabelChip(label) }
                }
            }
        }
    }
}

@Composable
fun PullTileRow(
    pull: RepoPullRequest,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    val statusColors = LocalStatusColors.current
    val (stateColor, stateLabel) =
        when (pull.state) {
            PullRequestState.OPEN -> statusColors.pullOpen to stringResource(Res.string.repo_pages_state_open)
            PullRequestState.MERGED -> statusColors.pullMerged to stringResource(Res.string.repo_pages_state_merged)
            PullRequestState.CLOSED -> statusColors.pullClosed to stringResource(Res.string.repo_pages_state_closed)
        }

    SegmentedCollabTile(index = index, count = count, modifier = modifier, onClick = onClick) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RepoStatusPill(label = stateLabel, dotColor = stateColor, textColor = stateColor)
                if (pull.isDraft) {
                    KomiText(
                        text = stringResource(Res.string.repo_pages_pr_draft),
                        role = KomiTextRole.LabelSmall,
                        color = colors.onSurfaceVariant,
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .background(colors.surfaceContainerHigh)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                KomiText(
                    text = "#${pull.number}",
                    role = KomiTextRole.LabelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            KomiText(
                text = pull.title,
                role = KomiTextRole.ItemTitle,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            KomiText(
                text = stringResource(Res.string.repo_pages_issue_opened_by, pull.authorLogin),
                role = KomiTextRole.Caption,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun SeverityStatusPill(
    severity: AdvisorySeverity,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    val statusColors = LocalStatusColors.current
    val (color, labelRes) =
        when (severity) {
            AdvisorySeverity.CRITICAL -> statusColors.severityCritical to Res.string.repo_pages_severity_critical
            AdvisorySeverity.HIGH -> statusColors.severityHigh to Res.string.repo_pages_severity_high
            AdvisorySeverity.MEDIUM -> statusColors.severityMedium to Res.string.repo_pages_severity_medium
            AdvisorySeverity.LOW -> statusColors.severityLow to Res.string.repo_pages_severity_low
            AdvisorySeverity.UNKNOWN -> statusColors.severityUnknown to Res.string.repo_pages_severity_unknown
        }
    val isSevere = severity == AdvisorySeverity.CRITICAL || severity == AdvisorySeverity.HIGH
    RepoStatusPill(
        label = stringResource(labelRes),
        dotColor = if (isSevere) colors.onErrorContainer else color,
        containerColor = if (isSevere) colors.errorContainer else colors.surfaceContainerHigh,
        textColor = if (isSevere) colors.onErrorContainer else color,
        modifier = modifier,
    )
}

@Composable
fun SecurityAdvisoryTileCard(
    advisory: SecurityAdvisory,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    val publishedDate =
        remember(advisory.publishedAt) {
            advisory.publishedAt?.let { formatIsoDateOrRaw(it) }
        }
    SegmentedCollabTile(index = index, count = count, modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SeverityStatusPill(advisory.severity)
                val meta =
                    buildString {
                        advisory.cveId?.let { append(it) }
                        publishedDate?.let {
                            if (isNotEmpty()) append(" · ")
                            append(it)
                        }
                    }
                if (meta.isNotEmpty()) {
                    KomiText(
                        text = meta,
                        role = KomiTextRole.Caption,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            KomiText(
                text = advisory.summary,
                role = KomiTextRole.ItemTitle,
                color = colors.onSurface,
            )
            advisory.description?.takeIf { it.isNotBlank() }?.let { description ->
                RepoMarkdown(content = description, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
fun NewIssueComposerSheet(
    title: String,
    body: String,
    isCreating: Boolean,
    onDismiss: () -> Unit,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KomiSheet(
        onDismiss = onDismiss,
        modifier = modifier,
        title = stringResource(Res.string.repo_pages_new_issue),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KomiTextField(
                value = title,
                onValueChange = onTitleChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = stringResource(Res.string.repo_pages_new_issue_title_hint),
                enabled = !isCreating,
            )
            KomiTextField(
                value = body,
                onValueChange = onBodyChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = stringResource(Res.string.repo_pages_new_issue_body_hint),
                multiline = true,
                rows = 4,
                enabled = !isCreating,
            )
            KomiButton(
                onClick = onSubmit,
                label = stringResource(Res.string.repo_pages_new_issue_submit),
                enabled = !isCreating && title.isNotBlank(),
                loading = isCreating,
                modifier = Modifier.align(Alignment.End),
            )
        }
    }
}
