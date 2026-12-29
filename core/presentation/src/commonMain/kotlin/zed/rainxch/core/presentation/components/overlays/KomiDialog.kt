package zed.rainxch.core.presentation.components.overlays

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import zed.rainxch.core.presentation.components.surfaces.KomiSurface
import zed.rainxch.core.presentation.components.surfaces.KomiSurfaceElevation
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.ClassicPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KomiDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    val dialogHost = rememberDialogDismissHost(onDismissRequest)
    when (val personality = LocalPersonality.current) {
        is MangaPersonality -> {
            Dialog(onDismissRequest = dialogHost.dismiss, properties = properties) {
                OverlayDialogTransitionHost(host = dialogHost) {
                    KomiSurface(
                        modifier = modifier.fillMaxWidth(),
                        elevation = KomiSurfaceElevation.Modal,
                        contentPadding = PaddingValues(20.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            icon?.invoke()
                            title?.invoke()
                            text?.invoke()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            ) {
                                dismissButton?.invoke()
                                confirmButton()
                            }
                        }
                    }
                }
            }
        }

        is ClassicPersonality -> {
            // Single-window BasicAlertDialog with paired enter/exit transition instead of nesting
            // AlertDialog's internal OS window inside another Dialog.
            BasicAlertDialog(
                onDismissRequest = dialogHost.dismiss,
                modifier = modifier,
                properties = properties,
            ) {
                OverlayDialogTransitionHost(host = dialogHost) {
                    ClassicAlertDialogSurface(
                        personality = personality,
                        icon = icon,
                        title = title,
                        text = text,
                        dismissButton = dismissButton,
                        confirmButton = confirmButton,
                    )
                }
            }
        }
    }
}

@Composable
private fun ClassicAlertDialogSurface(
    personality: ClassicPersonality,
    icon: (@Composable () -> Unit)?,
    title: (@Composable () -> Unit)?,
    text: (@Composable () -> Unit)?,
    dismissButton: (@Composable () -> Unit)?,
    confirmButton: @Composable () -> Unit,
) {
    val colors = personality.colors
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        tonalElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    CompositionLocalProvider(LocalContentColor provides colors.primary) {
                        icon()
                    }
                }
            }
            if (title != null) {
                Box(
                    modifier = Modifier.align(if (icon != null) Alignment.CenterHorizontally else Alignment.Start),
                ) {
                    CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                        ProvideTextStyle(MaterialTheme.typography.headlineSmall, title)
                    }
                }
            }
            if (text != null) {
                Box(modifier = Modifier.weight(1f, fill = false)) {
                    CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium, text)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                dismissButton?.invoke()
                confirmButton()
            }
        }
    }
}

@Composable
fun KomiDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    val dialogHost = rememberDialogDismissHost(onDismissRequest)
    Dialog(onDismissRequest = dialogHost.dismiss, properties = properties) {
        OverlayDialogTransitionHost(host = dialogHost) {
            when (LocalPersonality.current) {
                is MangaPersonality -> {
                    KomiSurface(
                        modifier = modifier.fillMaxWidth(),
                        elevation = KomiSurfaceElevation.Modal,
                        contentPadding = PaddingValues(20.dp),
                        content = content,
                    )
                }

                is ClassicPersonality -> {
                    Box(modifier = modifier) { content() }
                }
            }
        }
    }
}
