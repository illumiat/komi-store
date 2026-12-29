package zed.rainxch.core.presentation.components.overlays

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.locals.LocalStatusColors
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.personality.classicPersonality
import zed.rainxch.core.presentation.personality.manga.MangaAccent
import zed.rainxch.core.presentation.personality.manga.MangaPaper
import zed.rainxch.core.presentation.personality.manga.decoration.hardShadow
import zed.rainxch.core.presentation.personality.mangaPersonality
import zed.rainxch.core.presentation.personality.model.MotionLevel
import zed.rainxch.core.presentation.personality.utils.PersonalityPreview
import zed.rainxch.core.presentation.status.StatusColors

private val ToastMaxWidth = 440.dp
private val ToastDismissSwipeThreshold = 36.dp
private val ToastPillElevation = 6.dp

@Composable
fun KomiToastHost(
    state: KomiToastState,
    modifier: Modifier = Modifier,
) {
    val isClassic = LocalPersonality.current is ClassicPersonality
    val hostAlignment = if (isClassic) Alignment.TopCenter else Alignment.BottomCenter
    val hostInsets =
        if (isClassic) {
            Modifier.statusBarsPadding().padding(top = 8.dp, start = 16.dp, end = 16.dp)
        } else {
            Modifier.padding(16.dp)
        }
    Box(modifier = modifier.fillMaxSize(), contentAlignment = hostAlignment) {
        Column(
            modifier = Modifier.fillMaxWidth().then(hostInsets),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            state.toasts.forEach { data ->
                key(data.id) {
                    KomiToastItem(data = data, onDismiss = state::dismiss)
                }
            }
        }
    }
}

@Composable
private fun KomiToastItem(
    data: KomiToastData,
    onDismiss: (Long) -> Unit,
) {
    val personality = LocalPersonality.current
    val motionOff = personality.motion.level == MotionLevel.OFF
    val durationMillis = data.durationMillis ?: if (data.actionLabel != null) 6000L else 4000L

    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val progress = remember { Animatable(1f) }

    var leaving by remember { mutableStateOf(false) }
    val visibleState = remember { MutableTransitionState(false) }
    LaunchedEffect(Unit) { visibleState.targetState = true }

    val beginClose =
        remember {
            {
                leaving = true
                visibleState.targetState = false
            }
        }

    LaunchedEffect(leaving, visibleState.isIdle) {
        if (leaving && visibleState.isIdle && !visibleState.currentState) onDismiss(data.id)
    }

    LaunchedEffect(hovered, data.persistent, visibleState.targetState) {
        if (data.persistent || !visibleState.targetState) return@LaunchedEffect
        if (hovered) {
            progress.stop()
        } else {
            val remaining = (progress.value * durationMillis).toInt().coerceAtLeast(0)
            progress.animateTo(targetValue = 0f, animationSpec = tween(remaining, easing = LinearEasing))
            beginClose()
        }
    }

    val isClassic = personality is ClassicPersonality
    AnimatedVisibility(
        visibleState = visibleState,
        enter =
            if (motionOff) {
                EnterTransition.None
            } else {
                slideInVertically(personality.motion.defaultSpatial()) { if (isClassic) -it else it } +
                    fadeIn(personality.motion.fastEffects()) +
                    scaleIn(initialScale = if (isClassic) 0.94f else 0.96f)
            },
        exit =
            if (motionOff) {
                ExitTransition.None
            } else {
                slideOutVertically(personality.motion.fastSpatial()) { if (isClassic) -it else it / 3 } +
                    fadeOut(personality.motion.fastEffects())
            },
    ) {
        KomiToastSurface(
            data = data,
            progress = { progress.value },
            interaction = interaction,
            onClose = beginClose,
        )
    }
}

@Composable
private fun KomiToastSurface(
    data: KomiToastData,
    progress: () -> Float,
    interaction: MutableInteractionSource,
    onClose: () -> Unit,
) {
    when (val personality = LocalPersonality.current) {
        is MangaPersonality -> MangaToastPanel(personality, data, progress, interaction, onClose)
        is ClassicPersonality -> ClassicToastPanel(data, interaction, onClose)
    }
}

