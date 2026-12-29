package zed.rainxch.core.presentation.components.overlays

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.personality.MangaPersonality
import zed.rainxch.core.presentation.spacing.Spacing

private val OVERLAY_DIALOG_THRESHOLD = 680.dp
private val ClassicDialogShape = RoundedCornerShape(24.dp)
private val MangaDialogShape = RoundedCornerShape(8.dp)
private val ClassicSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
private val MangaSheetShape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KomiAdaptiveOverlay(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dialogMaxWidth: Dp = 480.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val windowWidth = LocalWindowInfo.current.containerDpSize.width
    val useDialog = windowWidth >= OVERLAY_DIALOG_THRESHOLD
    val personality = LocalPersonality.current
    val isManga = personality is MangaPersonality
    val colors = personality.colors

    if (useDialog) {
        val shape = if (isManga) MangaDialogShape else ClassicDialogShape
        val border =
            if (isManga) {
                BorderStroke(2.5.dp, colors.outline)
            } else {
                BorderStroke(1.dp, colors.outlineVariant)
            }
        val dialogHost = rememberDialogDismissHost(onDismissRequest)
        Dialog(onDismissRequest = dialogHost.dismiss) {
            OverlayDialogTransitionHost(host = dialogHost) {
                Surface(
                    modifier = modifier.fillMaxWidth().widthIn(max = dialogMaxWidth),
                    shape = shape,
                    color = colors.elevatedCard,
                    contentColor = colors.onSurface,
                    border = border,
                ) {
                    Column(
                        modifier = Modifier.padding(Spacing.lg),
                        content = content,
                    )
                }
            }
        }
    } else {
        val shape = if (isManga) MangaSheetShape else ClassicSheetShape
        val sheetState =
            rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            )
        val dismissHost = rememberSheetDismissHost(sheetState, personality.motion.animates, onDismissRequest)
        ModalBottomSheet(
            onDismissRequest = dismissHost.onSheetDismissRequest,
            modifier = modifier,
            sheetState = sheetState,
            shape = shape,
            containerColor = colors.elevatedCard,
            contentColor = colors.onSurface,
        ) {
            CompositionLocalProvider(
                LocalOverlayDismiss provides dismissHost.dismiss,
                LocalOverlayDismissWithAction provides dismissHost.dismissWithAction,
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .blockOverlayInputWhileClosing(dismissHost.isClosing)
                            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    content = content,
                )
            }
        }
    }
}
