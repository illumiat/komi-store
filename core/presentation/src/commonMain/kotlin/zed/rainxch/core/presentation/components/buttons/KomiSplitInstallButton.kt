package zed.rainxch.core.presentation.components.buttons

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.personality.manga.decoration.hardShadow
import zed.rainxch.core.presentation.spacing.Spacing

private val MangaSplitShape = RoundedCornerShape(6.dp)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KomiSplitInstallButton(
    onPrimaryClick: () -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailingContentDescription: String? = null,
    leadingContent: @Composable RowScope.() -> Unit,
) {
    val personality = LocalPersonality.current
    val motion = personality.motion
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = motion.fastSpatial(),
        label = "split-arrow-rotation",
    )

    if (personality is MangaPersonality) {
        val colors = personality.colors
        Row(
            modifier =
                modifier
                    .fillMaxWidth()
                    .hardShadow(
                        offset = DpOffset(3.dp, 3.dp),
                        shape = MangaSplitShape,
                        color = colors.shadow,
                    ).clip(MangaSplitShape)
                    .background(if (enabled) colors.primary else colors.disabledContainer, MangaSplitShape)
                    .border(BorderStroke(2.dp, colors.outline), MangaSplitShape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clickable(enabled = enabled, onClick = onPrimaryClick)
                        .padding(horizontal = Spacing.lg),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = leadingContent,
            )
            Box(
                modifier =
                    Modifier
                        .size(width = 48.dp, height = 48.dp)
                        .border(BorderStroke(1.dp, colors.outline))
                        .clickable(enabled = enabled) { onExpandedChange(!expanded) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = trailingContentDescription,
                    tint = if (enabled) colors.onPrimary else colors.disabledContent,
                    modifier = Modifier.graphicsLayer { rotationZ = rotation },
                )
            }
        }
    } else {
        SplitButtonLayout(
            modifier = modifier,
            leadingButton = {
                SplitButtonDefaults.LeadingButton(
                    onClick = onPrimaryClick,
                    enabled = enabled,
                    content = leadingContent,
                )
            },
            trailingButton = {
                SplitButtonDefaults.TrailingButton(
                    checked = expanded,
                    onCheckedChange = onExpandedChange,
                    enabled = enabled,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = trailingContentDescription,
                        modifier =
                            Modifier
                                .size(SplitButtonDefaults.TrailingIconSize)
                                .graphicsLayer { rotationZ = rotation },
                    )
                }
            },
        )
    }
}
