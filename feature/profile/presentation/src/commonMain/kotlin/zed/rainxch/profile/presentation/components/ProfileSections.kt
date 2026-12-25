package zed.rainxch.profile.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Star
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.presentation.ProfileAvatarSpec
import zed.rainxch.core.presentation.components.GitHubStoreImage
import zed.rainxch.core.presentation.components.buttons.KomiButton
import zed.rainxch.core.presentation.components.buttons.KomiButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.icon.KomiIcon
import zed.rainxch.core.presentation.components.lists.KomiList
import zed.rainxch.core.presentation.components.lists.KomiListItem
import zed.rainxch.core.presentation.components.lists.KomiListTrailing
import zed.rainxch.core.presentation.components.surfaces.KomiSurface
import zed.rainxch.core.presentation.components.surfaces.KomiSurfaceElevation
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.icons.filled.VpnKey
import zed.rainxch.core.presentation.icons.outlined.Schedule
import zed.rainxch.core.presentation.icons.outlined.Tune
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.utils.formatCount
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.announcements_profile_description
import zed.rainxch.githubstore.core.presentation.res.announcements_title
import zed.rainxch.githubstore.core.presentation.res.favourites
import zed.rainxch.githubstore.core.presentation.res.followers
import zed.rainxch.githubstore.core.presentation.res.following
import zed.rainxch.githubstore.core.presentation.res.profile_about_feedback_subtitle
import zed.rainxch.githubstore.core.presentation.res.profile_about_feedback_title
import zed.rainxch.githubstore.core.presentation.res.profile_favourites_description
import zed.rainxch.githubstore.core.presentation.res.profile_host_tokens
import zed.rainxch.githubstore.core.presentation.res.profile_inbox_subtitle
import zed.rainxch.githubstore.core.presentation.res.profile_inbox_title
import zed.rainxch.githubstore.core.presentation.res.profile_inbox_unread_count
import zed.rainxch.githubstore.core.presentation.res.profile_login
import zed.rainxch.githubstore.core.presentation.res.profile_recently_viewed_description
import zed.rainxch.githubstore.core.presentation.res.profile_repos
import zed.rainxch.githubstore.core.presentation.res.profile_section_library
import zed.rainxch.githubstore.core.presentation.res.profile_section_updates
import zed.rainxch.githubstore.core.presentation.res.profile_sign_in_description
import zed.rainxch.githubstore.core.presentation.res.profile_sign_in_title
import zed.rainxch.githubstore.core.presentation.res.profile_stars_description
import zed.rainxch.githubstore.core.presentation.res.profile_tweaks_description
import zed.rainxch.githubstore.core.presentation.res.recently_viewed
import zed.rainxch.githubstore.core.presentation.res.section_app_block
import zed.rainxch.githubstore.core.presentation.res.stars
import zed.rainxch.githubstore.core.presentation.res.tweaks_title
import zed.rainxch.profile.presentation.ProfileAction
import zed.rainxch.profile.presentation.ProfileSocialTab
import zed.rainxch.profile.presentation.ProfileState
import zed.rainxch.profile.presentation.ProfileWorkspaceSection

fun LazyListScope.profileSections(
    state: ProfileState,
    hasUnreadAnnouncements: Boolean,
    onAction: (ProfileAction) -> Unit,
    unreadInboxCount: Int = 0,
    isTwoPane: Boolean = false,
) {
    item(key = "identity") {
        HeroIdentityCard(state = state, onAction = onAction)
    }

    item(key = "library_header") {
        Spacer(Modifier.height(10.dp))
        KomiText(
            text = stringResource(Res.string.profile_section_library),
            role = KomiTextRole.SectionTitle,
        )
        Spacer(Modifier.height(8.dp))
    }
    item(key = "library_list") {
        KomiList(
            items = buildLibraryItems(state, unreadInboxCount, isTwoPane, onAction),
        )
    }

    profileSecondarySections(
        state = state,
        hasUnreadAnnouncements = hasUnreadAnnouncements,
        isTwoPane = isTwoPane,
        onAction = onAction,
    )
}

