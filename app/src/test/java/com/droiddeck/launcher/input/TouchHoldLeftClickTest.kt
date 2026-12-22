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

    @Test fun beforePressRunsStrictlyBeforePressOnDown() {
        hold.setEnabled(true)
        assertTrue(hold.onTouch(Action.DOWN, 0, intArrayOf(0), beforePress = { events += "beforePress" }))
        assertEquals(listOf("beforePress", "down"), events)
        assertTrue(hold.holding)
    }

    @Test fun toggleLockPressesImmediatelyKeepsLockAcrossTouchCyclesAndReleasesOnDisableOrAbort() {
        val lockEvents = mutableListOf<String>()
        val locked = TouchHoldLeftClick(
            press = { lockEvents += "down" },
            release = { lockEvents += "up" },
            lockPress = { lockEvents += "lockDown" },
            lockRelease = { lockEvents += "lockUp" },
        )
        assertTrue(locked.setLockActive(true))
        assertTrue(locked.lockActive)
        assertFalse(locked.enabled)
        assertEquals(listOf("lockDown"), lockEvents)
        assertFalse(locked.setLockActive(true))

        assertTrue(locked.onTouch(Action.DOWN, 1, intArrayOf(1)))
        assertTrue(locked.onTouch(Action.MOVE, 1, intArrayOf(1)))
        assertTrue(locked.onTouch(Action.POINTER_DOWN, 2, intArrayOf(1, 2)))
        assertTrue(locked.onTouch(Action.POINTER_UP, 1, intArrayOf(1, 2)))
        assertTrue(locked.onTouch(Action.UP, 2, intArrayOf(2)))
        assertTrue(locked.onTouch(Action.DOWN, 3, intArrayOf(3)))
        assertTrue(locked.onTouch(Action.MOVE, 3, intArrayOf(3)))
        assertTrue(locked.onTouch(Action.UP, 3, intArrayOf(3)))
        assertEquals(listOf("lockDown"), lockEvents)
        assertTrue(locked.lockActive)
        assertFalse(locked.holding)

        assertTrue(locked.setLockActive(false))
        assertFalse(locked.lockActive)
        assertEquals(listOf("lockDown", "lockUp"), lockEvents)

        lockEvents.clear()
        assertTrue(locked.setLockActive(true))
        assertTrue(locked.onTouch(Action.DOWN, 0, intArrayOf(0)))
        locked.abort()
        assertFalse(locked.lockActive)
        assertFalse(locked.tracking)
        assertEquals(listOf("lockDown", "lockUp"), lockEvents)
    }

    @Test fun switchingBetweenTouchAndLockModesReleasesThePreviousModeFirst() {
        val modeEvents = mutableListOf<String>()
        val machine = TouchHoldLeftClick(
            press = { modeEvents += "down" },
            release = { modeEvents += "up" },
            lockPress = { modeEvents += "lockDown" },
            lockRelease = { modeEvents += "lockUp" },
        )
        assertTrue(machine.setLockActive(true))
        assertTrue(machine.setEnabled(true))
        assertFalse(machine.lockActive)
        assertTrue(machine.enabled)
        assertEquals(listOf("lockDown", "lockUp"), modeEvents)

        modeEvents.clear()
        assertTrue(machine.onTouch(Action.DOWN, 0, intArrayOf(0)))
        assertTrue(machine.holding)
        assertTrue(machine.setLockActive(true))
        assertFalse(machine.enabled)
        assertFalse(machine.holding)
        assertTrue(machine.lockActive)
        assertEquals(listOf("down", "up", "lockDown"), modeEvents)
    }

    @Test fun resolveTouchHoldMoveModeFollowsLockPreferenceAndTouchpadRules() {
        assertEquals(PointerMoveMode.RELATIVE_ABSOLUTE,
            resolveTouchHoldMoveMode(TouchHoldDragMode.AUTO, pointerLocked = false, programLocksPointer = false, touchUsesPad = true))
        assertEquals(PointerMoveMode.DIRECT_ABSOLUTE,
            resolveTouchHoldMoveMode(TouchHoldDragMode.AUTO, pointerLocked = false, programLocksPointer = false, touchUsesPad = false))
        assertEquals(PointerMoveMode.LOCKED_DELTA,
            resolveTouchHoldMoveMode(TouchHoldDragMode.AUTO, pointerLocked = true, programLocksPointer = false, touchUsesPad = false))
        assertEquals(PointerMoveMode.LOCKED_DELTA,
            resolveTouchHoldMoveMode(TouchHoldDragMode.AUTO, pointerLocked = false, programLocksPointer = true, touchUsesPad = false))
        assertEquals(PointerMoveMode.RELATIVE_ABSOLUTE,
            resolveTouchHoldMoveMode(TouchHoldDragMode.RELATIVE, pointerLocked = false, programLocksPointer = false, touchUsesPad = false))
        assertEquals(PointerMoveMode.DIRECT_ABSOLUTE,
            resolveTouchHoldMoveMode(TouchHoldDragMode.DIRECT, pointerLocked = false, programLocksPointer = false, touchUsesPad = true))
        assertEquals(PointerMoveMode.DIRECT_ABSOLUTE,
            resolveTouchHoldMoveMode(TouchHoldDragMode.DIRECT, pointerLocked = true, programLocksPointer = false, touchUsesPad = false))
        assertEquals(PointerMoveMode.LOCKED_DELTA,
            resolveTouchHoldMoveMode(TouchHoldDragMode.RELATIVE, pointerLocked = true, programLocksPointer = false, touchUsesPad = false))
        assertEquals(PointerMoveMode.DIRECT_ABSOLUTE,
            resolveTouchHoldMoveMode(TouchHoldDragMode.DIRECT, pointerLocked = false, programLocksPointer = true, touchUsesPad = false))
        assertEquals(PointerMoveMode.DIRECT_ABSOLUTE,
            resolveTouchHoldMoveMode(TouchHoldDragMode.DIRECT, pointerLocked = true, programLocksPointer = true, touchUsesPad = true))
        assertEquals(PointerMoveMode.LOCKED_DELTA,
            resolveTouchHoldMoveMode(TouchHoldDragMode.RELATIVE, pointerLocked = false, programLocksPointer = true, touchUsesPad = false))
    }

    @Test fun shouldMoveCursorRespectsDeadzoneAndAlreadyMoving() {
        assertTrue(shouldMoveCursor(0f, 0f, 0f, alreadyMoving = false))
        assertFalse(shouldMoveCursor(3f, 3.9f, 5f, alreadyMoving = false))
        assertTrue(shouldMoveCursor(3f, 4f, 5f, alreadyMoving = false))
        assertTrue(shouldMoveCursor(6f, 0f, 5f, alreadyMoving = false))
        assertTrue(shouldMoveCursor(0f, 0f, 5f, alreadyMoving = true))
    }

    @Test fun touchHoldActionRoundTripsAndOldActionsStillDecode() {
        val defaultAction = InputAction.TouchHoldLeft()
        val defaultJson = InputProfiles.encode(defaultAction)
        assertEquals("touch-hold-left", defaultJson.getString("type"))
        assertEquals(defaultAction, InputProfiles.decode(defaultJson))

        val custom = InputAction.TouchHoldLeft(
            trigger = TouchHoldTrigger.HOLD_DRAG,
            dragMode = TouchHoldDragMode.DIRECT,
            sensitivity = 1.75f,
            moveBeforePress = false,
            dragDeadzoneDp = 8,
            highlightActive = false,
        )
        val customJson = InputProfiles.encode(custom)
        assertEquals("touch-hold-left", customJson.getString("type"))
        assertEquals(custom, InputProfiles.decode(customJson))

        assertEquals(defaultAction, InputProfiles.decode(JSONObject().put("type", "touch-hold-left")))
        assertEquals(InputAction.MouseButton(272), InputProfiles.decode(JSONObject().put("type", "button").put("code", 272)))
        assertEquals(InputAction.Command(InputCommand.MENU), InputProfiles.decode(JSONObject().put("type", "command").put("command", "MENU")))
        assertNull(InputProfiles.decode(JSONObject().put("type", "touch-hold-future")))
    }

    @Test fun touchHoldValidationChecksBoundsControlsAndClickEligibility() {
        val defaults = InputAction.TouchHoldLeft()
        assertTrue(defaults.validFor(InputControl.A))
        assertTrue(defaults.copy(sensitivity = 0.3f, dragDeadzoneDp = 0).validFor(InputControl.A))
        assertTrue(defaults.copy(sensitivity = 3.0f, dragDeadzoneDp = 16).validFor(InputControl.A))
        assertFalse(defaults.copy(sensitivity = 0.29f).validFor(InputControl.A))
        assertFalse(defaults.copy(sensitivity = 3.01f).validFor(InputControl.A))
        assertFalse(defaults.copy(sensitivity = Float.NaN).validFor(InputControl.A))
        assertFalse(defaults.copy(sensitivity = Float.POSITIVE_INFINITY).validFor(InputControl.A))
        assertFalse(defaults.copy(dragDeadzoneDp = -1).validFor(InputControl.A))
        assertFalse(defaults.copy(dragDeadzoneDp = 17).validFor(InputControl.A))
        assertFalse(defaults.validFor(InputControl.LS))
        assertFalse(defaults.validFor(InputControl.RS))
        assertFalse(defaults.validFor(InputControl.LEFT_PAD))

        assertTrue(InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.TOGGLE_TOUCH).validForClick())
        assertTrue(InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.TOGGLE_LOCK).validForClick())
        assertFalse(InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.HOLD_DRAG).validForClick())
        assertFalse(InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.TOGGLE_TOUCH, dragDeadzoneDp = 17).validForClick())
    }

    @Test fun layoutButtonBoundToTheToggleIsNotAnOnScreenLeftMouseButton() {
        val button = InputSurfaceElement(InputControl.A, .8f, .6f, .1f, .1f, id = "custom:hold")
        val game = InputProfile.defaults(InputProfile.GAME)
        val defaultHold = InputAction.TouchHoldLeft()
        val bound = game.copy(elements = mapOf(InputRole.PRIMARY to mapOf(button.id to defaultHold)))
        assertFalse(bound.showsLeftMouseButton(InputRole.PRIMARY, listOf(button), game))
        val click = game.copy(elements = mapOf(InputRole.PRIMARY to mapOf(button.id to defaultHold)),
            clicks = mapOf(InputRole.PRIMARY to mapOf(button.id to defaultHold)))
        assertFalse(click.showsLeftMouseButton(InputRole.PRIMARY, listOf(button), game))
        val left = game.copy(elements = mapOf(InputRole.PRIMARY to mapOf(button.id to InputAction.MouseButton(272))))
        assertTrue(left.showsLeftMouseButton(InputRole.PRIMARY, listOf(button), game))
    }

    @Test fun routerDispatchesHoldDragOnPressReleaseAndCancelAndTogglesOnlyOnPress() {
        val triggers = mutableListOf<Pair<InputAction.TouchHoldLeft, Boolean>>()
        val router = InputRouter(object : InputOutput {
            override fun key(code: Int, down: Boolean) {}
            override fun button(code: Int, down: Boolean) { events += "button $code $down" }
            override fun pointer(dx: Float, dy: Float) {}
            override fun scroll(steps: Int) {}
            override fun command(command: InputCommand) {}
            override fun requestMotion() {}
            override fun touchHoldLeftTrigger(action: InputAction.TouchHoldLeft, down: Boolean) {
                triggers += action to down
            }
        })
        val button = InputSurfaceElement(InputControl.A, .8f, .6f, .1f, .1f, id = "custom:hold")
        val toggleTouch = InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.TOGGLE_TOUCH)
        val toggleLock = InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.TOGGLE_LOCK)
        val holdDrag = InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.HOLD_DRAG, dragDeadzoneDp = 4)

        router.setProfile(InputProfile("t", elements = mapOf(InputRole.PRIMARY to mapOf(button.id to toggleTouch))))
        val channel = router.channel(InputRole.PRIMARY, button.control, element = button)
        assertEquals(toggleTouch, channel.action)
        channel.update(1f)
        channel.update(0f)
        assertEquals(listOf(toggleTouch to true), triggers)

        triggers.clear()
        router.setProfile(InputProfile("t2", elements = mapOf(InputRole.PRIMARY to mapOf(button.id to toggleLock))))
        assertEquals(toggleLock, channel.action)
        channel.update(1f)
        channel.update(0f)
        assertEquals(listOf(toggleLock to true), triggers)

        triggers.clear()
        router.setProfile(InputProfile("t3", elements = mapOf(InputRole.PRIMARY to mapOf(button.id to holdDrag))))
        assertEquals(holdDrag, channel.action)
        channel.update(1f)
        channel.update(0f)
        assertEquals(listOf(holdDrag to true, holdDrag to false), triggers)

        triggers.clear()
        channel.update(1f)
        router.releaseAll()
        assertEquals(listOf(holdDrag to true, holdDrag to false), triggers)
        assertTrue(events.isEmpty())
    }

    @Test fun buttonHoldActiveTracksScreenTouchWithoutPressOrReleaseAndResetsOnRelease() {
        val cfg = InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.HOLD_DRAG, sensitivity = 1.5f)
        assertTrue(hold.setButtonHoldActive(true, cfg))
        assertFalse(hold.setButtonHoldActive(true, cfg))
        assertTrue(hold.buttonHoldActive)
        assertEquals(cfg, hold.config)
        assertTrue(events.isEmpty())

        assertTrue(feed(Action.DOWN, 4))
        assertTrue(hold.tracking)
        assertFalse(hold.holding)
        assertEquals(4, hold.activePointerId)
        assertTrue(feed(Action.MOVE, 4))
        assertTrue(events.isEmpty())

        assertTrue(hold.setButtonHoldActive(false))
        assertFalse(hold.buttonHoldActive)
        assertFalse(hold.tracking)
        assertEquals(-1, hold.activePointerId)
        assertFalse(feed(Action.DOWN, 5))
        assertTrue(events.isEmpty())

        assertTrue(hold.setButtonHoldActive(true, cfg))
        assertTrue(feed(Action.DOWN, 6))
        hold.abort()
        assertFalse(hold.buttonHoldActive)
        assertFalse(hold.tracking)
        assertTrue(events.isEmpty())
    }

    @Test fun toggleLockHandsOverActivePointerToRemainingFingerOnPrimaryPointerUp() {
        val lockEvents = mutableListOf<String>()
        val locked = TouchHoldLeftClick(
            press = { lockEvents += "down" },
            release = { lockEvents += "up" },
            lockPress = { lockEvents += "lockDown" },
            lockRelease = { lockEvents += "lockUp" },
        )
        assertTrue(locked.setLockActive(true))
        assertTrue(locked.onTouch(Action.DOWN, 1, intArrayOf(1)))
        assertEquals(1, locked.activePointerId)
        assertTrue(locked.onTouch(Action.POINTER_DOWN, 2, intArrayOf(1, 2)))
        assertEquals(1, locked.activePointerId)

        assertTrue(locked.onTouch(Action.POINTER_UP, 1, intArrayOf(1, 2)))
        assertEquals(2, locked.activePointerId)
        assertTrue(locked.tracking)
        assertTrue(locked.lockActive)
        assertEquals(listOf("lockDown"), lockEvents)

        assertTrue(locked.onTouch(Action.MOVE, 2, intArrayOf(2)))
        assertEquals(2, locked.activePointerId)
        assertTrue(locked.tracking)

        assertTrue(locked.onTouch(Action.UP, 2, intArrayOf(2)))
        assertFalse(locked.tracking)
        assertEquals(-1, locked.activePointerId)
        assertTrue(locked.lockActive)
        assertEquals(listOf("lockDown"), lockEvents)
    }

    @Test fun buttonHoldActiveHandsOverActivePointerToRemainingFingerOnPrimaryPointerUp() {
        assertTrue(hold.setButtonHoldActive(true))
        assertTrue(feed(Action.DOWN, 1))
        assertEquals(1, hold.activePointerId)
        assertTrue(feed(Action.POINTER_DOWN, 2, 1, 2))
        assertEquals(1, hold.activePointerId)

        assertTrue(feed(Action.POINTER_UP, 1, 1, 2))
        assertEquals(2, hold.activePointerId)
        assertTrue(hold.tracking)
        assertTrue(hold.buttonHoldActive)
        assertFalse(hold.holding)
        assertTrue(events.isEmpty())

        assertTrue(feed(Action.MOVE, 2))
        assertEquals(2, hold.activePointerId)
        assertTrue(hold.tracking)

        assertTrue(feed(Action.UP, 2))
        assertFalse(hold.tracking)
        assertEquals(-1, hold.activePointerId)
        assertTrue(hold.buttonHoldActive)
        assertTrue(events.isEmpty())
    }

    @Test fun computeRelativeOverflowClampsWithinBoundsAndReturnsOverflowAtEdges() {
        assertEquals(60f to 0f, computeRelativeOverflow(50f, 10f, 0f, 100f))
        assertEquals(100f to 7f, computeRelativeOverflow(95f, 12f, 0f, 100f))
        assertEquals(0f to -7f, computeRelativeOverflow(5f, -12f, 0f, 100f))
        assertEquals(100f to 15f, computeRelativeOverflow(100f, 15f, 0f, 100f))
        assertEquals(0f to -15f, computeRelativeOverflow(0f, -15f, 0f, 100f))
    }

    @Test fun gamescopeRelativeMouseEnablesAutoForTouchHoldPointerWithoutOverridingExplicitModes() {
        val auto = TouchGestureConfig.RELATIVE_MOUSE_AUTO
        assertEquals(
            TouchGestureConfig.RELATIVE_MOUSE_AUTO,
            TouchGestureConfig.gamescopeRelativeMouse(auto, mouseAttached = false, touchpad = false, touchHoldPointer = true),
        )
        assertEquals(
            TouchGestureConfig.RELATIVE_MOUSE_OFF,
            TouchGestureConfig.gamescopeRelativeMouse(auto, mouseAttached = false, touchpad = false, touchHoldPointer = false),
        )
        assertEquals(
            TouchGestureConfig.RELATIVE_MOUSE_OFF,
            TouchGestureConfig.gamescopeRelativeMouse(auto, mouseAttached = false, touchpad = false),
        )
        assertEquals(
            TouchGestureConfig.RELATIVE_MOUSE_PHYSICAL,
            TouchGestureConfig.gamescopeRelativeMouse(auto, mouseAttached = true, touchpad = false, touchHoldPointer = true),
        )
        assertEquals(
            TouchGestureConfig.RELATIVE_MOUSE_OFF,
            TouchGestureConfig.gamescopeRelativeMouse(
                TouchGestureConfig.RELATIVE_MOUSE_OFF,
                mouseAttached = false,
                touchpad = false,
                touchHoldPointer = true,
            ),
        )
        assertEquals(
            TouchGestureConfig.RELATIVE_MOUSE_ON,
            TouchGestureConfig.gamescopeRelativeMouse(
                TouchGestureConfig.RELATIVE_MOUSE_ON,
                mouseAttached = false,
                touchpad = false,
                touchHoldPointer = true,
            ),
        )
    }

    @Test fun touchHoldNeedsRelativeMouseMatchesDragModeAndTouchpadSetting() {
        for (mode in TouchHoldDragMode.entries) {
            assertFalse(touchHoldNeedsRelativeMouse(active = false, dragMode = mode, touchUsesPad = false))
            assertFalse(touchHoldNeedsRelativeMouse(active = false, dragMode = mode, touchUsesPad = true))
        }
        assertFalse(touchHoldNeedsRelativeMouse(active = true, dragMode = TouchHoldDragMode.DIRECT, touchUsesPad = false))
        assertFalse(touchHoldNeedsRelativeMouse(active = true, dragMode = TouchHoldDragMode.DIRECT, touchUsesPad = true))
        assertFalse(touchHoldNeedsRelativeMouse(active = true, dragMode = TouchHoldDragMode.AUTO, touchUsesPad = false))
        assertTrue(touchHoldNeedsRelativeMouse(active = true, dragMode = TouchHoldDragMode.AUTO, touchUsesPad = true))
        assertTrue(touchHoldNeedsRelativeMouse(active = true, dragMode = TouchHoldDragMode.RELATIVE, touchUsesPad = false))
        assertTrue(touchHoldNeedsRelativeMouse(active = true, dragMode = TouchHoldDragMode.RELATIVE, touchUsesPad = true))
    }

    @Test fun syntheticTouchHoldSupportsToggleLockAcrossTapsAndDrags() {
        val log = mutableListOf<String>()
        val synth = SyntheticTouchHold(
            sendDown = { x, y -> log += "DOWN($x,$y)" },
            sendMove = { x, y -> log += "MOVE($x,$y)" },
            sendUp = { x, y -> log += "UP($x,$y)" },
        )

        assertFalse(synth.down)
        synth.moveIfDown(1f, 2f)
        synth.release()
        assertTrue(log.isEmpty())

        synth.pressOrMove(100f, 200f)
        assertTrue(synth.down)
        assertEquals(100f, synth.lastX)
        assertEquals(200f, synth.lastY)

        synth.pressOrMove(300f, 400f)
        synth.moveIfDown(350f, 450f)
        assertTrue(synth.down)

        synth.pressOrMove(500f, 600f)
        assertTrue(synth.down)
        assertEquals(500f, synth.lastX)
        assertEquals(600f, synth.lastY)

        synth.release()
        assertFalse(synth.down)
        synth.release()
        synth.moveIfDown(700f, 800f)

        assertEquals(
            listOf(
                "DOWN(100.0,200.0)",
                "MOVE(300.0,400.0)",
                "MOVE(350.0,450.0)",
                "MOVE(500.0,600.0)",
                "UP(500.0,600.0)",
            ),
            log,
        )
    }

    @Test fun syntheticTouchHoldSupportsToggleTouchPressDragLiftCycles() {
        val log = mutableListOf<String>()
        val synth = SyntheticTouchHold(
            sendDown = { x, y -> log += "DOWN($x,$y)" },
            sendMove = { x, y -> log += "MOVE($x,$y)" },
            sendUp = { x, y -> log += "UP($x,$y)" },
        )

        synth.pressOrMove(10f, 20f)
        synth.moveIfDown(30f, 40f)
        synth.release()
        assertFalse(synth.down)

        synth.pressOrMove(50f, 60f)
        assertTrue(synth.down)

        assertEquals(
            listOf(
                "DOWN(10.0,20.0)",
                "MOVE(30.0,40.0)",
                "UP(30.0,40.0)",
                "DOWN(50.0,60.0)",
            ),
            log,
        )
    }

    @Test fun syntheticTouchHoldMarkCancelledClearsDownWithoutSendingUp() {
        val log = mutableListOf<String>()
        val synth = SyntheticTouchHold(
            sendDown = { x, y -> log += "DOWN($x,$y)" },
            sendMove = { x, y -> log += "MOVE($x,$y)" },
            sendUp = { x, y -> log += "UP($x,$y)" },
        )

        synth.pressOrMove(10f, 20f)
        assertTrue(synth.down)

        synth.markCancelled()
        assertFalse(synth.down)
        assertEquals(listOf("DOWN(10.0,20.0)"), log)

        synth.pressOrMove(70f, 80f)
        assertTrue(synth.down)
        assertEquals(listOf("DOWN(10.0,20.0)", "DOWN(70.0,80.0)"), log)
    }
}
