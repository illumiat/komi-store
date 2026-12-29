package zed.rainxch.core.presentation.components.overlays

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OverlayExitControllerTest {
    @Test
    fun animated_dismiss_defers_callbacks_until_exit_finishes_and_blocks_reentrancy() {
        val events = mutableListOf<String>()
        val controller = OverlayExitController(animates = true) { events += "dismiss" }

        assertTrue(controller.requestDismiss { events += "action1" })
        assertTrue(controller.isClosing)
        assertFalse(controller.isDismissed)
        assertTrue(events.isEmpty())

        // Re-entrant tap while exit animation is in flight must be ignored.
        assertFalse(controller.requestDismiss { events += "action2" })
        assertTrue(events.isEmpty())

        controller.onExitAnimationFinished()
        assertTrue(controller.isDismissed)
        assertEquals(listOf("action1", "dismiss"), events)

        // Late host dismiss after animated finish is strictly idempotent.
        controller.onHostDismissed()
        assertEquals(listOf("action1", "dismiss"), events)
    }

    @Test
    fun host_dismiss_during_in_flight_exit_runs_pending_action_once() {
        val events = mutableListOf<String>()
        val controller = OverlayExitController(animates = true) { events += "dismiss" }

        assertTrue(controller.requestDismiss { events += "select" })
        controller.onHostDismissed()
        controller.onExitAnimationFinished()

        assertEquals(listOf("select", "dismiss"), events)
    }

    @Test
    fun reduced_motion_dismiss_finishes_synchronously_without_waiting_for_animation() {
        val events = mutableListOf<String>()
        val controller = OverlayExitController(animates = false) { events += "dismiss" }

        assertFalse(controller.requestDismiss { events += "confirm" })
        assertTrue(controller.isClosing)
        assertTrue(controller.isDismissed)
        assertEquals(listOf("confirm", "dismiss"), events)

        assertFalse(controller.requestDismiss { events += "duplicate" })
        assertEquals(listOf("confirm", "dismiss"), events)
    }
}
