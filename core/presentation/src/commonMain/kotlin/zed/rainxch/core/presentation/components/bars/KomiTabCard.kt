package zed.rainxch.core.presentation.components.bars

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.presentation.components.badge.KomiBadge
import zed.rainxch.core.presentation.components.badge.KomiBadgedBox
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalIsContinuousResizing
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.personality.model.layoutSpatial
import zed.rainxch.core.presentation.spacing.Spacing
import zed.rainxch.core.presentation.testing.KomiTestTags
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.search_repositories_hint
import zed.rainxch.githubstore.core.presentation.res.show_tabs

// Classic compact tab card (VG-04): permanently static SearchPill row on top and primary tabs below.
// Only user-initiated scrolls fold or unfold the tab row; leaving a tab calls unfold() on frame 0
// so predictive-back always reveals an unfolded, steady-height card.
@Stable
class KomiTabCardState {
    var folded by mutableStateOf(false)
        internal set
    internal var items by mutableStateOf<ImmutableList<KomiNavItem>>(persistentListOf())
    internal var onSelect: (String) -> Unit = {}
    internal var onSearch: () -> Unit = {}

    internal val foldConnection =
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (consumed.y < 0f) {
                    folded = true
                } else if (consumed.y > 0f) {
                    folded = false
                }
                return Offset.Zero
            }
        }

    fun unfold() {
        folded = false
    }

    fun slot(tabId: String): KomiTabCardSlot = KomiTabCardSlot(this, tabId)

    fun setTabs(
        items: ImmutableList<KomiNavItem>,
        onSelect: (String) -> Unit,
        onSearch: () -> Unit,
    ) {
        this.items = items
        this.onSelect = onSelect
        this.onSearch = onSearch
    }
}

@Immutable
data class KomiTabCardSlot(
    val state: KomiTabCardState,
    val tabId: String,
)

val LocalTabCardSlot = staticCompositionLocalOf<KomiTabCardSlot?> { null }

internal fun Modifier.foldsTabCard(slot: KomiTabCardSlot?): Modifier = if (slot == null) this else nestedScroll(slot.state.foldConnection)

@Composable
internal fun tabCardContentInsets(slot: KomiTabCardSlot?): WindowInsets =
    if (slot == null) {
        ScaffoldDefaults.contentWindowInsets
    } else {
        ScaffoldDefaults.contentWindowInsets.add(WindowInsets(bottom = FoldedHeight))
    }

@Composable
internal fun KomiTabCard(
    slot: KomiTabCardSlot?,
    fab: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (slot == null) return
    val state = slot.state
    val motion = LocalPersonality.current.motion
    val isResizing = LocalIsContinuousResizing.current
    val haptics = LocalHapticFeedback.current

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        fab?.let {
            Box(
                modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                CompositionLocalProvider(LocalInBar provides true, content = it)
            }
        }
        CardSurface(modifier = Modifier.widthIn(max = 560.dp).testTag(KomiTestTags.CLASSIC_TAB_CARD)) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = SearchRowHeight).padding(horizontal = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    AnimatedVisibility(
                        visible = state.folded,
                        enter = scaleIn(motion.layoutSpatial(isResizing)) + fadeIn(motion.fastEffects()),
                        exit = scaleOut(motion.fastEffects()) + fadeOut(motion.fastEffects()),
                    ) {
                        TabToggle(
                            item = state.items.firstOrNull { it.id == slot.tabId },
                            anyBadge = state.items.any { it.badgeCount > 0 },
                            onClick = state::unfold,
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        SearchPill(onClick = { state.onSearch() })
                    }
                }
                AnimatedVisibility(
                    visible = !state.folded,
                    enter = expandVertically(motion.layoutSpatial(isResizing)) + fadeIn(motion.fastEffects()),
                    exit = shrinkVertically(motion.layoutSpatial(isResizing)) + fadeOut(motion.fastEffects()),
                ) {
                    ClassicNavRow(
                        items = state.items,
                        selectedId = slot.tabId,
                        onSelect = { id ->
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            state.onSelect(id)
                        },
                        containerColor = Color.Transparent,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    )
                }
            }
        }
    }
}

@Composable
private fun CardSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(CardCorner),
        color = LocalPersonality.current.colors.elevatedCard,
        shadowElevation = CardElevation,
        modifier = modifier.fillMaxWidth(),
        content = content,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TabToggle(
    item: KomiNavItem?,
    anyBadge: Boolean,
    onClick: () -> Unit,
) {
    if (item == null) return
    KomiBadgedBox(badge = { if (anyBadge) KomiBadge(dot = true) }) {
        FilledTonalIconButton(onClick = onClick, shapes = IconButtonDefaults.shapes()) {
            Icon(imageVector = item.selectedIcon ?: item.icon, contentDescription = stringResource(Res.string.show_tabs))
        }
    }
}

@Composable
private fun SearchPill(onClick: () -> Unit) {
    val personality = LocalPersonality.current
    val colors = personality.colors
    val container = (personality as? ClassicPersonality)?.colorScheme?.surfaceContainerHighest ?: colors.surfaceContainer
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = container,
        modifier = Modifier.fillMaxWidth().height(SearchPillHeight),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Icon(imageVector = Icons.Rounded.Search, contentDescription = null, tint = colors.onSurfaceVariant)
            KomiText(
                text = stringResource(Res.string.search_repositories_hint),
                role = KomiTextRole.Reading,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val FoldedHeight = 80.dp
private val CardCorner = 28.dp
private val CardElevation = 6.dp
private val SearchRowHeight = 64.dp
private val SearchPillHeight = 48.dp
