package zed.rainxch.tweaks.presentation.components.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.ClassicPersonality

private const val DISABLED_TILE_ALPHA = 0.45f

// Two-row tile placing title/subtitle/badge on top and a full-width control (Connected Button
// Group or Slider) underneath so long labels never crowd multi-option controls.
@Composable
fun SettingsStackedRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    last: Boolean = false,
    trailingBadge: (@Composable () -> Unit)? = null,
    control: @Composable ColumnScope.() -> Unit,
) {
    val personality = LocalPersonality.current
    val colors = personality.colors
    val isClassic = personality is ClassicPersonality
    val tileModifier =
        if (isClassic) {
            Modifier
                .clip(RoundedCornerShape(SETTINGS_TILE_INNER_CORNER))
                .background(colors.surfaceContainer)
        } else {
            Modifier.settingsRowDivider(color = colors.outline, show = !last)
        }
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .then(tileModifier)
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .alpha(if (enabled) 1f else DISABLED_TILE_ALPHA),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                KomiText(
                    text = title,
                    role = KomiTextRole.ItemTitle,
                    color = colors.onSurface,
                )
                subtitle?.let {
                    KomiText(
                        text = it,
                        role = KomiTextRole.Body,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            trailingBadge?.invoke()
        }
        control()
    }
}
