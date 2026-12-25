package zed.rainxch.profile.presentation.inbox

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.presentation.components.icon.KomiIcon
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.icons.filled.DoneAll
import zed.rainxch.core.presentation.icons.filled.Folder
import zed.rainxch.core.presentation.icons.filled.Restore
import zed.rainxch.core.presentation.personality.model.PersonalityMotion
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.inbox_swipe_archive
import zed.rainxch.githubstore.core.presentation.res.inbox_swipe_mark_read
import zed.rainxch.githubstore.core.presentation.res.inbox_swipe_mark_unread
import zed.rainxch.githubstore.core.presentation.res.inbox_swipe_unarchive
import kotlin.math.abs

private const val SWIPE_RUBBER_BAND_FACTOR = 0.5f

@Suppress("LongParameterList")
internal fun Modifier.inboxSwipeGesture(
    key: Any,
    dragOffset: Animatable<Float, AnimationVector1D>,
    thresholdPx: Float,
    maxDragPx: Float,
    motion: PersonalityMotion,
    scope: CoroutineScope,
    haptic: HapticFeedback,
    hasCrossedThreshold: () -> Boolean,
    onCrossedChanged: (Boolean) -> Unit,
    onArchiveLocally: () -> Unit,
    onToggleUnread: () -> Unit,
): Modifier =
    pointerInput(key) {
        detectHorizontalDragGestures(
            onDragEnd = {
                val offset = dragOffset.value
                when {
                    offset <= -thresholdPx -> onArchiveLocally()
                    offset >= thresholdPx -> onToggleUnread()
                }
                onCrossedChanged(false)
                scope.launch { dragOffset.animateTo(0f, motion.fastSpatial()) }
            },
            onDragCancel = {
                onCrossedChanged(false)
                scope.launch { dragOffset.animateTo(0f, motion.fastSpatial()) }
            },
            onHorizontalDrag = { _, dragAmount ->
                val raw = dragOffset.value
                val damped = if (abs(raw) >= thresholdPx) dragAmount * SWIPE_RUBBER_BAND_FACTOR else dragAmount
                val next = (raw + damped).coerceIn(-maxDragPx, maxDragPx)
                scope.launch { dragOffset.snapTo(next) }
                val crossed = abs(next) >= thresholdPx
                if (crossed && !hasCrossedThreshold()) {
                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                }
                onCrossedChanged(crossed)
            },
        )
    }

@Suppress("LongParameterList")
@Composable
internal fun InboxSwipeBackground(
    isUnread: Boolean,
    isArchivedTab: Boolean,
    dragOffsetPx: () -> Float,
    thresholdPx: Float,
    iconScale: () -> Float,
    rightContainer: Color,
    rightInk: Color,
    leftContainer: Color,
    leftInk: Color,
    modifier: Modifier = Modifier,
) {
    val readLabel = stringResource(if (isUnread) Res.string.inbox_swipe_mark_read else Res.string.inbox_swipe_mark_unread)
    val archiveLabel = stringResource(if (isArchivedTab) Res.string.inbox_swipe_unarchive else Res.string.inbox_swipe_archive)

    Box(
        modifier =
            modifier
                .graphicsLayer {
                    val value = dragOffsetPx()
                    alpha = if (value == 0f) 0f else (abs(value) / thresholdPx).coerceIn(0f, 1f)
                }.drawBehind {
                    drawRect(if (dragOffsetPx() >= 0f) rightContainer else leftContainer)
                }.padding(horizontal = 20.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer { alpha = if (dragOffsetPx() > 0f) 1f else 0f },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(32.dp)
                        .graphicsLayer {
                            val scale = iconScale()
                            scaleX = scale
                            scaleY = scale
                        }.clip(CircleShape)
                        .background(rightInk),
                contentAlignment = Alignment.Center,
            ) {
                KomiIcon(
                    imageVector = if (isUnread) Icons.Filled.DoneAll else Icons.Outlined.Email,
                    contentDescription = null,
                    tint = rightContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
            KomiText(
                text = readLabel,
                role = KomiTextRole.Label,
                color = rightInk,
            )
        }
        Row(
            modifier =
                Modifier
                    .align(Alignment.CenterEnd)
                    .graphicsLayer { alpha = if (dragOffsetPx() < 0f) 1f else 0f },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KomiText(
                text = archiveLabel,
                role = KomiTextRole.Label,
                color = leftInk,
            )
            Box(
                modifier =
                    Modifier
                        .size(32.dp)
                        .graphicsLayer {
                            val scale = iconScale()
                            scaleX = scale
                            scaleY = scale
                        }.clip(CircleShape)
                        .background(leftInk),
                contentAlignment = Alignment.Center,
            ) {
                KomiIcon(
                    imageVector = if (isArchivedTab) Icons.Filled.Restore else Icons.Filled.Folder,
                    contentDescription = null,
                    tint = leftContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
