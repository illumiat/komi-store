package zed.rainxch.core.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberConstraintsSizeResolver
import coil3.request.ImageRequest
import coil3.request.crossfade
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.locals.LocalSceneTicket
import zed.rainxch.core.presentation.locals.applySceneTicket

@Composable
fun GitHubStoreImage(
    imageModel: () -> Any?,
    modifier: Modifier = Modifier,
    colorFilter: ColorFilter? = null,
    @Suppress("UnusedParameter") showLoadingIndicator: Boolean = true,
    contentScale: ContentScale = ContentScale.Crop,
    contentDescription: String? = null,
) {
    val placeholderColor = LocalPersonality.current.colors.surfaceContainerHigh
    val model = imageModel()
    if (model == null) {
        Box(modifier = modifier.background(placeholderColor))
        return
    }

    val sizeResolver = rememberConstraintsSizeResolver()
    val platformContext = LocalPlatformContext.current
    val sceneTicket = LocalSceneTicket.current
    val placeholderPainter = remember(placeholderColor) { ColorPainter(placeholderColor) }
    val request =
        remember(model, sizeResolver, sceneTicket, platformContext) {
            ImageRequest
                .Builder(platformContext)
                .data(model)
                .size(sizeResolver)
                .crossfade(true)
                .applySceneTicket(sceneTicket)
                .build()
        }

    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        modifier = modifier.then(sizeResolver),
        placeholder = placeholderPainter,
        error = placeholderPainter,
        contentScale = contentScale,
        colorFilter = colorFilter,
    )
}
