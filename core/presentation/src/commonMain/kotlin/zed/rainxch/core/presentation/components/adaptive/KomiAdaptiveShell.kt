package zed.rainxch.core.presentation.components.adaptive

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.delay
import zed.rainxch.core.presentation.components.badge.KomiBadge
import zed.rainxch.core.presentation.components.badge.KomiBadgeSize
import zed.rainxch.core.presentation.components.badge.KomiBadgedBox
import zed.rainxch.core.presentation.components.bars.KomiNavItem
import zed.rainxch.core.presentation.locals.LocalIsContinuousResizing
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.personality.classic.KomiPressScaleTier
import zed.rainxch.core.presentation.personality.classic.classicPressScale
import zed.rainxch.core.presentation.testing.KomiTestTags

// Single shell switch breakpoint across Android, foldables, tablets, and Desktop (VG-01).
val ADAPTIVE_WIDE_SHELL_WIDTH: Dp = 600.dp
val ADAPTIVE_RAIL_WIDTH: Dp = 60.dp
val ADAPTIVE_RAIL_DIVIDER_CLASSIC: Dp = 1.dp
val ADAPTIVE_RAIL_DIVIDER_MANGA: Dp = 2.dp
val ADAPTIVE_MASTER_DETAIL_MIN_CANVAS_WIDTH: Dp = 612.dp
val ADAPTIVE_DETAILS_MIN_CANVAS_WIDTH: Dp = 720.dp

private const val RESIZE_SETTLE_DELAY_MS = 160L
private val RailItemShapeClassic = RoundedCornerShape(14.dp)
private val RailItemShapeManga = RoundedCornerShape(6.dp)

fun isWideShellWidth(windowWidth: Dp): Boolean = windowWidth >= ADAPTIVE_WIDE_SHELL_WIDTH

fun workspaceCanvasWidthFor(
    windowWidth: Dp,
    dividerWidth: Dp = ADAPTIVE_RAIL_DIVIDER_CLASSIC,
): Dp =
    if (isWideShellWidth(windowWidth)) {
        (windowWidth - ADAPTIVE_RAIL_WIDTH - dividerWidth).coerceAtLeast(0.dp)
    } else {
        windowWidth
    }

@Composable
fun rememberIsWideShell(): Boolean = isWideShellWidth(LocalWindowInfo.current.containerDpSize.width)

@Composable
fun KomiAdaptiveShell(
    items: ImmutableList<KomiNavItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    brandMark: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    settingsItem: KomiNavItem? = null,
    onSettingsClick: (() -> Unit)? = null,
    settingsSelected: Boolean = false,
    content: @Composable (isWideShell: Boolean) -> Unit,
) {
    val windowSize: DpSize = LocalWindowInfo.current.containerDpSize
    val isWideShell = isWideShellWidth(windowSize.width)
    val isResizing = rememberContinuousResizing(windowSize)
    val personality = LocalPersonality.current
    val isManga = personality is MangaPersonality
    val colors = personality.colors
    val dividerWidth = if (isManga) ADAPTIVE_RAIL_DIVIDER_MANGA else ADAPTIVE_RAIL_DIVIDER_CLASSIC
    val dividerColor = if (isManga) colors.outline else colors.outlineVariant
    val staticInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    // Wrap in movableContentOf with rememberUpdatedState so crossing 600dp preserves NavHost
    // state without capturing a stale lambda or recreating the movable slot on recomposition.
    val currentContent by rememberUpdatedState(content)
    val movableBody = remember { movableContentOf<Boolean> { wide -> currentContent(wide) } }

    CompositionLocalProvider(LocalIsContinuousResizing provides isResizing) {
        if (isWideShell) {
            Row(
                modifier =
                    modifier
                        .fillMaxSize()
                        .background(colors.stageCanvas),
            ) {
                KomiRailColumn(
                    items = items,
                    selectedId = selectedId,
                    onSelect = onSelect,
                    brandMark = brandMark,
                    settingsItem = settingsItem,
                    onSettingsClick = onSettingsClick,
                    settingsSelected = settingsSelected,
                    modifier =
                        Modifier
                            .background(colors.shellTray)
                            .windowInsetsPadding(staticInsets.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)),
                )
                Box(
                    modifier =
                        Modifier
                            .width(dividerWidth)
                            .fillMaxHeight()
                            .background(dividerColor),
                )
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .windowInsetsPadding(staticInsets.only(WindowInsetsSides.End)),
                ) {
                    movableBody(true)
                }
            }
        } else {
            Box(
                modifier =
                    modifier
                        .fillMaxSize()
                        .background(colors.background),
            ) {
                movableBody(false)
            }
        }
    }
}

