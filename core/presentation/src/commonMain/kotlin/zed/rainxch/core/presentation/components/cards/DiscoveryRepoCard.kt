package zed.rainxch.core.presentation.components.cards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.domain.model.repository.DiscoveryPlatform
import zed.rainxch.core.presentation.components.overlays.KomiAdaptiveOverlay
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.icons.filled.OpenInBrowser
import zed.rainxch.core.presentation.icons.filled.VisibilityOff
import zed.rainxch.core.presentation.icons.outlined.Visibility
import zed.rainxch.core.presentation.icons.rounded.StarBorder
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.model.DiscoveryRepositoryUi
import zed.rainxch.core.presentation.utils.daysSinceIso
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.add_to_favourites
import zed.rainxch.githubstore.core.presentation.res.hide_repository
import zed.rainxch.githubstore.core.presentation.res.mark_as_unviewed
import zed.rainxch.githubstore.core.presentation.res.mark_as_viewed
import zed.rainxch.githubstore.core.presentation.res.open_on_github
import zed.rainxch.githubstore.core.presentation.res.remove_from_favourites
import zed.rainxch.githubstore.core.presentation.res.repository_not_starred
import zed.rainxch.githubstore.core.presentation.res.repository_starred
import zed.rainxch.githubstore.core.presentation.res.share_repository

@Composable
fun DiscoveryRepoCard(
    discoveryRepositoryUi: DiscoveryRepositoryUi,
    onClick: () -> Unit,
    onShareClick: () -> Unit,
    modifier: Modifier = Modifier,
    onHideClick: (() -> Unit)? = null,
    onToggleSeen: (() -> Unit)? = null,
    onToggleFavourite: (() -> Unit)? = null,
    onToggleStar: (() -> Unit)? = null,
    descriptionOverride: String? = null,
    onLongPress: (() -> Unit)? = null,
    compact: Boolean = false,
    feed: KomiRepoCardFeed = KomiRepoCardFeed.Plain,
    rank: Int = 1,
    index: Int = 0,
) {
    val repo = discoveryRepositoryUi.repository
    var showActions by remember { mutableStateOf(false) }
    val platforms =
        remember(repo.availablePlatforms) {
            repo.availablePlatforms.filter { it != DiscoveryPlatform.All }.toImmutableList()
        }
    val hasSheet = onHideClick != null || onToggleFavourite != null || onToggleStar != null || onToggleSeen != null
    val longPress = onLongPress ?: if (hasSheet) ({ showActions = true }) else null

    KomiRepoCard(
        name = repo.name,
        owner = repo.owner.login,
        imageUrl = repo.owner.avatarUrl,
        language = repo.language.orEmpty(),
        description = descriptionOverride ?: repo.description.orEmpty(),
        platforms = platforms,
        stars = repo.stargazersCount,
        downloads = repo.downloadCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        releasedAgoDays = daysSinceIso(repo.latestReleaseDate) ?: Int.MAX_VALUE,
        releasedAt = repo.latestReleaseDate,
        onOpen = onClick,
        modifier = modifier,
        onLongPress = longPress,
        feed = feed,
        rank = rank,
        dailyStars = repo.dailyStars ?: 0,
        version = repo.latestReleaseTag,
        compact = compact,
        index = index,
        ratingAverage = repo.ratingAverage,
        ratingCount = repo.ratingCount,
    )

    if (showActions) {
        DiscoveryRepoActionsOverlay(
            discoveryRepositoryUi = discoveryRepositoryUi,
            onDismiss = { showActions = false },
            onShareClick = onShareClick,
            onToggleFavourite = onToggleFavourite,
            onToggleStar = onToggleStar,
            onToggleSeen = onToggleSeen,
            onHideClick = onHideClick,
        )
    }
}

@Composable
private fun DiscoveryRepoActionsOverlay(
    discoveryRepositoryUi: DiscoveryRepositoryUi,
    onDismiss: () -> Unit,
    onShareClick: () -> Unit,
    onToggleFavourite: (() -> Unit)?,
    onToggleStar: (() -> Unit)?,
    onToggleSeen: (() -> Unit)?,
    onHideClick: (() -> Unit)?,
) {
    val repo = discoveryRepositoryUi.repository
    val colors = LocalPersonality.current.colors
    val uriHandler = LocalUriHandler.current

    // L1: bookmark/star/share | L2: mark seen / open browser | L3: hide in discovery.
    KomiAdaptiveOverlay(onDismissRequest = onDismiss) {
        KomiText(
            text = repo.fullName,
            role = KomiTextRole.CardTitle,
            color = colors.onSurface,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        onToggleFavourite?.let { toggle ->
            RepoActionRow(
                label =
                    stringResource(
                        if (discoveryRepositoryUi.isFavourite) Res.string.remove_from_favourites else Res.string.add_to_favourites,
                    ),
                icon = if (discoveryRepositoryUi.isFavourite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                onClick = {
                    onDismiss()
                    toggle()
                },
            )
        }
        onToggleStar?.let { toggle ->
            RepoActionRow(
                label =
                    stringResource(
                        if (discoveryRepositoryUi.isStarred) Res.string.repository_starred else Res.string.repository_not_starred,
                    ),
                icon = if (discoveryRepositoryUi.isStarred) Icons.Default.Star else Icons.Rounded.StarBorder,
                onClick = {
                    onDismiss()
                    toggle()
                },
            )
        }
        RepoActionRow(
            label = stringResource(Res.string.share_repository),
            icon = Icons.Default.Share,
            onClick = {
                onDismiss()
                onShareClick()
            },
        )
        HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 4.dp))
        onToggleSeen?.let { toggle ->
            RepoActionRow(
                label =
                    if (discoveryRepositoryUi.isSeen) {
                        stringResource(Res.string.mark_as_unviewed)
                    } else {
                        stringResource(Res.string.mark_as_viewed)
                    },
                icon = Icons.Outlined.Visibility,
                onClick = {
                    onDismiss()
                    toggle()
                },
            )
        }
        RepoActionRow(
            label = stringResource(Res.string.open_on_github),
            icon = Icons.Default.OpenInBrowser,
            onClick = {
                onDismiss()
                uriHandler.openUri(repo.htmlUrl)
            },
        )
        onHideClick?.let { hide ->
            HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 4.dp))
            RepoActionRow(
                label = stringResource(Res.string.hide_repository),
                icon = Icons.Default.VisibilityOff,
                tint = colors.error,
                onClick = {
                    onDismiss()
                    hide()
                },
            )
        }
    }
}

@Composable
private fun RepoActionRow(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    tint: Color = Color.Unspecified,
) {
    val colors = LocalPersonality.current.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (tint == Color.Unspecified) colors.onSurface else tint,
            modifier = Modifier.size(22.dp),
        )
        KomiText(text = label, role = KomiTextRole.Body, color = tint)
    }
}
