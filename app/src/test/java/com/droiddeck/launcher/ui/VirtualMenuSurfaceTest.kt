package com.droiddeck.launcher.ui

import android.content.Context
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.droiddeck.launcher.input.*
import java.io.File
import java.time.Duration
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, shadows = [JoyConPadTest.RecordingWriter::class])
class VirtualMenuSurfaceTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val bridge = PadBridge(File(context.cacheDir, "virtual-menu"))
    private val events = mutableListOf<String>()
    private val misses = mutableListOf<Int>()
    private val router = InputRouter(object : InputOutput {
        override fun key(code: Int, down: Boolean) { events += "key $code $down" }
        override fun button(code: Int, down: Boolean) { events += "button $code $down" }
        override fun pointer(dx: Float, dy: Float) {}
        override fun scroll(steps: Int) {}
        override fun command(command: InputCommand) {}
        override fun requestMotion() {}
    })
    private lateinit var view: OnScreenControls
    private val triggerButton = InputSurfaceElement(InputControl.A, .45f, .4f, .1f, .2f, name = "Menu")
    private var time = 1000L

    @Before fun setup() {
        VirtualMenus.resetAll(context)
        bridge.setInputRouter(router)
        view = OnScreenControls(context, bridge)
        view.onTouchMiss = { misses += it.actionMasked }
    }

    @After fun close() {
        view.releaseAll()
        VirtualMenus.resetAll(context)
        bridge.stop()
    }

    private fun show(vararg elements: InputSurfaceElement) {
        view.updateLayout(SavedInputLayout("touch", "Touch", elements.toList(), aspect = 1000f / 600f))
        view.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 1000, 600)
    }

    private fun touch(action: Int, vararg pointers: Pair<Int, Pair<Float, Float>>): Boolean {
        val properties = pointers.map { (id, _) ->
            MotionEvent.PointerProperties().apply { this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER }
        }.toTypedArray()
        val coords = pointers.map { (_, position) ->
            MotionEvent.PointerCoords().apply { x = position.first; y = position.second; pressure = 1f; size = 1f }
        }.toTypedArray()
        val event = MotionEvent.obtain(1000L, time++, action, pointers.size, properties, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        return try { view.dispatchTouchEvent(event) } finally { event.recycle() }
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun radialMenu(id: String = "radial-1", holdMs: Int = 80): SavedVirtualMenu = SavedVirtualMenu(
        id = id,
        name = "Radial",
        style = VirtualMenuStyle.RADIAL,
        items = listOf(
            VirtualMenuItem(label = "1", action = VirtualMenuAction.Keys(listOf(2), holdMs = holdMs)),
            VirtualMenuItem(label = "2", action = VirtualMenuAction.Keys(listOf(3), holdMs = holdMs)),
            VirtualMenuItem(label = "3", action = VirtualMenuAction.Keys(listOf(4), holdMs = holdMs)),
            VirtualMenuItem(label = "4", action = VirtualMenuAction.Keys(listOf(5), holdMs = holdMs)),
        ),
    )

    private fun gridMenu(id: String = "grid-1", holdMs: Int = 80): SavedVirtualMenu = SavedVirtualMenu(
        id = id,
        name = "Grid",
        style = VirtualMenuStyle.GRID,
        columns = 2,
        items = listOf(
            VirtualMenuItem(label = "1", action = VirtualMenuAction.Keys(listOf(2), holdMs = holdMs)),
            VirtualMenuItem(label = "2", action = VirtualMenuAction.Keys(listOf(3), holdMs = holdMs)),
            VirtualMenuItem(label = "3", action = VirtualMenuAction.Keys(listOf(4), holdMs = holdMs)),
            VirtualMenuItem(label = "4", action = VirtualMenuAction.Keys(listOf(5), holdMs = holdMs)),
        ),
    )

    private fun bind(action: InputAction.VirtualMenu) {
        router.setProfile(InputProfile("vm-test", elements = mapOf(InputRole.PRIMARY to mapOf(triggerButton.id to action))))
        show(triggerButton)
    }

    @Test fun holdSlideReleaseTriggersTopSliceAndDeadzoneCancels() {
        val menu = radialMenu()
        VirtualMenus.upsert(context, menu)
        val action = InputAction.VirtualMenu(menuId = menu.id, trigger = VirtualMenuTrigger.HOLD_SLIDE_RELEASE)
        bind(action)
        val geom = VirtualMenuLayoutGeometry.compute(menu, action, 500f, 300f, 1000f, 600f, context.resources.displayMetrics.density)
        val topX = geom.centerX
        val topY = geom.centerY - (geom.innerRadius + geom.outerRadius) / 2f

        touch(MotionEvent.ACTION_DOWN, 1 to (500f to 300f))
        assertTrue(view.inputSurface.isVirtualMenuOpen)
        assertTrue(events.isEmpty())

        touch(MotionEvent.ACTION_MOVE, 1 to (topX to topY))
        assertTrue(events.isEmpty())
        touch(MotionEvent.ACTION_UP, 1 to (topX to topY))
        assertFalse(view.inputSurface.isVirtualMenuOpen)
        assertEquals(listOf("key 2 true"), events)

        idle(40)
        assertEquals(listOf("key 2 true"), events)
        idle(45)
        assertEquals(listOf("key 2 true", "key 2 false"), events)

        events.clear()
        touch(MotionEvent.ACTION_DOWN, 1 to (500f to 300f))
        assertTrue(view.inputSurface.isVirtualMenuOpen)
        touch(MotionEvent.ACTION_MOVE, 1 to (topX to topY))
        touch(MotionEvent.ACTION_MOVE, 1 to (geom.centerX to geom.centerY))
        touch(MotionEvent.ACTION_UP, 1 to (geom.centerX to geom.centerY))
        assertFalse(view.inputSurface.isVirtualMenuOpen)
        assertTrue(events.isEmpty())
        idle(120)
        assertTrue(events.isEmpty())
    }

    @Test fun tapToggleGridTriggersItemAndOutsideTapDismissesWithoutMiss() {
        val menu = gridMenu()
        VirtualMenus.upsert(context, menu)
        val action = InputAction.VirtualMenu(menuId = menu.id, trigger = VirtualMenuTrigger.TAP_TOGGLE, closeOnTrigger = true)
        bind(action)
        val geom = VirtualMenuLayoutGeometry.compute(menu, action, 500f, 300f, 1000f, 600f, context.resources.displayMetrics.density)
        val cell0 = geom.cellRects[0]
        assertFalse(geom.hitsBounds(10f, 10f))

        touch(MotionEvent.ACTION_DOWN, 1 to (500f to 300f))
        touch(MotionEvent.ACTION_UP, 1 to (500f to 300f))
        assertTrue(view.inputSurface.isVirtualMenuOpen)
        assertTrue(events.isEmpty())

        touch(MotionEvent.ACTION_DOWN, 1 to (cell0.centerX() to cell0.centerY()))
        touch(MotionEvent.ACTION_UP, 1 to (cell0.centerX() to cell0.centerY()))
        assertFalse(view.inputSurface.isVirtualMenuOpen)
        assertEquals(listOf("key 2 true"), events)
        idle(85)
        assertEquals(listOf("key 2 true", "key 2 false"), events)

        events.clear()
        misses.clear()
        touch(MotionEvent.ACTION_DOWN, 1 to (500f to 300f))
        touch(MotionEvent.ACTION_UP, 1 to (500f to 300f))
        assertTrue(view.inputSurface.isVirtualMenuOpen)

        touch(MotionEvent.ACTION_DOWN, 1 to (10f to 10f))
        touch(MotionEvent.ACTION_UP, 1 to (10f to 10f))
        assertFalse(view.inputSurface.isVirtualMenuOpen)
        assertTrue(events.isEmpty())
        assertTrue(misses.isEmpty())
    }

    @Test fun closeOnTriggerFalseKeepsGridOpenAcrossMultipleTaps() {
        val menu = gridMenu()
        VirtualMenus.upsert(context, menu)
        val action = InputAction.VirtualMenu(menuId = menu.id, trigger = VirtualMenuTrigger.TAP_TOGGLE, closeOnTrigger = false)
        bind(action)
        val geom = VirtualMenuLayoutGeometry.compute(menu, action, 500f, 300f, 1000f, 600f, context.resources.displayMetrics.density)
        val cell0 = geom.cellRects[0]
        val cell1 = geom.cellRects[1]

        touch(MotionEvent.ACTION_DOWN, 1 to (500f to 300f))
        touch(MotionEvent.ACTION_UP, 1 to (500f to 300f))
        assertTrue(view.inputSurface.isVirtualMenuOpen)

        touch(MotionEvent.ACTION_DOWN, 1 to (cell0.centerX() to cell0.centerY()))
        touch(MotionEvent.ACTION_UP, 1 to (cell0.centerX() to cell0.centerY()))
        assertTrue(view.inputSurface.isVirtualMenuOpen)
        assertEquals(listOf("key 2 true"), events)

        touch(MotionEvent.ACTION_DOWN, 1 to (cell1.centerX() to cell1.centerY()))
        touch(MotionEvent.ACTION_UP, 1 to (cell1.centerX() to cell1.centerY()))
        assertTrue(view.inputSurface.isVirtualMenuOpen)
        assertEquals(listOf("key 2 true", "key 3 true"), events)

        idle(85)
        assertEquals(listOf("key 2 true", "key 3 true", "key 2 false", "key 3 false"), events)

        touch(MotionEvent.ACTION_DOWN, 1 to (10f to 10f))
        touch(MotionEvent.ACTION_UP, 1 to (10f to 10f))
        assertFalse(view.inputSurface.isVirtualMenuOpen)
        assertTrue(misses.isEmpty())
    }

    @Test fun releaseInputsClosesOverlayAndReleasesHeldPulseImmediately() {
        val menu = gridMenu(holdMs = 150)
        VirtualMenus.upsert(context, menu)
        val action = InputAction.VirtualMenu(menuId = menu.id, trigger = VirtualMenuTrigger.TAP_TOGGLE, closeOnTrigger = false)
        bind(action)
        val geom = VirtualMenuLayoutGeometry.compute(menu, action, 500f, 300f, 1000f, 600f, context.resources.displayMetrics.density)
        val cell0 = geom.cellRects[0]

        touch(MotionEvent.ACTION_DOWN, 1 to (500f to 300f))
        touch(MotionEvent.ACTION_UP, 1 to (500f to 300f))
        touch(MotionEvent.ACTION_DOWN, 1 to (cell0.centerX() to cell0.centerY()))
        touch(MotionEvent.ACTION_UP, 1 to (cell0.centerX() to cell0.centerY()))
        assertTrue(view.inputSurface.isVirtualMenuOpen)
        assertEquals(listOf("key 2 true"), events)

        view.releaseAll()
        assertFalse(view.inputSurface.isVirtualMenuOpen)
        assertEquals(listOf("key 2 true", "key 2 false"), events)

        idle(200)
        assertEquals(listOf("key 2 true", "key 2 false"), events)
    }
}
