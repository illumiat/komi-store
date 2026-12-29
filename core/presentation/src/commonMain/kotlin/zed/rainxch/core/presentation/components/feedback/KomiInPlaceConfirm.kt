package zed.rainxch.core.presentation.components.feedback

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import zed.rainxch.core.presentation.icons.filled.ContentCopy
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.personality.classic.KomiPressScaleTier
import zed.rainxch.core.presentation.personality.classic.classicPressScale

const val DEFAULT_IN_PLACE_CONFIRM_HOLD_MS = 1_400L

// Pure coroutine-backed hold timer for in-place control confirmations (Copy -> Check -> Copy).
@Stable
class InPlaceConfirmState(
    private val holdMs: Long = DEFAULT_IN_PLACE_CONFIRM_HOLD_MS,
) {
    var confirmed: Boolean by mutableStateOf(false)
        private set

    private var resetJob: Job? = null

    fun trigger(scope: CoroutineScope) {
        resetJob?.cancel()
        confirmed = true
        resetJob =
            scope.launch {
                if (holdMs > 0L) {
                    delay(holdMs)
                }
                confirmed = false
            }
    }

    fun reset() {
        resetJob?.cancel()
        resetJob = null
        confirmed = false
    }
}

@Composable
fun rememberInPlaceConfirmState(holdMs: Long = DEFAULT_IN_PLACE_CONFIRM_HOLD_MS): InPlaceConfirmState =
    remember(holdMs) { InPlaceConfirmState(holdMs = holdMs) }

@Composable
fun KomiInPlaceConfirm(
    confirmed: Boolean,
    idleContent: @Composable () -> Unit,
    confirmedContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    KomiStateSwitchSlot(
        targetState = confirmed,
        modifier = modifier,
        mode = KomiStateSwitchMode.ValuePop,
    ) { isConfirmed ->
        if (isConfirmed) confirmedContent() else idleContent()
    }
}

// Icon button that confirms actions (such as Copy) directly on the trigger control via a
// brief Check morph and Confirm haptic instead of bouncing eye focus to a corner toast.
@Suppress("LongParameterList")
@Composable
fun KomiInPlaceConfirmIconButton(
    onAction: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    idleIcon: ImageVector = Icons.Filled.ContentCopy,
    confirmedIcon: ImageVector = Icons.Default.Check,
    confirmedContentDescription: String = contentDescription,
    tint: Color = Color.Unspecified,
    confirmedTint: Color = Color.Unspecified,
    holdMs: Long = DEFAULT_IN_PLACE_CONFIRM_HOLD_MS,
) {
    val personality = LocalPersonality.current
    val isManga = personality is MangaPersonality
    val colors = personality.colors
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val state = rememberInPlaceConfirmState(holdMs = holdMs)
    val interaction = remember { MutableInteractionSource() }
    val resolvedIdleTint = if (tint == Color.Unspecified) colors.onSurfaceVariant else tint
    val resolvedConfirmedTint = if (confirmedTint == Color.Unspecified) colors.primary else confirmedTint
    val pressScale =
        if (!isManga) {
            Modifier.classicPressScale(
                interactionSource = interaction,
                motion = personality.motion,
                tier = KomiPressScaleTier.Compact,
            )
        } else {
            Modifier
        }

    IconButton(
        onClick = {
            onAction()
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            state.trigger(scope)
        },
        interactionSource = interaction,
        modifier = modifier.then(pressScale),
    ) {
        KomiInPlaceConfirm(
            confirmed = state.confirmed,
            idleContent = {
                Icon(
                    imageVector = idleIcon,
                    contentDescription = contentDescription,
                    tint = resolvedIdleTint,
                    modifier = Modifier.size(20.dp),
                )
            },
            confirmedContent = {
                Icon(
                    imageVector = confirmedIcon,
                    contentDescription = confirmedContentDescription,
                    tint = resolvedConfirmedTint,
                    modifier = Modifier.size(20.dp),
                )
            },
        )
    }
}
