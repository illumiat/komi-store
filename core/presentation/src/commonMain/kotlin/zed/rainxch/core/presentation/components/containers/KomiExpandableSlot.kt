package zed.rainxch.core.presentation.components.containers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.icons.filled.ExpandMore
import zed.rainxch.core.presentation.locals.LocalIsContinuousResizing
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.personality.classic.KomiPressScaleTier
import zed.rainxch.core.presentation.personality.classic.classicPressScale
import zed.rainxch.core.presentation.personality.model.PersonalityMotion
import zed.rainxch.core.presentation.personality.model.layoutSpatial

private const val CHEVRON_COLLAPSED_DEG = 0f
private const val CHEVRON_EXPANDED_DEG = 180f
private const val BADGE_INITIAL_SCALE = 0.85f

// Single-clock accordion slot: header chevron rotation and body expand/collapse read the same
// updateTransition(expanded) with critically damped layoutSpatial (1.0f) and fastEffects.
@Composable
fun KomiExpandableSlot(
    expanded: Boolean,
    header: @Composable (chevronDegrees: () -> Float) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val motion = LocalPersonality.current.motion
    val isResizing = LocalIsContinuousResizing.current
    val transition = updateTransition(targetState = expanded, label = "komi-expandable")
    val chevronRotation =
        transition.animateFloat(
            transitionSpec = { motion.layoutSpatial(resizing = isResizing) },
            label = "komi-expandable-chevron",
        ) { isOpen ->
            if (isOpen) CHEVRON_EXPANDED_DEG else CHEVRON_COLLAPSED_DEG
        }

    Column(modifier = modifier.fillMaxWidth()) {
        header { chevronRotation.value }
        transition.AnimatedVisibility(
            visible = { isOpen -> isOpen },
            enter =
                expandVertically(
                    animationSpec = motion.layoutSpatial(resizing = isResizing),
                    expandFrom = Alignment.Top,
                ) + fadeIn(animationSpec = motion.fastEffects()),
            exit =
                shrinkVertically(
                    animationSpec = motion.layoutSpatial(resizing = isResizing),
                    shrinkTowards = Alignment.Top,
                ) + fadeOut(animationSpec = motion.fastEffects()),
        ) {
            content()
        }
    }
}

// Standard expandable row built on KomiExpandableSlot with draw-phase chevron rotation and
// Tile-tier press feedback.
@Suppress("LongParameterList")
@Composable
fun KomiExpandableRow(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val personality = LocalPersonality.current
    val isManga = personality is MangaPersonality
    val colors = personality.colors
    val interaction = remember { MutableInteractionSource() }
    val pressScale =
        if (!isManga) {
            Modifier.classicPressScale(
                interactionSource = interaction,
                motion = personality.motion,
                tier = KomiPressScaleTier.Tile,
            )
        } else {
            Modifier
        }

    KomiExpandableSlot(
        expanded = expanded,
        modifier = modifier,
        header = { chevronDegrees ->
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(pressScale)
                        .clickable(
                            interactionSource = interaction,
                            indication = if (isManga) null else LocalIndication.current,
                            onClick = onToggle,
                        ).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    KomiText(
                        text = title,
                        role = KomiTextRole.ItemTitle,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        KomiText(
                            text = subtitle,
                            role = KomiTextRole.Caption,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                trailing?.invoke()
                Icon(
                    imageVector = Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier =
                        Modifier
                            .size(20.dp)
                            .graphicsLayer { rotationZ = chevronDegrees() },
                )
            }
        },
        content = content,
    )
}

@Immutable
enum class KomiPresenceMode {
    VerticalExpand,
    ScaleBadge,
    FadeOnly,
    TopBanner,
}

// Single presence slot for conditional panels, banners, and badges across feature modules.
@Composable
fun KomiPresenceSlot(
    visible: Boolean,
    modifier: Modifier = Modifier,
    mode: KomiPresenceMode = KomiPresenceMode.VerticalExpand,
    content: @Composable () -> Unit,
) {
    val motion = LocalPersonality.current.motion
    val isResizing = LocalIsContinuousResizing.current
    val enter =
        when (mode) {
            KomiPresenceMode.VerticalExpand -> {
                expandVertically(
                    animationSpec = motion.layoutSpatial(resizing = isResizing),
                    expandFrom = Alignment.Top,
                ) + fadeIn(animationSpec = motion.fastEffects())
            }

            KomiPresenceMode.ScaleBadge -> {
                scaleIn(
                    animationSpec = motion.fastSpatial(),
                    initialScale = BADGE_INITIAL_SCALE,
                ) + fadeIn(animationSpec = motion.fastEffects())
            }

            KomiPresenceMode.FadeOnly -> {
                fadeIn(animationSpec = motion.fastEffects())
            }

            KomiPresenceMode.TopBanner -> {
                slideInVertically(animationSpec = motion.layoutSpatial(resizing = isResizing)) { -it } +
                    fadeIn(animationSpec = motion.fastEffects())
            }
        }
    val exit =
        when (mode) {
            KomiPresenceMode.VerticalExpand -> {
                shrinkVertically(
                    animationSpec = motion.layoutSpatial(resizing = isResizing),
                    shrinkTowards = Alignment.Top,
                ) + fadeOut(animationSpec = motion.fastEffects())
            }

            KomiPresenceMode.ScaleBadge -> {
                scaleOut(
                    animationSpec = motion.fastEffects(),
                    targetScale = BADGE_INITIAL_SCALE,
                ) + fadeOut(animationSpec = motion.fastEffects())
            }

            KomiPresenceMode.FadeOnly -> {
                fadeOut(animationSpec = motion.fastEffects())
            }

            KomiPresenceMode.TopBanner -> {
                slideOutVertically(animationSpec = motion.layoutSpatial(resizing = isResizing)) { -it } +
                    fadeOut(animationSpec = motion.fastEffects())
            }
        }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = enter,
        exit = exit,
    ) {
        content()
    }
}

fun LazyItemScope.komiAnimateItem(
    modifier: Modifier = Modifier,
    motion: PersonalityMotion,
    isResizing: Boolean = false,
): Modifier =
    modifier.animateItem(
        fadeInSpec = motion.fastEffects(),
        placementSpec = motion.layoutSpatial(resizing = isResizing),
        fadeOutSpec = motion.fastEffects(),
    )

@Composable
fun LazyItemScope.komiAnimateItem(modifier: Modifier = Modifier): Modifier {
    val motion = LocalPersonality.current.motion
    val isResizing = LocalIsContinuousResizing.current
    return komiAnimateItem(modifier = modifier, motion = motion, isResizing = isResizing)
}
