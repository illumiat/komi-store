package zed.rainxch.core.presentation.components.adaptive

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MasterDetailGeometryTest {
    @Test
    fun two_pane_geometry_measures_master_at_full_settled_width_during_slide_frames() {
        val midFrame = computeTwoPaneGeometry(totalWidthPx = 1200, fullMasterPx = 360, visibleMasterPx = 140)
        assertEquals(360, midFrame.masterMeasureWidthPx)
        assertEquals(-220, midFrame.masterOffsetXPx)
        assertEquals(1060, midFrame.detailWidthPx)
        assertEquals(140, midFrame.detailOffsetXPx)
        assertTrue(midFrame.masterVisible)

        val collapsed = computeTwoPaneGeometry(totalWidthPx = 1200, fullMasterPx = 360, visibleMasterPx = 0)
        assertEquals(360, collapsed.masterMeasureWidthPx)
        assertEquals(-360, collapsed.masterOffsetXPx)
        assertEquals(1200, collapsed.detailWidthPx)
        assertEquals(0, collapsed.detailOffsetXPx)
        assertFalse(collapsed.masterVisible)

        val expanded = computeTwoPaneGeometry(totalWidthPx = 1200, fullMasterPx = 360, visibleMasterPx = 360)
        assertEquals(360, expanded.masterMeasureWidthPx)
        assertEquals(0, expanded.masterOffsetXPx)
        assertEquals(840, expanded.detailWidthPx)
        assertEquals(360, expanded.detailOffsetXPx)
        assertTrue(expanded.masterVisible)
    }

    @Test
    fun details_master_width_and_workspace_canvas_width_respect_dividers_and_thresholds() {
        assertEquals(612.dp, ADAPTIVE_MASTER_DETAIL_MIN_CANVAS_WIDTH)
        assertEquals(720.dp, ADAPTIVE_DETAILS_MIN_CANVAS_WIDTH)
        assertEquals(310.dp, detailsMasterColumnWidth(720.dp))
        assertEquals(340.dp, detailsMasterColumnWidth(1000.dp))
        assertEquals(360.dp, detailsMasterColumnWidth(1400.dp))

        assertEquals(599.dp, workspaceCanvasWidthFor(599.dp))
        assertEquals(539.dp, workspaceCanvasWidthFor(600.dp, ADAPTIVE_RAIL_DIVIDER_CLASSIC))
        assertEquals(538.dp, workspaceCanvasWidthFor(600.dp, ADAPTIVE_RAIL_DIVIDER_MANGA))
        assertEquals(720.dp, workspaceCanvasWidthFor(781.dp, ADAPTIVE_RAIL_DIVIDER_CLASSIC))
    }
}
