package zed.rainxch.core.presentation.personality.classic

import zed.rainxch.core.presentation.personality.model.KomiSpring
import zed.rainxch.core.presentation.personality.model.MotionLevel
import zed.rainxch.core.presentation.personality.model.PersonalityMotion

internal fun classicMotion(level: MotionLevel): PersonalityMotion =
    when (level) {
        MotionLevel.FULL -> classicMotion(level, shortMs = 150, mediumMs = 300, longMs = 500)
        MotionLevel.SUBTLE -> classicMotion(level, shortMs = 100, mediumMs = 200, longMs = 350)
        MotionLevel.OFF -> classicMotion(level, shortMs = 0, mediumMs = 0, longMs = 0)
    }

// Material 3 Expressive's motion scheme: spatial springs overshoot a little, layout springs stay
// critically damped, effects never overshoot, and ambient duration stays non-zero.
private fun classicMotion(
    level: MotionLevel,
    shortMs: Int,
    mediumMs: Int,
    longMs: Int,
): PersonalityMotion =
    PersonalityMotion(
        level = level,
        fastSpatialSpring = KomiSpring(dampingRatio = 0.6f, stiffness = 800f),
        defaultSpatialSpring = KomiSpring(dampingRatio = 0.8f, stiffness = 380f),
        bouncySpatialSpring = KomiSpring(dampingRatio = 0.5f, stiffness = 200f),
        layoutSpatialSpring = KomiSpring(dampingRatio = 1f, stiffness = 420f),
        fastEffectsSpring = KomiSpring(dampingRatio = 1f, stiffness = 3800f),
        defaultEffectsSpring = KomiSpring(dampingRatio = 1f, stiffness = 1600f),
        slowEffectsSpring = KomiSpring(dampingRatio = 1f, stiffness = 800f),
        shortMs = shortMs,
        mediumMs = mediumMs,
        longMs = longMs,
        ambientMs = 1200,
    )
