package zed.rainxch.core.presentation.components.bars

import androidx.compose.runtime.staticCompositionLocalOf

// Classic bars hold Material's standard icon buttons, so KomiIconButton drops its fill there.
internal val LocalInBar = staticCompositionLocalOf { false }
