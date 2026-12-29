package zed.rainxch.core.presentation.components.progress

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.ClassicPersonality

private val SkeletonCorner = 8.dp
private val SkeletonCardCorner = 20.dp

@Composable
private fun rememberSkeletonTone(): Color {
    val personality = LocalPersonality.current
    val motion = personality.motion
    val lowTone =
        when (personality) {
            is ClassicPersonality -> personality.colorScheme.surfaceContainerLow
            else -> personality.colors.surface
        }
    val highTone =
        when (personality) {
            is ClassicPersonality -> personality.colorScheme.surfaceContainerHighest
            else -> personality.colors.surfaceContainerHigh
        }
    if (!motion.animates) return lowTone
    val transition = rememberInfiniteTransition(label = "komi-tonal-skeleton")
    val color by transition.animateColor(
        initialValue = lowTone,
        targetValue = highTone,
        animationSpec =
            infiniteRepeatable(
                animation = motion.ambient(),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "komi-tonal-skeleton-color",
    )
    return color
}

@Composable
fun KomiTonalSkeletonBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(SkeletonCorner),
) {
    val tone = rememberSkeletonTone()
    Box(modifier = modifier.clip(shape).background(tone))
}

@Composable
fun KomiTonalSkeletonRow(
    modifier: Modifier = Modifier,
    avatarSize: Dp = 40.dp,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KomiTonalSkeletonBox(
            modifier = Modifier.size(avatarSize),
            shape = CircleShape,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KomiTonalSkeletonBox(modifier = Modifier.fillMaxWidth(0.55f).height(14.dp))
            KomiTonalSkeletonBox(modifier = Modifier.fillMaxWidth(0.85f).height(12.dp))
        }
    }
}

@Composable
fun KomiTonalSkeletonCard(modifier: Modifier = Modifier) {
    val colors = LocalPersonality.current.colors
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(SkeletonCardCorner))
                .background(colors.surfaceContainer)
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KomiTonalSkeletonRow(avatarSize = 44.dp)
        KomiTonalSkeletonBox(modifier = Modifier.fillMaxWidth().height(12.dp))
        KomiTonalSkeletonBox(modifier = Modifier.fillMaxWidth(0.7f).height(12.dp))
    }
}
