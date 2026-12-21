package com.droiddeck.launcher.input

import com.droiddeck.launcher.input.TouchHoldLeftClick.Action
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class TouchHoldLeftClickTest {
    private val events = mutableListOf<String>()
    private val hold = TouchHoldLeftClick(press = { events += "down" }, release = { events += "up" })

    private fun feed(action: Action, id: Int = 0, vararg present: Int = intArrayOf(id)): Boolean =
        hold.onTouch(action, id, if (present.isEmpty()) intArrayOf(id) else present)

    @Test fun offByDefaultAndPassesEverythingThrough() {
        assertFalse(hold.enabled)
        assertFalse(feed(Action.DOWN))
        assertFalse(feed(Action.MOVE))
        assertFalse(feed(Action.UP))
        assertTrue(events.isEmpty())
    }

    @Test fun downPressesImmediatelyAndUpReleases() {
        hold.setEnabled(true)
        assertTrue(feed(Action.DOWN))
        assertEquals(listOf("down"), events)
        assertTrue(hold.holding)
        assertTrue(feed(Action.UP))
        assertEquals(listOf("down", "up"), events)
        assertFalse(hold.tracking)
    }

    @Test fun movesKeepTheButtonHeldInLockedAndUnlockedModes() {
        hold.setEnabled(true)
        feed(Action.DOWN)
        repeat(50) { assertTrue(feed(Action.MOVE)) }
        assertEquals(listOf("down"), events)
        assertTrue(hold.holding)
        feed(Action.CANCEL)
        assertEquals(listOf("down", "up"), events)
    }

    @Test fun extraFingersDoNotReleaseOrChangeTheActiveFinger() {
        hold.setEnabled(true)
        feed(Action.DOWN, 3)
        assertEquals(3, hold.activePointerId)
        feed(Action.POINTER_DOWN, 7, 3, 7)
        feed(Action.MOVE, 0, 3, 7)
        feed(Action.POINTER_UP, 7, 3, 7)
        feed(Action.MOVE, 0, 3)
        assertEquals(3, hold.activePointerId)
        assertEquals(listOf("down"), events)
        // lifting the primary finger while another remains releases
        feed(Action.POINTER_UP, 3, 3, 7)
        assertEquals(listOf("down", "up"), events)
        // the remaining finger stays captured but does not press again
        assertTrue(feed(Action.MOVE, 0, 7))
        assertFalse(hold.holding)
        feed(Action.UP, 7)
        assertFalse(hold.tracking)
        assertEquals(listOf("down", "up"), events)
    }

    @Test fun secondaryFingerLiftingKeepsHoldingUntilTheLastFinger() {
        hold.setEnabled(true)
        feed(Action.DOWN, 0)
        feed(Action.POINTER_DOWN, 1, 0, 1)
        feed(Action.POINTER_UP, 1, 0, 1)
        assertEquals(listOf("down"), events)
        feed(Action.UP, 0)
        assertEquals(listOf("down", "up"), events)
    }

    @Test fun switchingOffReleasesAndRestoresPassThrough() {
        hold.setEnabled(true)
        feed(Action.DOWN)
        hold.setEnabled(false)
        assertEquals(listOf("down", "up"), events)
        // rest of the captured stream is swallowed, then normal logic resumes
        assertTrue(feed(Action.MOVE))
        assertTrue(feed(Action.UP))
        assertFalse(feed(Action.DOWN))
        assertEquals(listOf("down", "up"), events)
    }

    @Test fun abortReleasesForMenuPauseAndFocusLossButKeepsTheMode() {
        hold.setEnabled(true)
        feed(Action.DOWN)
        hold.abort()
        assertEquals(listOf("down", "up"), events)
        assertTrue(hold.enabled)
        hold.abort()
        assertEquals(listOf("down", "up"), events)
        feed(Action.UP)
        feed(Action.DOWN)
        assertEquals(listOf("down", "up", "down"), events)
    }

    @Test fun cancelReleases() {
        hold.setEnabled(true)
        feed(Action.DOWN)
        feed(Action.POINTER_DOWN, 1, 0, 1)
        feed(Action.CANCEL)
        assertEquals(listOf("down", "up"), events)
        assertFalse(hold.tracking)
    }

    @Test fun touchHoldActionRoundTripsAndOldActionsStillDecode() {
        val json = InputProfiles.encode(InputAction.TouchHoldLeft)
        assertEquals("touch-hold-left", json.getString("type"))
        assertEquals(InputAction.TouchHoldLeft, InputProfiles.decode(json))
        assertEquals(InputAction.MouseButton(272), InputProfiles.decode(JSONObject().put("type", "button").put("code", 272)))
        assertEquals(InputAction.Command(InputCommand.MENU), InputProfiles.decode(JSONObject().put("type", "command").put("command", "MENU")))
        assertNull(InputProfiles.decode(JSONObject().put("type", "touch-hold-future")))
        assertTrue(InputAction.TouchHoldLeft.validFor(InputControl.A))
    }

    @Test fun layoutButtonBoundToTheToggleIsNotAnOnScreenLeftMouseButton() {
        val button = InputSurfaceElement(InputControl.A, .8f, .6f, .1f, .1f, id = "custom:hold")
        val game = InputProfile.defaults(InputProfile.GAME)
        val bound = game.copy(elements = mapOf(InputRole.PRIMARY to mapOf(button.id to InputAction.TouchHoldLeft)))
        assertFalse(bound.showsLeftMouseButton(InputRole.PRIMARY, listOf(button), game))
        val click = game.copy(elements = mapOf(InputRole.PRIMARY to mapOf(button.id to InputAction.TouchHoldLeft)),
            clicks = mapOf(InputRole.PRIMARY to mapOf(button.id to InputAction.TouchHoldLeft)))
        assertFalse(click.showsLeftMouseButton(InputRole.PRIMARY, listOf(button), game))
        val left = game.copy(elements = mapOf(InputRole.PRIMARY to mapOf(button.id to InputAction.MouseButton(272))))
        assertTrue(left.showsLeftMouseButton(InputRole.PRIMARY, listOf(button), game))
    }

    @Test fun pressingALayoutButtonBoundToTheToggleAsksTheSessionToToggle() {
        var toggles = 0
        val router = InputRouter(object : InputOutput {
            override fun key(code: Int, down: Boolean) {}
            override fun button(code: Int, down: Boolean) { events += "button $code $down" }
            override fun pointer(dx: Float, dy: Float) {}
            override fun scroll(steps: Int) {}
            override fun command(command: InputCommand) {}
            override fun requestMotion() {}
            override fun touchHoldLeftToggle() { toggles++ }
        })
        val button = InputSurfaceElement(InputControl.A, .8f, .6f, .1f, .1f, id = "custom:hold")
        router.setProfile(InputProfile("t", elements = mapOf(InputRole.PRIMARY to mapOf(button.id to InputAction.TouchHoldLeft))))
        val channel = router.channel(InputRole.PRIMARY, button.control, element = button)
        assertEquals(InputAction.TouchHoldLeft, channel.action)
        channel.update(1f)
        assertEquals(1, toggles)
        channel.update(0f)
        assertEquals(1, toggles)
        assertTrue(events.isEmpty())
    }
}
