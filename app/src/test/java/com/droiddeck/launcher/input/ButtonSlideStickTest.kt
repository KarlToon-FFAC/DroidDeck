package com.droiddeck.launcher.input

import org.json.JSONObject
import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ButtonSlideStickTest {
    private class FakeScheduler : SlideStickScheduler {
        var now = 0L
        private val tasks = mutableListOf<Triple<Long, Long, () -> Unit>>()
        private var next = 0L
        val pendingCount get() = tasks.size
        override fun postDelayed(delayMs: Long, action: () -> Unit): Any {
            val id = next++
            tasks += Triple(now + delayMs, id, action)
            return id
        }
        override fun cancel(token: Any) { tasks.removeAll { it.second == token } }
        fun advance(ms: Long) {
            val end = now + ms
            while (true) {
                val due = tasks.filter { it.first <= end }.minByOrNull { it.first } ?: break
                tasks.remove(due)
                now = due.first
                due.third()
            }
            now = end
        }
    }

    private val scheduler = FakeScheduler()
    private val log = mutableListOf<String>()
    private fun machine() = ButtonSlideStick(scheduler,
        pressButton = { log += "press" },
        releaseButton = { cancelled -> log += if (cancelled) "cancel" else "release" },
        stick = { x, y -> log += "stick %.3f %.3f".format(x, y) })

    @Test fun pressingTheButtonPressesItsActionAndCentresTheStick() {
        val m = machine()
        m.down(0, 100f, 100f, 100f)
        assertEquals(listOf("press", "stick 0.000 0.000"), log)
        assertTrue(m.active)
    }

    @Test fun slidingInsideTheDeadZoneKeepsTheStickCentred() {
        val m = machine()
        m.down(0, 100f, 100f, 100f)
        log.clear()
        m.move(0, 100f + 100f * SLIDE_STICK_DEAD_ZONE * 0.9f, 100f)
        assertTrue(log.isEmpty())
        assertEquals(0f, m.x, 0f)
    }

    @Test fun slidingPastTheDeadZoneOutputsDirectionAndNormalisedMagnitude() {
        val (x, y) = slideStickVector(0f, -50f, 100f)
        assertEquals(0f, x, 1e-5f)
        val expected = (0.5f - SLIDE_STICK_DEAD_ZONE) / (1f - SLIDE_STICK_DEAD_ZONE)
        assertEquals(-expected, y, 1e-5f)
        val (dx, dy) = slideStickVector(30f, 40f, 100f)
        assertEquals(0.75f, dx / dy, 1e-4f)
        assertTrue(hypot(dx, dy) > 0f && hypot(dx, dy) < 1f)
        val m = machine()
        m.down(0, 0f, 0f, 100f)
        log.clear()
        m.move(0, 0f, -50f)
        assertEquals(listOf("stick 0.000 %.3f".format(-expected)), log)
    }

    @Test fun slidingBeyondTheRadiusClampsToTheUnitCircle() {
        val (x, y) = slideStickVector(300f, 400f, 100f)
        assertEquals(1f, hypot(x, y), 1e-5f)
        assertEquals(0.6f, x, 1e-5f)
        assertEquals(0.8f, y, 1e-5f)
        val m = machine()
        m.down(0, 0f, 0f, 100f)
        m.move(0, -1000f, 0f)
        assertEquals(-1f, m.x, 1e-5f)
        assertEquals(0f, m.y, 1e-5f)
    }

    @Test fun radiusIsComfortableForSmallButtons() {
        assertEquals(64f * 3f, slideStickRadius(40f, 3f), 0f)
        assertEquals(220f, slideStickRadius(200f, 3f), 0f)
    }

    @Test fun movesFromOtherFingersAreIgnored() {
        val m = machine()
        m.down(0, 0f, 0f, 100f)
        m.move(1, 0f, -100f)
        assertEquals(0f, m.y, 0f)
        m.up(1)
        assertTrue(m.active)
    }

    @Test fun liftingReleasesTheButtonFirstAndCentresTheStickAfterAbout60ms() {
        val m = machine()
        m.down(0, 0f, 0f, 100f)
        m.move(0, 100f, 0f)
        log.clear()
        m.up(0)
        assertEquals(listOf("release"), log)
        assertFalse(m.active)
        scheduler.advance(59)
        assertEquals(listOf("release"), log)
        scheduler.advance(1)
        assertEquals(listOf("release", "stick 0.000 0.000"), log)
        assertEquals(60L, SLIDE_STICK_RELEASE_HOLD_MS)
    }

    @Test fun liftingWithoutDeflectionCentresImmediatelyWithoutATimer() {
        val m = machine()
        m.down(0, 0f, 0f, 100f)
        log.clear()
        m.up(0)
        assertEquals(listOf("release", "stick 0.000 0.000"), log)
        assertEquals(0, scheduler.pendingCount)
    }

    @Test fun pressingAgainDuringTheHoldCancelsTheOldCentringAndDoesNotCentreTheNewPress() {
        val m = machine()
        m.down(0, 0f, 0f, 100f)
        m.move(0, 0f, 100f)
        m.up(0)
        scheduler.advance(30)
        log.clear()
        m.down(0, 10f, 10f, 100f)
        assertEquals(listOf("stick 0.000 0.000", "press", "stick 0.000 0.000"), log)
        assertEquals(0, scheduler.pendingCount)
        m.move(0, 10f, 110f)
        log.clear()
        scheduler.advance(200)
        assertTrue(log.isEmpty())
        assertEquals(1f, m.y, 1e-5f)
    }

    @Test fun cancellingWhileHeldReleasesTheButtonAndCentresTheStick() {
        val m = machine()
        m.down(0, 0f, 0f, 100f)
        m.move(0, 0f, 100f)
        log.clear()
        m.cancel()
        assertEquals(listOf("cancel", "stick 0.000 0.000"), log)
        assertFalse(m.active)
    }

    @Test fun cancellingDuringTheHoldDropsTheTimerAndCentresImmediately() {
        val m = machine()
        m.down(0, 0f, 0f, 100f)
        m.move(0, 0f, 100f)
        m.up(0)
        log.clear()
        m.cancel()
        assertEquals(listOf("stick 0.000 0.000"), log)
        assertEquals(0, scheduler.pendingCount)
        log.clear()
        scheduler.advance(200)
        assertTrue(log.isEmpty())
    }

    @Test fun targetsMapToTheMatchingStick() {
        assertEquals(InputControl.LS, SlideStickTarget.LEFT.control)
        assertEquals(InputControl.RS, SlideStickTarget.RIGHT.control)
        assertNull(SlideStickTarget.NONE.control)
        assertEquals(SlideStickTarget.LEFT, SlideStickTarget.fromKey("left"))
        assertEquals(SlideStickTarget.RIGHT, SlideStickTarget.fromKey("right"))
        assertEquals(SlideStickTarget.NONE, SlideStickTarget.fromKey(null))
        assertEquals(SlideStickTarget.NONE, SlideStickTarget.fromKey("bogus"))
    }

    @Test fun perPressHoldMsZeroCentresImmediatelyWithoutScheduling() {
        val m = machine()
        m.down(0, 0f, 0f, 100f, holdMs = 0L)
        m.move(0, 100f, 0f)
        log.clear()
        m.up(0)
        assertEquals(listOf("release", "stick 0.000 0.000"), log)
        assertEquals(0, scheduler.pendingCount)
        assertEquals(0f, m.x, 0f)
        assertFalse(m.holdingAfterRelease)
    }

    @Test fun perPressCustomDeadZoneAndHoldMsOverrideDefaults() {
        val m = machine()
        m.down(0, 0f, 0f, 100f, deadZone = 0.30f, holdMs = 150L)
        log.clear()
        // 25% deflection exceeds default 11% deadzone but stays inside the custom 30% deadzone.
        m.move(0, 25f, 0f)
        assertTrue(log.isEmpty())
        assertEquals(0f, m.x, 0f)

        m.move(0, 65f, 0f)
        val expected = (0.65f - 0.30f) / (1f - 0.30f)
        assertEquals(listOf("stick %.3f 0.000".format(expected)), log)

        log.clear()
        m.up(0)
        assertEquals(listOf("release"), log)
        assertTrue(m.holdingAfterRelease)
        scheduler.advance(149)
        assertEquals(listOf("release"), log)
        scheduler.advance(1)
        assertEquals(listOf("release", "stick 0.000 0.000"), log)
        assertFalse(m.holdingAfterRelease)
    }

    @Test fun slideStickActionRoundTripsAllHoldVariantsAndCustomFields() {
        val holdActions = listOf(
            SlideStickHoldAction.None,
            SlideStickHoldAction.Native(),
            SlideStickHoldAction.Native(InputControl.RB),
            SlideStickHoldAction.Keys(listOf(29, 42)),
            SlideStickHoldAction.MouseButton(272),
        )
        for (holdAction in holdActions) {
            val action = InputAction.SlideStick(
                target = SlideStickTarget.RIGHT,
                holdAction = holdAction,
                releaseHoldMs = 120,
                deadZonePercent = 25,
                radiusScale = 1.5f,
                showIndicator = false,
            )
            val json = InputProfiles.encode(action)
            assertEquals("slide-stick", json.getString("type"))
            assertEquals(action, InputProfiles.decode(json))
        }
        assertEquals(
            InputAction.SlideStick(target = SlideStickTarget.LEFT),
            InputProfiles.decode(JSONObject().put("type", "slide-stick").put("target", "left")),
        )
        assertNull(InputProfiles.decode(InputProfiles.encode(InputAction.SlideStick(target = SlideStickTarget.NONE))))
    }

    @Test fun slideStickValidationChecksBoundsHoldActionsControlsAndClickEligibility() {
        val valid = InputAction.SlideStick()
        assertTrue(valid.validFor(InputControl.A))
        assertTrue(valid.copy(releaseHoldMs = 0, deadZonePercent = 0, radiusScale = 0.6f).validFor(InputControl.A))
        assertTrue(valid.copy(releaseHoldMs = 250, deadZonePercent = 35, radiusScale = 2.0f).validFor(InputControl.A))

        assertFalse(valid.copy(target = SlideStickTarget.NONE).validFor(InputControl.A))
        assertFalse(valid.copy(releaseHoldMs = -1).validFor(InputControl.A))
        assertFalse(valid.copy(releaseHoldMs = 251).validFor(InputControl.A))
        assertFalse(valid.copy(deadZonePercent = -1).validFor(InputControl.A))
        assertFalse(valid.copy(deadZonePercent = 36).validFor(InputControl.A))
        assertFalse(valid.copy(radiusScale = 0.59f).validFor(InputControl.A))
        assertFalse(valid.copy(radiusScale = 2.01f).validFor(InputControl.A))
        assertFalse(valid.copy(radiusScale = Float.NaN).validFor(InputControl.A))
        assertFalse(valid.copy(radiusScale = Float.POSITIVE_INFINITY).validFor(InputControl.A))

        assertFalse(valid.copy(holdAction = SlideStickHoldAction.Keys(emptyList())).validFor(InputControl.A))
        assertFalse(valid.copy(holdAction = SlideStickHoldAction.Keys((1..9).toList())).validFor(InputControl.A))
        assertFalse(valid.copy(holdAction = SlideStickHoldAction.Keys(listOf(29, 29))).validFor(InputControl.A))
        assertFalse(valid.copy(holdAction = SlideStickHoldAction.Keys(listOf(0))).validFor(InputControl.A))
        assertFalse(valid.copy(holdAction = SlideStickHoldAction.Keys(listOf(256))).validFor(InputControl.A))
        assertFalse(valid.copy(holdAction = SlideStickHoldAction.MouseButton(271)).validFor(InputControl.A))
        assertFalse(valid.copy(holdAction = SlideStickHoldAction.MouseButton(277)).validFor(InputControl.A))
        assertFalse(valid.copy(holdAction = SlideStickHoldAction.Native(InputControl.LS)).validFor(InputControl.A))
        assertTrue(valid.copy(holdAction = SlideStickHoldAction.MouseButton(272)).validFor(InputControl.A))
        assertTrue(valid.copy(holdAction = SlideStickHoldAction.Keys(listOf(29, 42))).validFor(InputControl.A))
        assertTrue(valid.copy(holdAction = SlideStickHoldAction.Native(InputControl.RB)).validFor(InputControl.A))

        assertFalse(valid.validFor(InputControl.LS))
        assertFalse(valid.validFor(InputControl.RS))
        assertFalse(valid.validFor(InputControl.LEFT_PAD))
        assertFalse(valid.validForClick())
    }

    @Test fun showsLeftMouseButtonOnlyMatchesSlideStickBoundToLeftMouseButton() {
        val button = InputSurfaceElement(InputControl.A, .8f, .6f, .1f, .1f, id = "custom:slide")
        val game = InputProfile.defaults(InputProfile.GAME)
        fun shows(action: InputAction) = game.copy(elements = mapOf(InputRole.PRIMARY to mapOf(button.id to action)))
            .showsLeftMouseButton(InputRole.PRIMARY, listOf(button), game)

        assertTrue(shows(InputAction.SlideStick(holdAction = SlideStickHoldAction.MouseButton(272))))
        assertFalse(shows(InputAction.SlideStick(holdAction = SlideStickHoldAction.MouseButton(273))))
        assertFalse(shows(InputAction.SlideStick(holdAction = SlideStickHoldAction.None)))
        assertFalse(shows(InputAction.SlideStick(holdAction = SlideStickHoldAction.Native())))
        assertFalse(shows(InputAction.SlideStick(holdAction = SlideStickHoldAction.Native(InputControl.RB))))
        assertFalse(shows(InputAction.SlideStick(holdAction = SlideStickHoldAction.Keys(listOf(29)))))
        assertFalse(shows(InputAction.TouchHoldLeft()))
        assertFalse(shows(InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.HOLD_DRAG)))
    }

    @Test fun routerDispatchesAllSlideStickHoldActionsAndReleasesOnReleaseAll() {
        val events = mutableListOf<String>()
        val router = InputRouter(object : InputOutput {
            override fun key(code: Int, down: Boolean) { events += "key $code $down" }
            override fun button(code: Int, down: Boolean) { events += "button $code $down" }
            override fun pointer(dx: Float, dy: Float) {}
            override fun scroll(steps: Int) {}
            override fun command(command: InputCommand) {}
            override fun requestMotion() {}
        })
        val button = InputSurfaceElement(InputControl.A, .8f, .6f, .1f, .1f, id = "custom:slide")
        val channel = router.channel(InputRole.PRIMARY, button.control, element = button)

        router.setProfile(InputProfile("none", elements = mapOf(InputRole.PRIMARY to mapOf(button.id to InputAction.SlideStick(holdAction = SlideStickHoldAction.None)))))
        assertNull(channel.update(1f))
        assertNull(channel.update(0f))
        assertTrue(events.isEmpty())

        router.setProfile(InputProfile("native-default", elements = mapOf(InputRole.PRIMARY to mapOf(button.id to InputAction.SlideStick(holdAction = SlideStickHoldAction.Native())))))
        assertEquals(InputControl.A, channel.update(1f))
        assertEquals(InputControl.A, channel.update(0f))
        assertTrue(events.isEmpty())

        router.setProfile(InputProfile("native-rb", elements = mapOf(InputRole.PRIMARY to mapOf(button.id to InputAction.SlideStick(holdAction = SlideStickHoldAction.Native(InputControl.RB))))))
        assertEquals(InputControl.RB, channel.update(1f))
        assertEquals(InputControl.RB, channel.update(0f))
        assertTrue(events.isEmpty())

        router.setProfile(InputProfile("keys", elements = mapOf(InputRole.PRIMARY to mapOf(button.id to InputAction.SlideStick(holdAction = SlideStickHoldAction.Keys(listOf(29, 42)))))))
        assertNull(channel.update(1f))
        assertNull(channel.update(0f))
        assertEquals(listOf("key 29 true", "key 42 true", "key 42 false", "key 29 false"), events)

        events.clear()
        channel.update(1f)
        router.releaseAll()
        assertEquals(listOf("key 29 true", "key 42 true", "key 42 false", "key 29 false"), events)
        channel.update(0f)

        events.clear()
        router.setProfile(InputProfile("mouse", elements = mapOf(InputRole.PRIMARY to mapOf(button.id to InputAction.SlideStick(holdAction = SlideStickHoldAction.MouseButton(272))))))
        assertNull(channel.update(1f))
        assertNull(channel.update(0f))
        assertEquals(listOf("button 272 true", "button 272 false"), events)

        events.clear()
        channel.update(1f)
        router.releaseAll()
        assertEquals(listOf("button 272 true", "button 272 false"), events)
    }
}
