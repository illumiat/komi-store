package zed.rainxch.tweaks.presentation.components.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import zed.rainxch.core.presentation.components.lists.KomiListContainer
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality

// Classic uses outer corner clipping over inner 4dp surfaceContainer tiles spaced by SegmentedGap
// so dynamic conditionals, dropdown wrappers, and expandable rows stay geometrically segmented
// without introducing a collector DSL.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    when (val personality = LocalPersonality.current) {
        is MangaPersonality -> {
            KomiListContainer(modifier = modifier, content = content)
        }

        is ClassicPersonality -> {
            Column(
                modifier =
                    modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(personality.shape.corner)),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                content = content,
            )
        }
    }
}
