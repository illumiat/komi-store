package zed.rainxch.core.presentation.components.feedback

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import zed.rainxch.core.presentation.components.adaptive.rememberPreferFadeNavigation
import zed.rainxch.core.presentation.components.progress.KomiTonalSkeletonCard
import zed.rainxch.core.presentation.locals.LocalIsContinuousResizing
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.model.KomiMotionSpecs

private const val VALUE_POP_SCALE = 0.86f
private const val DEFAULT_ASYNC_LOADING_DELAY_MS = 150L

@Immutable
sealed interface KomiStateSwitchMode {
    @Immutable
    data class Segment(
        val forward: Boolean,
    ) : KomiStateSwitchMode

    @Immutable
    data object StageFade : KomiStateSwitchMode

    @Immutable
    data object ValuePop : KomiStateSwitchMode
}

// Single state-switching slot replacing raw AnimatedContent / Crossfade across feature modules.
@Composable
fun <T> KomiStateSwitchSlot(
    targetState: T,
    modifier: Modifier = Modifier,
    mode: KomiStateSwitchMode = KomiStateSwitchMode.StageFade,
    contentKey: (T) -> Any? = { it },
    content: @Composable (T) -> Unit,
) {
    val motion = LocalPersonality.current.motion
    val isResizing = LocalIsContinuousResizing.current
    val preferFade = rememberPreferFadeNavigation()

    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        contentKey = contentKey,
        transitionSpec = {
            when (mode) {
                is KomiStateSwitchMode.Segment -> {
                    KomiMotionSpecs.segmentedSwitch(
                        motion = motion,
                        forward = mode.forward,
                        resizing = isResizing,
                        preferFade = preferFade,
                    )
                }

                KomiStateSwitchMode.StageFade -> {
                    fadeIn(animationSpec = motion.fastEffects()) togetherWith
                        fadeOut(animationSpec = motion.fastEffects())
                }

                KomiStateSwitchMode.ValuePop -> {
                    (
                        scaleIn(animationSpec = motion.fastSpatial(), initialScale = VALUE_POP_SCALE) +
                            fadeIn(animationSpec = motion.fastEffects())
                    ) togetherWith (
                        scaleOut(animationSpec = motion.fastEffects(), targetScale = VALUE_POP_SCALE) +
                            fadeOut(animationSpec = motion.fastEffects())
                    )
                }
            }
        },
        label = "komi-state-switch",
    ) { state ->
        content(state)
    }
}

// Async loading slot with a 150ms anti-flash gate: cache hits resolve without flashing a
// spinner, while slower loads show a tonal skeleton and hand off smoothly via StageFade.
@Composable
fun <T> KomiAsyncStateSlot(
    isLoading: Boolean,
    state: T,
    modifier: Modifier = Modifier,
    loadingDelayMs: Long = DEFAULT_ASYNC_LOADING_DELAY_MS,
    skeleton: @Composable () -> Unit = { KomiTonalSkeletonCard() },
    content: @Composable (T) -> Unit,
) {
    var showSkeleton by remember { mutableStateOf(false) }

    LaunchedEffect(isLoading, loadingDelayMs) {
        if (!isLoading) {
            showSkeleton = false
        } else if (loadingDelayMs <= 0L) {
            showSkeleton = true
        } else {
            delay(loadingDelayMs)
            showSkeleton = true
        }
    }

    KomiStateSwitchSlot(
        targetState = showSkeleton,
        modifier = modifier,
        mode = KomiStateSwitchMode.StageFade,
    ) { loadingVisible ->
        if (loadingVisible) {
            skeleton()
        } else {
            content(state)
        }
    }
}
