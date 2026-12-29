package zed.rainxch.core.presentation.personality.model

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import kotlin.concurrent.Volatile
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private const val KEYBOARD_INSTANT_WINDOW_MS = 32L

@Volatile
private var lastKeyboardNavMark: TimeMark? = null

fun markKeyboardNavigation() {
    lastKeyboardNavMark = TimeSource.Monotonic.markNow()
}

fun clearKeyboardNavigation() {
    lastKeyboardNavMark = null
}

// Single-frame window so paired enterTransition and exitTransition reads both resolve to
// instant cuts during a keyboard shortcut without leaking onto later pointer clicks.
fun isKeyboardNavigationInstantActive(): Boolean {
    val mark = lastKeyboardNavMark ?: return false
    return mark.elapsedNow().inWholeMilliseconds <= KEYBOARD_INSTANT_WINDOW_MS
}

// Single motion registry for navigation, segmented switching, and two-pane layout.
// All specs derive from PersonalityMotion tokens and respect MotionLevel.OFF / resizing.
object KomiMotionSpecs {
    private const val SEGMENT_MAX_SLIDE_PX = 36
    private const val SEGMENT_SLIDE_DIVISOR = 12
    private const val DRILL_IN_ENTER_FRACTION = 0.18f
    private const val DRILL_OUT_ENTER_FRACTION = -0.07f
    private const val DRILL_OUT_EXIT_FRACTION = 0.33f
    private const val PREDICTIVE_BACK_TARGET_SCALE = 0.92f
    private const val CENTER_PIVOT = 0.5f

    fun topLevelTabEnter(motion: PersonalityMotion): EnterTransition = fadeIn(animationSpec = motion.fastEffects())

    fun topLevelTabExit(motion: PersonalityMotion): ExitTransition = fadeOut(animationSpec = motion.fastEffects())

    fun segmentedSwitch(
        motion: PersonalityMotion,
        forward: Boolean,
        resizing: Boolean = false,
        preferFade: Boolean = false,
    ): ContentTransform {
        val effects = motion.fastEffects<Float>()
        if (preferFade) {
            return fadeIn(animationSpec = effects) togetherWith fadeOut(animationSpec = effects)
        }
        val spatial = motion.layoutSpatial<IntOffset>(resizing = resizing)
        val sign = if (forward) 1 else -1
        val enter =
            slideInHorizontally(animationSpec = spatial) { fullWidth ->
                minOf(SEGMENT_MAX_SLIDE_PX, (fullWidth / SEGMENT_SLIDE_DIVISOR).coerceAtLeast(0)) * sign
            } + fadeIn(animationSpec = effects)
        val exit =
            slideOutHorizontally(animationSpec = spatial) { fullWidth ->
                -minOf(SEGMENT_MAX_SLIDE_PX, (fullWidth / SEGMENT_SLIDE_DIVISOR).coerceAtLeast(0)) * sign
            } + fadeOut(animationSpec = effects)
        return enter togetherWith exit
    }

    fun drillInEnter(
        motion: PersonalityMotion,
        resizing: Boolean = false,
        preferFade: Boolean = false,
    ): EnterTransition =
        if (preferFade) {
            fadeIn(animationSpec = motion.fastEffects())
        } else {
            slideInHorizontally(animationSpec = motion.layoutSpatial(resizing = resizing)) { fullWidth ->
                (fullWidth * DRILL_IN_ENTER_FRACTION).toInt()
            } + fadeIn(animationSpec = motion.fastEffects())
        }

    fun drillInExit(motion: PersonalityMotion): ExitTransition = fadeOut(animationSpec = motion.fastEffects())

    fun drillOutEnter(
        motion: PersonalityMotion,
        resizing: Boolean = false,
        preferFade: Boolean = false,
    ): EnterTransition =
        if (preferFade) {
            fadeIn(animationSpec = motion.fastEffects())
        } else {
            slideInHorizontally(animationSpec = motion.layoutSpatial(resizing = resizing)) { fullWidth ->
                (fullWidth * DRILL_OUT_ENTER_FRACTION).toInt()
            } + fadeIn(animationSpec = motion.defaultEffects())
        }

    fun drillOutExit(
        motion: PersonalityMotion,
        resizing: Boolean = false,
        preferFade: Boolean = false,
    ): ExitTransition =
        if (preferFade || !motion.animates) {
            fadeOut(animationSpec = motion.fastEffects())
        } else {
            slideOutHorizontally(animationSpec = motion.layoutSpatial(resizing = resizing)) { fullWidth ->
                (fullWidth * DRILL_OUT_EXIT_FRACTION).toInt()
            } +
                scaleOut(
                    targetScale = PREDICTIVE_BACK_TARGET_SCALE,
                    transformOrigin = TransformOrigin(CENTER_PIVOT, CENTER_PIVOT),
                    animationSpec = motion.layoutSpatial(resizing = resizing),
                ) +
                fadeOut(animationSpec = motion.defaultEffects())
        }

    fun predictiveBackEnter(
        motion: PersonalityMotion,
        resizing: Boolean = false,
        preferFade: Boolean = false,
    ): EnterTransition = drillOutEnter(motion, resizing, preferFade)

    fun predictiveBackExit(
        motion: PersonalityMotion,
        resizing: Boolean = false,
        preferFade: Boolean = false,
    ): ExitTransition = drillOutExit(motion, resizing, preferFade)

    fun <T> paneSlide(
        motion: PersonalityMotion,
        resizing: Boolean = false,
    ): FiniteAnimationSpec<T> = motion.layoutSpatial(resizing = resizing)
}
