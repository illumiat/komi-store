package zed.rainxch.details.presentation.components.sections

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.components.surfaces.KomiSurface
import zed.rainxch.core.presentation.components.surfaces.KomiSurfaceElevation
import zed.rainxch.core.presentation.locals.LocalPersonality

private const val SKELETON_LINE_COUNT = 4
private const val LAST_SKELETON_LINE = 3
private val SKELETON_CORNER = 8.dp

// Lightweight tonal skeleton shimmer driven in drawWithCache; stops automatically when removed
// on data arrival and degrades to a static tonal fill when MotionLevel.OFF is active.
fun LazyListScope.detailsSkeleton() {
    item(key = "details-skeleton-header") {
        SkeletonSurface {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SkeletonBlock(height = 56.dp)
                SkeletonBlock(height = 20.dp, widthFraction = 0.7f)
                SkeletonBlock(height = 16.dp, widthFraction = 0.45f)
            }
        }
    }
    item(key = "details-skeleton-actions") {
        SkeletonSurface {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SkeletonBlock(height = 48.dp)
                SkeletonBlock(height = 28.dp, widthFraction = 0.8f)
            }
        }
    }
    item(key = "details-skeleton-content") {
        SkeletonSurface {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(SKELETON_LINE_COUNT) {
                    SkeletonBlock(height = 16.dp, widthFraction = if (it == LAST_SKELETON_LINE) 0.55f else 0.95f)
                }
            }
        }
    }
}

@Composable
private fun SkeletonSurface(content: @Composable () -> Unit) {
    KomiSurface(
        modifier = Modifier.fillMaxWidth(),
        elevation = KomiSurfaceElevation.Flat,
        contentPadding = PaddingValues(16.dp),
    ) {
        content()
    }
}

@Composable
private fun SkeletonBlock(
    height: Dp,
    widthFraction: Float = 1f,
) {
    val personality = LocalPersonality.current
    val colors = personality.colors
    val motion = personality.motion
    val shape = RoundedCornerShape(SKELETON_CORNER)
    if (!motion.animates) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth(widthFraction)
                    .height(height)
                    .background(colors.surfaceContainer, shape),
        )
        return
    }
    val transition = rememberInfiniteTransition(label = "details-skeleton-shimmer")
    val phase by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec =
            infiniteRepeatable(
                animation = motion.ambient(easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "details-skeleton-phase",
    )
    val baseColor = colors.surfaceContainer
    val highlightColor = colors.surfaceContainerHigh
    Box(
        modifier =
            Modifier
                .fillMaxWidth(widthFraction)
                .height(height)
                .clip(shape)
                .drawWithCache {
                    val width = size.width.coerceAtLeast(1f)
                    onDrawBehind {
                        val startX = width * phase
                        val brush =
                            Brush.linearGradient(
                                colors = listOf(baseColor, highlightColor, baseColor),
                                start = Offset(startX, 0f),
                                end = Offset(startX + width, size.height),
                            )
                        drawRect(brush = brush)
                    }
                },
    )
}
