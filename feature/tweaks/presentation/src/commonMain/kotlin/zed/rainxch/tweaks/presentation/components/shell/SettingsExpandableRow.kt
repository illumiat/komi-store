package zed.rainxch.tweaks.presentation.components.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.components.containers.KomiExpandableSlot
import zed.rainxch.core.presentation.components.icon.KomiIcon
import zed.rainxch.core.presentation.components.lists.KomiListRow
import zed.rainxch.core.presentation.icons.filled.ExpandMore
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.ClassicPersonality

@Composable
fun ColumnScope.SettingsExpandableRow(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    last: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val personality = LocalPersonality.current
    val colors = personality.colors
    val isClassic = personality is ClassicPersonality
    val containerModifier =
        if (isClassic) {
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(SETTINGS_TILE_INNER_CORNER))
                .background(colors.surfaceContainer)
        } else {
            modifier.fillMaxWidth()
        }
    KomiExpandableSlot(
        expanded = expanded,
        modifier = containerModifier,
        header = { chevronDegrees ->
            KomiListRow(
                title = title,
                subtitle = subtitle,
                showDivider = !isClassic && !(last && !expanded),
                onClick = onToggle,
                trailing = {
                    KomiIcon(
                        imageVector = Icons.Filled.ExpandMore,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier =
                            Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = chevronDegrees() },
                    )
                },
            )
        },
    ) {
        Column(modifier = Modifier.padding(start = 15.dp, end = 15.dp, bottom = 15.dp)) {
            content()
        }
    }
}
