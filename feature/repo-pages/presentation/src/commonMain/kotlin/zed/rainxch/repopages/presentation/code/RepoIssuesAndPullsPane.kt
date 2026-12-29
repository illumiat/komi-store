package zed.rainxch.repopages.presentation.code

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import zed.rainxch.core.presentation.components.ObserveLazyLoadMore
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.buttons.KomiIconButton
import zed.rainxch.core.presentation.components.buttons.KomiIconButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiSegmented
import zed.rainxch.core.presentation.components.buttons.KomiSegmentedItem
import zed.rainxch.core.presentation.components.feedback.KomiStateSwitchMode
import zed.rainxch.core.presentation.components.feedback.KomiStateSwitchSlot
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.progress.KomiCircularProgress
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.locals.rememberSceneResidencyContext
import zed.rainxch.core.presentation.utils.formatCompactCount
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issues_empty_closed
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issues_empty_open
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issues_filter_closed
import zed.rainxch.githubstore.core.presentation.res.repo_pages_issues_filter_open
import zed.rainxch.githubstore.core.presentation.res.repo_pages_new_issue
import zed.rainxch.githubstore.core.presentation.res.repo_pages_pulls_empty_closed
import zed.rainxch.githubstore.core.presentation.res.repo_pages_pulls_empty_open
import zed.rainxch.githubstore.core.presentation.res.repo_pages_security_advisories_header
import zed.rainxch.githubstore.core.presentation.res.repo_pages_security_no_advisories
import zed.rainxch.githubstore.core.presentation.res.repo_pages_security_no_policy
import zed.rainxch.githubstore.core.presentation.res.repo_pages_security_policy_header
import zed.rainxch.githubstore.core.presentation.res.repo_pages_tab_issues
import zed.rainxch.githubstore.core.presentation.res.repo_pages_tab_issues_count
import zed.rainxch.githubstore.core.presentation.res.repo_pages_tab_pulls
import zed.rainxch.githubstore.core.presentation.res.repo_pages_tab_pulls_count
import zed.rainxch.githubstore.core.presentation.res.repo_pages_tab_security
import zed.rainxch.repopages.domain.model.IssueState
import zed.rainxch.repopages.domain.model.RepoCollaborationCounts
import zed.rainxch.repopages.domain.model.RepoIssue
import zed.rainxch.repopages.domain.model.RepoPullRequest
import zed.rainxch.repopages.domain.model.SecurityOverview
import zed.rainxch.repopages.domain.repository.RepoPagesRepository
import zed.rainxch.repopages.presentation.components.IssueTileRow
import zed.rainxch.repopages.presentation.components.NewIssueComposerSheet
import zed.rainxch.repopages.presentation.components.PullTileRow
import zed.rainxch.repopages.presentation.components.RepoMarkdown
import zed.rainxch.repopages.presentation.components.RepoPagesEmpty
import zed.rainxch.repopages.presentation.components.RepoPagesError
import zed.rainxch.repopages.presentation.components.RepoPagesLoading
import zed.rainxch.repopages.presentation.components.SecurityAdvisoryTileCard
import zed.rainxch.repopages.presentation.components.SegmentedCollabTile

private val ISSUES_SLOT_MAX_WIDTH = 880.dp
private const val PULLS_PER_PAGE = 30

private fun isForgejoSourceHost(sourceHost: String?): Boolean {
    val trimmed = sourceHost?.trim().orEmpty()
    return trimmed.isNotEmpty() && !trimmed.equals("github.com", ignoreCase = true)
}

private enum class CollabSubTab {
    ISSUES,
    PULLS,
    SECURITY,
}

