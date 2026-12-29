package zed.rainxch.core.presentation.components.bars

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalDensity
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
import zed.rainxch.core.presentation.locals.LocalAnimatedVisibilityScope
import zed.rainxch.core.presentation.locals.LocalIsContinuousResizing
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.locals.LocalSharedTransitionScope
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.personality.classic.KomiPressScaleTier
import zed.rainxch.core.presentation.personality.classic.classicPressScale
import zed.rainxch.core.presentation.personality.model.layoutSpatial
import zed.rainxch.core.presentation.spacing.Spacing
import zed.rainxch.core.presentation.testing.KomiTestTags
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.search_repositories_hint
import zed.rainxch.githubstore.core.presentation.res.show_tabs

// Classic compact BOTTOM tab card: top row hosts search/segment controls and actions,
// bottom row holds primary tabs. Both rows share a single critically damped fold transition
// (1.0f damping) while directional scroll hysteresis (28dp fold / 20dp unfold) prevents 1px jitter.
@Stable
class KomiTabCardState {
    var folded by mutableStateOf(false)
        internal set
    internal var items by mutableStateOf<ImmutableList<KomiNavItem>>(persistentListOf())
    internal var onSelect: (String) -> Unit = {}
    internal var onSearch: () -> Unit = {}
    internal var foldThresholdPx: Float = DEFAULT_FOLD_THRESHOLD_PX
    internal var unfoldThresholdPx: Float = DEFAULT_UNFOLD_THRESHOLD_PX
    internal var imeVisible: Boolean = false
    internal var accumulatedDeltaPx: Float = 0f
        private set
    private val parts = HashMap<String, TabCardParts>()

    internal val foldConnection =
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput || consumed.y == 0f) return Offset.Zero
                onUserScrollDelta(
                    consumedY = consumed.y,
                    foldThresholdPx = foldThresholdPx,
                    unfoldThresholdPx = unfoldThresholdPx,
                    imeVisible = imeVisible,
                )
                return Offset.Zero
            }
        }

    // Pure directional hysteresis accumulator: reverses reset immediately; reaching threshold
    // commits folded/unfolded and clears the accumulator so micro-tremors never flip back.
    internal fun onUserScrollDelta(
        consumedY: Float,
        foldThresholdPx: Float = this.foldThresholdPx,
        unfoldThresholdPx: Float = this.unfoldThresholdPx,
        imeVisible: Boolean = this.imeVisible,
    ) {
        if (imeVisible || consumedY == 0f) return
        val directionReversed =
            (consumedY < 0f && accumulatedDeltaPx > 0f) ||
                (consumedY > 0f && accumulatedDeltaPx < 0f)
        if (directionReversed) {
            accumulatedDeltaPx = 0f
        }
        accumulatedDeltaPx += consumedY
        if (accumulatedDeltaPx <= -foldThresholdPx) {
            folded = true
            accumulatedDeltaPx = 0f
        } else if (accumulatedDeltaPx >= unfoldThresholdPx) {
            folded = false
            accumulatedDeltaPx = 0f
        }
    }

    fun unfold() {
        folded = false
        accumulatedDeltaPx = 0f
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

    internal fun parts(tabId: String): TabCardParts = parts.getOrPut(tabId) { TabCardParts() }
}

@Immutable
data class KomiTabCardSlot(
    val state: KomiTabCardState,
    val tabId: String,
)

val LocalTabCardSlot = staticCompositionLocalOf<KomiTabCardSlot?> { null }

@Stable
internal class TabCardParts {
    var search by mutableStateOf<(@Composable () -> Unit)?>(null)
    var actions by mutableStateOf<(@Composable RowScope.() -> Unit)?>(null)
}

@Composable
internal fun HandToTabCard(
    slot: KomiTabCardSlot,
    search: (@Composable () -> Unit)?,
    actions: (@Composable RowScope.() -> Unit)?,
) {
    val parts = slot.state.parts(slot.tabId)
    parts.search = search
    parts.actions = actions
}

