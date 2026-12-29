package zed.rainxch.core.presentation.components.navigation

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import zed.rainxch.core.presentation.components.adaptive.rememberPreferFadeNavigation
import zed.rainxch.core.presentation.locals.LocalAnimatedVisibilityScope
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality

private val ClassicMaxCorner = 24.dp
private val MangaMaxCorner = 8.dp
private val ClassicMaxElevation = 12.dp
private val ClassicBorderWidth = 1.dp
private val MangaBorderWidth = 2.5.dp
private const val PROGRESS_EPSILON = 0.001f

private class DynamicCornerShape(
    private val maxCornerDp: Dp,
    private val progress: () -> Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val p = progress().coerceIn(0f, 1f)
        if (p <= PROGRESS_EPSILON) return Outline.Rectangle(size.toRect())
        val radiusPx = with(density) { lerp(0.dp, maxCornerDp, p).toPx() }
        return Outline.Rounded(
            RoundRect(
                rect = size.toRect(),
                cornerRadius = CornerRadius(radiusPx, radiusPx),
            ),
        )
    }
}

// Continuously interpolates corner radius, elevation, and border stroke strictly during Draw
// phase so predictive-back / route transitions never snap a 24dp frame on frame 0 or drop it
// abruptly on settle, while causing 0 recompositions and 0 per-frame Shape allocations.
@Composable
fun KomiPredictiveBackFrame(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val preferFade = rememberPreferFadeNavigation()
    val transition = if (preferFade) null else LocalAnimatedVisibilityScope.current?.transition
    val personality = LocalPersonality.current
    val motion = personality.motion
    val colors = personality.colors
    val isManga = personality is MangaPersonality

    val progressState =
        if (transition != null) {
            transition.animateFloat(
                transitionSpec = { motion.fastEffects() },
                label = "predictive-back-progress",
            ) { state ->
                if (state == EnterExitState.Visible) 0f else 1f
            }
        } else {
            remember { mutableFloatStateOf(0f) }
        }

    val maxCorner = if (isManga) MangaMaxCorner else ClassicMaxCorner
    val maxElevation = if (isManga) 0.dp else ClassicMaxElevation
    val borderWidth = if (isManga) MangaBorderWidth else ClassicBorderWidth
    val borderColor = if (isManga) colors.outline else colors.outlineVariant
    val stageCanvas = colors.stageCanvas
    val dynamicShape = remember(maxCorner, progressState) { DynamicCornerShape(maxCorner) { progressState.value } }
    val frameModifier =
        if (preferFade) {
            Modifier
        } else {
            Modifier
                .graphicsLayer {
                    val p = progressState.value.coerceIn(0f, 1f)
                    shape = dynamicShape
                    clip = p > PROGRESS_EPSILON
                    shadowElevation = maxElevation.toPx() * p
                }.drawWithContent {
                    val p = progressState.value.coerceIn(0f, 1f)
                    if (p > PROGRESS_EPSILON) {
                        val radiusPx = lerp(0.dp, maxCorner, p).toPx()
                        val corner = CornerRadius(radiusPx, radiusPx)
                        drawRoundRect(color = stageCanvas, cornerRadius = corner, alpha = p)
                        drawContent()
                        drawRoundRect(
                            color = borderColor,
                            cornerRadius = corner,
                            style = Stroke(width = borderWidth.toPx()),
                            alpha = p,
                        )
                    } else {
                        drawContent()
                    }
                }
        }

    Box(modifier = modifier.fillMaxSize().then(frameModifier)) {
        content()
    }
}
