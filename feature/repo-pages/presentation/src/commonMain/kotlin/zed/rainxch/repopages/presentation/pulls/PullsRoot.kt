package zed.rainxch.repopages.presentation.pulls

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
import zed.rainxch.core.presentation.components.buttons.KomiIconButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiSegmented
import zed.rainxch.core.presentation.components.buttons.KomiSegmentedItem
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.progress.KomiCircularProgress
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.layout.withoutBottom
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issues_filter_closed
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issues_filter_open
import zed.rainxch.githubstore.core.presentation.res.repo_pages_pulls_empty_closed
import zed.rainxch.githubstore.core.presentation.res.repo_pages_pulls_empty_open
import zed.rainxch.githubstore.core.presentation.res.repo_pages_pulls_title
import zed.rainxch.repopages.domain.model.IssueState
import zed.rainxch.repopages.presentation.components.PullTileRow
import zed.rainxch.repopages.presentation.components.RepoPagesEmpty
import zed.rainxch.repopages.presentation.components.RepoPagesError
import zed.rainxch.repopages.presentation.components.RepoPagesLoading
import zed.rainxch.repopages.presentation.components.RepoPagesTopBar

private val PULLS_STAGE_MAX_WIDTH = 880.dp

@Composable
fun PullsRoot(
    onNavigateBack: () -> Unit,
    onOpenPull: (pullNumber: Int) -> Unit,
    viewModel: PullsViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    PullsScreen(
        state = state,
        onAction = { action ->
            when (action) {
                PullsAction.OnBackClick -> onNavigateBack()
                is PullsAction.OnOpenPull -> onOpenPull(action.pullNumber)
                else -> viewModel.onAction(action)
            }
        },
    )
}

@Composable
private fun PullsScreen(
    state: PullsUiState,
    onAction: (PullsAction) -> Unit,
) {
    KomiScaffold(
        topBar = {
            RepoPagesTopBar(
                title = stringResource(Res.string.repo_pages_pulls_title),
                onBack = { onAction(PullsAction.OnBackClick) },
            )
        },
    ) { innerPadding ->
        val bottomInset = innerPadding.calculateBottomPadding()
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding.withoutBottom()),
        ) {
            KomiStageRail(maxWidth = PULLS_STAGE_MAX_WIDTH, horizontalPadding = 16.dp) {
                KomiSegmented(
                    selected = state.filter,
                    onSelect = { onAction(PullsAction.OnFilterChange(it)) },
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
                        onRetry = { onAction(PullsAction.OnRetry) },
                    )
                }

                state.pulls.isEmpty() -> {
                    val emptyText =
                        if (state.filter == IssueState.OPEN) {
                            stringResource(Res.string.repo_pages_pulls_empty_open)
                        } else {
                            stringResource(Res.string.repo_pages_pulls_empty_closed)
                        }
                    RepoPagesEmpty(message = emptyText)
                }

                else -> {
                    PullsList(
                        state = state,
                        bottomInset = bottomInset,
                        onLoadMore = { onAction(PullsAction.OnLoadMore) },
                        onOpenPull = { onAction(PullsAction.OnOpenPull(it)) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PullsList(
    state: PullsUiState,
    bottomInset: androidx.compose.ui.unit.Dp,
    onLoadMore: () -> Unit,
    onOpenPull: (Int) -> Unit,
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
                bottom = 16.dp + bottomInset,
            ),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        itemsIndexed(state.pulls, key = { _, pull -> pull.number }) { index, pull ->
            KomiStageRail(maxWidth = PULLS_STAGE_MAX_WIDTH) {
                PullTileRow(pull = pull, index = index, count = state.pulls.size, onClick = { onOpenPull(pull.number) })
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
