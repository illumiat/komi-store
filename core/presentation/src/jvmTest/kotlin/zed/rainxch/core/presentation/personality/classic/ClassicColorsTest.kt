package zed.rainxch.core.presentation.personality.classic

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import zed.rainxch.core.domain.model.appearance.AccentId
import zed.rainxch.core.presentation.status.harmonizedWith
import zed.rainxch.core.presentation.status.statusColors

class ClassicColorsTest {
    @Test
    fun lightSchemeMaintainsFourTierMonotonicTonalHierarchy() {
        for (accent in AccentId.entries) {
            val scheme = classicColorScheme(accent = accent, dark = false, amoled = false)
            val colors = scheme.toClassicColors()

            assertEquals(scheme.background, colors.stageCanvas)
            assertEquals(scheme.surfaceContainerLow, colors.shellTray)
            assertEquals(scheme.surfaceContainerLow, colors.surface)
            assertEquals(scheme.surfaceContainer, colors.elevatedCard)
            assertEquals(scheme.surfaceContainerHigh, colors.surfaceContainerHigh)
            assertEquals(scheme.errorContainer, colors.errorContainer)
            assertEquals(scheme.onErrorContainer, colors.onErrorContainer)

            // Light mode steps strictly downward in luminance: canvas > flat > card > floating.
            assertTrue(colors.stageCanvas.luminance() > colors.elevatedCard.luminance())
            assertTrue(colors.elevatedCard.luminance() > colors.surfaceContainerHigh.luminance())
            assertNotEquals(colors.stageCanvas, colors.elevatedCard)
        }
    }

    @Test
    fun darkAndAmoledSchemesMaintainFourTierMonotonicTonalHierarchy() {
        for (accent in AccentId.entries) {
            val darkScheme = classicColorScheme(accent = accent, dark = true, amoled = false)
            val darkColors = darkScheme.toClassicColors()
            assertEquals(darkScheme.background, darkColors.stageCanvas)
            assertEquals(darkScheme.surfaceContainerLowest, darkColors.shellTray)
            assertEquals(darkScheme.surfaceContainer, darkColors.elevatedCard)
            assertTrue(darkColors.stageCanvas.luminance() < darkColors.elevatedCard.luminance())
            assertTrue(darkColors.elevatedCard.luminance() < darkColors.surfaceContainerHigh.luminance())

            val amoledScheme = classicColorScheme(accent = accent, dark = true, amoled = true)
            val amoledColors = amoledScheme.toClassicColors()
            assertEquals(Color.Black, amoledColors.stageCanvas)
            assertEquals(Color.Black, amoledColors.shellTray)
            assertEquals(amoledScheme.surfaceContainer, amoledColors.elevatedCard)
            assertTrue(amoledColors.elevatedCard.luminance() > Color.Black.luminance())
            assertTrue(amoledColors.surfaceContainerHigh.luminance() > amoledColors.elevatedCard.luminance())
        }
    }

    @Test
    fun seedSchemeAndStatusHarmonizationSucceedUnderSpec2026() {
        val seed = Color(0xFF2E7D32)
        val lightSeed = classicSeedScheme(seed = seed, dark = false)
        val darkSeed = classicSeedScheme(seed = seed, dark = true, amoled = true)

        assertNotEquals(Color.Unspecified, lightSeed.primary)
        assertEquals(Color.Black, darkSeed.background)

        val harmonizedLight = statusColors(dark = false).harmonizedWith(lightSeed.primary)
        val harmonizedDark = statusColors(dark = true).harmonizedWith(darkSeed.primary)
        assertNotEquals(Color.Unspecified, harmonizedLight.statusReady)
        assertNotEquals(Color.Unspecified, harmonizedDark.statusError)
    }
}
