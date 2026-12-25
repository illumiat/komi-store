package zed.rainxch.core.presentation.components.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Keeps scrollbars anchored to the canvas edge while top bars and body content share a centered axis (VG-03).
fun stageRailContentWidth(
    canvasWidth: Dp,
    maxWidth: Dp,
): Dp = canvasWidth.coerceAtMost(maxWidth)

fun stageRailSideInset(
    canvasWidth: Dp,
    maxWidth: Dp,
): Dp = ((canvasWidth - stageRailContentWidth(canvasWidth, maxWidth)) / 2f).coerceAtLeast(0.dp)

@Composable
fun KomiStageRail(
    maxWidth: Dp,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 0.dp,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = maxWidth)
                    .padding(horizontal = horizontalPadding),
            contentAlignment = contentAlignment,
            content = content,
        )
    }
}
