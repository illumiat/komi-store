package zed.rainxch.core.presentation.components.overlays

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import zed.rainxch.core.presentation.locals.LocalPersonality

private const val DIALOG_ENTER_INITIAL_SCALE = 0.94f
private const val DIALOG_EXIT_TARGET_SCALE = 0.96f

// Provided by every modal overlay host (KomiSheet, KomiDialog, KomiAdaptiveOverlay, KomiImageLightbox)
// so buttons and action rows inside overlays run the paired exit animation before unmounting.
val LocalOverlayDismiss = staticCompositionLocalOf<(() -> Unit)?> { null }

// Runs a follow-up action cleanly after the host finishes its paired exit animation, while
// blocking re-entrant clicks during the exit transition.
val LocalOverlayDismissWithAction = staticCompositionLocalOf<((() -> Unit) -> Unit)?> { null }

@Composable
fun rememberOverlayDismiss(fallback: () -> Unit): () -> Unit {
    val hostDismiss = LocalOverlayDismiss.current
    val currentFallback by rememberUpdatedState(fallback)
    return remember(hostDismiss) {
        {
            if (hostDismiss != null) {
                hostDismiss()
            } else {
                currentFallback()
            }
        }
    }
}

@Composable
fun rememberOverlayDismissWithAction(fallbackDismiss: () -> Unit): ((() -> Unit) -> Unit) {
    val hostDismissWithAction = LocalOverlayDismissWithAction.current
    val hostDismiss = LocalOverlayDismiss.current
    val currentFallback by rememberUpdatedState(fallbackDismiss)
    return remember(hostDismissWithAction, hostDismiss) {
        { action ->
            when {
                hostDismissWithAction != null -> {
                    hostDismissWithAction(action)
                }

                hostDismiss != null -> {
                    action()
                    hostDismiss()
                }

                else -> {
                    action()
                    currentFallback()
                }
            }
        }
    }
}

// Pure state machine coordinating single-shot idempotent exit, re-entrancy blocking while
// closing, and synchronous zero-frame teardown when animations are disabled.
@Stable
internal class OverlayExitController(
    private val animates: Boolean,
    private val onDismiss: () -> Unit,
) {
    var isClosing: Boolean by mutableStateOf(false)
        private set

    var isDismissed: Boolean = false
        private set

    private var pendingAction: (() -> Unit)? = null

    // Returns true when the host should run its animated exit; false when already closing,
    // already dismissed, or synchronously completed in reduced-motion mode.
    fun requestDismiss(afterHidden: () -> Unit = {}): Boolean {
        if (isDismissed || isClosing) return false
        isClosing = true
        return if (!animates) {
            finishOnce(afterHidden)
            false
        } else {
            pendingAction = afterHidden
            true
        }
    }

    fun onExitAnimationFinished() {
        val action = pendingAction
        pendingAction = null
        finishOnce(action)
    }

    fun onHostDismissed() {
        val action = pendingAction
        pendingAction = null
        isClosing = true
        finishOnce(action)
    }

    private fun finishOnce(action: (() -> Unit)?) {
        if (isDismissed) return
        isDismissed = true
        action?.invoke()
        onDismiss()
    }
}

internal data class SheetDismissHost(
    val dismiss: () -> Unit,
    val dismissWithAction: (() -> Unit) -> Unit,
    val onSheetDismissRequest: () -> Unit,
    val isClosing: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberSheetDismissHost(
    sheetState: SheetState,
    animates: Boolean,
    onDismiss: () -> Unit,
): SheetDismissHost {
    val scope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val controller = remember(animates) { OverlayExitController(animates) { currentOnDismiss() } }
    val dismissWithAction: (() -> Unit) -> Unit =
        remember(controller, sheetState, scope) {
            { afterHidden ->
                if (controller.requestDismiss(afterHidden)) {
                    scope.launch {
                        try {
                            sheetState.hide()
                        } finally {
                            controller.onExitAnimationFinished()
                        }
                    }
                }
            }
        }
    val dismiss: () -> Unit = remember(dismissWithAction) { { dismissWithAction {} } }
    val onSheetDismissRequest: () -> Unit = remember(controller) { { controller.onHostDismissed() } }
    return SheetDismissHost(
        dismiss = dismiss,
        dismissWithAction = dismissWithAction,
        onSheetDismissRequest = onSheetDismissRequest,
        isClosing = controller.isClosing,
    )
}

@Stable
internal class DialogDismissHost(
    val dismiss: () -> Unit,
    val dismissWithAction: (() -> Unit) -> Unit,
    val visibleState: MutableTransitionState<Boolean>,
    private val controller: OverlayExitController,
) {
    val isClosing: Boolean get() = controller.isClosing
}

@Composable
internal fun rememberDialogDismissHost(onDismiss: () -> Unit): DialogDismissHost {
    val motion = LocalPersonality.current.motion
    val animates = motion.animates
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val controller = remember(animates) { OverlayExitController(animates) { currentOnDismiss() } }
    val visibleState = remember(animates) { MutableTransitionState(!animates) }

    LaunchedEffect(visibleState, animates) {
        if (animates && !controller.isClosing) {
            visibleState.targetState = true
        }
    }

    LaunchedEffect(controller.isClosing, visibleState.isIdle, visibleState.currentState) {
        if (controller.isClosing && visibleState.isIdle && !visibleState.currentState) {
            controller.onExitAnimationFinished()
        }
    }

    val dismissWithAction: (() -> Unit) -> Unit =
        remember(controller, visibleState) {
            { afterHidden ->
                if (controller.requestDismiss(afterHidden)) {
                    visibleState.targetState = false
                }
            }
        }
    val dismiss: () -> Unit = remember(dismissWithAction) { { dismissWithAction {} } }
    return remember(dismiss, dismissWithAction, visibleState, controller) {
        DialogDismissHost(
            dismiss = dismiss,
            dismissWithAction = dismissWithAction,
            visibleState = visibleState,
            controller = controller,
        )
    }
}

@Composable
internal fun OverlayDialogTransitionHost(
    host: DialogDismissHost,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val motion = LocalPersonality.current.motion
    val animates = motion.animates

    CompositionLocalProvider(
        LocalOverlayDismiss provides host.dismiss,
        LocalOverlayDismissWithAction provides host.dismissWithAction,
    ) {
        AnimatedVisibility(
            visibleState = host.visibleState,
            modifier = modifier,
            enter =
                if (animates) {
                    scaleIn(
                        animationSpec = motion.defaultSpatial(),
                        initialScale = DIALOG_ENTER_INITIAL_SCALE,
                        transformOrigin = TransformOrigin.Center,
                    ) + fadeIn(animationSpec = motion.fastEffects())
                } else {
                    EnterTransition.None
                },
            exit =
                if (animates) {
                    scaleOut(
                        animationSpec = motion.fastEffects(),
                        targetScale = DIALOG_EXIT_TARGET_SCALE,
                        transformOrigin = TransformOrigin.Center,
                    ) + fadeOut(animationSpec = motion.fastEffects())
                } else {
                    ExitTransition.None
                },
        ) {
            Box(modifier = Modifier.blockOverlayInputWhileClosing(host.isClosing)) {
                content()
            }
        }
    }
}

internal fun Modifier.blockOverlayInputWhileClosing(isClosing: Boolean): Modifier =
    if (isClosing) {
        pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent().changes.forEach { it.consume() }
                }
            }
        }
    } else {
        this
    }
