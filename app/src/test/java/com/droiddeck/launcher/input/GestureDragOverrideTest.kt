package com.droiddeck.launcher.input

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class GestureDragOverrideTest {
    @After
    fun tearDown() {
        GestureDragOverrideState.setActive(null)
    }

    @Test
    fun holdPressReleaseAndNestedPriorityOverToggle() {
        val controller = GestureDragOverrideController()
        val toggleMiddle = InputAction.GestureDragOverride(
            target = GestureDragTarget.MIDDLE,
            trigger = GestureDragTrigger.TOGGLE,
        )
        val holdRight = InputAction.GestureDragOverride(
            target = GestureDragTarget.RIGHT,
            trigger = GestureDragTrigger.HOLD,
        )
        val holdLeft = InputAction.GestureDragOverride(
            target = GestureDragTarget.LEFT,
            trigger = GestureDragTrigger.HOLD,
        )

        assertFalse(controller.isActive)
        assertNull(controller.activeAction)

        assertTrue(controller.onTrigger(toggleMiddle, down = true))
        assertEquals(toggleMiddle, controller.activeAction)
        assertTrue(controller.isActive)

        assertTrue(controller.onTrigger(holdRight, down = true))
        assertEquals(holdRight, controller.activeAction)

        assertTrue(controller.onTrigger(holdLeft, down = true))
        assertEquals(holdLeft, controller.activeAction)

        assertFalse(controller.onTrigger(holdLeft, down = false))
        assertEquals(holdLeft, controller.activeAction)

        assertTrue(controller.onTrigger(holdRight, down = false))
        assertEquals(toggleMiddle, controller.activeAction)
        assertTrue(controller.isActive)

        assertFalse(controller.onTrigger(holdRight, down = false))
        assertEquals(toggleMiddle, controller.activeAction)
    }

    @Test
    fun toggleTurnsOnSwitchesTargetDirectlyAndTurnsOff() {
        val controller = GestureDragOverrideController()
        val toggleMiddle = InputAction.GestureDragOverride(
            target = GestureDragTarget.MIDDLE,
            trigger = GestureDragTrigger.TOGGLE,
        )
        val toggleRight = InputAction.GestureDragOverride(
            target = GestureDragTarget.RIGHT,
            trigger = GestureDragTrigger.TOGGLE,
        )

        assertTrue(controller.onTrigger(toggleMiddle, down = true))
        assertEquals(toggleMiddle, controller.activeAction)
        assertFalse(controller.onTrigger(toggleMiddle, down = false))
        assertEquals(toggleMiddle, controller.activeAction)

        assertTrue(controller.onTrigger(toggleRight, down = true))
        assertEquals(toggleRight, controller.activeAction)

        assertTrue(controller.onTrigger(toggleRight, down = true))
        assertNull(controller.activeAction)
        assertFalse(controller.isActive)
    }

    @Test
    fun oneShotArmsCancelsOnRetapClearsAfterDragAndWaitsForHold() {
        val controller = GestureDragOverrideController()
        val oneShotRight = InputAction.GestureDragOverride(
            target = GestureDragTarget.RIGHT,
            trigger = GestureDragTrigger.ONE_SHOT,
        )
        val holdMiddle = InputAction.GestureDragOverride(
            target = GestureDragTarget.MIDDLE,
            trigger = GestureDragTrigger.HOLD,
        )

        assertFalse(controller.onDragCompleted())

        assertTrue(controller.onTrigger(oneShotRight, down = true))
        assertEquals(oneShotRight, controller.activeAction)
        assertFalse(controller.onTrigger(oneShotRight, down = false))
        assertEquals(oneShotRight, controller.activeAction)

        assertTrue(controller.onTrigger(oneShotRight, down = true))
        assertNull(controller.activeAction)

        assertTrue(controller.onTrigger(oneShotRight, down = true))
        assertTrue(controller.onDragCompleted())
        assertNull(controller.activeAction)
        assertFalse(controller.isActive)

        assertTrue(controller.onTrigger(oneShotRight, down = true))
        assertTrue(controller.onTrigger(holdMiddle, down = true))
        assertEquals(holdMiddle, controller.activeAction)
        assertFalse(controller.onDragCompleted())
        assertEquals(holdMiddle, controller.activeAction)

        assertTrue(controller.onTrigger(holdMiddle, down = false))
        assertEquals(oneShotRight, controller.activeAction)
        assertTrue(controller.onDragCompleted())
        assertNull(controller.activeAction)
    }

    @Test
    fun releaseHeldAndClearAllBehavior() {
        val controller = GestureDragOverrideController()
        val toggle = InputAction.GestureDragOverride(
            target = GestureDragTarget.MIDDLE,
            trigger = GestureDragTrigger.TOGGLE,
        )
        val hold = InputAction.GestureDragOverride(
            target = GestureDragTarget.RIGHT,
            trigger = GestureDragTrigger.HOLD,
        )

        assertFalse(controller.releaseHeld())
        assertFalse(controller.clearAll())

        controller.onTrigger(toggle, down = true)
        controller.onTrigger(hold, down = true)
        assertEquals(hold, controller.activeAction)

        assertTrue(controller.releaseHeld())
        assertEquals(toggle, controller.activeAction)
        assertFalse(controller.releaseHeld())
        assertEquals(toggle, controller.activeAction)

        controller.onTrigger(hold, down = true)
        assertTrue(controller.clearAll())
        assertNull(controller.activeAction)
        assertFalse(controller.isActive)
        assertFalse(controller.clearAll())
    }

    @Test
    fun stateNotifiesListenersAndHighlightsMatchingTargetAndTrigger() {
        val middleToggle = InputAction.GestureDragOverride(
            target = GestureDragTarget.MIDDLE,
            trigger = GestureDragTrigger.TOGGLE,
        )
        val middleToggleDirect = middleToggle.copy(movement = GestureDragMovement.DIRECT)
        val middleHold = middleToggle.copy(trigger = GestureDragTrigger.HOLD)
        val rightToggle = middleToggle.copy(target = GestureDragTarget.RIGHT)

        var notifications = 0
        val listener: () -> Unit = { notifications++ }
        GestureDragOverrideState.addListener(listener)
        try {
            GestureDragOverrideState.setActive(middleToggle)
            GestureDragOverrideState.setActive(middleToggle)
            assertEquals(1, notifications)
            assertEquals(middleToggle, GestureDragOverrideState.activeAction)
            assertTrue(GestureDragOverrideState.isHighlighted(middleToggle))
            assertTrue(GestureDragOverrideState.isHighlighted(middleToggleDirect))
            assertFalse(GestureDragOverrideState.isHighlighted(middleHold))
            assertFalse(GestureDragOverrideState.isHighlighted(rightToggle))

            GestureDragOverrideState.setActive(null)
            assertEquals(2, notifications)
            assertFalse(GestureDragOverrideState.isHighlighted(middleToggle))
        } finally {
            GestureDragOverrideState.removeListener(listener)
        }

        GestureDragOverrideState.setActive(rightToggle)
        assertEquals(2, notifications)
    }

    @Test
    fun encodeDecodeRoundTripAndLegacyDefaults() {
        val defaultAction = InputAction.GestureDragOverride()
        val defaultJson = InputProfiles.encode(defaultAction)
        assertEquals("gesture-drag-override", defaultJson.getString("type"))
        assertEquals("middle", defaultJson.getString("target"))
        assertEquals("hold", defaultJson.getString("trigger"))
        assertEquals("follow", defaultJson.getString("movement"))
        assertTrue(defaultJson.getBoolean("applyToLongPress"))
        assertTrue(defaultJson.getBoolean("highlightActive"))
        assertEquals(defaultAction, InputProfiles.decode(defaultJson))

        val custom = InputAction.GestureDragOverride(
            target = GestureDragTarget.LEFT,
            trigger = GestureDragTrigger.ONE_SHOT,
            movement = GestureDragMovement.RELATIVE,
            applyToLongPress = false,
            highlightActive = false,
        )
        val customJson = InputProfiles.encode(custom)
        assertEquals("gesture-drag-override", customJson.getString("type"))
        assertEquals("left", customJson.getString("target"))
        assertEquals("one-shot", customJson.getString("trigger"))
        assertEquals("relative", customJson.getString("movement"))
        assertEquals(custom, InputProfiles.decode(customJson))

        assertEquals(defaultAction, InputProfiles.decode(JSONObject().put("type", "gesture-drag-override")))
        assertEquals(
            defaultAction,
            InputProfiles.decode(
                JSONObject()
                    .put("type", "gesture-drag-override")
                    .put("target", "unknown")
                    .put("trigger", "unknown")
                    .put("movement", "unknown"),
            ),
        )
    }

    @Test
    fun validationIsSpecialElementEligibilityAndShowsLeftMouseButton() {
        val hold = InputAction.GestureDragOverride(target = GestureDragTarget.LEFT, trigger = GestureDragTrigger.HOLD)
        val toggle = InputAction.GestureDragOverride(target = GestureDragTarget.LEFT, trigger = GestureDragTrigger.TOGGLE)
        val oneShot = InputAction.GestureDragOverride(target = GestureDragTarget.LEFT, trigger = GestureDragTrigger.ONE_SHOT)

        assertTrue(hold.isSpecial)
        assertTrue(toggle.isSpecial)
        assertTrue(oneShot.isSpecial)

        assertTrue(hold.validFor(InputControl.A))
        assertTrue(hold.validFor(InputControl.LT))
        assertFalse(hold.validFor(InputControl.LS))
        assertFalse(toggle.validFor(InputControl.RS))
        assertFalse(oneShot.validFor(InputControl.LEFT_PAD))

        assertFalse(hold.validForClick())
        assertTrue(toggle.validForClick())
        assertTrue(oneShot.validForClick())

        val button = InputSurfaceElement(InputControl.A, .8f, .6f, .1f, .1f, id = "custom:drag")
        val trigger = InputSurfaceElement(InputControl.LT, .2f, .2f, .1f, .1f, id = "custom:lt", kind = InputElementKind.TRIGGER)
        val dpad = InputSurfaceElement(InputControl.LS, .2f, .7f, .2f, .2f, id = "custom:dpad", kind = InputElementKind.DPAD)
        val stick = InputSurfaceElement(InputControl.LS, .2f, .7f, .2f, .2f, id = "custom:ls", kind = InputElementKind.STICK)
        val trackpad = InputSurfaceElement(InputControl.LEFT_PAD, .2f, .4f, .2f, .2f, id = "custom:pad", kind = InputElementKind.TRACKPAD)
        val nonButton1d = InputSurfaceElement(InputControl.A, .2f, .4f, .2f, .2f, id = "custom:nb", kind = InputElementKind.DPAD)

        assertTrue(hold.validFor(button))
        assertTrue(hold.validFor(trigger))
        assertFalse(hold.validFor(nonButton1d))
        assertFalse(hold.validFor(dpad))
        assertFalse(hold.validFor(stick))
        assertFalse(hold.validFor(trackpad))

        assertTrue(toggle.validFor(button))
        assertTrue(toggle.validFor(trigger))
        assertTrue(toggle.validFor(nonButton1d))
        assertFalse(toggle.validFor(dpad))
        assertFalse(toggle.validFor(stick))
        assertFalse(toggle.validFor(trackpad))

        assertTrue(oneShot.validFor(button))
        assertTrue(oneShot.validFor(trigger))
        assertTrue(oneShot.validFor(nonButton1d))
        assertFalse(oneShot.validFor(dpad))
        assertFalse(oneShot.validFor(stick))
        assertFalse(oneShot.validFor(trackpad))

        val game = InputProfile.defaults(InputProfile.GAME)
        val bound = game.copy(elements = mapOf(InputRole.PRIMARY to mapOf(button.id to hold)))
        assertFalse(bound.showsLeftMouseButton(InputRole.PRIMARY, listOf(button), game))
        val clickBound = game.copy(
            elements = mapOf(InputRole.PRIMARY to mapOf(button.id to toggle)),
            clicks = mapOf(InputRole.PRIMARY to mapOf(button.id to toggle)),
        )
        assertFalse(clickBound.showsLeftMouseButton(InputRole.PRIMARY, listOf(button), game))
    }

    @Test
    fun routerDispatchesHoldDownUpAndReleaseAllWhileToggleAndOneShotTriggerOnlyOnDown() {
        val triggers = mutableListOf<Pair<InputAction.GestureDragOverride, Boolean>>()
        val buttons = mutableListOf<String>()
        val router = InputRouter(object : InputOutput {
            override fun key(code: Int, down: Boolean) {}
            override fun button(code: Int, down: Boolean) { buttons += "$code $down" }
            override fun pointer(dx: Float, dy: Float) {}
            override fun scroll(steps: Int) {}
            override fun command(command: InputCommand) {}
            override fun requestMotion() {}
            override fun gestureDragOverrideTrigger(action: InputAction.GestureDragOverride, down: Boolean) {
                triggers += action to down
            }
        })

        val button = InputSurfaceElement(InputControl.A, .8f, .6f, .1f, .1f, id = "custom:drag")
        val toggle = InputAction.GestureDragOverride(target = GestureDragTarget.MIDDLE, trigger = GestureDragTrigger.TOGGLE)
        val oneShot = InputAction.GestureDragOverride(target = GestureDragTarget.RIGHT, trigger = GestureDragTrigger.ONE_SHOT)
        val hold = InputAction.GestureDragOverride(target = GestureDragTarget.LEFT, trigger = GestureDragTrigger.HOLD)

        router.setProfile(InputProfile("t1", elements = mapOf(InputRole.PRIMARY to mapOf(button.id to toggle))))
        val channel = router.channel(InputRole.PRIMARY, button.control, element = button)
        assertEquals(toggle, channel.action)
        channel.update(1f)
        channel.update(0f)
        assertEquals(listOf(toggle to true), triggers)
        triggers.clear()
        channel.update(1f)
        router.releaseAll()
        assertEquals(listOf(toggle to true), triggers)
        channel.update(0f)

        triggers.clear()
        router.setProfile(InputProfile("t2", elements = mapOf(InputRole.PRIMARY to mapOf(button.id to oneShot))))
        assertEquals(oneShot, channel.action)
        channel.update(1f)
        channel.update(0f)
        assertEquals(listOf(oneShot to true), triggers)
        triggers.clear()
        channel.update(1f)
        router.releaseAll()
        assertEquals(listOf(oneShot to true), triggers)
        channel.update(0f)

        triggers.clear()
        router.setProfile(InputProfile("t3", elements = mapOf(InputRole.PRIMARY to mapOf(button.id to hold))))
        assertEquals(hold, channel.action)
        channel.update(1f)
        channel.update(0f)
        assertEquals(listOf(hold to true, hold to false), triggers)

        triggers.clear()
        channel.update(1f)
        router.releaseAll()
        assertEquals(listOf(hold to true, hold to false), triggers)
        assertTrue(buttons.isEmpty())
    }
}