// Inline collaboration workspace hosted inside DetailsRoot's dedicated full-height viewport.
// Injects RepoPagesRepository directly (never route-bound ViewModels) to avoid toRoute crashes.
@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
fun RepoIssuesAndPullsPane(
    owner: String,
    repo: String,
    sourceHost: String?,
    onOpenIssueDetail: (owner: String, repo: String, number: Int, sourceHost: String?) -> Unit,
    modifier: Modifier = Modifier,
    openIssuesCount: Int? = null,
    bottomContentPadding: androidx.compose.ui.unit.Dp = 24.dp,
    repository: RepoPagesRepository = koinInject(),
) {
    val scope = rememberCoroutineScope()
    val residencyContext = rememberSceneResidencyContext()

    var subTab by remember(owner, repo, sourceHost) { mutableStateOf(CollabSubTab.ISSUES) }
    var filter by remember(owner, repo, sourceHost) { mutableStateOf(IssueState.OPEN) }

    var issues by remember(owner, repo, sourceHost, filter) { mutableStateOf<List<RepoIssue>>(emptyList()) }
    var issuesPage by remember(owner, repo, sourceHost, filter) { mutableIntStateOf(1) }
    var issuesEndReached by remember(owner, repo, sourceHost, filter) { mutableStateOf(false) }
    var issuesLoading by remember(owner, repo, sourceHost, filter) { mutableStateOf(false) }
    var issuesLoadingMore by remember(owner, repo, sourceHost, filter) { mutableStateOf(false) }
    var issuesError by remember(owner, repo, sourceHost, filter) { mutableStateOf<String?>(null) }

    var pulls by remember(owner, repo, sourceHost, filter) { mutableStateOf<List<RepoPullRequest>>(emptyList()) }
    var pullsPage by remember(owner, repo, sourceHost, filter) { mutableIntStateOf(1) }
    var pullsEndReached by remember(owner, repo, sourceHost, filter) { mutableStateOf(false) }
    var pullsLoading by remember(owner, repo, sourceHost, filter) { mutableStateOf(false) }
    var pullsLoadingMore by remember(owner, repo, sourceHost, filter) { mutableStateOf(false) }
    var pullsError by remember(owner, repo, sourceHost, filter) { mutableStateOf<String?>(null) }

    var security by remember(owner, repo, sourceHost) { mutableStateOf<SecurityOverview?>(null) }
    var securityLoading by remember(owner, repo, sourceHost) { mutableStateOf(false) }
    var securityError by remember(owner, repo, sourceHost) { mutableStateOf<String?>(null) }

    var showNewIssueSheet by remember { mutableStateOf(false) }
    var newIssueTitle by remember { mutableStateOf("") }
    var newIssueBody by remember { mutableStateOf("") }
    var isCreatingIssue by remember { mutableStateOf(false) }
    var reloadNonce by remember(owner, repo, sourceHost) { mutableIntStateOf(0) }
    var exactCounts by remember(owner, repo, sourceHost) { mutableStateOf<RepoCollaborationCounts?>(null) }
    var countsFetchFailed by remember(owner, repo, sourceHost) { mutableStateOf(false) }

    LaunchedEffect(owner, repo, sourceHost, reloadNonce, residencyContext) {
        val knownCount = if (reloadNonce == 0) openIssuesCount else null
        withContext(residencyContext) {
            repository.getOpenCollaborationCounts(
                owner = owner,
                repo = repo,
                knownOpenIssuesCount = knownCount,
                sourceHost = sourceHost,
            )
        }.onSuccess { counts ->
            exactCounts = counts
            countsFetchFailed = false
        }.onFailure {
            countsFetchFailed = true
        }
    }

    LaunchedEffect(owner, repo, sourceHost, subTab, filter, reloadNonce, residencyContext) {
        when (subTab) {
            CollabSubTab.ISSUES -> {
                issuesLoading = true
                issuesError = null
                withContext(residencyContext) {
                    repository.getIssues(owner, repo, filter, page = 1, sourceHost = sourceHost)
                }.onSuccess { page ->
                    issues = page.issues
                    issuesPage = 1
                    issuesEndReached = !page.hasMore
                    issuesLoading = false
                }.onFailure { err ->
                    issuesError = err.message ?: "Error"
                    issuesLoading = false
                }
            }

            CollabSubTab.PULLS -> {
                pullsLoading = true
                pullsError = null
                withContext(residencyContext) {
                    repository.getPullRequests(owner, repo, filter, page = 1, sourceHost = sourceHost)
                }.onSuccess { list ->
                    pulls = list
                    pullsPage = 1
                    pullsEndReached = list.size < PULLS_PER_PAGE
                    pullsLoading = false
                }.onFailure { err ->
                    pullsError = err.message ?: "Error"
                    pullsLoading = false
                }
            }

            CollabSubTab.SECURITY -> {
                if (security != null && reloadNonce == 0) return@LaunchedEffect
                securityLoading = true
                securityError = null
                withContext(residencyContext) {
                    repository.getSecurityOverview(owner, repo, sourceHost = sourceHost)
                }.onSuccess { overview ->
                    security = overview
                    securityLoading = false
                }.onFailure { err ->
                    securityError = err.message ?: "Error"
                    securityLoading = false
                }
            }
        }
    }

    val loadMoreIssues: () -> Unit = {
        val issuesIdle = !issuesLoading && !issuesLoadingMore
        if (issuesIdle && !issuesEndReached && issuesError == null) {
            issuesLoadingMore = true
            val nextPage = issuesPage + 1
            val requestNonce = reloadNonce
            val requestFilter = filter
            scope.launch(residencyContext) {
                repository
                    .getIssues(owner, repo, requestFilter, page = nextPage, sourceHost = sourceHost)
                    .onSuccess { page ->
                        if (reloadNonce == requestNonce && filter == requestFilter) {
                            issues = (issues + page.issues).distinctBy { it.issueId }
                            issuesPage = nextPage
                            issuesEndReached = !page.hasMore
                        }
                        issuesLoadingMore = false
                    }.onFailure {
                        issuesLoadingMore = false
                    }
            }
        }
    }

    val loadMorePulls: () -> Unit = {
        val pullsIdle = !pullsLoading && !pullsLoadingMore
        if (pullsIdle && !pullsEndReached && pullsError == null) {
            pullsLoadingMore = true
            val nextPage = pullsPage + 1
            val requestNonce = reloadNonce
            val requestFilter = filter
            scope.launch(residencyContext) {
                repository
                    .getPullRequests(owner, repo, requestFilter, page = nextPage, sourceHost = sourceHost)
                    .onSuccess { list ->
                        if (reloadNonce == requestNonce && filter == requestFilter) {
                            pulls = (pulls + list).distinctBy { it.number }
                            pullsPage = nextPage
                            pullsEndReached = list.size < PULLS_PER_PAGE
                        }
                        pullsLoadingMore = false
                    }.onFailure {
                        pullsLoadingMore = false
                    }
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        KomiStageRail(maxWidth = ISSUES_SLOT_MAX_WIDTH, horizontalPadding = 16.dp) {
            val fallbackOpenIssues =
                if (countsFetchFailed && isForgejoSourceHost(sourceHost)) openIssuesCount else null
            CollabHeaderBar(
                subTab = subTab,
                filter = filter,
                exactCounts = exactCounts,
                fallbackOpenIssuesCount = fallbackOpenIssues,
                onSelectSubTab = { subTab = it },
                onSelectFilter = { filter = it },
                onNewIssueClick = { showNewIssueSheet = true },
            )
        }
        val subTabForward = rememberCollabTabDirection(subTab)
        KomiStateSwitchSlot(
            targetState = subTab,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            mode = KomiStateSwitchMode.Segment(forward = subTabForward),
        ) { activeTab ->
            when (activeTab) {
                CollabSubTab.ISSUES -> {
                    CollabIssuesPane(
                        issues = issues,
                        filter = filter,
                        isLoading = issuesLoading,
                        isLoadingMore = issuesLoadingMore,
                        endReached = issuesEndReached,
                        errorMessage = issuesError,
                        bottomPadding = bottomContentPadding,
                        onRetry = { reloadNonce += 1 },
                        onLoadMore = loadMoreIssues,
                        onOpen = { number -> onOpenIssueDetail(owner, repo, number, sourceHost) },
                    )
                }

                CollabSubTab.PULLS -> {
                    CollabPullsPane(
                        pulls = pulls,
                        filter = filter,
                        isLoading = pullsLoading,
                        isLoadingMore = pullsLoadingMore,
                        endReached = pullsEndReached,
                        errorMessage = pullsError,
                        bottomPadding = bottomContentPadding,
                        onRetry = { reloadNonce += 1 },
                        onLoadMore = loadMorePulls,
                        onOpen = { number -> onOpenIssueDetail(owner, repo, number, sourceHost) },
                    )
                }

                CollabSubTab.SECURITY -> {
                    CollabSecurityPane(
                        overview = security,
                        isLoading = securityLoading,
                        errorMessage = securityError,
                        bottomPadding = bottomContentPadding,
                        onRetry = { reloadNonce += 1 },
                    )
                }
            }
        }
    }

    if (showNewIssueSheet) {
        NewIssueComposerSheet(
            title = newIssueTitle,
            body = newIssueBody,
            isCreating = isCreatingIssue,
            onDismiss = { if (!isCreatingIssue) showNewIssueSheet = false },
            onTitleChange = { newIssueTitle = it },
            onBodyChange = { newIssueBody = it },
            onSubmit = {
                if (newIssueTitle.isBlank() || isCreatingIssue) return@NewIssueComposerSheet
                isCreatingIssue = true
                scope.launch(residencyContext) {
                    repository
                        .createIssue(owner, repo, newIssueTitle.trim(), newIssueBody.trim(), sourceHost = sourceHost)
                        .onSuccess { createdNumber ->
                            isCreatingIssue = false
                            showNewIssueSheet = false
                            newIssueTitle = ""
                            newIssueBody = ""
                            reloadNonce += 1
                            onOpenIssueDetail(owner, repo, createdNumber, sourceHost)
                        }.onFailure { err ->
                            isCreatingIssue = false
                            issuesError = err.message ?: "Error"
                        }
                }
            },
        )
    }
}

@Suppress("LongParameterList")
private class CollabTabDirectionHolder(
    var lastOrdinal: Int,
    var forward: Boolean,
)

@Composable
private fun rememberCollabTabDirection(tab: CollabSubTab): Boolean {
    val holder = remember { CollabTabDirectionHolder(tab.ordinal, true) }
    if (holder.lastOrdinal != tab.ordinal) {
        holder.forward = tab.ordinal >= holder.lastOrdinal
        holder.lastOrdinal = tab.ordinal
    }
    return holder.forward
}

@Composable
private fun CollabHeaderBar(
    subTab: CollabSubTab,
    filter: IssueState,
    exactCounts: RepoCollaborationCounts?,
    fallbackOpenIssuesCount: Int?,
    onSelectSubTab: (CollabSubTab) -> Unit,
    onSelectFilter: (IssueState) -> Unit,
    onNewIssueClick: () -> Unit,
) {
    val showOpenCounts = filter == IssueState.OPEN
    val issuesLabel =
        when {
            showOpenCounts && exactCounts != null -> {
                stringResource(Res.string.repo_pages_tab_issues_count, formatCompactCount(exactCounts.openIssues))
            }

            showOpenCounts && fallbackOpenIssuesCount != null -> {
                stringResource(
                    Res.string.repo_pages_tab_issues_count,
                    formatCompactCount(fallbackOpenIssuesCount.coerceAtLeast(0)),
                )
            }

            else -> {
                stringResource(Res.string.repo_pages_tab_issues)
            }
        }
    val pullsLabel =
        if (showOpenCounts && exactCounts != null) {
            stringResource(Res.string.repo_pages_tab_pulls_count, formatCompactCount(exactCounts.openPullRequests))
        } else {
            stringResource(Res.string.repo_pages_tab_pulls)
        }
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KomiSegmented(
                selected = subTab,
                onSelect = onSelectSubTab,
                size = KomiIconButtonSize.Sm,
                items =
                    persistentListOf(
                        KomiSegmentedItem(value = CollabSubTab.ISSUES, title = issuesLabel),
                        KomiSegmentedItem(value = CollabSubTab.PULLS, title = pullsLabel),
                        KomiSegmentedItem(value = CollabSubTab.SECURITY, title = stringResource(Res.string.repo_pages_tab_security)),
                    ),
                modifier = Modifier.weight(1f),
                fullWidth = true,
            )
            if (subTab == CollabSubTab.ISSUES) {
                KomiIconButton(
                    icon = Icons.Filled.Add,
                    contentDescription = stringResource(Res.string.repo_pages_new_issue),
                    onClick = onNewIssueClick,
                    variant = KomiButtonVariant.Tonal,
                    size = KomiIconButtonSize.Sm,
                )
            }
        }
        if (subTab != CollabSubTab.SECURITY) {
            KomiSegmented(
                selected = filter,
                onSelect = onSelectFilter,
                size = KomiIconButtonSize.Sm,
                items =
                    persistentListOf(
                        KomiSegmentedItem(value = IssueState.OPEN, title = stringResource(Res.string.repo_pages_issues_filter_open)),
                        KomiSegmentedItem(value = IssueState.CLOSED, title = stringResource(Res.string.repo_pages_issues_filter_closed)),
                    ),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Suppress("LongParameterList")
@Composable
private fun CollabIssuesPane(
    issues: List<RepoIssue>,
    filter: IssueState,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    endReached: Boolean,
    errorMessage: String?,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (Int) -> Unit,
) {
    when {
        isLoading && issues.isEmpty() -> {
            RepoPagesLoading(modifier = Modifier.fillMaxSize())
        }

        errorMessage != null && issues.isEmpty() -> {
            RepoPagesError(message = errorMessage, onRetry = onRetry, modifier = Modifier.fillMaxSize())
        }

        issues.isEmpty() -> {
            val emptyRes =
                if (filter ==
                    IssueState.OPEN
                ) {
                    Res.string.repo_pages_issues_empty_open
                } else {
                    Res.string.repo_pages_issues_empty_closed
                }
            RepoPagesEmpty(message = stringResource(emptyRes), modifier = Modifier.fillMaxSize())
        }

        else -> {
            val listState = rememberLazyListState()
            ObserveLazyLoadMore(
                listState = listState,
                enabled = !endReached && !isLoadingMore && !isLoading && errorMessage == null,
                onLoadMore = onLoadMore,
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                itemsIndexed(issues, key = { _, item -> item.issueId }) { index, issue ->
                    KomiStageRail(maxWidth = ISSUES_SLOT_MAX_WIDTH) {
                        IssueTileRow(
                            issue = issue,
                            index = index,
                            count = issues.size,
                            onClick = { onOpen(issue.issueId) },
                        )
                    }
                }
                if (isLoadingMore) {
                    item(key = "loading_more_issues") {
                        Spacer(Modifier.height(10.dp))
                        Box(modifier = Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            KomiCircularProgress(modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Suppress("LongParameterList")
@Composable
private fun CollabPullsPane(
    pulls: List<RepoPullRequest>,
    filter: IssueState,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    endReached: Boolean,
    errorMessage: String?,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (Int) -> Unit,
) {
    when {
        isLoading && pulls.isEmpty() -> {
            RepoPagesLoading(modifier = Modifier.fillMaxSize())
        }

        errorMessage != null && pulls.isEmpty() -> {
            RepoPagesError(message = errorMessage, onRetry = onRetry, modifier = Modifier.fillMaxSize())
        }

        pulls.isEmpty() -> {
            val emptyRes =
                if (filter ==
                    IssueState.OPEN
                ) {
                    Res.string.repo_pages_pulls_empty_open
                } else {
                    Res.string.repo_pages_pulls_empty_closed
                }
            RepoPagesEmpty(message = stringResource(emptyRes), modifier = Modifier.fillMaxSize())
        }

        else -> {
            val listState = rememberLazyListState()
            ObserveLazyLoadMore(
                listState = listState,
                enabled = !endReached && !isLoadingMore && !isLoading && errorMessage == null,
                onLoadMore = onLoadMore,
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                itemsIndexed(pulls, key = { _, item -> item.number }) { index, pull ->
                    KomiStageRail(maxWidth = ISSUES_SLOT_MAX_WIDTH) {
                        PullTileRow(
                            pull = pull,
                            index = index,
                            count = pulls.size,
                            onClick = { onOpen(pull.number) },
                        )
                    }
                }
                if (isLoadingMore) {
                    item(key = "loading_more_pulls") {
                        Spacer(Modifier.height(10.dp))
                        Box(modifier = Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            KomiCircularProgress(modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CollabSecurityPane(
    overview: SecurityOverview?,
    isLoading: Boolean,
    errorMessage: String?,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onRetry: () -> Unit,
) {
    val colors = LocalPersonality.current.colors
    when {
        isLoading && overview == null -> {
            RepoPagesLoading(modifier = Modifier.fillMaxSize())
        }

        errorMessage != null && overview == null -> {
            RepoPagesError(message = errorMessage, onRetry = onRetry, modifier = Modifier.fillMaxSize())
        }

        overview != null -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                item(key = "advisories_header") {
                    KomiStageRail(maxWidth = ISSUES_SLOT_MAX_WIDTH) {
                        KomiText(
                            text = stringResource(Res.string.repo_pages_security_advisories_header),
                            role = KomiTextRole.SectionTitle,
                            color = colors.primary,
                            modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
                        )
                    }
                }
                if (overview.advisories.isEmpty()) {
                    item(key = "advisories_empty") {
                        KomiStageRail(maxWidth = ISSUES_SLOT_MAX_WIDTH) {
                            KomiText(
                                text = stringResource(Res.string.repo_pages_security_no_advisories),
                                role = KomiTextRole.Body,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                    }
                } else {
                    itemsIndexed(overview.advisories, key = { _, item -> item.ghsaId }) { index, advisory ->
                        KomiStageRail(maxWidth = ISSUES_SLOT_MAX_WIDTH) {
                            SecurityAdvisoryTileCard(advisory = advisory, index = index, count = overview.advisories.size)
                        }
                    }
                }
                item(key = "policy_header") {
                    KomiStageRail(maxWidth = ISSUES_SLOT_MAX_WIDTH) {
                        KomiText(
                            text = stringResource(Res.string.repo_pages_security_policy_header),
                            role = KomiTextRole.SectionTitle,
                            color = colors.primary,
                            modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
                        )
                    }
                }
                item(key = "policy_body") {
                    KomiStageRail(maxWidth = ISSUES_SLOT_MAX_WIDTH) {
                        val policy = overview.securityPolicyMarkdown
                        if (policy.isNullOrBlank()) {
                            KomiText(
                                text = stringResource(Res.string.repo_pages_security_no_policy),
                                role = KomiTextRole.Body,
                                color = colors.onSurfaceVariant,
                            )
                        } else {
                            SegmentedCollabTile(index = 0, count = 1) {
                                RepoMarkdown(content = policy, modifier = Modifier.fillMaxWidth().padding(14.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
