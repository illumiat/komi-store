package zed.rainxch.repopages.presentation.code

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.components.buttons.KomiButton
import zed.rainxch.core.presentation.components.buttons.KomiButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.surfaces.KomiSurface
import zed.rainxch.core.presentation.components.surfaces.KomiSurfaceElevation
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalPersonality

private val ISSUES_SLOT_MAX_WIDTH = 880.dp

@Composable
fun RepoIssuesAndPullsPane(
    owner: String,
    repo: String,
    sourceHost: String?,
    onOpenIssues: (owner: String, repo: String, sourceHost: String?) -> Unit,
    onOpenPulls: (owner: String, repo: String, sourceHost: String?) -> Unit,
    onOpenSecurity: (owner: String, repo: String, sourceHost: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    KomiStageRail(maxWidth = ISSUES_SLOT_MAX_WIDTH, modifier = modifier) {
        KomiSurface(modifier = Modifier.fillMaxWidth(), elevation = KomiSurfaceElevation.Card) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                KomiText(
                    text = if (sourceHost == null) "GitHub 讨论与协作" else "Forgejo ($sourceHost) 讨论与协作",
                    role = KomiTextRole.CardTitle,
                    color = colors.onSurface,
                )
                KomiText(
                    text = "支持 8 种 Emoji 回应、失败 CI 步骤直查、脱敏环境摘要与双轨带图回复。",
                    role = KomiTextRole.Body,
                    color = colors.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KomiButton(
                        onClick = { onOpenIssues(owner, repo, sourceHost) },
                        label = "Issues 议题",
                        variant = KomiButtonVariant.Primary,
                        size = KomiButtonSize.Sm,
                    )
                    KomiButton(
                        onClick = { onOpenPulls(owner, repo, sourceHost) },
                        label = "Pull Requests",
                        variant = KomiButtonVariant.Tonal,
                        size = KomiButtonSize.Sm,
                    )
                    KomiButton(
                        onClick = { onOpenSecurity(owner, repo, sourceHost) },
                        label = "安全公告",
                        variant = KomiButtonVariant.Outline,
                        size = KomiButtonSize.Sm,
                    )
                }
            }
        }
    }
}
