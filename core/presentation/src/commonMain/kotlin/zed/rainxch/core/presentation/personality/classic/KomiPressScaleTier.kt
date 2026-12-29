package zed.rainxch.core.presentation.personality.classic

import androidx.compose.runtime.Immutable

private const val COMPACT_PRESSED_SCALE = 0.96f
private const val TILE_PRESSED_SCALE = 0.975f
private const val LARGE_CARD_PRESSED_SCALE = 0.985f

// Area-scaled draw-phase press compression tiers (0 Composition, 0 Layout):
// smaller pills compress slightly more; wide repo cards compress subtly to stay grounded.
@Immutable
enum class KomiPressScaleTier(
    val pressedScale: Float,
) {
    Compact(COMPACT_PRESSED_SCALE),
    Tile(TILE_PRESSED_SCALE),
    LargeCard(LARGE_CARD_PRESSED_SCALE),
}