@Composable
private fun MangaToastPanel(
    personality: MangaPersonality,
    data: KomiToastData,
    progress: () -> Float,
    interaction: MutableInteractionSource,
    onClose: () -> Unit,
) {
    val colors = personality.colors
    val status = LocalStatusColors.current
    val accent = colors.primary
    val cue = toneCue(data.tone, status, accent, colors.onSurface)
    val cueOn = if (data.tone == KomiToastTone.Info) colors.background else colors.onError
    val barColor = if (data.tone == KomiToastTone.Default) accent else cue
    val showEmblem = data.tone != KomiToastTone.Default
    val hasAction = data.actionLabel != null
    val showX = data.dismissible ?: !hasAction
    val motionFull = personality.motion.level == MotionLevel.FULL

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .widthIn(max = ToastMaxWidth)
                .hoverable(interaction)
                .hardShadow(DpOffset(5.dp, 5.dp), colors.shadow)
                .background(colors.surface)
                .border(3.dp, colors.outline),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                if (showEmblem) {
                    Box(
                        modifier =
                            Modifier
                                .size(30.dp)
                                .rotate(-4f)
                                .background(cue)
                                .border(2.5.dp, colors.outline),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = toneIcon(data.tone),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = cueOn,
                        )
                    }
                }
                KomiText(
                    text = data.message,
                    modifier = Modifier.weight(1f),
                    role = KomiTextRole.Body,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (hasAction) {
                    KomiText(
                        text = data.actionLabel,
                        modifier =
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                data.onAction?.invoke()
                                onClose()
                            },
                        role = KomiTextRole.Label,
                        color = accent,
                    )
                }
                if (showX) {
                    Box(
                        modifier =
                            Modifier
                                .size(26.dp)
                                .background(colors.background)
                                .border(2.dp, colors.outline)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onClose,
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss",
                            modifier = Modifier.size(13.dp),
                            tint = colors.onSurface,
                        )
                    }
                }
            }

            if (!data.persistent) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .graphicsLayer {
                                scaleX = progress()
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            }.background(barColor),
                )
            }
        }

        if (motionFull && data.sfx != null) {
            SfxKicker(
                text = data.sfx,
                color = cue,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 10.dp),
            )
        }
    }
}

@Composable
private fun SfxKicker(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val personality = LocalPersonality.current
    val scaleAnim = remember { Animatable(0.4f) }
    val alphaAnim = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val motion = personality.motion
    LaunchedEffect(Unit) {
        scope.launch {
            alphaAnim.animateTo(1f, motion.short())
            alphaAnim.animateTo(0f, motion.long(delayMillis = motion.mediumMs))
        }
        scaleAnim.animateTo(1.15f, motion.short())
        scaleAnim.animateTo(1f, motion.short())
    }
    Text(
        text = text,
        modifier =
            modifier.graphicsLayer {
                scaleX = scaleAnim.value
                scaleY = scaleAnim.value
                alpha = alphaAnim.value
                rotationZ = -8f
            },
        // A comic sound effect, so it stays in Anton; buttons no longer are.
        style = personality.type.sectionTitle,
        color = color,
    )
}