private fun LazyListScope.profileSecondarySections(
    state: ProfileState,
    hasUnreadAnnouncements: Boolean,
    isTwoPane: Boolean,
    onAction: (ProfileAction) -> Unit,
) {

    item(key = "updates_header") {
        Spacer(Modifier.height(10.dp))
        KomiText(
            text = stringResource(Res.string.profile_section_updates),
            role = KomiTextRole.SectionTitle,
        )
        Spacer(Modifier.height(8.dp))
    }
    item(key = "updates_list") {
        KomiList(
            items =
                persistentListOf(
                    KomiListItem(
                        title = stringResource(Res.string.announcements_title),
                        subtitle = stringResource(Res.string.announcements_profile_description),
                        icon = Icons.Outlined.Notifications,
                        selected = isTwoPane && state.activeWorkspace == ProfileWorkspaceSection.ANNOUNCEMENTS,
                        trailing = if (hasUnreadAnnouncements) KomiListTrailing.UnreadDot else KomiListTrailing.Chevron,
                        onClick = { onAction(ProfileAction.OnAnnouncementsClick) },
                    ),
                ),
        )
    }

    item(key = "app_header") {
        Spacer(Modifier.height(10.dp))
        KomiText(
            text = stringResource(Res.string.section_app_block),
            role = KomiTextRole.SectionTitle,
        )
        Spacer(Modifier.height(8.dp))
    }
    item(key = "app_list") {
        KomiList(
            items =
                persistentListOf(
                    KomiListItem(
                        title = stringResource(Res.string.tweaks_title),
                        subtitle = stringResource(Res.string.profile_tweaks_description),
                        icon = Icons.Outlined.Tune,
                        onClick = { onAction(ProfileAction.OnTweaksClick) },
                    ),
                    KomiListItem(
                        title = stringResource(Res.string.profile_about_feedback_title),
                        subtitle = stringResource(Res.string.profile_about_feedback_subtitle),
                        icon = Icons.Outlined.Info,
                        onClick = { onAction(ProfileAction.OnAboutSheetOpen) },
                    ),
                ),
        )
    }
}

@Composable
private fun buildLibraryItems(
    state: ProfileState,
    unreadInboxCount: Int,
    isTwoPane: Boolean,
    onAction: (ProfileAction) -> Unit,
) = buildList {
    add(
        KomiListItem(
            title = stringResource(Res.string.profile_inbox_title),
            subtitle =
                if (unreadInboxCount > 0) {
                    stringResource(Res.string.profile_inbox_unread_count, unreadInboxCount)
                } else {
                    stringResource(Res.string.profile_inbox_subtitle)
                },
            icon = Icons.Outlined.Email,
            selected = isTwoPane && state.activeWorkspace == ProfileWorkspaceSection.INBOX,
            trailing = if (unreadInboxCount > 0) KomiListTrailing.UnreadDot else KomiListTrailing.Chevron,
            onClick = { onAction(ProfileAction.OnInboxClick) },
        ),
    )
    if (state.isUserLoggedIn) {
        add(
            KomiListItem(
                title = stringResource(Res.string.stars),
                subtitle = stringResource(Res.string.profile_stars_description),
                icon = Icons.Outlined.Star,
                selected = isTwoPane && state.activeWorkspace == ProfileWorkspaceSection.STARS,
                onClick = { onAction(ProfileAction.OnStarredReposClick) },
            ),
        )
    }
    add(
        KomiListItem(
            title = stringResource(Res.string.favourites),
            subtitle = stringResource(Res.string.profile_favourites_description),
            icon = Icons.Outlined.Favorite,
            selected = isTwoPane && state.activeWorkspace == ProfileWorkspaceSection.FAVOURITES,
            onClick = { onAction(ProfileAction.OnFavouriteReposClick) },
        ),
    )
    add(
        KomiListItem(
            title = stringResource(Res.string.recently_viewed),
            subtitle = stringResource(Res.string.profile_recently_viewed_description),
            icon = Icons.Outlined.Schedule,
            selected = isTwoPane && state.activeWorkspace == ProfileWorkspaceSection.RECENTLY_VIEWED,
            onClick = { onAction(ProfileAction.OnRecentlyViewedClick) },
        ),
    )
}.toImmutableList()

private val PROFILE_COMPACT_AVATAR_SIZE = 48.dp

