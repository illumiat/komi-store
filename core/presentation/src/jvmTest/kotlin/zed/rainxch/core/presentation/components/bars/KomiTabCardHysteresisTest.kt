package zed.rainxch.core.presentation.components.bars

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KomiTabCardHysteresisTest {
    @Test
    fun small_jitter_below_threshold_never_flips_fold_state() {
        val state = KomiTabCardState()
        state.foldThresholdPx = 84f
        state.unfoldThresholdPx = 60f

        state.onUserScrollDelta(-10f)
        state.onUserScrollDelta(-20f)
        assertFalse(state.folded)
        assertEquals(-30f, state.accumulatedDeltaPx)

        // Direction reversal clears the accumulated negative delta.
        state.onUserScrollDelta(+5f)
        assertFalse(state.folded)
        assertEquals(5f, state.accumulatedDeltaPx)
    }

    @Test
    fun crossing_fold_and_unfold_thresholds_commits_and_clears_accumulator() {
        val state = KomiTabCardState()
        state.foldThresholdPx = 84f
        state.unfoldThresholdPx = 60f

        state.onUserScrollDelta(-40f)
        state.onUserScrollDelta(-44f)
        assertTrue(state.folded)
        assertEquals(0f, state.accumulatedDeltaPx)

        state.onUserScrollDelta(+30f)
        assertTrue(state.folded)
        state.onUserScrollDelta(+30f)
        assertFalse(state.folded)
        assertEquals(0f, state.accumulatedDeltaPx)
    }

    @Test
    fun ime_visible_and_non_user_or_zero_scroll_deltas_do_not_accumulate() {
        val state = KomiTabCardState()
        state.foldThresholdPx = 84f
        state.unfoldThresholdPx = 60f
        state.imeVisible = true

        state.onUserScrollDelta(-200f)
        assertFalse(state.folded)
        assertEquals(0f, state.accumulatedDeltaPx)

        state.imeVisible = false
        state.foldConnection.onPostScroll(Offset(0f, -200f), Offset.Zero, NestedScrollSource.SideEffect)
        assertFalse(state.folded)
        assertEquals(0f, state.accumulatedDeltaPx)

        state.foldConnection.onPostScroll(Offset(0f, 0f), Offset.Zero, NestedScrollSource.UserInput)
        assertEquals(0f, state.accumulatedDeltaPx)

        state.foldConnection.onPostScroll(Offset(0f, -90f), Offset.Zero, NestedScrollSource.UserInput)
        assertTrue(state.folded)
        state.unfold()
        assertFalse(state.folded)
        assertEquals(0f, state.accumulatedDeltaPx)
    }
}
