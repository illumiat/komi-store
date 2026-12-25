package zed.rainxch.profile.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.presentation.components.GitHubStoreImage
import zed.rainxch.core.presentation.components.lists.KomiList
import zed.rainxch.core.presentation.components.lists.KomiListItem
import zed.rainxch.core.presentation.components.lists.KomiListTrailing
import zed.rainxch.core.presentation.components.overlays.KomiSheet
import zed.rainxch.core.presentation.components.overlays.KomiSheetPlacement
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.icons.automirrored.filled.Logout
import zed.rainxch.core.presentation.icons.filled.BugReport
import zed.rainxch.core.presentation.icons.filled.VpnKey
import zed.rainxch.core.presentation.icons.outlined.Campaign
import zed.rainxch.core.presentation.icons.outlined.Description
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.followers
import zed.rainxch.githubstore.core.presentation.res.following
import zed.rainxch.githubstore.core.presentation.res.logout
import zed.rainxch.githubstore.core.presentation.res.profile_entry_about_subtitle
import zed.rainxch.githubstore.core.presentation.res.profile_entry_about_title
import zed.rainxch.githubstore.core.presentation.res.profile_login
import zed.rainxch.githubstore.core.presentation.res.profile_repos
import zed.rainxch.githubstore.core.presentation.res.tweaks_entry_access_tokens
import zed.rainxch.githubstore.core.presentation.res.tweaks_entry_feedback
import zed.rainxch.githubstore.core.presentation.res.whats_new_title
import zed.rainxch.profile.presentation.ProfileAction
import zed.rainxch.profile.presentation.ProfileSocialTab
import zed.rainxch.profile.presentation.ProfileState

@Composable
internal fun AccountCredentialsSheet(
    state: ProfileState,
    onAction: (ProfileAction) -> Unit,
) {
    KomiSheet(
        onDismiss = { onAction(ProfileAction.OnAccountSheetDismiss) },
        title = "账号与源站凭证",
        placement = KomiSheetPlacement.Center,
    ) {
        val items =
            buildList {
                if (!state.isUserLoggedIn) {
                    add(
                        KomiListItem(
                            title = stringResource(Res.string.profile_login),
                            subtitle = "登录 GitHub 以同步星标、订阅与收件箱",
                            icon = Icons.Outlined.Person,
                            onClick = {
                                onAction(ProfileAction.OnAccountSheetDismiss)
                                onAction(ProfileAction.OnLoginClick)
                            },
                        ),
                    )
                }
                add(
                    KomiListItem(
                        title = stringResource(Res.string.tweaks_entry_access_tokens),
                        subtitle = "管理 GitHub 与自定义 Forgejo 实例令牌",
                        icon = Icons.Filled.VpnKey,
                        onClick = {
                            onAction(ProfileAction.OnAccountSheetDismiss)
                            onAction(ProfileAction.OnHostTokensClick)
                        },
                    ),
                )
                if (state.isUserLoggedIn) {
                    add(
                        KomiListItem(
                            title = stringResource(Res.string.logout),
                            icon = Icons.AutoMirrored.Filled.Logout,
                            trailing = KomiListTrailing.None,
                            destructive = true,
                            onClick = { onAction(ProfileAction.OnLogoutClick) },
                        ),
                    )
                }
            }
        KomiList(items = items.toImmutableList())
    }
}

@Composable
internal fun AboutAndFeedbackSheet(onAction: (ProfileAction) -> Unit) {
    KomiSheet(
        onDismiss = { onAction(ProfileAction.OnAboutSheetDismiss) },
        title = "关于与反馈",
        placement = KomiSheetPlacement.Center,
    ) {
        KomiList(
            items =
                persistentListOf(
                    KomiListItem(
                        title = stringResource(Res.string.whats_new_title),
                        subtitle = "查看各版本更新亮点",
                        icon = Icons.Outlined.Campaign,
                        onClick = {
                            onAction(ProfileAction.OnAboutSheetDismiss)
                            onAction(ProfileAction.OnWhatsNewClick)
                        },
                    ),
                    KomiListItem(
                        title = stringResource(Res.string.profile_entry_about_title),
                        subtitle = stringResource(Res.string.profile_entry_about_subtitle),
                        icon = Icons.Outlined.Info,
                        onClick = {
                            onAction(ProfileAction.OnAboutSheetDismiss)
                            onAction(ProfileAction.OnAboutClick)
                        },
                    ),
                    KomiListItem(
                        title = "开源许可证",
                        subtitle = "查看第三方开源组件协议",
                        icon = Icons.Outlined.Description,
                        onClick = {
                            onAction(ProfileAction.OnAboutSheetDismiss)
                            onAction(ProfileAction.OnLicensesClick)
                        },
                    ),
                    KomiListItem(
                        title = stringResource(Res.string.tweaks_entry_feedback),
                        subtitle = "提交问题或建议",
                        icon = Icons.Filled.BugReport,
                        onClick = {
                            onAction(ProfileAction.OnAboutSheetDismiss)
                            onAction(ProfileAction.OnFeedbackClick)
                        },
                    ),
                ),
        )
    }
}

@Composable
internal fun SocialListSheet(
    state: ProfileState,
    tab: ProfileSocialTab,
    onDismiss: () -> Unit,
    onRepoClick: (owner: String, repo: String, sourceHost: String?) -> Unit,
    onUserClick: (username: String) -> Unit,
) {
    val colors = LocalPersonality.current.colors
    val title =
        when (tab) {
            ProfileSocialTab.REPOSITORIES -> stringResource(Res.string.profile_repos)
            ProfileSocialTab.FOLLOWERS -> stringResource(Res.string.followers)
            ProfileSocialTab.FOLLOWING -> stringResource(Res.string.following)
        }
    KomiSheet(
        onDismiss = onDismiss,
        title = title,
        placement = KomiSheetPlacement.Center,
    ) {
        when {
            state.isSocialLoading -> {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            state.socialError != null -> {
                KomiText(
                    text = state.socialError,
                    role = KomiTextRole.Body,
                    color = colors.error,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }

            tab == ProfileSocialTab.REPOSITORIES -> {
                if (state.socialRepos.isEmpty()) {
                    KomiText(
                        text = "暂无仓库",
                        role = KomiTextRole.Body,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(state.socialRepos, key = { "${it.sourceHost.orEmpty()}/${it.fullName}" }) { repo ->
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(LocalPersonality.current.shape.cornerSmall))
                                        .clickable {
                                            onDismiss()
                                            onRepoClick(repo.owner.login, repo.name, repo.sourceHost)
                                        }.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                KomiText(
                                    text = repo.fullName,
                                    role = KomiTextRole.Label,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                repo.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    KomiText(
                                        text = desc,
                                        role = KomiTextRole.Caption,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                if (state.socialUsers.isEmpty()) {
                    KomiText(
                        text = "暂无记录",
                        role = KomiTextRole.Body,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(state.socialUsers, key = { it.login }) { user ->
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(LocalPersonality.current.shape.cornerSmall))
                                        .clickable {
                                            onDismiss()
                                            onUserClick(user.login)
                                        }.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                GitHubStoreImage(
                                    imageModel = { user.avatarUrl },
                                    modifier =
                                        Modifier
                                            .size(32.dp)
                                            .clip(RoundedCornerShape(LocalPersonality.current.shape.cornerSmall)),
                                    showLoadingIndicator = false,
                                )
                                KomiText(
                                    text = "@${user.login}",
                                    role = KomiTextRole.Label,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
