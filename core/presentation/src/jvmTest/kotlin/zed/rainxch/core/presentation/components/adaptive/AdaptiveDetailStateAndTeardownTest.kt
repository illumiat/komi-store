package zed.rainxch.core.presentation.components.adaptive

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.components.bars.KomiTabCardState
import zed.rainxch.core.presentation.components.layout.stageRailContentWidth
import zed.rainxch.core.presentation.components.layout.stageRailSideInset
import zed.rainxch.core.presentation.layout.EXPLORE_GRID_GAP
import zed.rainxch.core.presentation.layout.EXPLORE_GRID_HORIZONTAL_PAD
import zed.rainxch.core.presentation.layout.EXPLORE_STAGE_MAX_WIDTH
import zed.rainxch.core.presentation.layout.exploreColumnCount
import zed.rainxch.core.presentation.personality.classic.classicMotion
import zed.rainxch.core.presentation.personality.manga.mangaMotion
import zed.rainxch.core.presentation.personality.model.KomiMotionSpecs
import zed.rainxch.core.presentation.personality.model.MotionLevel
import zed.rainxch.core.presentation.personality.model.layoutSpatial
import zed.rainxch.core.presentation.personality.utils.toMaterialMotionScheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdaptiveDetailStateAndTeardownTest {
    @Test
    fun wideShellAndMasterDetailBreakpointsAvoidWidthInversion() {
        assertFalse(isWideShellWidth(599.dp))
        assertTrue(isWideShellWidth(600.dp))
        assertEquals(390.dp, workspaceCanvasWidthFor(390.dp))
        assertEquals(539.dp, workspaceCanvasWidthFor(600.dp))
        assertEquals(612.dp, workspaceCanvasWidthFor(673.dp))
        assertEquals(1259.dp, workspaceCanvasWidthFor(1320.dp))
        assertTrue(workspaceCanvasWidthFor(672.dp) < ADAPTIVE_MASTER_DETAIL_MIN_CANVAS_WIDTH)
        assertTrue(workspaceCanvasWidthFor(673.dp) >= ADAPTIVE_MASTER_DETAIL_MIN_CANVAS_WIDTH)
    }

    @Test
    fun preferFadeNavigationCoversTabletsAndAllDesktopWindows() {
        assertFalse(shouldPreferFadeNavigation(isDesktopHost = false, windowWidth = 390.dp))
        assertFalse(shouldPreferFadeNavigation(isDesktopHost = false, windowWidth = 599.dp))
        assertTrue(shouldPreferFadeNavigation(isDesktopHost = false, windowWidth = 600.dp))
        assertTrue(shouldPreferFadeNavigation(isDesktopHost = true, windowWidth = 420.dp))
        assertTrue(shouldPreferFadeNavigation(isDesktopHost = true, windowWidth = 1280.dp))
    }

    @Test
    fun motionSpecsSwitchToPureFadeWhenPreferFadeEnabled() {
        val motion = classicMotion(MotionLevel.FULL)
        val pureFadeEnter = KomiMotionSpecs.topLevelTabEnter(motion)
        val pureFadeExit = KomiMotionSpecs.topLevelTabExit(motion)

        assertEquals(pureFadeEnter, KomiMotionSpecs.drillInEnter(motion, preferFade = true))
        assertEquals(pureFadeEnter, KomiMotionSpecs.drillOutEnter(motion, preferFade = true))
        assertEquals(pureFadeExit, KomiMotionSpecs.drillOutExit(motion, preferFade = true))
        assertEquals(pureFadeEnter, KomiMotionSpecs.predictiveBackEnter(motion, preferFade = true))
        assertEquals(pureFadeExit, KomiMotionSpecs.predictiveBackExit(motion, preferFade = true))

        val fadeSegment = KomiMotionSpecs.segmentedSwitch(motion, forward = true, preferFade = true)
        assertEquals(pureFadeEnter, fadeSegment.targetContentEnter)
        assertEquals(pureFadeExit, fadeSegment.initialContentExit)

        assertNotEquals(pureFadeEnter, KomiMotionSpecs.drillInEnter(motion, preferFade = false))
        assertNotEquals(pureFadeExit, KomiMotionSpecs.drillOutExit(motion, preferFade = false))
    }

    @Test
    fun railVerticalPlacementCentersGroupUnderAsymmetricAnchorsAndPreventsShortWindowOverlap() {
        // Asymmetric top (28px) and bottom (48px) anchors still place center group at exact H / 2.
        val standard =
            computeRailVerticalPlacement(
                containerHeightPx = 800,
                topHeightPx = 28,
                bottomHeightPx = 48,
                minGapPx = 6,
                measuredCenterHeightPx = 228,
            )
        assertEquals(0, standard.topYPx)
        assertEquals(286, standard.centerYPx)
        assertEquals(752, standard.bottomYPx)
        assertEquals(400, standard.centerYPx + 228 / 2)

        // Without bottom item, center group stays at exact H / 2.
        val noBottom =
            computeRailVerticalPlacement(
                containerHeightPx = 800,
                topHeightPx = 28,
                bottomHeightPx = 0,
                minGapPx = 6,
                measuredCenterHeightPx = 228,
            )
        assertEquals(286, noBottom.centerYPx)
        assertEquals(800, noBottom.bottomYPx)

        // Very short desktop window clamps center viewport between top and bottom with zero overlap.
        val shortWindow =
            computeRailVerticalPlacement(
                containerHeightPx = 200,
                topHeightPx = 28,
                bottomHeightPx = 48,
                minGapPx = 6,
                measuredCenterHeightPx = 228,
            )
        assertEquals(34, shortWindow.centerYPx)
        assertEquals(112, shortWindow.centerMaxHeightPx)
        assertEquals(152, shortWindow.bottomYPx)
        assertTrue(shortWindow.centerYPx + shortWindow.centerMaxHeightPx <= shortWindow.bottomYPx - 6)
    }

    @Test
    fun stageRailCentersContentWithSymmetricInsets() {
        assertEquals(1120.dp, stageRailContentWidth(canvasWidth = 1252.dp, maxWidth = 1120.dp))
        assertEquals(66.dp, stageRailSideInset(canvasWidth = 1252.dp, maxWidth = 1120.dp))
    }

    @Test
    fun exploreGridKeepsMinimumCardWidthAcrossAllBreakpoints() {
        val windows = listOf(360f, 600f, 680f, 720f, 800f, 980f, 1320f)
        windows.forEach { windowW ->
            val canvasW = workspaceCanvasWidthFor(windowW.dp).value
            val cols = exploreColumnCount(canvasW, EXPLORE_GRID_HORIZONTAL_PAD.value)
            val netW = minOf(canvasW, EXPLORE_STAGE_MAX_WIDTH.value) - 2f * EXPLORE_GRID_HORIZONTAL_PAD.value
            val cardW = (netW - EXPLORE_GRID_GAP.value * (cols - 1)) / cols
            assertTrue(cardW >= 274f, "card width $cardW < 274dp at window=$windowW canvas=$canvasW cols=$cols")
        }
    }

    @Test
    fun masterDetailRetainsContentUntilEmptyTransitionSettles() {
        val exiting =
            resolveRetainedDetailKey(
                previousRetained = "details",
                currentState = "details",
                targetState = null,
                isTransitionRunning = true,
            )
        assertEquals("details", exiting)

        val stillRunningAtNull =
            resolveRetainedDetailKey(
                previousRetained = "details",
                currentState = null,
                targetState = null,
                isTransitionRunning = true,
            )
        assertEquals("details", stillRunningAtNull)

        val settled =
            resolveRetainedDetailKey(
                previousRetained = "details",
                currentState = null,
                targetState = null,
                isTransitionRunning = false,
            )
        assertNull(settled)
    }

    @Test
    fun tabCardOnlyFoldsOnUserInputAndUnfoldsImmediately() {
        val state = KomiTabCardState()
        state.foldConnection.onPostScroll(
            consumed = Offset(0f, -120f),
            available = Offset.Zero,
            source = NestedScrollSource.SideEffect,
        )
        assertFalse(state.folded)

        // Sub-threshold user scroll stays unfolded until cumulative delta crosses fold hysteresis.
        state.foldConnection.onPostScroll(
            consumed = Offset(0f, -40f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput,
        )
        assertFalse(state.folded)

        state.foldConnection.onPostScroll(
            consumed = Offset(0f, -50f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput,
        )
        assertTrue(state.folded)

        state.unfold()
        assertFalse(state.folded)
    }

    @Test
    fun motionTokensKeepCriticallyDampedLayoutAndNonZeroAmbientSpec() {
        val motions =
            listOf(
                classicMotion(MotionLevel.FULL),
                classicMotion(MotionLevel.SUBTLE),
                classicMotion(MotionLevel.OFF),
                mangaMotion(MotionLevel.FULL),
                mangaMotion(MotionLevel.SUBTLE),
                mangaMotion(MotionLevel.OFF),
            )
        motions.forEach { motion ->
            assertEquals(1f, motion.layoutSpatialSpring.dampingRatio)
            val ambient: TweenSpec<Float> = motion.ambient()
            assertTrue(ambient.durationMillis >= 1, "ambient() must stay non-zero to avoid infiniteRepeatable / 0")
            if (motion.level == MotionLevel.OFF) {
                val scheme = motion.toMaterialMotionScheme()
                assertFalse(scheme.defaultSpatialSpec<Float>() is SpringSpec<Float>)
                assertFalse(scheme.fastSpatialSpec<Float>() is SpringSpec<Float>)
                assertFalse(scheme.slowSpatialSpec<Float>() is SpringSpec<Float>)
            } else {
                val layoutSpec = motion.layoutSpatial<Float>(resizing = false) as SpringSpec<Float>
                assertEquals(1f, layoutSpec.dampingRatio)
            }
        }
    }
}
