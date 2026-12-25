package zed.rainxch.core.presentation.components.inputs

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KomiSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val personality = LocalPersonality.current
    val colors = personality.colors
    val isManga = personality is MangaPersonality
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val sliderState = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
    sliderState.value = value
    var lastStepValue by remember(steps, valueRange) { mutableFloatStateOf(value) }
    if (!sliderState.isDragging) {
        lastStepValue = value
    }
    val sliderColors =
        if (isManga) {
            SliderDefaults.colors(
                thumbColor = colors.primary,
                activeTrackColor = colors.primary,
                inactiveTrackColor = colors.surfaceVariant,
                activeTickColor = colors.onPrimary,
                inactiveTickColor = colors.outline,
            )
        } else {
            SliderDefaults.colors()
        }
    Slider(
        state = sliderState,
        onValueChange = { next ->
            if (steps > 0 && next != lastStepValue) {
                lastStepValue = next
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onValueChange(next)
        },
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
        colors = sliderColors,
        interactionSource = interactionSource,
        thumb = {
            SliderDefaults.Thumb(
                interactionSource = interactionSource,
                colors = sliderColors,
                enabled = enabled,
            )
        },
        track = { state ->
            SliderDefaults.Track(
                sliderState = state,
                colors = sliderColors,
                enabled = enabled,
            )
        },
    )
}
