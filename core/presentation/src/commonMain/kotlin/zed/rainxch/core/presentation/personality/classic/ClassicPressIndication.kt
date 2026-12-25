package zed.rainxch.core.presentation.personality.classic

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import zed.rainxch.core.presentation.personality.model.PersonalityMotion

private const val CLASSIC_PRESSED_SCALE = 0.975f

// Draw-phase-only press scale (0 Composition, 0 Layout) mounted outside the surface fill/border
// so the entire card scales uniformly while preserving Material3's inner ripple indication.
internal fun Modifier.classicPressScale(
    interactionSource: InteractionSource,
    motion: PersonalityMotion,
): Modifier = this then ClassicPressScaleElement(interactionSource = interactionSource, motion = motion)

private data class ClassicPressScaleElement(
    val interactionSource: InteractionSource,
    val motion: PersonalityMotion,
) : ModifierNodeElement<ClassicPressScaleNode>() {
    override fun create(): ClassicPressScaleNode = ClassicPressScaleNode(interactionSource = interactionSource, motion = motion)

    override fun update(node: ClassicPressScaleNode) {
        node.updateParams(interactionSource = interactionSource, motion = motion)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "classicPressScale"
    }
}

private class ClassicPressScaleNode(
    private var interactionSource: InteractionSource,
    private var motion: PersonalityMotion,
) : Modifier.Node(),
    DrawModifierNode {
    private val scaleAnim = Animatable(1f)
    private var observeJob: Job? = null
    private var animJob: Job? = null

    override fun onAttach() {
        observeInteractions()
    }

    override fun onDetach() {
        observeJob?.cancel()
        observeJob = null
        animJob?.cancel()
        animJob = null
    }

    fun updateParams(
        interactionSource: InteractionSource,
        motion: PersonalityMotion,
    ) {
        val sourceChanged = this.interactionSource !== interactionSource
        this.interactionSource = interactionSource
        this.motion = motion
        if (sourceChanged && isAttached) {
            observeInteractions()
        }
    }

    private fun observeInteractions() {
        observeJob?.cancel()
        observeJob =
            coroutineScope.launch {
                val activePresses = HashSet<PressInteraction.Press>()
                interactionSource.interactions.collect { interaction ->
                    when (interaction) {
                        is PressInteraction.Press -> activePresses.add(interaction)
                        is PressInteraction.Release -> activePresses.remove(interaction.press)
                        is PressInteraction.Cancel -> activePresses.remove(interaction.press)
                    }
                    animateTo(if (activePresses.isNotEmpty() && motion.animates) CLASSIC_PRESSED_SCALE else 1f)
                }
            }
    }

    private fun animateTo(target: Float) {
        animJob?.cancel()
        animJob =
            coroutineScope.launch {
                if (!motion.animates) {
                    scaleAnim.snapTo(1f)
                    invalidateDraw()
                } else {
                    scaleAnim.animateTo(target, motion.fastSpatial()) {
                        invalidateDraw()
                    }
                }
            }
    }

    override fun ContentDrawScope.draw() {
        val factor = scaleAnim.value
        if (factor == 1f) {
            drawContent()
        } else {
            scale(scaleX = factor, scaleY = factor, pivot = center) {
                this@draw.drawContent()
            }
        }
    }
}
