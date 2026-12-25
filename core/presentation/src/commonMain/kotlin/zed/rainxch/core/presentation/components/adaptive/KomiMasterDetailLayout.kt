package zed.rainxch.core.presentation.components.adaptive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.locals.LocalIsContinuousResizing
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.model.layoutSpatial

private const val DEFAULT_MASTER_FRACTION = 0.29f
private const val DETAILS_MASTER_FRACTION = 0.33f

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

fun defaultMasterColumnWidth(canvasWidth: Dp): Dp = (canvasWidth * DEFAULT_MASTER_FRACTION).coerceIn(216.dp, 260.dp)

fun detailsMasterColumnWidth(canvasWidth: Dp): Dp = (canvasWidth * DETAILS_MASTER_FRACTION).coerceIn(236.dp, 296.dp)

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
        val targetMasterWidth =
            if (isTwoPane && !masterCollapsed) {
                masterWidthFor(canvasWidth).coerceAtMost(canvasWidth)
            } else {
                0.dp
            }
        // Independent animateDpAsState ensures toggling masterCollapsed animates even when activeDetailKey is unchanged.
        val animatedMasterWidth by animateDpAsState(
            targetValue = targetMasterWidth,
            animationSpec = motion.layoutSpatial(resizing = isResizing),
            label = "master-width",
        )

        if (isTwoPane) {
            TwoPaneLayout(
                masterWidth = if (isResizing) targetMasterWidth else animatedMasterWidth,
                masterContent = movableMaster,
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
                    val spec = motion.layoutSpatial<androidx.compose.ui.unit.IntOffset>(resizing = isResizing)
                    val fadeSpec = motion.fastEffects<Float>()
                    if (targetState) {
                        (slideInHorizontally(spec) { it / 4 } + fadeIn(fadeSpec)) togetherWith
                            (slideOutHorizontally(spec) { -it / 8 } + fadeOut(fadeSpec))
                    } else {
                        (slideInHorizontally(spec) { -it / 8 } + fadeIn(fadeSpec)) togetherWith
                            (slideOutHorizontally(spec) { it / 4 } + fadeOut(fadeSpec))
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
    masterWidth: Dp,
    masterContent: @Composable () -> Unit,
    detailContent: @Composable () -> Unit,
) {
    Layout(
        modifier = Modifier.fillMaxSize(),
        contents = listOf(masterContent, detailContent),
    ) { measurables, constraints ->
        val totalWidth = constraints.maxWidth
        val totalHeight = constraints.maxHeight
        val clampedMasterPx = masterWidth.roundToPx().coerceIn(0, totalWidth)
        val detailPx = (totalWidth - clampedMasterPx).coerceAtLeast(0)

        val masterPlaceables =
            measurables[0].map { measurable ->
                measurable.measure(
                    Constraints.fixed(width = clampedMasterPx, height = totalHeight),
                )
            }
        val detailPlaceables =
            measurables[1].map { measurable ->
                measurable.measure(
                    Constraints.fixed(width = detailPx, height = totalHeight),
                )
            }

        layout(totalWidth, totalHeight) {
            if (clampedMasterPx > 0) {
                masterPlaceables.forEach { it.placeRelative(0, 0) }
            }
            detailPlaceables.forEach { it.placeRelative(clampedMasterPx, 0) }
        }
    }
}
