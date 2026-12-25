package zed.rainxch.repopages.presentation.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.layout.withoutBottom
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.repo_pages_security_advisories_header
import zed.rainxch.githubstore.core.presentation.res.repo_pages_security_no_advisories
import zed.rainxch.githubstore.core.presentation.res.repo_pages_security_no_policy
import zed.rainxch.githubstore.core.presentation.res.repo_pages_security_policy_header
import zed.rainxch.githubstore.core.presentation.res.repo_pages_security_title
import zed.rainxch.repopages.domain.model.SecurityOverview
import zed.rainxch.repopages.presentation.components.RepoMarkdown
import zed.rainxch.repopages.presentation.components.RepoPagesError
import zed.rainxch.repopages.presentation.components.RepoPagesLoading
import zed.rainxch.repopages.presentation.components.RepoPagesTopBar
import zed.rainxch.repopages.presentation.components.SecurityAdvisoryTileCard
import zed.rainxch.repopages.presentation.components.SegmentedCollabTile

private val SECURITY_STAGE_MAX_WIDTH = 880.dp

@Composable
fun SecurityRoot(
    onNavigateBack: () -> Unit,
    viewModel: SecurityViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    SecurityScreen(
        state = state,
        onAction = { action ->
            when (action) {
                SecurityAction.OnBackClick -> onNavigateBack()
                else -> viewModel.onAction(action)
            }
        },
    )
}

@Composable
private fun SecurityScreen(
    state: SecurityUiState,
    onAction: (SecurityAction) -> Unit,
) {
    KomiScaffold(
        topBar = {
            RepoPagesTopBar(
                title = stringResource(Res.string.repo_pages_security_title),
                onBack = { onAction(SecurityAction.OnBackClick) },
            )
        },
    ) { innerPadding ->
        val bottomInset = innerPadding.calculateBottomPadding()
        val contentModifier =
            Modifier
                .fillMaxSize()
                .padding(innerPadding.withoutBottom())
        when {
            state.isLoading -> {
                RepoPagesLoading(modifier = contentModifier)
            }

            state.errorMessage != null -> {
                RepoPagesError(
                    message = state.errorMessage,
                    onRetry = { onAction(SecurityAction.OnRetry) },
                    modifier = contentModifier,
                )
            }

            state.overview != null -> {
                SecurityContent(
                    overview = state.overview,
                    bottomInset = bottomInset,
                    modifier = contentModifier,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SecurityContent(
    overview: SecurityOverview,
    bottomInset: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    LazyColumn(
        modifier = modifier,
        contentPadding =
            PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = 16.dp + bottomInset,
            ),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        item(key = "advisories_header") {
            KomiStageRail(maxWidth = SECURITY_STAGE_MAX_WIDTH) {
                SectionHeader(stringResource(Res.string.repo_pages_security_advisories_header))
            }
        }

        if (overview.advisories.isEmpty()) {
            item(key = "advisories_empty") {
                KomiStageRail(maxWidth = SECURITY_STAGE_MAX_WIDTH) {
                    KomiText(
                        text = stringResource(Res.string.repo_pages_security_no_advisories),
                        role = KomiTextRole.Body,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        } else {
            itemsIndexed(overview.advisories, key = { _, advisory -> advisory.ghsaId }) { index, advisory ->
                KomiStageRail(maxWidth = SECURITY_STAGE_MAX_WIDTH) {
                    SecurityAdvisoryTileCard(advisory = advisory, index = index, count = overview.advisories.size)
                }
            }
        }

        item(key = "policy_header") {
            KomiStageRail(maxWidth = SECURITY_STAGE_MAX_WIDTH) {
                SectionHeader(stringResource(Res.string.repo_pages_security_policy_header))
            }
        }
        item(key = "policy_body") {
            KomiStageRail(maxWidth = SECURITY_STAGE_MAX_WIDTH) {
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

@Composable
private fun SectionHeader(text: String) {
    val colors = LocalPersonality.current.colors
    KomiText(
        text = text,
        role = KomiTextRole.SectionTitle,
        color = colors.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 6.dp),
    )
}
