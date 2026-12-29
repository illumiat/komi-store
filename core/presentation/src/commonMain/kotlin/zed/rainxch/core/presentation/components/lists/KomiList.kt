package zed.rainxch.core.presentation.components.lists

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import zed.rainxch.core.presentation.components.icon.KomiIcon
import zed.rainxch.core.presentation.components.inputs.KomiSwitch
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.icons.automirrored.filled.Logout
import zed.rainxch.core.presentation.icons.outlined.Campaign
import zed.rainxch.core.presentation.icons.outlined.Schedule
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.personality.Personality
import zed.rainxch.core.presentation.personality.classic.KomiPressScaleTier
import zed.rainxch.core.presentation.personality.classic.classicPressScale
import zed.rainxch.core.presentation.personality.classicPersonality
import zed.rainxch.core.presentation.personality.manga.MangaAccent
import zed.rainxch.core.presentation.personality.manga.MangaPaper
import zed.rainxch.core.presentation.personality.manga.decoration.hardShadow
import zed.rainxch.core.presentation.personality.manga.decoration.inkFocusRing
import zed.rainxch.core.presentation.personality.mangaPersonality
import zed.rainxch.core.presentation.personality.utils.PersonalityPreview
import zed.rainxch.core.presentation.spacing.Spacing

private val SelectionBarWidth = 5.dp
private val ClassicDividerInset = 56.dp
private const val DISABLED_ALPHA = 0.45f

// Classic draws Material 3 Expressive's segmented list: one tonal tile per row, 2dp apart,
// with the outer corners rounded more than the inner ones.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KomiList(
    items: ImmutableList<KomiListItem>,
    modifier: Modifier = Modifier,
) {
    when (val personality = LocalPersonality.current) {
        is MangaPersonality -> {
            KomiListContainer(modifier = modifier) {
                items.forEachIndexed { index, item ->
                    ItemRow(item = item, showDivider = index < items.lastIndex)
                }
            }
        }

        is ClassicPersonality -> {
            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                items.forEachIndexed { index, item ->
                    val interaction = remember { MutableInteractionSource() }
                    val tileShape = ListItemDefaults.segmentedShapes(index, items.size).shape
                    ItemRow(
                        item = item,
                        showDivider = false,
                        interactionSource = interaction,
                        clipRow = false,
                        modifier =
                            Modifier
                                .then(
                                    if (item.enabled) {
                                        Modifier.classicPressScale(
                                            interactionSource = interaction,
                                            motion = personality.motion,
                                            tier = KomiPressScaleTier.Tile,
                                        )
                                    } else {
                                        Modifier
                                    },
                                ).clip(tileShape)
                                .background(personality.colors.surfaceContainer),
                    )
                }
            }
        }
    }
}

@Composable
private fun ItemRow(
    item: KomiListItem,
    showDivider: Boolean,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource? = null,
    clipRow: Boolean = true,
) {
    KomiListRowContent(
        title = item.title,
        modifier = modifier,
        subtitle = item.subtitle,
        icon = item.icon,
        onClick = rowClick(item),
        onLongClick = item.onLongClick,
        strong = false,
        destructive = item.destructive,
        selected = item.selected,
        enabled = item.enabled,
        showDivider = showDivider,
        interactionSource = interactionSource,
        clipRow = clipRow,
        trailing = { RowTrailing(item.trailing) },
    )
}

@Composable
fun KomiListContainer(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    when (val personality = LocalPersonality.current) {
        is MangaPersonality -> {
            val colors = personality.colors
            Column(
                modifier =
                    modifier
                        .fillMaxWidth()
                        .hardShadow(offset = DpOffset(4.dp, 4.dp), color = colors.shadow, shape = RectangleShape)
                        .background(color = colors.surface)
                        .border(width = personality.shape.borderPanel, color = colors.outline),
                content = content,
            )
        }

        is ClassicPersonality -> {
            val colors = personality.colors
            Column(
                modifier =
                    modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(personality.shape.corner))
                        .background(color = colors.surfaceContainer)
                        .padding(6.dp),
                content = content,
            )
        }
    }
}

@Composable
fun KomiListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    strong: Boolean = false,
    destructive: Boolean = false,
    selected: Boolean = false,
    enabled: Boolean = true,
    showDivider: Boolean = false,
    titleMaxLines: Int = 1,
    subtitleMaxLines: Int = 1,
    trailing: @Composable (() -> Unit)? = null,
) {
    KomiListRowContent(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        icon = icon,
        onClick = onClick,
        onLongClick = onLongClick,
        strong = strong,
        destructive = destructive,
        selected = selected,
        enabled = enabled,
        showDivider = showDivider,
        interactionSource = null,
        clipRow = true,
        titleMaxLines = titleMaxLines,
        subtitleMaxLines = subtitleMaxLines,
        trailing = trailing,
    )
}