// MD 3E Top Floating Pill that clears bottom KomiTabCard and floating action bar.
// Vertical drag consumes only upward motion so action taps remain unobstructed.
@Composable
private fun ClassicToastPanel(
    data: KomiToastData,
    interaction: MutableInteractionSource,
    onClose: () -> Unit,
) {
    val personality = LocalPersonality.current
    val colors = personality.colors
    val status = LocalStatusColors.current
    val hasAction = data.actionLabel != null
    val showX = data.dismissible ?: !hasAction
    val toneTint = toneTintOrNull(data.tone, status) ?: colors.primary
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { ToastDismissSwipeThreshold.toPx() }
    val dragOffsetY = remember(data.id) { Animatable(0f) }

    Surface(
        modifier =
            Modifier
                .hoverable(interaction)
                .widthIn(max = ToastMaxWidth)
                .graphicsLayer { translationY = dragOffsetY.value }
                .pointerInput(data.id) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (dragOffsetY.value <= -dismissThresholdPx) {
                                onClose()
                            } else {
                                scope.launch { dragOffsetY.animateTo(0f, personality.motion.fastSpatial()) }
                            }
                        },
                        onDragCancel = {
                            scope.launch { dragOffsetY.animateTo(0f, personality.motion.fastSpatial()) }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            if (dragAmount < 0f || dragOffsetY.value < 0f) {
                                change.consume()
                                val next = (dragOffsetY.value + dragAmount).coerceAtMost(0f)
                                scope.launch { dragOffsetY.snapTo(next) }
                            }
                        },
                    )
                },
        shape = CircleShape,
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        shadowElevation = ToastPillElevation,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = if (hasAction || showX) 6.dp else 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = toneIcon(data.tone),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = toneTint,
            )
            KomiText(
                text = data.message,
                role = KomiTextRole.Body,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (hasAction) {
                TextButton(
                    onClick = {
                        data.onAction?.invoke()
                        onClose()
                    },
                ) {
                    KomiText(
                        text = data.actionLabel,
                        role = KomiTextRole.LabelLarge,
                        color = colors.primary,
                        maxLines = 1,
                    )
                }
            }
            if (showX) {
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss",
                        modifier = Modifier.size(16.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun toneCue(
    tone: KomiToastTone,
    status: StatusColors,
    accent: Color,
    ink: Color,
): Color =
    when (tone) {
        KomiToastTone.Default -> accent
        KomiToastTone.Success -> status.statusReady
        KomiToastTone.Warning -> status.statusWarning
        KomiToastTone.Danger -> status.statusError
        KomiToastTone.Info -> ink
    }

private fun toneTintOrNull(
    tone: KomiToastTone,
    status: StatusColors,
): Color? =
    when (tone) {
        KomiToastTone.Default -> null
        KomiToastTone.Success -> status.statusReady
        KomiToastTone.Warning -> status.statusWarning
        KomiToastTone.Danger -> status.statusError
        KomiToastTone.Info -> null
    }

private fun toneIcon(tone: KomiToastTone): ImageVector =
    when (tone) {
        KomiToastTone.Success -> Icons.Default.Check
        KomiToastTone.Warning -> Icons.Default.Warning
        KomiToastTone.Danger -> Icons.Default.Close
        KomiToastTone.Info -> Icons.Default.Info
        KomiToastTone.Default -> Icons.Default.Info
    }

@Composable
private fun PreviewToastStack() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val interaction = remember { MutableInteractionSource() }
        KomiToastSurface(
            data = KomiToastData(id = 1, message = "Link copied to clipboard."),
            progress = { 0.7f },
            interaction = interaction,
            onClose = {},
        )
        KomiToastSurface(
            data = KomiToastData(id = 2, message = "immich v2.7.5 installed.", tone = KomiToastTone.Success),
            progress = { 0.45f },
            interaction = interaction,
            onClose = {},
        )
        KomiToastSurface(
            data =
                KomiToastData(
                    id = 3,
                    message = "Update available for jellyfin.",
                    tone = KomiToastTone.Info,
                    actionLabel = "Update",
                    onAction = {},
                ),
            progress = { 0.85f },
            interaction = interaction,
            onClose = {},
        )
        KomiToastSurface(
            data = KomiToastData(id = 4, message = "Download failed.", tone = KomiToastTone.Danger, actionLabel = "Retry", onAction = {}),
            progress = { 0.3f },
            interaction = interaction,
            onClose = {},
        )
    }
}

@Preview
@Composable
private fun KomiToastMangaPreview() {
    PersonalityPreview(mangaPersonality()) { PreviewToastStack() }
}

@Preview
@Composable
private fun KomiToastMangaNightPreview() {
    PersonalityPreview(mangaPersonality(paper = MangaPaper.NIGHT, accent = MangaAccent.SUN)) { PreviewToastStack() }
}

@Preview
@Composable
private fun KomiToastClassicPreview() {
    PersonalityPreview(classicPersonality()) { PreviewToastStack() }
}
