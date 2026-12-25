package zed.rainxch.core.presentation.components.progress

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.personality.model.MotionLevel

// Uses M3 1.13.0 LinearWavyProgressIndicator in FULL motion Classic mode, and degrades to a
// flat linear track in SUBTLE, OFF, or Manga modes so looping wave coroutines stop cleanly.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KomiWavyProgress(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    val personality = LocalPersonality.current
    val resolvedColor = if (color != Color.Unspecified) color else personality.colors.primary
    val useWave = personality is ClassicPersonality && personality.motion.level == MotionLevel.FULL

    if (useWave) {
        LinearWavyProgressIndicator(
            progress = progress,
            modifier = modifier,
            color = resolvedColor,
            trackColor = personality.colors.surfaceVariant,
        )
    } else {
        LinearProgressIndicator(
            progress = progress,
            modifier = modifier,
            color = resolvedColor,
            trackColor = personality.colors.surfaceVariant,
            strokeCap = if (personality is ClassicPersonality) StrokeCap.Round else StrokeCap.Butt,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KomiWavyProgress(
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    val personality = LocalPersonality.current
    val resolvedColor = if (color != Color.Unspecified) color else personality.colors.primary
    val useWave = personality is ClassicPersonality && personality.motion.level == MotionLevel.FULL

    if (useWave) {
        LinearWavyProgressIndicator(
            modifier = modifier,
            color = resolvedColor,
            trackColor = personality.colors.surfaceVariant,
        )
    } else {
        LinearProgressIndicator(
            modifier = modifier,
            color = resolvedColor,
            trackColor = personality.colors.surfaceVariant,
            strokeCap = if (personality is ClassicPersonality) StrokeCap.Round else StrokeCap.Butt,
        )
    }
}
