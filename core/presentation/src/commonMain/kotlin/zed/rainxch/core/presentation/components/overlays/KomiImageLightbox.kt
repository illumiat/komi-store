package zed.rainxch.core.presentation.components.overlays

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import zed.rainxch.core.presentation.components.GitHubStoreImage
import zed.rainxch.core.presentation.components.adaptive.PlatformBackHandler

private const val MIN_ZOOM_SCALE = 1f
private const val DOUBLE_TAP_ZOOM_SCALE = 2.5f
private const val MAX_ZOOM_SCALE = 4f
private const val PAN_CLAMP_FACTOR = 320f

@Composable
fun KomiImageLightbox(
    imageUrl: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    closeContentDescription: String? = null,
) {
    val activeUrl = imageUrl?.takeIf { it.isNotBlank() } ?: return
    val dialogHost = rememberDialogDismissHost(onDismiss)
    PlatformBackHandler(enabled = true, onBack = dialogHost.dismiss)

    Dialog(
        onDismissRequest = dialogHost.dismiss,
        properties =
            DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
                usePlatformDefaultWidth = false,
            ),
    ) {
        OverlayDialogTransitionHost(host = dialogHost, modifier = modifier.fillMaxSize()) {
            val dismiss = dialogHost.dismiss
            var scale by remember(activeUrl) { mutableFloatStateOf(MIN_ZOOM_SCALE) }
            var offset by remember(activeUrl) { mutableStateOf(Offset.Zero) }

            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.scrim,
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .pointerInput(activeUrl, dismiss) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (scale > MIN_ZOOM_SCALE) {
                                            scale = MIN_ZOOM_SCALE
                                            offset = Offset.Zero
                                        } else {
                                            scale = DOUBLE_TAP_ZOOM_SCALE
                                        }
                                    },
                                    onTap = {
                                        if (scale <= MIN_ZOOM_SCALE) dismiss()
                                    },
                                )
                            }.pointerInput(activeUrl) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val nextScale = (scale * zoom).coerceIn(MIN_ZOOM_SCALE, MAX_ZOOM_SCALE)
                                    scale = nextScale
                                    offset =
                                        if (nextScale <= MIN_ZOOM_SCALE) {
                                            Offset.Zero
                                        } else {
                                            val limit = (nextScale - MIN_ZOOM_SCALE) * PAN_CLAMP_FACTOR
                                            Offset(
                                                x = (offset.x + pan.x).coerceIn(-limit, limit),
                                                y = (offset.y + pan.y).coerceIn(-limit, limit),
                                            )
                                        }
                                }
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    GitHubStoreImage(
                        imageModel = { activeUrl },
                        contentScale = ContentScale.Fit,
                        contentDescription = contentDescription,
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(16.dp)
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offset.x,
                                    translationY = offset.y,
                                ),
                    )

                    FilledTonalIconButton(
                        onClick = dismiss,
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(16.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = closeContentDescription,
                        )
                    }
                }
            }
        }
    }
}
