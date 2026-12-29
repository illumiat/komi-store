package zed.rainxch.core.presentation.components.adaptive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.locals.LocalIsContinuousResizing
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.model.KomiMotionSpecs

private const val DEFAULT_MASTER_FRACTION = 0.29f
private const val DETAILS_MASTER_FRACTION = 0.34f
private val DEFAULT_MASTER_MIN_WIDTH = 216.dp
private val DEFAULT_MASTER_MAX_WIDTH = 260.dp
private val DETAILS_MASTER_MIN_WIDTH = 310.dp
private val DETAILS_MASTER_MAX_WIDTH = 360.dp

internal data class TwoPaneGeometry(
    val masterMeasureWidthPx: Int,
    val masterOffsetXPx: Int,
    val detailWidthPx: Int,
    val detailOffsetXPx: Int,
    val masterVisible: Boolean,
)

internal fun computeTwoPaneGeometry(
    totalWidthPx: Int,
    fullMasterPx: Int,
    visibleMasterPx: Int,
    isContinuousResizing: Boolean = false,
): TwoPaneGeometry {
    val safeTotal = totalWidthPx.coerceAtLeast(0)
    val clampedFull = fullMasterPx.coerceIn(0, safeTotal)
    val clampedVisible = visibleMasterPx.coerceIn(0, clampedFull)
    val settledExpandedWidth = (safeTotal - clampedFull).coerceAtLeast(0)
    // During discrete collapse/expand slides (clampedVisible < clampedFull), keep detail measured
    // at full canvas width with zero left gap (detailOffsetX == clampedVisible) and clip overflow
    // on the right so complex rich-text detail subtrees never reflow mid-flight or jump on reverse.
    val detailWidthPx =
        when {
            isContinuousResizing -> (safeTotal - clampedVisible).coerceAtLeast(0)
            clampedVisible == clampedFull -> settledExpandedWidth
            else -> safeTotal
        }
    return TwoPaneGeometry(
        masterMeasureWidthPx = clampedFull,
        masterOffsetXPx = clampedVisible - clampedFull,
        detailWidthPx = detailWidthPx,
        detailOffsetXPx = clampedVisible,
        masterVisible = clampedVisible > 0,
    )
}

// Returns the key to keep rendered while exiting; returns null only once the empty transition settles (VG-07 / MD-1).
fun <T : Any> resolveRetainedDetailKey(
    previousRetained: T?,
    currentState: T?,
    targetState: T?,
    isTransitionRunning: Boolean,
): T? {
    if (targetState != null) return targetState
    val settledEmpty = currentState == null && !isTransitionRunning
    return if (settledEmpty) null else previousRetained ?: currentState
}

fun defaultMasterColumnWidth(canvasWidth: Dp): Dp =
    (canvasWidth * DEFAULT_MASTER_FRACTION).coerceIn(DEFAULT_MASTER_MIN_WIDTH, DEFAULT_MASTER_MAX_WIDTH)

fun detailsMasterColumnWidth(canvasWidth: Dp): Dp =
    (canvasWidth * DETAILS_MASTER_FRACTION).coerceIn(DETAILS_MASTER_MIN_WIDTH, DETAILS_MASTER_MAX_WIDTH)

