@file:Suppress("MagicNumber", "UnusedReceiverParameter")

package zed.rainxch.core.presentation.icons.automirrored.outlined

import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp

val Icons.AutoMirrored.Outlined.ViewSidebar: ImageVector
    get() {
        val cached = cachedViewSidebar
        if (cached != null) {
            return cached
        }
        val built =
            ImageVector
                .Builder(
                    name = "AutoMirrored.Outlined.ViewSidebar",
                    defaultWidth = 24.0.dp,
                    defaultHeight = 24.0.dp,
                    viewportWidth = 24.0f,
                    viewportHeight = 24.0f,
                    autoMirror = true,
                ).addPath(
                    pathData =
                        listOf(
                            PathNode.MoveTo(2.0f, 4.0f),
                            PathNode.RelativeVerticalTo(16.0f),
                            PathNode.RelativeHorizontalTo(20.0f),
                            PathNode.VerticalTo(4.0f),
                            PathNode.HorizontalTo(2.0f),
                            PathNode.Close,
                            PathNode.MoveTo(20.0f, 8.67f),
                            PathNode.RelativeHorizontalTo(-2.5f),
                            PathNode.VerticalTo(6.0f),
                            PathNode.HorizontalTo(20.0f),
                            PathNode.VerticalTo(8.67f),
                            PathNode.Close,
                            PathNode.MoveTo(17.5f, 10.67f),
                            PathNode.HorizontalTo(20.0f),
                            PathNode.RelativeVerticalTo(2.67f),
                            PathNode.RelativeHorizontalTo(-2.5f),
                            PathNode.VerticalTo(10.67f),
                            PathNode.Close,
                            PathNode.MoveTo(4.0f, 6.0f),
                            PathNode.RelativeHorizontalTo(11.5f),
                            PathNode.RelativeVerticalTo(12.0f),
                            PathNode.HorizontalTo(4.0f),
                            PathNode.VerticalTo(6.0f),
                            PathNode.Close,
                            PathNode.MoveTo(17.5f, 18.0f),
                            PathNode.RelativeVerticalTo(-2.67f),
                            PathNode.HorizontalTo(20.0f),
                            PathNode.VerticalTo(18.0f),
                            PathNode.HorizontalTo(17.5f),
                            PathNode.Close,
                        ),
                    fill = SolidColor(Color.Black),
                    strokeLineWidth = 1.0f,
                    strokeLineJoin = StrokeJoin.Bevel,
                    strokeLineMiter = 1.0f,
                ).build()
        cachedViewSidebar = built
        return built
    }

private var cachedViewSidebar: ImageVector? = null

val Icons.AutoMirrored.Outlined.MenuOpen: ImageVector
    get() {
        val cached = cachedMenuOpen
        if (cached != null) {
            return cached
        }
        val built =
            ImageVector
                .Builder(
                    name = "AutoMirrored.Outlined.MenuOpen",
                    defaultWidth = 24.0.dp,
                    defaultHeight = 24.0.dp,
                    viewportWidth = 24.0f,
                    viewportHeight = 24.0f,
                    autoMirror = true,
                ).addPath(
                    pathData =
                        listOf(
                            PathNode.MoveTo(3.0f, 18.0f),
                            PathNode.RelativeHorizontalTo(13.0f),
                            PathNode.RelativeVerticalTo(-2.0f),
                            PathNode.HorizontalTo(3.0f),
                            PathNode.VerticalTo(18.0f),
                            PathNode.Close,
                            PathNode.MoveTo(3.0f, 13.0f),
                            PathNode.RelativeHorizontalTo(10.0f),
                            PathNode.RelativeVerticalTo(-2.0f),
                            PathNode.HorizontalTo(3.0f),
                            PathNode.VerticalTo(13.0f),
                            PathNode.Close,
                            PathNode.MoveTo(3.0f, 6.0f),
                            PathNode.RelativeVerticalTo(2.0f),
                            PathNode.RelativeHorizontalTo(13.0f),
                            PathNode.VerticalTo(6.0f),
                            PathNode.HorizontalTo(3.0f),
                            PathNode.Close,
                            PathNode.MoveTo(21.0f, 15.59f),
                            PathNode.LineTo(17.42f, 12.0f),
                            PathNode.LineTo(21.0f, 8.41f),
                            PathNode.LineTo(19.59f, 7.0f),
                            PathNode.RelativeLineTo(-5.0f, 5.0f),
                            PathNode.RelativeLineTo(5.0f, 5.0f),
                            PathNode.LineTo(21.0f, 15.59f),
                            PathNode.Close,
                        ),
                    fill = SolidColor(Color.Black),
                    strokeLineWidth = 1.0f,
                    strokeLineJoin = StrokeJoin.Bevel,
                    strokeLineMiter = 1.0f,
                ).build()
        cachedMenuOpen = built
        return built
    }

private var cachedMenuOpen: ImageVector? = null