@Suppress("LongParameterList")
@Composable
private fun KomiListRowContent(
    title: String,
    subtitle: String?,
    icon: ImageVector?,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    strong: Boolean,
    destructive: Boolean,
    selected: Boolean,
    enabled: Boolean,
    showDivider: Boolean,
    interactionSource: MutableInteractionSource?,
    clipRow: Boolean,
    modifier: Modifier = Modifier,
    titleMaxLines: Int = 1,
    subtitleMaxLines: Int = 1,
    trailing: @Composable (() -> Unit)? = null,
) {
    val personality = LocalPersonality.current
    val colors = personality.colors
    val isManga = personality is MangaPersonality
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val (titleColor, subtitleColor) = resolveRowTextColors(colors, isManga, selected, destructive)
    val (rowPadding, rowGap) =
        if (isManga) {
            PaddingValues(horizontal = 14.dp, vertical = 12.dp) to 14.dp
        } else {
            PaddingValues(horizontal = 12.dp, vertical = 10.dp) to 16.dp
        }
    val pressable = enabled && (onClick != null || onLongClick != null)
    val ownClassicPress = !isManga && interactionSource == null
    val pressScale =
        if (ownClassicPress && pressable) {
            Modifier.classicPressScale(
                interactionSource = interaction,
                motion = personality.motion,
                tier = KomiPressScaleTier.Tile,
            )
        } else {
            Modifier
        }
    val rowModifier =
        modifier
            .fillMaxWidth()
            .then(pressScale)
            .then(
                listRowDecorationModifier(
                    personality = personality,
                    focused = focused,
                    hovered = hovered,
                    selected = selected,
                    showDivider = showDivider,
                    hasLeading = icon != null,
                    clipRow = clipRow,
                ),
            ).then(
                listRowClickModifier(
                    isManga = isManga,
                    interaction = interaction,
                    enabled = enabled,
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
            ).padding(rowPadding)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(rowGap),
    ) {
        if (icon != null) {
            RowLeadingIcon(
                icon = icon,
                isManga = isManga,
                selected = selected,
                destructive = destructive,
                colors = colors,
                borderWidth = personality.shape.borderChip,
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            KomiText(
                text = title,
                role = if (strong) KomiTextRole.CardTitle else KomiTextRole.ItemTitle,
                color = titleColor,
                maxLines = titleMaxLines,
                overflow = TextOverflow.Ellipsis,
            )

            subtitle?.let {
                KomiText(
                    text = it,
                    role = KomiTextRole.Body,
                    color = subtitleColor,
                    maxLines = subtitleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        trailing?.invoke()
    }
}

private fun resolveRowTextColors(
    colors: zed.rainxch.core.presentation.personality.model.PersonalityColors,
    isManga: Boolean,
    selected: Boolean,
    destructive: Boolean,
): Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color> {
    val selectedClassic = selected && !isManga
    val titleColor =
        when {
            destructive -> colors.error
            selectedClassic -> colors.onPrimaryContainer
            else -> colors.onSurface
        }
    val subtitleColor = if (selectedClassic) colors.onPrimaryContainer else colors.onSurfaceVariant
    return titleColor to subtitleColor
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun listRowClickModifier(
    isManga: Boolean,
    interaction: MutableInteractionSource,
    enabled: Boolean,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
): Modifier {
    if (onClick == null && onLongClick == null) return Modifier
    val indication = if (isManga) null else LocalIndication.current
    return Modifier.combinedClickable(
        interactionSource = interaction,
        indication = indication,
        enabled = enabled,
        onLongClick = onLongClick,
        onClick = onClick ?: {},
    )
}

@Suppress("LongParameterList")
private fun listRowDecorationModifier(
    personality: Personality,
    focused: Boolean,
    hovered: Boolean,
    selected: Boolean,
    showDivider: Boolean,
    hasLeading: Boolean,
    clipRow: Boolean,
): Modifier {
    val colors = personality.colors
    val base =
        when (personality) {
            is MangaPersonality -> {
                val fill = if (selected || hovered) Modifier.background(colors.surfaceVariant) else Modifier
                val bar =
                    if (selected) {
                        Modifier.drawBehind {
                            drawRect(color = colors.primary, size = Size(SelectionBarWidth.toPx(), size.height))
                        }
                    } else {
                        Modifier
                    }
                Modifier.inkFocusRing(focused = { focused }, color = colors.primary).then(fill).then(bar)
            }

            is ClassicPersonality -> {
                val clip = if (clipRow) Modifier.clip(RoundedCornerShape(personality.shape.cornerSmall)) else Modifier
                val fill = if (selected) Modifier.background(colors.primaryContainer) else Modifier
                clip.then(fill)
            }
        }
    if (!showDivider) return base
    val isManga = personality is MangaPersonality
    val (strokeDp, lineColor) = if (isManga) 2.dp to colors.outline else 1.dp to colors.outlineVariant
    val startDp = if (!isManga && hasLeading) ClassicDividerInset else 0.dp
    return base.drawBehind {
        val stroke = strokeDp.toPx()
        val y = size.height - stroke / 2f
        drawLine(
            color = lineColor,
            start = Offset(startDp.toPx(), y),
            end = Offset(size.width, y),
            strokeWidth = stroke,
        )
    }
}

@Composable
private fun RowLeadingIcon(
    icon: ImageVector,
    isManga: Boolean,
    selected: Boolean,
    destructive: Boolean,
    colors: zed.rainxch.core.presentation.personality.model.PersonalityColors,
    borderWidth: androidx.compose.ui.unit.Dp,
) {
    if (isManga) {
        Box(
            modifier =
                Modifier
                    .size(42.dp)
                    .background(color = colors.background)
                    .border(width = borderWidth, color = colors.outline),
            contentAlignment = Alignment.Center,
        ) {
            KomiIcon(
                imageVector = icon,
                contentDescription = null,
                tint = if (destructive) colors.error else colors.onSurface,
                modifier = Modifier.size(22.dp),
            )
        }
    } else {
        Box(
            modifier =
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (selected) colors.primary else colors.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            KomiIcon(
                imageVector = icon,
                contentDescription = null,
                tint =
                    when {
                        selected -> colors.onPrimary
                        destructive -> colors.error
                        else -> colors.onSurfaceVariant
                    },
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun RowTrailing(trailing: KomiListTrailing) {
    val colors = LocalPersonality.current.colors
    val isManga = LocalPersonality.current is MangaPersonality
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (trailing) {
            KomiListTrailing.None -> {}

            KomiListTrailing.Chevron -> {
                KomiIcon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            is KomiListTrailing.Value -> {
                KomiText(text = trailing.text, role = KomiTextRole.Mono, color = colors.onSurfaceVariant, maxLines = 1)

                KomiIcon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            is KomiListTrailing.Badge -> {
                Box(
                    modifier =
                        Modifier
                            .then(if (isManga) Modifier else Modifier.clip(RoundedCornerShape(50)))
                            .background(if (isManga) colors.primary else colors.error)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    KomiText(
                        text = trailing.count.toString(),
                        role = KomiTextRole.Mono,
                        color = if (isManga) colors.onPrimary else colors.onError,
                        maxLines = 1,
                    )
                }

                KomiIcon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            KomiListTrailing.UnreadDot -> {
                Box(
                    modifier =
                        Modifier
                            .size(8.dp)
                            .then(if (isManga) Modifier else Modifier.clip(CircleShape))
                            .background(colors.error),
                )

                KomiIcon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            is KomiListTrailing.Toggle -> {
                KomiSwitch(checked = trailing.checked, onCheckedChange = null)
            }
        }
    }
}

private fun rowClick(item: KomiListItem): () -> Unit {
    val trailing = item.trailing
    return if (trailing is KomiListTrailing.Toggle) {
        { trailing.onCheckedChange(!trailing.checked) }
    } else {
        item.onClick
    }
}

@Composable
private fun PreviewLists() {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        KomiList(
            items =
                persistentListOf(
                    KomiListItem(
                        title = "Stars",
                        subtitle = "Your starred repositories from GitHub",
                        icon = Icons.Outlined.Star,
                        selected = true,
                        onClick = {},
                    ),
                    KomiListItem(
                        title = "Favourites",
                        subtitle = "Saved locally",
                        icon = Icons.Outlined.Favorite,
                        trailing = KomiListTrailing.Value("24"),
                        onClick = {},
                    ),
                    KomiListItem(
                        title = "Recently Viewed",
                        subtitle = "Repositories you have visited",
                        icon = Icons.Outlined.Schedule,
                        onClick = {},
                    ),
                ),
        )

        KomiList(
            items =
                persistentListOf(
                    KomiListItem(
                        title = "What's New",
                        subtitle = "Recent releases",
                        icon = Icons.Outlined.Campaign,
                        trailing = KomiListTrailing.Badge(3),
                        onClick = {},
                    ),
                    KomiListItem(
                        title = "Announcements",
                        subtitle = "News and notices",
                        icon = Icons.Outlined.Notifications,
                        trailing = KomiListTrailing.UnreadDot,
                        onClick = {},
                    ),
                    KomiListItem(
                        title = "Push notifications",
                        subtitle = "Toggles in place",
                        icon = Icons.Outlined.Notifications,
                        trailing = KomiListTrailing.Toggle(checked = true, onCheckedChange = {}),
                        onClick = {},
                    ),
                    KomiListItem(
                        title = "Logout",
                        icon = Icons.AutoMirrored.Filled.Logout,
                        trailing = KomiListTrailing.None,
                        destructive = true,
                        onClick = {},
                    ),
                ),
        )
    }
}

@Preview
@Composable
private fun KomiListMangaDayPreview() {
    PersonalityPreview(mangaPersonality()) { PreviewLists() }
}

@Preview
@Composable
private fun KomiListMangaNightPreview() {
    PersonalityPreview(mangaPersonality(paper = MangaPaper.NIGHT, accent = MangaAccent.SUN)) { PreviewLists() }
}

@Preview
@Composable
private fun KomiListMangaNordPreview() {
    PersonalityPreview(mangaPersonality(paper = MangaPaper.NORD, accent = MangaAccent.FROST)) { PreviewLists() }
}

@Preview
@Composable
private fun KomiListClassicPreview() {
    PersonalityPreview(classicPersonality()) { PreviewLists() }
}

@Preview
@Composable
private fun KomiListClassicDarkPreview() {
    PersonalityPreview(classicPersonality(dark = true)) { PreviewLists() }
}