@Composable
private fun HeroIdentityCard(
    state: ProfileState,
    onAction: (ProfileAction) -> Unit,
) {
    KomiSurface(
        modifier = Modifier.fillMaxWidth(),
        elevation = KomiSurfaceElevation.Card,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.isUserLoggedIn) {
                SignedInContent(state = state, onAction = onAction)
            } else {
                SignedOutContent(onAction = onAction)
            }
            KomiButton(
                onClick = { onAction(ProfileAction.OnAccountSheetOpen) },
                label = stringResource(Res.string.profile_host_tokens),
                leadingIcon = Icons.Filled.VpnKey,
                variant = KomiButtonVariant.Outline,
                size = KomiButtonSize.Sm,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SignedOutContent(onAction: (ProfileAction) -> Unit) {
    val colors = LocalPersonality.current.colors
    val shape = LocalPersonality.current.shape
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(shape.cornerSmall))
                    .background(colors.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            KomiIcon(
                imageVector = Icons.Filled.AccountCircle,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = colors.onSurfaceVariant,
            )
        }
        KomiText(
            text = stringResource(Res.string.profile_sign_in_title),
            role = KomiTextRole.SectionTitle,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
        )
        KomiText(
            text = stringResource(Res.string.profile_sign_in_description),
            role = KomiTextRole.Body,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        KomiButton(
            onClick = { onAction(ProfileAction.OnLoginClick) },
            label = stringResource(Res.string.profile_login),
            variant = KomiButtonVariant.Primary,
            size = KomiButtonSize.Lg,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SignedInContent(
    state: ProfileState,
    onAction: (ProfileAction) -> Unit,
) {
    val colors = LocalPersonality.current.colors
    val shape = LocalPersonality.current.shape
    val profile = state.userProfile
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(PROFILE_COMPACT_AVATAR_SIZE)
                    .clip(RoundedCornerShape(shape.cornerSmall))
                    .background(colors.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (profile == null) {
                KomiIcon(
                    imageVector = Icons.Filled.AccountCircle,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = colors.onSurfaceVariant,
                )
            } else {
                GitHubStoreImage(
                    imageModel = { profile.imageUrl },
                    modifier = Modifier.fillMaxSize(),
                    showLoadingIndicator = false,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (profile == null) {
                PlaceholderLine(widthFraction = 0.55f, height = 16.dp)
                Spacer(Modifier.height(2.dp))
                PlaceholderLine(widthFraction = 0.35f, height = 12.dp)
            } else {
                val displayName = profile.name.takeIf { it.isNotBlank() } ?: profile.username
                KomiText(
                    text = displayName,
                    role = KomiTextRole.CardTitle,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                KomiText(
                    text = "@${profile.username}",
                    role = KomiTextRole.Caption,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                profile.bio?.takeIf { it.isNotBlank() }?.let { bio ->
                    KomiText(
                        text = bio,
                        role = KomiTextRole.Body,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    MetricsStrip(
        repos = profile?.repositoryCount,
        followers = profile?.followers,
        following = profile?.following,
        onMetricClick = { tab -> onAction(ProfileAction.OnSocialTabClick(tab)) },
    )
}

@Composable
private fun PlaceholderLine(
    widthFraction: Float,
    height: Dp,
) {
    val colors = LocalPersonality.current.colors
    Box(
        modifier =
            Modifier
                .fillMaxWidth(widthFraction)
                .height(height)
                .clip(RoundedCornerShape(LocalPersonality.current.shape.cornerSmall))
                .background(colors.surfaceContainerHigh),
    )
}

@Composable
private fun MetricsStrip(
    repos: Int?,
    followers: Int?,
    following: Int?,
    onMetricClick: (ProfileSocialTab) -> Unit,
) {
    val corner = RoundedCornerShape(LocalPersonality.current.shape.cornerSmall)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        Metric(
            value = repos?.let { formatCount(it) } ?: METRIC_PLACEHOLDER,
            label = stringResource(Res.string.profile_repos),
            modifier =
                Modifier
                    .weight(1f)
                    .clip(corner)
                    .clickable { onMetricClick(ProfileSocialTab.REPOSITORIES) }
                    .padding(vertical = 6.dp),
        )
        MetricDivider()
        Metric(
            value = followers?.let { formatCount(it) } ?: METRIC_PLACEHOLDER,
            label = stringResource(Res.string.followers),
            modifier =
                Modifier
                    .weight(1f)
                    .clip(corner)
                    .clickable { onMetricClick(ProfileSocialTab.FOLLOWERS) }
                    .padding(vertical = 6.dp),
        )
        MetricDivider()
        Metric(
            value = following?.let { formatCount(it) } ?: METRIC_PLACEHOLDER,
            label = stringResource(Res.string.following),
            modifier =
                Modifier
                    .weight(1f)
                    .clip(corner)
                    .clickable { onMetricClick(ProfileSocialTab.FOLLOWING) }
                    .padding(vertical = 6.dp),
        )
    }
}

private const val METRIC_PLACEHOLDER = "-"

@Composable
private fun Metric(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        KomiText(
            text = value,
            role = KomiTextRole.CardTitle,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        KomiText(
            text = label,
            role = KomiTextRole.Overline,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MetricDivider() {
    val colors = LocalPersonality.current.colors
    Box(
        modifier =
            Modifier
                .width(1.dp)
                .height(28.dp)
                .background(colors.divider),
    )
}