// Runs a compact-bottom tab screen's topBar ahead of KomiTabCard so search/actions populate
// synchronously before the card composes in the same frame.
@Composable
internal fun HandTopBarToTabCard(
    slot: KomiTabCardSlot?,
    topBar: (@Composable () -> Unit)?,
) {
    if (slot == null) return
    if (topBar != null) {
        topBar()
    } else {
        HandToTabCard(slot = slot, search = null, actions = null)
    }
}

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
    val parts = state.parts(slot.tabId)
    val search = parts.search
    val actions = parts.actions
    val motion = LocalPersonality.current.motion
    val isResizing = LocalIsContinuousResizing.current
    val haptics = LocalHapticFeedback.current
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val typing by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    val foldPx = with(density) { FoldHysteresis.toPx() }
    val unfoldPx = with(density) { UnfoldHysteresis.toPx() }
    SideEffect {
        state.foldThresholdPx = foldPx
        state.unfoldThresholdPx = unfoldPx
        state.imeVisible = typing
    }
    val foldTransition = updateTransition(targetState = state.folded, label = "komi-tab-card-fold")

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        if (!typing) {
            fab?.let {
                Box(
                    modifier = Modifier.fillMaxWidth().widthIn(max = MaxCardWidth),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    CompositionLocalProvider(LocalInBar provides true, content = it)
                }
            }
        }
        CardSurface(
            modifier =
                tabSwitchModifier()
                    .widthIn(max = MaxCardWidth)
                    .testTag(KomiTestTags.CLASSIC_TAB_CARD),
        ) {
            Column {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = SearchRowHeight)
                            .padding(horizontal = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    if (!typing) {
                        foldTransition.AnimatedVisibility(
                            visible = { isFolded -> isFolded },
                            enter = scaleIn(motion.layoutSpatial(isResizing)) + fadeIn(motion.fastEffects()),
                            exit = scaleOut(motion.layoutSpatial(isResizing)) + fadeOut(motion.fastEffects()),
                        ) {
                            TabToggle(
                                item = state.items.firstOrNull { it.id == slot.tabId },
                                anyBadge = state.items.any { it.badgeCount > 0 },
                                onClick = state::unfold,
                            )
                        }
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        if (search != null) search() else SearchPill(onClick = { state.onSearch() })
                    }
                    actions?.let { content ->
                        CompositionLocalProvider(LocalInBar provides true) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                                content = content,
                            )
                        }
                    }
                }
                // Decouple bottom nav row from IME elevation by unmounting immediately while typing
                // instead of running a competing vertical shrink spring alongside imePadding().
                if (!typing) {
                    foldTransition.AnimatedVisibility(
                        visible = { isFolded -> !isFolded },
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
}

@Composable
private fun CardSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = LocalPersonality.current.colors
    val border =
        if (colors.background == Color.Black) {
            BorderStroke(1.dp, colors.outlineVariant)
        } else {
            null
        }
    Surface(
        shape = RoundedCornerShape(CardCorner),
        color = colors.surfaceContainerHigh,
        border = border,
        shadowElevation = CardElevation,
        modifier = modifier.fillMaxWidth(),
        content = content,
    )
}

@Composable
private fun tabSwitchModifier(): Modifier {
    val sharedScope = LocalSharedTransitionScope.current
    val visibilityScope = LocalAnimatedVisibilityScope.current
    if (sharedScope == null || visibilityScope == null) return Modifier
    return with(sharedScope) {
        Modifier.sharedElement(rememberSharedContentState(key = SHARED_KEY), visibilityScope)
    }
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
    val colorScheme = (personality as? ClassicPersonality)?.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val container =
        when {
            colorScheme == null -> colors.surfaceContainer
            colors.isDark -> colorScheme.surfaceContainerHighest
            else -> colorScheme.surfaceContainerLowest
        }
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = container,
        interactionSource = interaction,
        modifier =
            Modifier
                .fillMaxWidth()
                .height(SearchPillHeight)
                .classicPressScale(
                    interactionSource = interaction,
                    motion = personality.motion,
                    tier = KomiPressScaleTier.Compact,
                ),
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

private const val SHARED_KEY = "komi-tab-card"
private const val DEFAULT_FOLD_THRESHOLD_PX = 84f
private const val DEFAULT_UNFOLD_THRESHOLD_PX = 60f
private val FoldHysteresis = 28.dp
private val UnfoldHysteresis = 20.dp
private val MaxCardWidth = 560.dp
private val FoldedHeight = 88.dp
private val CardCorner = 28.dp
private val CardElevation = 6.dp
private val SearchRowHeight = 64.dp
private val SearchPillHeight = 48.dp
