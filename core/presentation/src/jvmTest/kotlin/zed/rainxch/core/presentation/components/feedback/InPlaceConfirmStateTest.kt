package zed.rainxch.core.presentation.components.feedback

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import zed.rainxch.core.presentation.personality.model.clearKeyboardNavigation
import zed.rainxch.core.presentation.personality.model.isKeyboardNavigationInstantActive
import zed.rainxch.core.presentation.personality.model.markKeyboardNavigation
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InPlaceConfirmStateTest {
    @Test
    fun trigger_holds_confirmed_then_resets_and_retrigger_extends_window() =
        runBlocking {
            val state = InPlaceConfirmState(holdMs = 100L)
            assertFalse(state.confirmed)

            state.trigger(this)
            yield()
            assertTrue(state.confirmed)

            delay(40L)
            assertTrue(state.confirmed)
            state.trigger(this)
            yield()

            delay(70L)
            assertTrue(state.confirmed, "retrigger must cancel the earlier timer and extend hold")

            delay(80L)
            assertFalse(state.confirmed)
        }

    @Test
    fun reset_cancels_pending_timer_immediately() =
        runBlocking {
            val state = InPlaceConfirmState(holdMs = 500L)
            state.trigger(this)
            assertTrue(state.confirmed)

            state.reset()
            assertFalse(state.confirmed)
        }

    @Test
    fun keyboard_navigation_window_supports_paired_reads_and_explicit_clear() {
        clearKeyboardNavigation()
        assertFalse(isKeyboardNavigationInstantActive())

        markKeyboardNavigation()
        assertTrue(isKeyboardNavigationInstantActive())
        assertTrue(isKeyboardNavigationInstantActive(), "paired enter/exit read must both see active window")

        clearKeyboardNavigation()
        assertFalse(isKeyboardNavigationInstantActive())
    }
}
