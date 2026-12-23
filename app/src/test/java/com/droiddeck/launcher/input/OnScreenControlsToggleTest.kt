package com.droiddeck.launcher.input

import android.content.Context
import android.view.MotionEvent
import android.view.View
import java.io.File
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, shadows = [JoyConPadTest.RecordingWriter::class])
class OnScreenControlsToggleTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val bridge = PadBridge(File(context.cacheDir, "surface-overlay-toggle"))
    private lateinit var view: OnScreenControls
    private val button = InputSurfaceElement(InputControl.A, .7f, .3f, .2f, .3f)
    private val pinned = InputSurfaceElement(InputControl.B, .1f, .3f, .2f, .3f, alwaysShown = true)
    private val keyboard = InputSurfaceElement(InputControl.A, .4f, .4f, .1f, .1f, "builtin:keyboard", name = "Keyboard")
    private var time = 1000L

    @Before fun setup() {
        context.getSharedPreferences("controller", Context.MODE_PRIVATE).edit().clear().commit()
        view = OnScreenControls(context, bridge)
        view.updateLayout(SavedInputLayout("test", "Test", listOf(pinned, button, keyboard), aspect = ASPECT))
        measure(view)
    }

    @After fun close() {
        view.releaseAll()
        bridge.stop()
    }

    private fun state() = JoyConPadTest.RecordingWriter.pads[0] ?: PadState()

    private fun measure(target: View) {
        target.measure(
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
        )
        target.layout(0, 0, 1000, 600)
    }

    private fun togglePoint(): Pair<Float, Float> {
        val density = context.resources.displayMetrics.density
        return (34 * density) to (600 - 34 * density)
    }

    private fun touch(action: Int, x: Float, y: Float, id: Int = 0): Boolean {
        val event = MotionEvent.obtain(
            1000L,
            time++,
            action,
            1,
            arrayOf(MotionEvent.PointerProperties().apply { this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER }),
            arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f }),
            0,
            0,
            1f,
            1f,
            0,
            0,
            0,
            0,
        )
        return try { view.dispatchTouchEvent(event) } finally { event.recycle() }
    }

    @Test fun controllerPrefsDefaultsShowControlsToggleToTruePersistsAndResets() {
        assertTrue(ControllerPrefs.showControlsToggle(context))
        assertTrue(ControllerPrefs.read(context).showControlsToggle)
        ControllerPrefs.setShowControlsToggle(context, false)
        assertFalse(ControllerPrefs.showControlsToggle(context))
        assertFalse(ControllerPrefs.read(context).showControlsToggle)
        ControllerPrefs.resetAll(context)
        assertTrue(ControllerPrefs.showControlsToggle(context))
    }

    @Test fun hidingQuickToggleRemovesTouchTargetAndShowsItAgainWhenReenabled() {
        val (x, y) = togglePoint()
        assertTrue(view.showQuickToggle)
        assertTrue(view.isQuickToggleVisible)
        assertTrue(view.takesTouchAt(x, y))

        view.setShowQuickToggle(false)
        measure(view)
        assertFalse(view.showQuickToggle)
        assertFalse(view.isQuickToggleVisible)
        assertFalse(view.takesTouchAt(x, y))

        view.setShowQuickToggle(true)
        measure(view)
        assertTrue(view.showQuickToggle)
        assertTrue(view.isQuickToggleVisible)
        assertTrue(view.takesTouchAt(x, y))
    }

    @Test fun hidingQuickToggleWhileQuickHiddenClearsHiddenStateAndReleasesInputs() {
        view.setQuickHidden(true)
        measure(view)
        assertTrue(view.isQuickHidden)
        assertFalse(view.takesTouchAt(800f, 250f))
        assertTrue(view.takesTouchAt(450f, 270f))

        touch(MotionEvent.ACTION_DOWN, 200f, 270f)
        assertTrue(state().isDown(PadState.B))

        view.setShowQuickToggle(false)
        measure(view)
        assertFalse(view.isQuickHidden)
        assertFalse(view.isQuickToggleVisible)
        assertFalse(state().isDown(PadState.B))
        assertTrue(view.takesTouchAt(800f, 250f))
    }

    @Test fun settingSameShowQuickToggleStateIsANoOp() {
        touch(MotionEvent.ACTION_DOWN, 800f, 250f)
        assertTrue(state().isDown(PadState.A))
        view.setShowQuickToggle(true)
        assertTrue(state().isDown(PadState.A))
        touch(MotionEvent.ACTION_UP, 800f, 250f)

        view.setShowQuickToggle(false)
        measure(view)
        view.setQuickHidden(true)
        measure(view)
        assertFalse(view.isQuickHidden)
        assertTrue(view.takesTouchAt(800f, 250f))
    }

    @Test fun persistedPreferenceInitializesNewControlsAndModeGatesStillHideToggle() {
        ControllerPrefs.setShowControlsToggle(context, false)
        val hiddenOnInit = OnScreenControls(context, bridge)
        try {
            assertFalse(hiddenOnInit.showQuickToggle)
            hiddenOnInit.updateLayout(SavedInputLayout("test", "Test", listOf(button), aspect = ASPECT))
            measure(hiddenOnInit)
            assertFalse(hiddenOnInit.isQuickToggleVisible)

            hiddenOnInit.setShowQuickToggle(true)
            measure(hiddenOnInit)
            assertTrue(hiddenOnInit.isQuickToggleVisible)

            hiddenOnInit.setButtonsOnly(true)
            measure(hiddenOnInit)
            assertFalse(hiddenOnInit.isQuickToggleVisible)
            hiddenOnInit.setButtonsOnly(false)
            measure(hiddenOnInit)
            assertTrue(hiddenOnInit.isQuickToggleVisible)

            hiddenOnInit.setPinnedOnly(true)
            measure(hiddenOnInit)
            assertFalse(hiddenOnInit.isQuickToggleVisible)
            hiddenOnInit.setPinnedOnly(false)
            measure(hiddenOnInit)
            assertTrue(hiddenOnInit.isQuickToggleVisible)

            hiddenOnInit.updateLayout(null)
            measure(hiddenOnInit)
            assertFalse(hiddenOnInit.isQuickToggleVisible)
        } finally {
            hiddenOnInit.releaseAll()
        }

        val docked = OnScreenControls(context, bridge, dock = OnScreenLayout.Dock(portrait = false, grips = false))
        try {
            docked.updateLayout(SavedInputLayout("test", "Test", listOf(button), aspect = ASPECT))
            measure(docked)
            assertFalse(docked.isQuickToggleVisible)
        } finally {
            docked.releaseAll()
        }
    }

    private companion object {
        const val ASPECT = 1000f / 600f
    }
}
