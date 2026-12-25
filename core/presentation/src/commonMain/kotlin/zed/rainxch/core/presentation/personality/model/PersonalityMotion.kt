package zed.rainxch.core.presentation.personality.model

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable

@Immutable
data class KomiSpring(
    val dampingRatio: Float,
    val stiffness: Float,
)

// Spatial springs move and resize things and may overshoot; effects springs fade and
// recolor and never do. Layout spatial springs stay critically damped (1.0f) to avoid
// container jitter during width/fold transitions.
@Immutable
data class PersonalityMotion(
    val level: MotionLevel,
    val fastSpatialSpring: KomiSpring,
    val defaultSpatialSpring: KomiSpring,
    val bouncySpatialSpring: KomiSpring,
    val layoutSpatialSpring: KomiSpring,
    val fastEffectsSpring: KomiSpring,
    val defaultEffectsSpring: KomiSpring,
    val slowEffectsSpring: KomiSpring,
    val shortMs: Int,
    val mediumMs: Int,
    val longMs: Int,
    val ambientMs: Int,
) {
    val animates: Boolean get() = level != MotionLevel.OFF

    fun <T> fastSpatial(): FiniteAnimationSpec<T> = fastSpatialSpring.spec(animates)

    fun <T> defaultSpatial(): FiniteAnimationSpec<T> = defaultSpatialSpring.spec(animates)

    // A press or a swap that should feel alive: softer and springier than fastSpatial.
    fun <T> bouncySpatial(): FiniteAnimationSpec<T> = bouncySpatialSpring.spec(animates)

    fun <T> fastEffects(): FiniteAnimationSpec<T> = fastEffectsSpring.spec(animates)

    fun <T> defaultEffects(): FiniteAnimationSpec<T> = defaultEffectsSpring.spec(animates)

    fun <T> slowEffects(): FiniteAnimationSpec<T> = slowEffectsSpring.spec(animates)

    fun <T> short(
        delayMillis: Int = 0,
        easing: Easing = FastOutSlowInEasing,
    ): FiniteAnimationSpec<T> = if (animates) tween(shortMs, delayMillis, easing) else snap()

    fun <T> medium(
        delayMillis: Int = 0,
        easing: Easing = FastOutSlowInEasing,
    ): FiniteAnimationSpec<T> = if (animates) tween(mediumMs, delayMillis, easing) else snap()

    fun <T> long(
        delayMillis: Int = 0,
        easing: Easing = FastOutSlowInEasing,
    ): FiniteAnimationSpec<T> = if (animates) tween(longMs, delayMillis, easing) else snap()

    // For looping decoration (pulses, shimmer): always returns a non-zero TweenSpec so
    // infiniteRepeatable never divides by zero; callers stop loops when !animates.
    fun <T> ambient(easing: Easing = FastOutSlowInEasing): TweenSpec<T> = tween(ambientMs.coerceAtLeast(1), easing = easing)
}

// Critically damped layout transition (1.0f damping); snaps while resizing or in OFF mode.
fun <T> PersonalityMotion.layoutSpatial(resizing: Boolean = false): FiniteAnimationSpec<T> =
    if (!animates || resizing) {
        snap()
    } else {
        spring(dampingRatio = 1f, stiffness = layoutSpatialSpring.stiffness)
    }

private fun <T> KomiSpring.spec(animates: Boolean): FiniteAnimationSpec<T> =
    if (animates) spring(dampingRatio = dampingRatio, stiffness = stiffness) else snap()
