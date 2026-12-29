package zed.rainxch.core.presentation.components.adaptive

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MasterDetailGeometryTest {
    @Test
    fun discrete_slide_keeps_detail_at_full_width_with_zero_gap_and_no_reversal_jump() {
        val total = 1000
        val full = 320

        val settledExpanded = computeTwoPaneGeometry(total, full, visibleMasterPx = 320, isContinuousResizing = false)
        assertEquals(320, settledExpanded.masterMeasureWidthPx)
        assertEquals(0, settledExpanded.masterOffsetXPx)
        assertEquals(680, settledExpanded.detailWidthPx)
        assertEquals(320, settledExpanded.detailOffsetXPx)
        assertTrue(settledExpanded.masterVisible)

        // Every mid-flight frame (whether collapsing, expanding, or reversing mid-flight) must
        // keep detailWidth == total (zero reflow) and detailOffsetX == visibleMasterPx (zero gap).
        for (v in listOf(319, 240, 160, 80, 1)) {
            val frame = computeTwoPaneGeometry(total, full, visibleMasterPx = v, isContinuousResizing = false)
            assertEquals(full, frame.masterMeasureWidthPx)
            assertEquals(v - full, frame.masterOffsetXPx)
            assertEquals(v, frame.masterOffsetXPx + frame.masterMeasureWidthPx)
            assertEquals(v, frame.detailOffsetXPx)
            assertEquals(total, frame.detailWidthPx)
            assertTrue(frame.masterVisible)
        }

        val collapsed = computeTwoPaneGeometry(total, full, visibleMasterPx = 0, isContinuousResizing = false)
        assertEquals(full, collapsed.masterMeasureWidthPx)
        assertEquals(-full, collapsed.masterOffsetXPx)
        assertEquals(total, collapsed.detailWidthPx)
        assertEquals(0, collapsed.detailOffsetXPx)
        assertFalse(collapsed.masterVisible)
    }

    @Test
    fun continuous_window_resize_tracks_detail_width_one_to_one() {
        val midResize = computeTwoPaneGeometry(totalWidthPx = 1200, fullMasterPx = 360, visibleMasterPx = 140, isContinuousResizing = true)
        assertEquals(360, midResize.masterMeasureWidthPx)
        assertEquals(-220, midResize.masterOffsetXPx)
        assertEquals(1060, midResize.detailWidthPx)
        assertEquals(140, midResize.detailOffsetXPx)
        assertTrue(midResize.masterVisible)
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
