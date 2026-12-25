package zed.rainxch.core.presentation.components.adaptive

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.components.bars.KomiTabCardState
import zed.rainxch.core.presentation.components.layout.stageRailContentWidth
import zed.rainxch.core.presentation.components.layout.stageRailSideInset
import zed.rainxch.core.presentation.personality.classic.classicMotion
import zed.rainxch.core.presentation.personality.manga.mangaMotion
import zed.rainxch.core.presentation.personality.model.MotionLevel
import zed.rainxch.core.presentation.personality.model.layoutSpatial
import zed.rainxch.core.presentation.personality.utils.toMaterialMotionScheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdaptiveDetailStateAndTeardownTest {
    @Test
    fun wideShellAndMasterDetailBreakpointsAvoidWidthInversion() {
        assertFalse(isWideShellWidth(599.dp))
        assertTrue(isWideShellWidth(600.dp))
        assertEquals(390.dp, workspaceCanvasWidthFor(390.dp))
        assertEquals(532.dp, workspaceCanvasWidthFor(600.dp))
        assertEquals(612.dp, workspaceCanvasWidthFor(680.dp))
        assertEquals(1252.dp, workspaceCanvasWidthFor(1320.dp))
        assertTrue(workspaceCanvasWidthFor(679.dp) < ADAPTIVE_MASTER_DETAIL_MIN_CANVAS_WIDTH)
        assertTrue(workspaceCanvasWidthFor(680.dp) >= ADAPTIVE_MASTER_DETAIL_MIN_CANVAS_WIDTH)
    }

    @Test
    fun stageRailCentersContentWithSymmetricInsets() {
        assertEquals(1120.dp, stageRailContentWidth(canvasWidth = 1252.dp, maxWidth = 1120.dp))
        assertEquals(66.dp, stageRailSideInset(canvasWidth = 1252.dp, maxWidth = 1120.dp))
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
            consumed = Offset(0f, -40f),
            available = Offset.Zero,
            source = NestedScrollSource.SideEffect,
        )
        assertFalse(state.folded)

        state.foldConnection.onPostScroll(
            consumed = Offset(0f, -40f),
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
