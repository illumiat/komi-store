package zed.rainxch.core.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberConstraintsSizeResolver
import coil3.request.ImageRequest
import coil3.request.crossfade
import zed.rainxch.core.presentation.locals.LocalPersonality

@Composable
actual fun InstalledAppIcon(
    packageName: String,
    appName: String,
    modifier: Modifier,
    apkFilePath: String?,
    avatarFallbackUrl: String?,
) {
    val context = LocalPlatformContext.current
    val placeholderColor = LocalPersonality.current.colors.surfaceContainerHigh
    val placeholderPainter = remember(placeholderColor) { ColorPainter(placeholderColor) }
    val sizeResolver = rememberConstraintsSizeResolver()
    var loadFailed by remember(packageName, apkFilePath) { mutableStateOf(false) }

    if (loadFailed) {
        FallbackAppIcon(
            appName = appName,
            avatarFallbackUrl = avatarFallbackUrl,
            modifier = modifier,
        )
        return
    }

    val request =
        remember(context, packageName, apkFilePath, sizeResolver) {
            ImageRequest
                .Builder(context)
                .data(InstalledAppIconRequest(packageName = packageName, apkFilePath = apkFilePath))
                .size(sizeResolver)
                .crossfade(true)
                .build()
        }

    AsyncImage(
        model = request,
        contentDescription = appName,
        modifier = modifier.then(sizeResolver),
        placeholder = placeholderPainter,
        contentScale = ContentScale.Crop,
        onError = { loadFailed = true },
    )
}