@Composable
fun <T : Any> KomiMasterDetailLayout(
    activeDetailKey: T?,
    onBackFromDetail: () -> Unit,
    masterPane: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    minCanvasWidth: Dp = ADAPTIVE_MASTER_DETAIL_MIN_CANVAS_WIDTH,
    masterWidthFor: (canvasWidth: Dp) -> Dp = ::defaultMasterColumnWidth,
    masterCollapsed: Boolean = false,
    detailPane: @Composable (detailKey: T) -> Unit,
) {
    val motion = LocalPersonality.current.motion
    val isResizing = LocalIsContinuousResizing.current
    val preferFade = rememberPreferFadeNavigation()

    // Track compact drill-in/out explicitly so exiting detail keeps its content until the animation settles.
    val drillTransition = updateTransition(targetState = activeDetailKey != null, label = "master-detail-drill")
    var retainedKey by remember { mutableStateOf<T?>(activeDetailKey) }
    val displayDetailKey =
        resolveRetainedDetailKey(
            previousRetained = retainedKey,
            currentState = if (drillTransition.currentState) retainedKey else null,
            targetState = activeDetailKey,
            isTransitionRunning = drillTransition.isRunning,
        )
    LaunchedEffect(activeDetailKey, drillTransition.currentState, drillTransition.targetState, drillTransition.isRunning) {
        retainedKey = displayDetailKey
    }

    // Read latest lambdas via rememberUpdatedState so keyless movableContentOf never freezes frame-0 closures.
    val currentMaster by rememberUpdatedState(masterPane)
    val currentDetail by rememberUpdatedState(detailPane)
    val movableMaster = remember { movableContentOf { currentMaster() } }
    val movableDetail = remember { movableContentOf<T> { key -> currentDetail(key) } }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val canvasWidth = maxWidth
        val isTwoPane = canvasWidth >= minCanvasWidth
        val fullMasterWidth = masterWidthFor(canvasWidth).coerceAtMost(canvasWidth)
        val targetMasterWidth = if (isTwoPane && !masterCollapsed) fullMasterWidth else 0.dp
        val animatedMasterWidth by animateDpAsState(
            targetValue = targetMasterWidth,
            animationSpec = KomiMotionSpecs.paneSlide(motion = motion, resizing = isResizing),
            label = "master-width",
        )
        val effectiveVisibleWidth = if (isResizing) targetMasterWidth else animatedMasterWidth

        if (isTwoPane) {
            val masterOffscreen = effectiveVisibleWidth <= 0.dp
            TwoPaneLayout(
                fullMasterWidth = fullMasterWidth,
                visibleMasterWidth = effectiveVisibleWidth,
                isContinuousResizing = isResizing,
                masterContent = {
                    val isolationModifier =
                        if (masterOffscreen) {
                            Modifier
                                .fillMaxSize()
                                .clearAndSetSemantics {}
                                .focusProperties { canFocus = false }
                        } else {
                            Modifier.fillMaxSize()
                        }
                    Box(modifier = isolationModifier) {
                        movableMaster()
                    }
                },
                detailContent = {
                    val key = displayDetailKey
                    if (key != null) {
                        movableDetail(key)
                    }
                },
            )
        } else {
            PlatformBackHandler(
                enabled = activeDetailKey != null,
                onBack = onBackFromDetail,
            )
            drillTransition.AnimatedContent(
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    if (targetState) {
                        KomiMotionSpecs.drillInEnter(motion, isResizing, preferFade) togetherWith
                            KomiMotionSpecs.drillInExit(motion)
                    } else {
                        KomiMotionSpecs.drillOutEnter(motion, isResizing, preferFade) togetherWith
                            KomiMotionSpecs.drillOutExit(motion, isResizing, preferFade)
                    }
                },
            ) { showingDetail ->
                Box(modifier = Modifier.fillMaxSize()) {
                    if (showingDetail && displayDetailKey != null) {
                        movableDetail(displayDetailKey)
                    } else {
                        movableMaster()
                    }
                }
            }
        }
    }
}

@Composable
private fun TwoPaneLayout(
    fullMasterWidth: Dp,
    visibleMasterWidth: Dp,
    isContinuousResizing: Boolean,
    masterContent: @Composable () -> Unit,
    detailContent: @Composable () -> Unit,
) {
    Layout(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contents = listOf(masterContent, detailContent),
    ) { measurables, constraints ->
        val totalWidth = constraints.maxWidth
        val totalHeight = constraints.maxHeight
        val geometry =
            computeTwoPaneGeometry(
                totalWidthPx = totalWidth,
                fullMasterPx = fullMasterWidth.roundToPx(),
                visibleMasterPx = visibleMasterWidth.roundToPx(),
                isContinuousResizing = isContinuousResizing,
            )

        // Master is always measured at its settled full width and translated horizontally
        // to eliminate mid-transition re-wrapping and reflow jitter.
        val masterPlaceables =
            measurables[0].map { measurable ->
                measurable.measure(
                    Constraints.fixed(width = geometry.masterMeasureWidthPx, height = totalHeight),
                )
            }
        val detailPlaceables =
            measurables[1].map { measurable ->
                measurable.measure(
                    Constraints.fixed(width = geometry.detailWidthPx, height = totalHeight),
                )
            }

        layout(totalWidth, totalHeight) {
            if (geometry.masterVisible) {
                masterPlaceables.forEach { it.placeRelative(geometry.masterOffsetXPx, 0) }
            }
            detailPlaceables.forEach { it.placeRelative(geometry.detailOffsetXPx, 0) }
        }
    }
}
