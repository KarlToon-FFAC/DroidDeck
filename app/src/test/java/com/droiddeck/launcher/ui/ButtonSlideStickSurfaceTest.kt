package com.droiddeck.launcher.ui

import android.content.Context
import android.view.MotionEvent
import android.view.View
import com.droiddeck.launcher.input.*
import java.io.File
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, shadows = [JoyConPadTest.RecordingWriter::class])
class ButtonSlideStickSurfaceTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val bridge = PadBridge(File(context.cacheDir, "slide-stick"))
    private val events = mutableListOf<String>()
    private val touchHoldTriggers = mutableListOf<Pair<InputAction.TouchHoldLeft, Boolean>>()
    private val router = InputRouter(object : InputOutput {
        override fun key(code: Int, down: Boolean) { events += "key $code $down" }
        override fun button(code: Int, down: Boolean) { events += "button $code $down" }
        override fun pointer(dx: Float, dy: Float) {}
        override fun scroll(steps: Int) {}
        override fun command(command: InputCommand) {}
        override fun requestMotion() {}
        override fun touchHoldLeftTrigger(action: InputAction.TouchHoldLeft, down: Boolean) {
            touchHoldTriggers += action to down
        }
    })
    private lateinit var view: OnScreenControls
    private val b = InputSurfaceElement(InputControl.B, .7f, .55f, .2f, .2f)
    private var time = 1000L

    @Before fun setup() {
        bridge.setInputRouter(router)
        view = OnScreenControls(context, bridge)
    }

    @After fun close() {
        TouchHoldLeftState.dragFromButton = null
        view.releaseAll()
        bridge.stop()
    }

    private fun show(vararg elements: InputSurfaceElement) {
        view.updateLayout(SavedInputLayout("touch", "Touch", elements.toList(), aspect = 1000f / 600f))
        view.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 1000, 600)
    }

    private fun state() = JoyConPadTest.RecordingWriter.pads[0] ?: PadState()

    private fun touch(action: Int, vararg pointers: Pair<Int, Pair<Float, Float>>): Boolean {
        val properties = pointers.map { (id, _) -> MotionEvent.PointerProperties().apply { this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER } }.toTypedArray()
        val coords = pointers.map { (_, position) -> MotionEvent.PointerCoords().apply { x = position.first; y = position.second; pressure = 1f; size = 1f } }.toTypedArray()
        val event = MotionEvent.obtain(1000L, time++, action, pointers.size, properties, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        return try { view.dispatchTouchEvent(event) } finally { event.recycle() }
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    // R1 button: centre at (150, 150) on a 1000x600 surface.
    private val r1 = InputSurfaceElement(InputControl.RB, .1f, .15f, .1f, .2f, name = "R1")

    @Test fun defaultOnReleaseModeDefersStickUntilLiftAndReleasesButtonAfterLead() {
        show(r1.copy(slideStick = SlideStickTarget.LEFT), b)
        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        assertTrue(state().isDown(PadState.RB))
        assertEquals(0f, state().leftX, 0f)
        // Slide far right, well outside the button: stick stays centered while sliding.
        touch(MotionEvent.ACTION_MOVE, 1 to (800f to 150f))
        assertTrue(state().isDown(PadState.RB))
        assertEquals(0f, state().leftX, 0f)
        assertEquals(0f, state().leftY, 0f)
        assertEquals(0f, state().rightX, 0f)
        // Slide onto button B: R1 stays held and B is not pressed.
        touch(MotionEvent.ACTION_MOVE, 1 to (800f to 390f))
        assertTrue(state().isDown(PadState.RB))
        assertFalse(state().isDown(PadState.B))
        assertEquals(0f, state().leftX, 0f)
        assertEquals(0f, state().leftY, 0f)
        touch(MotionEvent.ACTION_MOVE, 1 to (150f to 30f))
        assertEquals(0f, state().leftY, 0f)

        // Lifting sends the final stick direction first, keeping the button pressed for the lead window.
        touch(MotionEvent.ACTION_UP, 1 to (150f to 30f))
        assertTrue("stick direction is sent immediately on lift", state().leftY < -0.3f)
        assertTrue("button stays held during release lead window", state().isDown(PadState.RB))

        idle(SLIDE_STICK_RELEASE_LEAD_MS)
        assertFalse("button releases after lead window", state().isDown(PadState.RB))
        assertTrue("stick direction is held briefly after button release", state().leftY < -0.3f)

        idle(80)
        assertEquals(0f, state().leftY, 0f)
    }

    @Test fun onReleaseModeSlidingBackToCenterCancelsWithoutSendingStick() {
        show(r1.copy(slideStick = SlideStickTarget.LEFT), b)
        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        assertTrue(state().isDown(PadState.RB))
        touch(MotionEvent.ACTION_MOVE, 1 to (800f to 150f))
        assertEquals(0f, state().leftX, 0f)
        touch(MotionEvent.ACTION_MOVE, 1 to (150f to 150f))
        touch(MotionEvent.ACTION_UP, 1 to (150f to 150f))
        assertFalse("button releases immediately on cancel inside deadzone", state().isDown(PadState.RB))
        assertEquals(0f, state().leftX, 0f)
        assertEquals(0f, state().leftY, 0f)
        idle(120)
        assertEquals(0f, state().leftX, 0f)
        assertEquals(0f, state().leftY, 0f)
    }

    @Test fun whileSlidingModeDrivesStickContinuouslyAndReleasesButtonImmediatelyOnLift() {
        val action = InputAction.SlideStick(
            target = SlideStickTarget.LEFT,
            trigger = SlideStickTrigger.WHILE_SLIDING,
        )
        router.setProfile(InputProfile("slide-while", elements = mapOf(InputRole.PRIMARY to mapOf(r1.id to action))))
        show(r1, b)
        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        assertTrue(state().isDown(PadState.RB))
        assertEquals(0f, state().leftX, 0f)
        // Slide far right, well outside the button.
        touch(MotionEvent.ACTION_MOVE, 1 to (800f to 150f))
        assertTrue(state().isDown(PadState.RB))
        assertTrue(state().leftX > 0.9f)
        assertEquals(0f, state().leftY, 1e-4f)
        assertEquals(0f, state().rightX, 0f)
        // Slide onto button B: R1 stays held and B is not pressed.
        touch(MotionEvent.ACTION_MOVE, 1 to (800f to 390f))
        assertTrue(state().isDown(PadState.RB))
        assertFalse(state().isDown(PadState.B))
        assertTrue(state().leftX > 0.5f)
        assertTrue(state().leftY > 0.1f)
        touch(MotionEvent.ACTION_MOVE, 1 to (150f to 30f))
        assertTrue(state().leftY < -0.3f)
        touch(MotionEvent.ACTION_UP, 1 to (150f to 30f))
        assertFalse(state().isDown(PadState.RB))
        assertTrue("stick direction is held briefly after release", state().leftY < -0.3f)
        idle(80)
        assertEquals(0f, state().leftY, 0f)
    }

    @Test fun slidingOnARightStickButtonDrivesTheRightStick() {
        show(r1.copy(slideStick = SlideStickTarget.RIGHT))
        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        touch(MotionEvent.ACTION_MOVE, 1 to (150f to 400f))
        assertTrue(state().isDown(PadState.RB))
        assertEquals(0f, state().rightY, 0f)
        assertEquals(0f, state().leftY, 0f)
        touch(MotionEvent.ACTION_UP, 1 to (150f to 400f))
        assertTrue(state().isDown(PadState.RB))
        assertEquals(1f, state().rightY, 1e-4f)
        assertEquals(0f, state().leftY, 0f)
        idle(SLIDE_STICK_RELEASE_LEAD_MS)
        assertFalse(state().isDown(PadState.RB))
        assertEquals(1f, state().rightY, 1e-4f)
        idle(80)
        assertEquals(0f, state().rightY, 0f)
    }

    @Test fun aSlideStickDoesNotZeroAVirtualStickThatIsHeldElsewhere() {
        val stick = InputSurfaceElement(InputControl.LS, .4f, .3f, .2f, .4f, floating = false)
        show(r1.copy(slideStick = SlideStickTarget.LEFT), stick)
        touch(MotionEvent.ACTION_DOWN, 2 to (500f to 200f))
        val held = state().leftY
        assertTrue(held < -0.3f)
        touch(MotionEvent.ACTION_POINTER_DOWN or (0 shl 8), 2 to (500f to 200f), 1 to (150f to 150f))
        assertEquals(held, state().leftY, 1e-4f)
        touch(MotionEvent.ACTION_POINTER_UP or (1 shl 8), 2 to (500f to 200f), 1 to (150f to 150f))
        idle(80)
        assertEquals(held, state().leftY, 1e-4f)
        touch(MotionEvent.ACTION_UP, 2 to (500f to 200f))
    }

    @Test fun pressingAgainDuringTheHoldKeepsTheNewPressInControl() {
        show(r1.copy(slideStick = SlideStickTarget.LEFT))
        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        touch(MotionEvent.ACTION_MOVE, 1 to (150f to 400f))
        touch(MotionEvent.ACTION_UP, 1 to (150f to 400f))
        idle(SLIDE_STICK_RELEASE_LEAD_MS + 20)
        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        assertTrue(state().isDown(PadState.RB))
        assertEquals(0f, state().leftY, 0f)
        touch(MotionEvent.ACTION_MOVE, 1 to (150f to 20f))
        idle(100)
        assertTrue(state().isDown(PadState.RB))
        assertEquals(0f, state().leftY, 0f)
        touch(MotionEvent.ACTION_UP, 1 to (150f to 20f))
        assertTrue(state().leftY < -0.3f)
        idle(SLIDE_STICK_RELEASE_LEAD_MS + 80)
        assertFalse(state().isDown(PadState.RB))
        assertEquals(0f, state().leftY, 0f)
    }

    @Test fun cancellingOrReleasingInputsCentresTheStickAndReleasesTheButtonAtOnce() {
        show(r1.copy(slideStick = SlideStickTarget.LEFT))
        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        touch(MotionEvent.ACTION_MOVE, 1 to (150f to 400f))
        touch(MotionEvent.ACTION_CANCEL, 1 to (150f to 400f))
        assertFalse(state().isDown(PadState.RB))
        assertEquals(0f, state().leftY, 0f)

        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        touch(MotionEvent.ACTION_MOVE, 1 to (150f to 400f))
        touch(MotionEvent.ACTION_UP, 1 to (150f to 400f))
        assertTrue(state().leftY > 0.3f)
        assertTrue(state().isDown(PadState.RB))
        view.releaseAll()
        assertEquals(0f, state().leftY, 0f)
        assertFalse(state().isDown(PadState.RB))
        idle(120)
        assertEquals(0f, state().leftY, 0f)
        assertFalse(state().isDown(PadState.RB))
    }

    @Test fun aPlainButtonStillLetsAFingerSlideToTheNextButton() {
        show(r1, b)
        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        assertTrue(state().isDown(PadState.RB))
        touch(MotionEvent.ACTION_MOVE, 1 to (800f to 390f))
        assertFalse(state().isDown(PadState.RB))
        assertTrue(state().isDown(PadState.B))
        assertEquals(0f, state().leftX, 0f)
        touch(MotionEvent.ACTION_UP, 1 to (800f to 390f))
        assertFalse(state().isDown(PadState.B))
    }

    @Test fun slideStickRoundTripsThroughLayoutJsonAndOldLayoutsDefaultToOff() {
        val library = InputLibraries.read(context)
        val layout = library.layouts.first { l -> l.elements.any { it.kind == InputElementKind.BUTTON } }
        val button = layout.elements.first { it.kind == InputElementKind.BUTTON }
        for (target in listOf(SlideStickTarget.LEFT, SlideStickTarget.RIGHT)) {
            val changed = library.withLayout(layout.copy(elements = layout.elements.map { if (it.id == button.id) it.copy(slideStick = target) else it })).validate()
            val encoded = InputLibraries.encode(changed)
            assertTrue(encoded.contains("slideStick") && encoded.contains(target.key))
            val back = InputLibraries.decode(encoded)!!
            assertEquals(target, back.layouts.first { it.id == layout.id }.elements.first { it.id == button.id }.slideStick)
        }
        val plain = InputLibraries.encode(library)
        assertFalse(plain.contains("slideStick"))
        assertTrue(InputLibraries.decode(plain)!!.layouts.all { l -> (l.elements + l.rotated).all { it.slideStick == SlideStickTarget.NONE } })
        // Strip nothing: an old JSON simply lacks the key.
        val root = JSONObject(plain)
        assertFalse(root.toString().contains("slideStick"))
    }

    @Test fun slideStickIsOnlyValidOnButtonsWithoutToggleOrTurbo() {
        val library = InputLibraries.read(context)
        val layout = library.layouts.first { l -> l.elements.any { it.kind == InputElementKind.BUTTON } && l.elements.any { it.kind == InputElementKind.STICK } }
        val button = layout.elements.first { it.kind == InputElementKind.BUTTON }
        val stick = layout.elements.first { it.kind == InputElementKind.STICK }
        assertThrows(IllegalArgumentException::class.java) {
            library.withLayout(layout.copy(elements = layout.elements.map { if (it.id == stick.id) it.copy(slideStick = SlideStickTarget.LEFT) else it })).validate()
        }
        assertThrows(IllegalArgumentException::class.java) {
            library.withLayout(layout.copy(elements = layout.elements.map { if (it.id == button.id) it.copy(slideStick = SlideStickTarget.LEFT, turbo = true) else it })).validate()
        }
    }

    @Test fun slideStickActionWithNativeHoldHonoursCustomDeadZoneRadiusAndHoldMsWhileSliding() {
        val action = InputAction.SlideStick(
            target = SlideStickTarget.RIGHT,
            holdAction = SlideStickHoldAction.Native(InputControl.LB),
            releaseHoldMs = 150,
            deadZonePercent = 30,
            radiusScale = 1.5f,
            trigger = SlideStickTrigger.WHILE_SLIDING,
        )
        router.setProfile(InputProfile("slide-native", elements = mapOf(InputRole.PRIMARY to mapOf(r1.id to action))))
        show(r1, b)
        val density = context.resources.displayMetrics.density
        val baseRadius = slideStickRadius(100f, density)
        val radius = baseRadius * action.radiusScale

        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        assertTrue(state().isDown(PadState.LB))
        assertFalse(state().isDown(PadState.RB))
        assertEquals(0f, state().rightX, 0f)

        // Past default 11% deadzone but inside custom 30% deadzone.
        touch(MotionEvent.ACTION_MOVE, 1 to (150f + radius * 0.25f to 150f))
        assertEquals(0f, state().rightX, 0f)

        // Reaches full deflection at radiusScale=1.0, but remains partial at radiusScale=1.5.
        touch(MotionEvent.ACTION_MOVE, 1 to (150f + baseRadius to 150f))
        val expected = (baseRadius - radius * 0.30f) / (radius - radius * 0.30f)
        assertEquals(expected, state().rightX, 1e-3f)

        // Sliding over button B keeps LB held and does not trigger B.
        touch(MotionEvent.ACTION_MOVE, 1 to (800f to 390f))
        assertTrue(state().isDown(PadState.LB))
        assertFalse(state().isDown(PadState.B))
        assertTrue(state().rightX > 0.5f)
        assertTrue(state().rightY > 0.1f)

        touch(MotionEvent.ACTION_UP, 1 to (800f to 390f))
        assertFalse(state().isDown(PadState.LB))
        idle(100)
        assertTrue("stick remains held past default 60ms until custom 150ms", state().rightX > 0.5f)
        idle(60)
        assertEquals(0f, state().rightX, 0f)
        assertEquals(0f, state().rightY, 0f)
    }

    @Test fun slideStickActionOnReleaseHonoursCustomDeadZoneRadiusAndHoldMs() {
        val action = InputAction.SlideStick(
            target = SlideStickTarget.RIGHT,
            holdAction = SlideStickHoldAction.Native(InputControl.LB),
            releaseHoldMs = 150,
            deadZonePercent = 30,
            radiusScale = 1.5f,
            trigger = SlideStickTrigger.ON_RELEASE,
        )
        router.setProfile(InputProfile("slide-native-release", elements = mapOf(InputRole.PRIMARY to mapOf(r1.id to action))))
        show(r1, b)
        val density = context.resources.displayMetrics.density
        val baseRadius = slideStickRadius(100f, density)
        val radius = baseRadius * action.radiusScale

        // Release inside custom 30% deadzone cancels cleanly.
        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        assertTrue(state().isDown(PadState.LB))
        touch(MotionEvent.ACTION_MOVE, 1 to (150f + radius * 0.25f to 150f))
        touch(MotionEvent.ACTION_UP, 1 to (150f + radius * 0.25f to 150f))
        assertFalse(state().isDown(PadState.LB))
        assertEquals(0f, state().rightX, 0f)

        // Release outside deadzone defers stick until lift, then holds button for lead, then holds stick for 150ms.
        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        touch(MotionEvent.ACTION_MOVE, 1 to (150f + baseRadius to 150f))
        assertEquals(0f, state().rightX, 0f)
        touch(MotionEvent.ACTION_UP, 1 to (150f + baseRadius to 150f))
        val expected = (baseRadius - radius * 0.30f) / (radius - radius * 0.30f)
        assertEquals(expected, state().rightX, 1e-3f)
        assertTrue(state().isDown(PadState.LB))
        idle(SLIDE_STICK_RELEASE_LEAD_MS)
        assertFalse(state().isDown(PadState.LB))
        idle(100)
        assertEquals(expected, state().rightX, 1e-3f)
        idle(60)
        assertEquals(0f, state().rightX, 0f)
    }

    @Test fun slideStickActionWithKeysDispatchesKeysHonoursZeroHoldAndKeepsHeldOutsideBounds() {
        val action = InputAction.SlideStick(
            target = SlideStickTarget.LEFT,
            holdAction = SlideStickHoldAction.Keys(listOf(29, 42)),
            releaseHoldMs = 0,
            deadZonePercent = 20,
            radiusScale = 1.2f,
            trigger = SlideStickTrigger.WHILE_SLIDING,
        )
        router.setProfile(InputProfile("slide-keys", elements = mapOf(InputRole.PRIMARY to mapOf(r1.id to action))))
        show(r1, b)
        val density = context.resources.displayMetrics.density
        val radius = slideStickRadius(100f, density) * action.radiusScale

        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        assertEquals(listOf("key 29 true", "key 42 true"), events)
        assertFalse(state().isDown(PadState.RB))

        touch(MotionEvent.ACTION_MOVE, 1 to (150f + radius * 0.15f to 150f))
        assertEquals(0f, state().leftX, 0f)

        touch(MotionEvent.ACTION_MOVE, 1 to (150f + radius * 0.6f to 150f))
        assertEquals(0.5f, state().leftX, 1e-3f)

        touch(MotionEvent.ACTION_MOVE, 1 to (800f to 390f))
        assertEquals(listOf("key 29 true", "key 42 true"), events)
        assertFalse(state().isDown(PadState.B))
        assertTrue(state().leftX > 0.5f)

        touch(MotionEvent.ACTION_UP, 1 to (800f to 390f))
        assertEquals(listOf("key 29 true", "key 42 true", "key 42 false", "key 29 false"), events)
        assertEquals(0f, state().leftX, 0f)
        assertEquals(0f, state().leftY, 0f)
    }

    @Test fun slideStickActionWithKeysOnReleaseSendsStickBeforeReleasingKeys() {
        val action = InputAction.SlideStick(
            target = SlideStickTarget.LEFT,
            holdAction = SlideStickHoldAction.Keys(listOf(29, 42)),
            releaseHoldMs = 0,
        )
        router.setProfile(InputProfile("slide-keys-release", elements = mapOf(InputRole.PRIMARY to mapOf(r1.id to action))))
        show(r1, b)

        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        assertEquals(listOf("key 29 true", "key 42 true"), events)

        touch(MotionEvent.ACTION_MOVE, 1 to (800f to 390f))
        assertEquals(0f, state().leftX, 0f)
        assertEquals(listOf("key 29 true", "key 42 true"), events)

        touch(MotionEvent.ACTION_UP, 1 to (800f to 390f))
        assertTrue(state().leftX > 0.5f)
        assertEquals(listOf("key 29 true", "key 42 true"), events)

        idle(SLIDE_STICK_RELEASE_LEAD_MS)
        assertEquals(listOf("key 29 true", "key 42 true", "key 42 false", "key 29 false"), events)
        assertEquals(0f, state().leftX, 0f)
        assertEquals(0f, state().leftY, 0f)
    }

    @Test fun slideStickActionWithNoneDrivesOnlyTheStickWithoutButtonOutput() {
        val action = InputAction.SlideStick(
            target = SlideStickTarget.LEFT,
            holdAction = SlideStickHoldAction.None,
            releaseHoldMs = 40,
        )
        router.setProfile(InputProfile("slide-none", elements = mapOf(InputRole.PRIMARY to mapOf(r1.id to action))))
        show(r1, b)

        touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
        assertTrue(events.isEmpty())
        assertFalse(state().isDown(PadState.RB))

        touch(MotionEvent.ACTION_MOVE, 1 to (800f to 390f))
        assertTrue(events.isEmpty())
        assertFalse(state().isDown(PadState.B))
        assertEquals(0f, state().leftX, 0f)
        assertEquals(0f, state().leftY, 0f)

        touch(MotionEvent.ACTION_UP, 1 to (800f to 390f))
        assertTrue(events.isEmpty())
        assertTrue(state().leftX > 0.5f)
        assertTrue(state().leftY > 0.1f)
        idle(SLIDE_STICK_RELEASE_LEAD_MS)
        assertTrue(state().leftX > 0.5f)
        idle(50)
        assertEquals(0f, state().leftX, 0f)
        assertEquals(0f, state().leftY, 0f)
    }

    @Test fun holdDragButtonEmitsDeltasRespectsDeadzoneAndDoesNotTriggerNeighborButton() {
        val action = InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.HOLD_DRAG, dragDeadzoneDp = 10)
        val drags = mutableListOf<Triple<Float, Float, InputAction.TouchHoldLeft>>()
        TouchHoldLeftState.dragFromButton = { dx, dy, cfg -> drags += Triple(dx, dy, cfg) }
        try {
            router.setProfile(InputProfile("hold-drag", elements = mapOf(InputRole.PRIMARY to mapOf(r1.id to action))))
            show(r1, b)
            val density = context.resources.displayMetrics.density

            touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
            assertEquals(listOf(action to true), touchHoldTriggers)
            assertTrue(drags.isEmpty())

            // Inside 10dp deadzone: suppressed.
            touch(MotionEvent.ACTION_MOVE, 1 to (150f + 5f * density to 150f))
            assertTrue(drags.isEmpty())

            // Crosses 10dp deadzone: emits delta from last touch position.
            touch(MotionEvent.ACTION_MOVE, 1 to (150f + 12f * density to 150f))
            assertEquals(1, drags.size)
            assertEquals(7f * density, drags[0].first, 1e-3f)
            assertEquals(0f, drags[0].second, 1e-3f)
            assertEquals(action, drags[0].third)

            // Subsequent small move emits because dragging is already active.
            touch(MotionEvent.ACTION_MOVE, 1 to (150f + 14f * density to 150f))
            assertEquals(2, drags.size)
            assertEquals(2f * density, drags[1].first, 1e-3f)
            assertEquals(0f, drags[1].second, 1e-3f)

            // Sliding onto button B keeps hold-drag active and does not press B.
            touch(MotionEvent.ACTION_MOVE, 1 to (800f to 390f))
            assertEquals(listOf(action to true), touchHoldTriggers)
            assertFalse(state().isDown(PadState.B))
            assertEquals(3, drags.size)
            assertEquals(800f - (150f + 14f * density), drags[2].first, 1e-3f)
            assertEquals(240f, drags[2].second, 1e-3f)

            touch(MotionEvent.ACTION_UP, 1 to (800f to 390f))
            assertEquals(listOf(action to true, action to false), touchHoldTriggers)
            assertFalse(state().isDown(PadState.B))
        } finally {
            TouchHoldLeftState.dragFromButton = null
        }
    }

    @Test fun holdDragButtonWithZeroDeadzoneEmitsImmediatelyAndReleasesOnCancel() {
        val action = InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.HOLD_DRAG, dragDeadzoneDp = 0)
        val drags = mutableListOf<Triple<Float, Float, InputAction.TouchHoldLeft>>()
        TouchHoldLeftState.dragFromButton = { dx, dy, cfg -> drags += Triple(dx, dy, cfg) }
        try {
            router.setProfile(InputProfile("hold-drag-zero", elements = mapOf(InputRole.PRIMARY to mapOf(r1.id to action))))
            show(r1, b)

            touch(MotionEvent.ACTION_DOWN, 1 to (150f to 150f))
            touch(MotionEvent.ACTION_MOVE, 1 to (152f to 153f))
            assertEquals(1, drags.size)
            assertEquals(2f, drags[0].first, 1e-3f)
            assertEquals(3f, drags[0].second, 1e-3f)
            assertEquals(action, drags[0].third)

            touch(MotionEvent.ACTION_CANCEL, 1 to (152f to 153f))
            assertEquals(listOf(action to true, action to false), touchHoldTriggers)
        } finally {
            TouchHoldLeftState.dragFromButton = null
        }
    }
}
