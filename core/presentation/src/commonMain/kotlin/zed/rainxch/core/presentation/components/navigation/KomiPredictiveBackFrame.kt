package zed.rainxch.core.presentation.components.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.locals.LocalAnimatedVisibilityScope
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality

private val ClassicFrameShape = RoundedCornerShape(24.dp)
private val MangaFrameShape = RoundedCornerShape(8.dp)

// Applies clip and frame only while a navigation or predictive-back transition runs.
// Keeps a single Box tree so toggling the frame never remounts the page.
@Composable
fun KomiPredictiveBackFrame(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val transition = LocalAnimatedVisibilityScope.current?.transition
    val isTransitioning = transition != null && (transition.isRunning || transition.currentState != transition.targetState)
    val personality = LocalPersonality.current
    val colors = personality.colors

    val frameModifier =
        if (isTransitioning) {
            val isManga = personality is MangaPersonality
            val frameShape = if (isManga) MangaFrameShape else ClassicFrameShape
            val borderWidth = if (isManga) 2.5.dp else 1.dp
            val borderColor = if (isManga) colors.outline else colors.outlineVariant
            val elevation = if (isManga) 0.dp else 12.dp
            Modifier
                .graphicsLayer {
                    shape = frameShape
                    clip = true
                    shadowElevation = elevation.toPx()
                }.background(colors.stageCanvas, frameShape)
                .border(width = borderWidth, color = borderColor, shape = frameShape)
        } else {
            Modifier
        }

    Box(modifier = modifier.fillMaxSize().then(frameModifier)) {
        content()
    }
}
