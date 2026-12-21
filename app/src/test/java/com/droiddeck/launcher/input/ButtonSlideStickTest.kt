package com.droiddeck.launcher.input

import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test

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
}
