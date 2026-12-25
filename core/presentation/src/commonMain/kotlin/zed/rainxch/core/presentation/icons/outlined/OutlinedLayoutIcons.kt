@file:Suppress("MagicNumber", "UnusedReceiverParameter")

package zed.rainxch.core.presentation.icons.outlined

import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp

val Icons.Outlined.Terminal: ImageVector
    get() {
        val cached = cachedTerminal
        if (cached != null) {
            return cached
        }
        val built =
            ImageVector
                .Builder(
                    name = "Outlined.Terminal",
                    defaultWidth = 24.0.dp,
                    defaultHeight = 24.0.dp,
                    viewportWidth = 24.0f,
                    viewportHeight = 24.0f,
                ).addPath(
                    pathData =
                        listOf(
                            PathNode.MoveTo(20.0f, 4.0f),
                            PathNode.HorizontalTo(4.0f),
                            PathNode.CurveTo(2.89f, 4.0f, 2.0f, 4.9f, 2.0f, 6.0f),
                            PathNode.RelativeVerticalTo(12.0f),
                            PathNode.RelativeCurveTo(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f),
                            PathNode.RelativeHorizontalTo(16.0f),
                            PathNode.RelativeCurveTo(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f),
                            PathNode.VerticalTo(6.0f),
                            PathNode.CurveTo(22.0f, 4.9f, 21.11f, 4.0f, 20.0f, 4.0f),
                            PathNode.Close,
                            PathNode.MoveTo(20.0f, 18.0f),
                            PathNode.HorizontalTo(4.0f),
                            PathNode.VerticalTo(8.0f),
                            PathNode.RelativeHorizontalTo(16.0f),
                            PathNode.VerticalTo(18.0f),
                            PathNode.Close,
                            PathNode.MoveTo(18.0f, 17.0f),
                            PathNode.RelativeHorizontalTo(-6.0f),
                            PathNode.RelativeVerticalTo(-2.0f),
                            PathNode.RelativeHorizontalTo(6.0f),
                            PathNode.VerticalTo(17.0f),
                            PathNode.Close,
                            PathNode.MoveTo(7.5f, 17.0f),
                            PathNode.RelativeLineTo(-1.41f, -1.41f),
                            PathNode.LineTo(8.67f, 13.0f),
                            PathNode.RelativeLineTo(-2.59f, -2.59f),
                            PathNode.LineTo(7.5f, 9.0f),
                            PathNode.RelativeLineTo(4.0f, 4.0f),
                            PathNode.LineTo(7.5f, 17.0f),
                            PathNode.Close,
                        ),
                    fill = SolidColor(Color.Black),
                    strokeLineWidth = 1.0f,
                    strokeLineJoin = StrokeJoin.Bevel,
                    strokeLineMiter = 1.0f,
                ).build()
        cachedTerminal = built
        return built
    }

private var cachedTerminal: ImageVector? = null
