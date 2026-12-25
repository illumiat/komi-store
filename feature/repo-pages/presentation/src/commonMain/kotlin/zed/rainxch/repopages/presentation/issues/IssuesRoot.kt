package zed.rainxch.repopages.presentation.issues

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.persistentListOf
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.presentation.components.ObserveLazyLoadMore
import zed.rainxch.core.presentation.components.buttons.KomiFab
import zed.rainxch.core.presentation.components.buttons.KomiIconButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiSegmented
import zed.rainxch.core.presentation.components.buttons.KomiSegmentedItem
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.overlays.KomiToastState
import zed.rainxch.core.presentation.components.overlays.rememberKomiToastState
import zed.rainxch.core.presentation.components.progress.KomiCircularProgress
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.layout.withoutBottom
import zed.rainxch.core.presentation.utils.ObserveAsEvents
import zed.rainxch.githubstore.core.presentation.res.*
import zed.rainxch.repopages.domain.model.IssueState
import zed.rainxch.repopages.presentation.components.IssueTileRow
import zed.rainxch.repopages.presentation.components.NewIssueComposerSheet
import zed.rainxch.repopages.presentation.components.RepoPagesEmpty
import zed.rainxch.repopages.presentation.components.RepoPagesError
import zed.rainxch.repopages.presentation.components.RepoPagesLoading
import zed.rainxch.repopages.presentation.components.RepoPagesTopBar

private val ISSUES_STAGE_MAX_WIDTH = 880.dp

@Composable
fun IssuesRoot(
    onNavigateBack: () -> Unit,
    onOpenIssue: (issueNumber: Int) -> Unit,
    viewModel: IssuesViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toastState = rememberKomiToastState()

    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is IssuesEvent.OnMessage -> {
                toastState.show(event.message)
            }
        }
    }

    if (state.showNewIssueSheet) {
        NewIssueComposerSheet(
            title = state.newIssueTitle,
            body = state.newIssueBody,
            isCreating = state.isCreatingIssue,
            onDismiss = { viewModel.onAction(IssuesAction.OnDismissNewIssue) },
            onTitleChange = { viewModel.onAction(IssuesAction.OnNewIssueTitleChange(it)) },
            onBodyChange = { viewModel.onAction(IssuesAction.OnNewIssueBodyChange(it)) },
            onSubmit = { viewModel.onAction(IssuesAction.OnSubmitNewIssue) },
        )
    }

    IssuesScreen(
        state = state,
        toastState = toastState,
        onAction = { action ->
            when (action) {
                IssuesAction.OnBackClick -> onNavigateBack()
                is IssuesAction.OnOpenIssue -> onOpenIssue(action.issueNumber)
                else -> viewModel.onAction(action)
            }
        },
    )
}

@Composable
private fun IssuesScreen(
    state: IssuesUiState,
    toastState: KomiToastState,
    onAction: (IssuesAction) -> Unit,
) {
    KomiScaffold(
        topBar = {
            RepoPagesTopBar(
                title = stringResource(Res.string.repo_pages_issues_title),
                onBack = {
                    onAction(IssuesAction.OnBackClick)
                },
            )
        },
        toastState = toastState,
        floatingActionButton = {
            if (!state.isLoading && state.errorMessage == null) {
                KomiFab(
                    onClick = {
                        onAction(IssuesAction.OnOpenNewIssue)
                    },
                    icon = Icons.Default.Add,
                    contentDescription = stringResource(Res.string.repo_pages_new_issue),
                    label = stringResource(Res.string.repo_pages_new_issue),
                )
            }
        },
    ) { innerPadding ->
        val bottomInset = innerPadding.calculateBottomPadding()
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding.withoutBottom()),
        ) {
            KomiStageRail(maxWidth = ISSUES_STAGE_MAX_WIDTH, horizontalPadding = 16.dp) {
                KomiSegmented(
                    selected = state.filter,
                    onSelect = { onAction(IssuesAction.OnFilterChange(it)) },
                    size = KomiIconButtonSize.Sm,
                    items =
                        persistentListOf(
                            KomiSegmentedItem(value = IssueState.OPEN, title = stringResource(Res.string.repo_pages_issues_filter_open)),
                            KomiSegmentedItem(
                                value = IssueState.CLOSED,
                                title = stringResource(Res.string.repo_pages_issues_filter_closed),
                            ),
                        ),
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }

            when {
                state.isLoading -> {
                    RepoPagesLoading()
                }

                state.errorMessage != null -> {
                    RepoPagesError(
                        message = state.errorMessage,
                        onRetry = {
                            onAction(IssuesAction.OnRetry)
                        },
                    )
                }

                state.issues.isEmpty() -> {
                    val emptyText =
                        if (state.filter == IssueState.OPEN) {
                            stringResource(Res.string.repo_pages_issues_empty_open)
                        } else {
                            stringResource(Res.string.repo_pages_issues_empty_closed)
                        }
                    RepoPagesEmpty(message = emptyText)
                }

                else -> {
                    IssuesList(
                        state = state,
                        bottomInset = bottomInset,
                        onLoadMore = {
                            onAction(IssuesAction.OnLoadMore)
                        },
                        onOpenIssue = {
                            onAction(IssuesAction.OnOpenIssue(it))
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun IssuesList(
    state: IssuesUiState,
    bottomInset: androidx.compose.ui.unit.Dp,
    onLoadMore: () -> Unit,
    onOpenIssue: (Int) -> Unit,
) {
    val listState = rememberLazyListState()
    ObserveLazyLoadMore(
        listState = listState,
        enabled = !state.endReached && !state.isLoadingMore && !state.isLoading && state.errorMessage == null,
        onLoadMore = onLoadMore,
    )

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding =
            PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 88.dp + bottomInset,
            ),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        itemsIndexed(
            items = state.issues,
            key = { _, issue -> issue.issueId },
        ) { index, issue ->
            KomiStageRail(maxWidth = ISSUES_STAGE_MAX_WIDTH) {
                IssueTileRow(
                    issue = issue,
                    index = index,
                    count = state.issues.size,
                    onClick = { onOpenIssue(issue.issueId) },
                )
            }
        }

        if (state.isLoadingMore) {
            item(key = "loading_more") {
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    KomiCircularProgress(modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}