@Composable
private fun rememberContinuousResizing(windowSize: DpSize): Boolean {
    var lastSize by remember { mutableStateOf<DpSize?>(null) }
    var resizing by remember { mutableStateOf(false) }

    LaunchedEffect(windowSize) {
        val previous = lastSize
        lastSize = windowSize
        if (previous != null && previous != windowSize) {
            resizing = true
            delay(RESIZE_SETTLE_DELAY_MS)
            resizing = false
        }
    }
    return resizing
}

@Composable
private fun KomiRailColumn(
    items: ImmutableList<KomiNavItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    brandMark: @Composable () -> Unit,
    settingsItem: KomiNavItem?,
    onSettingsClick: (() -> Unit)?,
    settingsSelected: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .width(ADAPTIVE_RAIL_WIDTH)
                .fillMaxHeight()
                .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            brandMark()
        }
        Spacer(Modifier.height(16.dp))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.forEach { item ->
                KomiRailItem(
                    item = item,
                    selected = !settingsSelected && item.id == selectedId,
                    onClick = { onSelect(item.id) },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (settingsItem != null && onSettingsClick != null) {
            KomiRailItem(
                item = settingsItem,
                selected = settingsSelected,
                onClick = onSettingsClick,
            )
        }
    }
}

@Composable
private fun KomiRailItem(
    item: KomiNavItem,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val personality = LocalPersonality.current
    val isManga = personality is MangaPersonality
    val colors = personality.colors
    val shape = if (isManga) RailItemShapeManga else RailItemShapeClassic
    val (targetContainerColor, targetContentTint) = resolveRailItemColors(selected, isManga, colors)
    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = personality.motion.fastEffects(),
        label = "rail-item-container",
    )
    val contentTint by animateColorAsState(
        targetValue = targetContentTint,
        animationSpec = personality.motion.fastEffects(),
        label = "rail-item-tint",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressScale =
        if (!isManga) {
            Modifier.classicPressScale(
                interactionSource = interaction,
                motion = personality.motion,
                tier = KomiPressScaleTier.Compact,
            )
        } else {
            Modifier
        }
    val borderModifier =
        if (selected && isManga) {
            Modifier.border(width = 2.dp, color = colors.outline, shape = shape)
        } else {
            Modifier
        }

    KomiBadgedBox(
        badge = { KomiBadge(count = item.badgeCount, size = KomiBadgeSize.Sm) },
    ) {
        Box(
            modifier =
                Modifier
                    .size(44.dp)
                    .then(pressScale)
                    .clip(shape)
                    .background(containerColor, shape)
                    .then(borderModifier)
                    .testTag(KomiTestTags.navItem(item.id))
                    .clickable(
                        interactionSource = interaction,
                        indication = if (isManga) null else LocalIndication.current,
                        onClick = onClick,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (selected) item.selectedIcon ?: item.icon else item.icon,
                contentDescription = item.label,
                tint = contentTint,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

private fun resolveRailItemColors(
    selected: Boolean,
    isManga: Boolean,
    colors: zed.rainxch.core.presentation.personality.model.PersonalityColors,
): Pair<Color, Color> =
    when {
        selected && isManga -> colors.primary to colors.onPrimary
        selected -> colors.primaryContainer to colors.onPrimaryContainer
        else -> Color.Transparent to colors.onSurfaceVariant
    }
