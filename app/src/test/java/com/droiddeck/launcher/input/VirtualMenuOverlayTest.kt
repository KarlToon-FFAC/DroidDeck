package com.droiddeck.launcher.input

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class VirtualMenuOverlayTest {
    private class FakeScheduler : SlideStickScheduler {
        var now = 0L
        private var next = 0L
        private val tasks = mutableListOf<Triple<Long, Long, () -> Unit>>()
        val pendingCount get() = tasks.size

        override fun postDelayed(delayMs: Long, action: () -> Unit): Any {
            val id = next++
            tasks += Triple(now + delayMs, id, action)
            return id
        }

        override fun cancel(token: Any) {
            tasks.removeAll { it.second == token }
        }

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

    private fun items(count: Int) = List(count) { i ->
        VirtualMenuItem("item-$i", "Item $i", 0, VirtualMenuAction.Keys(listOf(2 + i), 50))
    }

    private fun radialMenu(count: Int) = SavedVirtualMenu("m1", "Radial", VirtualMenuStyle.RADIAL, 3, items(count))

    private fun gridMenu(count: Int, columns: Int) = SavedVirtualMenu("m2", "Grid", VirtualMenuStyle.GRID, columns, items(count))

    private fun menuAction(
        menuId: String = "m1",
        trigger: VirtualMenuTrigger = VirtualMenuTrigger.HOLD_SLIDE_RELEASE,
        position: VirtualMenuPosition = VirtualMenuPosition.SCREEN_CENTER,
        sizeScale: Float = 1f,
        deadZonePercent: Int = 28,
        opacityPercent: Int = 90,
        closeOnTrigger: Boolean = true,
        highlightActive: Boolean = true,
    ) = InputAction.VirtualMenu(menuId, trigger, position, sizeScale, deadZonePercent, opacityPercent, closeOnTrigger, highlightActive)

    @Test
    fun radialSliceAnglesStartAtTopAndGoClockwiseFor4_6_8Items() {
        for (count in listOf(4, 6, 8)) {
            val geom = VirtualMenuLayoutGeometry.compute(
                radialMenu(count),
                menuAction(position = VirtualMenuPosition.SCREEN_CENTER),
                0f,
                0f,
                1280f,
                720f,
                1f,
            )
            val mid = (geom.innerRadius + geom.outerRadius) / 2f
            val step = 2.0 * PI / count
            for (i in 0 until count) {
                val angle = -PI / 2.0 + i * step
                val x = geom.centerX + cos(angle).toFloat() * mid
                val y = geom.centerY + sin(angle).toFloat() * mid
                assertEquals("count=$count index=$i", i, geom.hitTest(x, y))
            }
            val wrapLeftAngle = -PI / 2.0 - step * 0.48
            assertEquals(
                "count=$count wrap left stays on 0",
                0,
                geom.hitTest(
                    geom.centerX + cos(wrapLeftAngle).toFloat() * mid,
                    geom.centerY + sin(wrapLeftAngle).toFloat() * mid,
                ),
            )
            val prevSliceAngle = -PI / 2.0 - step * 0.52
            assertEquals(
                "count=$count just past wrap selects last",
                count - 1,
                geom.hitTest(
                    geom.centerX + cos(prevSliceAngle).toFloat() * mid,
                    geom.centerY + sin(prevSliceAngle).toFloat() * mid,
                ),
            )
        }
    }

    @Test
    fun radialDeadZoneOuterClampAndPositioning() {
        val centerGeom = VirtualMenuLayoutGeometry.compute(
            radialMenu(4),
            menuAction(position = VirtualMenuPosition.SCREEN_CENTER),
            12f,
            24f,
            1280f,
            720f,
            1f,
        )
        assertEquals(640f, centerGeom.centerX, 0.01f)
        assertEquals(360f, centerGeom.centerY, 0.01f)

        assertEquals(-1, centerGeom.hitTest(centerGeom.centerX, centerGeom.centerY))
        assertEquals(-1, centerGeom.hitTest(centerGeom.centerX + centerGeom.innerRadius * 0.9f, centerGeom.centerY))
        assertTrue(centerGeom.hitsClose(centerGeom.centerX, centerGeom.centerY + centerGeom.innerRadius))
        assertFalse(centerGeom.hitsClose(centerGeom.centerX, centerGeom.centerY + centerGeom.innerRadius + 1f))

        val outsideX = centerGeom.centerX + centerGeom.outerRadius + 40f
        assertEquals(-1, centerGeom.hitTest(outsideX, centerGeom.centerY, allowOutsideOuterRadius = false))
        assertEquals(1, centerGeom.hitTest(outsideX, centerGeom.centerY, allowOutsideOuterRadius = true))
        assertTrue(centerGeom.hitsBounds(centerGeom.centerX + centerGeom.outerRadius, centerGeom.centerY))
        assertFalse(centerGeom.hitsBounds(outsideX, centerGeom.centerY))

        val topLeft = VirtualMenuLayoutGeometry.compute(
            radialMenu(4),
            menuAction(position = VirtualMenuPosition.AT_BUTTON),
            0f,
            0f,
            1280f,
            720f,
            2f,
        )
        assertEquals(topLeft.outerRadius + 20f, topLeft.centerX, 0.01f)
        assertEquals(topLeft.outerRadius + 20f, topLeft.centerY, 0.01f)

        val bottomRight = VirtualMenuLayoutGeometry.compute(
            radialMenu(4),
            menuAction(position = VirtualMenuPosition.AT_BUTTON),
            1280f,
            720f,
            1280f,
            720f,
            2f,
        )
        assertEquals(1280f - bottomRight.outerRadius - 20f, bottomRight.centerX, 0.01f)
        assertEquals(720f - bottomRight.outerRadius - 20f, bottomRight.centerY, 0.01f)
    }

    @Test
    fun gridColumnsRowsAndHitTesting() {
        for (cols in 2..4) {
            val count = cols * 2 + 1
            val geom = VirtualMenuLayoutGeometry.compute(
                gridMenu(count, cols),
                menuAction(menuId = "m2", position = VirtualMenuPosition.SCREEN_CENTER),
                0f,
                0f,
                1280f,
                720f,
                1f,
            )
            assertEquals(count, geom.cellRects.size)
            assertTrue(geom.panelRect.contains(geom.closeRect))
            assertTrue(geom.hitsClose(geom.closeRect.centerX(), geom.closeRect.centerY()))
            assertEquals(-1, geom.hitTest(geom.closeRect.centerX(), geom.closeRect.centerY()))

            for (i in 0 until count) {
                val cell = geom.cellRects[i]
                assertTrue(geom.panelRect.contains(cell))
                assertEquals(i, geom.hitTest(cell.centerX(), cell.centerY()))
            }

            val gutterX = (geom.cellRects[0].right + geom.cellRects[1].left) / 2f
            val gutterY = geom.cellRects[0].centerY()
            assertTrue(geom.hitsBounds(gutterX, gutterY))
            assertFalse(geom.hitsClose(gutterX, gutterY))
            assertEquals(-1, geom.hitTest(gutterX, gutterY))

            assertFalse(geom.hitsBounds(geom.panelRect.left - 10f, geom.panelRect.centerY()))
            assertEquals(-1, geom.hitTest(geom.panelRect.left - 10f, geom.panelRect.centerY()))

            assertTrue("row 0 stays aligned", geom.cellRects[0].top == geom.cellRects[cols - 1].top)
            assertTrue("row 1 is below row 0", geom.cellRects[cols].top > geom.cellRects[0].bottom)
            assertTrue("col 1 is right of col 0", geom.cellRects[1].left > geom.cellRects[0].right)
        }
    }

    @Test
    fun gridFitsDownOnNarrowPortraitAndTallViewports() {
        val portrait = VirtualMenuLayoutGeometry.compute(
            gridMenu(12, 4),
            menuAction(menuId = "m2", sizeScale = 1.4f),
            0f,
            0f,
            360f,
            800f,
            1.5f,
        )
        assertTrue(portrait.panelRect.width() <= 360f * 0.88f + 0.5f)
        assertTrue(portrait.panelRect.height() <= 800f * 0.84f + 0.5f)
        assertEquals(12, portrait.cellRects.size)
        for (i in portrait.cellRects.indices) {
            assertEquals(i, portrait.hitTest(portrait.cellRects[i].centerX(), portrait.cellRects[i].centerY()))
        }

        val tall = VirtualMenuLayoutGeometry.compute(
            gridMenu(16, 4),
            menuAction(menuId = "m2", sizeScale = 1.5f),
            0f,
            0f,
            1080f,
            2520f,
            3f,
        )
        assertTrue(tall.panelRect.width() <= 1080f * 0.88f + 0.5f)
        assertTrue(tall.panelRect.height() <= 2520f * 0.84f + 0.5f)
        assertEquals(16, tall.cellRects.size)
        assertTrue(tall.panelRect.contains(tall.closeRect))
    }

    @Test
    fun holdSlideReleaseRespectsTouchSlopSelectsAndCancels() {
        val controller = VirtualMenuOverlayController(touchSlop = 20f)
        val menu = radialMenu(4)
        controller.openHold("btn", menu, menuAction(), pointer = 3, anchorX = 640f, anchorY = 360f, surfaceWidth = 1280f, surfaceHeight = 720f, density = 1f)
        assertTrue(controller.isOpen)
        assertTrue(controller.isHoldOpen)
        assertFalse(controller.isTapToggleOpen)
        assertTrue(controller.isHoldPointer(3))
        assertFalse(controller.isHoldPointer(4))

        assertFalse(controller.moveHold(4, 640f, 100f))
        assertFalse(controller.moveHold(3, 640f, 345f))
        assertEquals(-1, controller.hoveredIndex)

        val geom = controller.geometry!!
        assertTrue(controller.moveHold(3, geom.centerX + geom.outerRadius + 50f, geom.centerY))
        assertEquals(1, controller.hoveredIndex)
        assertFalse(controller.moveHold(3, geom.centerX + geom.outerRadius + 80f, geom.centerY))

        assertNull(controller.upHold(4, cancelled = false))
        assertTrue(controller.isOpen)

        val picked = controller.upHold(3, cancelled = false)
        assertNotNull(picked)
        assertEquals("item-1", picked?.id)
        assertFalse(controller.isOpen)

        controller.openHold("btn", menu, menuAction(), pointer = 1, anchorX = 640f, anchorY = 360f, surfaceWidth = 1280f, surfaceHeight = 720f, density = 1f)
        assertTrue(controller.moveHold(1, 640f, 150f))
        assertEquals(0, controller.hoveredIndex)
        assertTrue(controller.moveHold(1, 640f, 360f))
        assertEquals(-1, controller.hoveredIndex)
        assertNull(controller.upHold(1, cancelled = false))

        controller.openHold("btn", menu, menuAction(), pointer = 2, anchorX = 640f, anchorY = 360f, surfaceWidth = 1280f, surfaceHeight = 720f, density = 1f)
        assertTrue(controller.moveHold(2, 640f, 150f))
        assertEquals(0, controller.hoveredIndex)
        assertNull(controller.upHold(2, cancelled = true))
        assertFalse(controller.isOpen)
    }

    @Test
    fun tapToggleHandlesItemCloseOutsideIgnoredAndStayOpen() {
        val controller = VirtualMenuOverlayController(touchSlop = 16f)
        val menu = gridMenu(4, 2)
        val closeAction = menuAction(menuId = "m2", trigger = VirtualMenuTrigger.TAP_TOGGLE, closeOnTrigger = true)

        assertTrue(controller.toggleTap("btn", menu, closeAction, 640f, 360f, 1280f, 720f, 1f))
        assertTrue(controller.isTapToggleOpen)
        assertFalse(controller.isHoldOpen)
        assertFalse(controller.toggleTap("btn", menu, closeAction, 640f, 360f, 1280f, 720f, 1f))
        assertFalse(controller.isOpen)

        assertTrue(controller.toggleTap("btn", menu, closeAction, 640f, 360f, 1280f, 720f, 1f))
        val geom = controller.geometry!!
        assertEquals(TapDownResult.ITEM, controller.tapDown(5, geom.cellRects[2].centerX(), geom.cellRects[2].centerY()))
        assertTrue(controller.isTapPointer(5))
        assertEquals(2, controller.hoveredIndex)
        assertTrue(controller.tapMove(5, geom.cellRects[3].centerX(), geom.cellRects[3].centerY()))
        assertEquals(3, controller.hoveredIndex)
        assertEquals("item-3", controller.tapUp(5, cancelled = false)?.id)
        assertFalse(controller.isOpen)

        val stayOpenAction = closeAction.copy(closeOnTrigger = false)
        assertTrue(controller.toggleTap("btn", menu, stayOpenAction, 640f, 360f, 1280f, 720f, 1f))
        val g2 = controller.geometry!!
        assertEquals(TapDownResult.ITEM, controller.tapDown(1, g2.cellRects[0].centerX(), g2.cellRects[0].centerY()))
        assertEquals("item-0", controller.tapUp(1, cancelled = false)?.id)
        assertTrue(controller.isOpen)
        assertEquals(-1, controller.hoveredIndex)

        val gutterX = (g2.cellRects[0].right + g2.cellRects[1].left) / 2f
        val gutterY = g2.cellRects[0].centerY()
        assertEquals(TapDownResult.IGNORED, controller.tapDown(2, gutterX, gutterY))
        assertNull(controller.tapUp(2, cancelled = false))
        assertTrue(controller.isOpen)

        assertEquals(TapDownResult.CLOSE, controller.tapDown(3, g2.closeRect.centerX(), g2.closeRect.centerY()))
        assertFalse(controller.tapMove(3, g2.cellRects[1].centerX(), g2.cellRects[1].centerY()))
        assertNull(controller.tapUp(3, cancelled = false, x = g2.cellRects[1].centerX(), y = g2.cellRects[1].centerY()))
        assertTrue(controller.isOpen)

        assertEquals(TapDownResult.CLOSE, controller.tapDown(4, g2.closeRect.centerX(), g2.closeRect.centerY()))
        assertNull(controller.tapUp(4, cancelled = false, x = g2.closeRect.centerX(), y = g2.closeRect.centerY()))
        assertFalse(controller.isOpen)

        assertTrue(controller.toggleTap("btn", menu, stayOpenAction, 640f, 360f, 1280f, 720f, 1f))
        val g3 = controller.geometry!!
        assertEquals(TapDownResult.OUTSIDE, controller.tapDown(6, g3.panelRect.left - 30f, g3.panelRect.top))
        assertFalse(controller.isOpen)
    }

    @Test
    fun refreshMenuUpdatesGeometryAndCancelsWhenEmptyOrMissing() {
        val controller = VirtualMenuOverlayController(touchSlop = 12f)
        val menu = radialMenu(6)
        controller.openHold("btn", menu, menuAction(), pointer = 0, anchorX = 640f, anchorY = 360f, surfaceWidth = 1280f, surfaceHeight = 720f, density = 1f)
        val geom = controller.geometry!!
        val lastAngle = -PI / 2.0 + 5 * (2.0 * PI / 6)
        val mid = (geom.innerRadius + geom.outerRadius) / 2f
        assertTrue(controller.moveHold(0, geom.centerX + cos(lastAngle).toFloat() * mid, geom.centerY + sin(lastAngle).toFloat() * mid))
        assertEquals(5, controller.hoveredIndex)

        controller.refreshMenu(radialMenu(3))
        assertEquals(3, controller.geometry?.itemCount)
        assertEquals(-1, controller.hoveredIndex)

        controller.refreshMenu(radialMenu(0))
        assertFalse(controller.isOpen)

        controller.toggleTap("btn", radialMenu(4), menuAction(trigger = VirtualMenuTrigger.TAP_TOGGLE), 640f, 360f, 1280f, 720f, 1f)
        assertTrue(controller.isOpen)
        controller.refreshMenu(null)
        assertFalse(controller.isOpen)
    }

    @Test
    fun pulseEmitterRefCountsOverlappingPulsesAndCancelAllReleasesImmediately() {
        val scheduler = FakeScheduler()
        val log = mutableListOf<String>()
        val emitter = VirtualMenuPulseEmitter(
            scheduler = scheduler,
            onKeysDown = { codes -> log += "k+${codes.joinToString(",")}" },
            onKeysUp = { codes -> log += "k-${codes.joinToString(",")}" },
            onMouseButton = { code, down -> log += "m${if (down) "+" else "-"}$code" },
            onGamepadSync = { controls -> log += "g:${controls.map { it.id }.sorted().joinToString(",")}" },
            onCommand = { cmd -> log += "cmd:${cmd.name}" },
        )

        emitter.trigger(VirtualMenuAction.None)
        assertEquals(0, scheduler.pendingCount)
        assertTrue(log.isEmpty())

        emitter.trigger(VirtualMenuAction.Command(InputCommand.STEAM))
        assertEquals(0, scheduler.pendingCount)
        assertEquals(listOf("cmd:STEAM"), log)
        log.clear()

        emitter.trigger(VirtualMenuAction.Keys(listOf(29, 31), 100))
        scheduler.advance(40)
        emitter.trigger(VirtualMenuAction.Keys(listOf(31), 100))
        assertEquals(listOf("k+29,31"), log)
        scheduler.advance(60)
        assertEquals(listOf("k+29,31", "k-29"), log)
        scheduler.advance(40)
        assertEquals(listOf("k+29,31", "k-29", "k-31"), log)
        log.clear()

        emitter.trigger(VirtualMenuAction.MouseButton(PointerGestures.BTN_LEFT, 80))
        scheduler.advance(30)
        emitter.trigger(VirtualMenuAction.MouseButton(PointerGestures.BTN_LEFT, 80))
        assertEquals(listOf("m+272"), log)
        scheduler.advance(50)
        assertEquals(listOf("m+272"), log)
        scheduler.advance(30)
        assertEquals(listOf("m+272", "m-272"), log)
        log.clear()

        emitter.trigger(VirtualMenuAction.GamepadButton(InputControl.A, 80))
        scheduler.advance(30)
        emitter.trigger(VirtualMenuAction.GamepadButton(InputControl.B, 80))
        assertEquals(listOf("g:a", "g:a,b"), log)
        scheduler.advance(50)
        assertEquals(listOf("g:a", "g:a,b", "g:b"), log)
        scheduler.advance(30)
        assertEquals(listOf("g:a", "g:a,b", "g:b", "g:"), log)
        log.clear()

        emitter.trigger(VirtualMenuAction.Keys(listOf(42, 16), 100))
        emitter.trigger(VirtualMenuAction.MouseButton(PointerGestures.BTN_RIGHT, 100))
        emitter.trigger(VirtualMenuAction.GamepadButton(InputControl.X, 100))
        assertEquals(3, scheduler.pendingCount)
        log.clear()

        emitter.cancelAll()
        assertEquals(0, scheduler.pendingCount)
        assertEquals(listOf("k-16,42", "m-273", "g:"), log)

        log.clear()
        scheduler.advance(500)
        assertTrue(log.isEmpty())
    }
}
