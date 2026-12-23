package com.droiddeck.launcher.input

import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class VirtualMenuLayoutGeometry(
    val style: VirtualMenuStyle,
    val centerX: Float,
    val centerY: Float,
    val outerRadius: Float,
    val innerRadius: Float,
    val panelRect: RectF,
    val closeRect: RectF,
    val cellRects: List<RectF>,
    val itemCount: Int,
) {
    fun hitTest(x: Float, y: Float, allowOutsideOuterRadius: Boolean = false): Int {
        if (itemCount <= 0) return -1
        return when (style) {
            VirtualMenuStyle.RADIAL -> {
                val dx = x - centerX
                val dy = y - centerY
                val dist = hypot(dx, dy)
                if (dist < innerRadius) return -1
                if (!allowOutsideOuterRadius && dist > outerRadius) return -1
                val step = 2.0 * PI / itemCount
                val raw = atan2(dy.toDouble(), dx.toDouble()) + PI / 2.0 + step / 2.0
                val angle = ((raw % (2.0 * PI)) + 2.0 * PI) % (2.0 * PI)
                (angle / step).toInt().coerceIn(0, itemCount - 1)
            }
            VirtualMenuStyle.GRID -> cellRects.indexOfFirst { it.contains(x, y) }
        }
    }

    fun hitsClose(x: Float, y: Float): Boolean = when (style) {
        VirtualMenuStyle.RADIAL -> hypot(x - centerX, y - centerY) <= innerRadius
        VirtualMenuStyle.GRID -> closeRect.contains(x, y)
    }

    fun hitsBounds(x: Float, y: Float): Boolean = when (style) {
        VirtualMenuStyle.RADIAL -> hypot(x - centerX, y - centerY) <= outerRadius
        VirtualMenuStyle.GRID -> panelRect.contains(x, y)
    }

    companion object {
        fun compute(
            menu: SavedVirtualMenu,
            action: InputAction.VirtualMenu,
            anchorX: Float,
            anchorY: Float,
            surfaceWidth: Float,
            surfaceHeight: Float,
            density: Float,
        ): VirtualMenuLayoutGeometry {
            val safeDensity = if (density.isFinite() && density > 0f) density else 1f
            val safeW = surfaceWidth.coerceAtLeast(1f)
            val safeH = surfaceHeight.coerceAtLeast(1f)
            val scale = if (action.sizeScale.isFinite() && action.sizeScale > 0f) action.sizeScale else 1f
            val margin = 10f * safeDensity

            return when (menu.style) {
                VirtualMenuStyle.RADIAL -> {
                    val minSide = min(safeW, safeH)
                    val base = max(108f * safeDensity, minSide * 0.24f)
                    val outer = (base * scale).coerceAtMost(minSide * 0.44f).coerceAtLeast(64f * safeDensity)
                    val inner = (outer * (action.deadZonePercent / 100f))
                        .coerceAtLeast(22f * safeDensity)
                        .coerceAtMost(outer * 0.65f)
                    val cx = if (action.position == VirtualMenuPosition.SCREEN_CENTER) {
                        safeW / 2f
                    } else {
                        clampCenter(anchorX, outer + margin, safeW)
                    }
                    val cy = if (action.position == VirtualMenuPosition.SCREEN_CENTER) {
                        safeH / 2f
                    } else {
                        clampCenter(anchorY, outer + margin, safeH)
                    }
                    VirtualMenuLayoutGeometry(
                        style = VirtualMenuStyle.RADIAL,
                        centerX = cx,
                        centerY = cy,
                        outerRadius = outer,
                        innerRadius = inner,
                        panelRect = RectF(cx - outer, cy - outer, cx + outer, cy + outer),
                        closeRect = RectF(cx - inner, cy - inner, cx + inner, cy + inner),
                        cellRects = emptyList(),
                        itemCount = menu.items.size,
                    )
                }
                VirtualMenuStyle.GRID -> {
                    val count = menu.items.size.coerceAtLeast(1)
                    val cols = menu.columns.coerceIn(2, 4).coerceAtMost(count)
                    val rows = (count + cols - 1) / cols
                    var headerH = 28f * safeDensity * scale
                    var pad = 10f * safeDensity * scale
                    var gap = 6f * safeDensity * scale
                    var cellW = 76f * safeDensity * scale
                    var cellH = 56f * safeDensity * scale
                    var panelW = pad * 2f + cols * cellW + (cols - 1) * gap
                    var panelH = headerH + pad * 2f + rows * cellH + (rows - 1) * gap
                    val maxW = safeW * 0.88f
                    val maxH = safeH * 0.84f
                    if (panelW > maxW || panelH > maxH) {
                        val fit = min(
                            maxW / panelW.coerceAtLeast(1f),
                            maxH / panelH.coerceAtLeast(1f),
                        ).coerceAtLeast(0.01f)
                        headerH *= fit
                        pad *= fit
                        gap *= fit
                        cellW *= fit
                        cellH *= fit
                        panelW *= fit
                        panelH *= fit
                    }
                    val cx = if (action.position == VirtualMenuPosition.SCREEN_CENTER) {
                        safeW / 2f
                    } else {
                        clampCenter(anchorX, panelW / 2f + margin, safeW)
                    }
                    val cy = if (action.position == VirtualMenuPosition.SCREEN_CENTER) {
                        safeH / 2f
                    } else {
                        clampCenter(anchorY, panelH / 2f + margin, safeH)
                    }
                    val panelRect = RectF(cx - panelW / 2f, cy - panelH / 2f, cx + panelW / 2f, cy + panelH / 2f)
                    val closeSize = (headerH * 0.78f).coerceAtLeast(1f)
                    val closeInset = (headerH - closeSize) / 2f
                    val closeRight = (panelRect.right - closeInset - pad * 0.25f).coerceAtMost(panelRect.right)
                    val closeRect = RectF(
                        (closeRight - closeSize).coerceAtLeast(panelRect.left),
                        panelRect.top + closeInset,
                        closeRight,
                        panelRect.top + closeInset + closeSize,
                    )
                    val cellRects = List(menu.items.size) { index ->
                        val row = index / cols
                        val col = index % cols
                        val left = panelRect.left + pad + col * (cellW + gap)
                        val top = panelRect.top + headerH + pad + row * (cellH + gap)
                        RectF(left, top, left + cellW, top + cellH)
                    }
                    VirtualMenuLayoutGeometry(
                        style = VirtualMenuStyle.GRID,
                        centerX = cx,
                        centerY = cy,
                        outerRadius = 0f,
                        innerRadius = 0f,
                        panelRect = panelRect,
                        closeRect = closeRect,
                        cellRects = cellRects,
                        itemCount = menu.items.size,
                    )
                }
            }
        }

        private fun clampCenter(anchor: Float, edgePadding: Float, extent: Float): Float {
            val high = extent - edgePadding
            return if (high < edgePadding) extent / 2f else anchor.coerceIn(edgePadding, high)
        }
    }
}

enum class TapDownResult { ITEM, CLOSE, OUTSIDE, IGNORED }

class VirtualMenuOverlayController(private val touchSlop: Float) {
    var activeElementId: String? = null
        private set
    var activeMenu: SavedVirtualMenu? = null
        private set
    var activeAction: InputAction.VirtualMenu? = null
        private set
    var geometry: VirtualMenuLayoutGeometry? = null
        private set
    var hoveredIndex: Int = -1
        private set
    var holdPointer: Int = -1
        private set
    var tapPointer: Int = -1
        private set
    var fingerX: Float = 0f
        private set
    var fingerY: Float = 0f
        private set
    var hasFinger: Boolean = false
        private set

    val isOpen: Boolean get() = activeMenu != null && geometry != null
    val isHoldOpen: Boolean get() = isOpen && holdPointer >= 0
    val isTapToggleOpen: Boolean get() = isOpen && holdPointer < 0

    private var anchorX = 0f
    private var anchorY = 0f
    private var surfaceWidth = 0f
    private var surfaceHeight = 0f
    private var density = 1f
    private var startX = 0f
    private var startY = 0f
    private var movedBeyondSlop = false
    private var tapPressedClose = false

    fun isHoldPointer(pointer: Int): Boolean = holdPointer >= 0 && holdPointer == pointer

    fun isTapPointer(pointer: Int): Boolean = tapPointer >= 0 && tapPointer == pointer

    fun openHold(
        elementId: String,
        menu: SavedVirtualMenu,
        action: InputAction.VirtualMenu,
        pointer: Int,
        anchorX: Float,
        anchorY: Float,
        surfaceWidth: Float,
        surfaceHeight: Float,
        density: Float,
    ) {
        cancel()
        activeElementId = elementId
        activeMenu = menu
        activeAction = action
        holdPointer = pointer
        tapPointer = -1
        this.anchorX = anchorX
        this.anchorY = anchorY
        this.surfaceWidth = surfaceWidth
        this.surfaceHeight = surfaceHeight
        this.density = density
        geometry = VirtualMenuLayoutGeometry.compute(menu, action, anchorX, anchorY, surfaceWidth, surfaceHeight, density)
        hoveredIndex = -1
        startX = anchorX
        startY = anchorY
        fingerX = anchorX
        fingerY = anchorY
        hasFinger = true
        movedBeyondSlop = false
        tapPressedClose = false
    }

    fun moveHold(pointer: Int, x: Float, y: Float): Boolean {
        if (!isHoldPointer(pointer)) return false
        val geom = geometry ?: return false
        fingerX = x
        fingerY = y
        hasFinger = true
        if (!movedBeyondSlop && hypot(x - startX, y - startY) >= touchSlop) movedBeyondSlop = true
        if (!movedBeyondSlop) {
            hoveredIndex = -1
            return false
        }
        val prev = hoveredIndex
        val next = geom.hitTest(x, y, allowOutsideOuterRadius = geom.style == VirtualMenuStyle.RADIAL)
        hoveredIndex = next
        return next != prev
    }

    fun upHold(pointer: Int, cancelled: Boolean): VirtualMenuItem? {
        if (!isHoldPointer(pointer)) return null
        val item = if (!cancelled) activeMenu?.items?.getOrNull(hoveredIndex) else null
        cancel()
        return item
    }

    fun toggleTap(
        elementId: String,
        menu: SavedVirtualMenu,
        action: InputAction.VirtualMenu,
        anchorX: Float,
        anchorY: Float,
        surfaceWidth: Float,
        surfaceHeight: Float,
        density: Float,
    ): Boolean {
        if (isTapToggleOpen && activeElementId == elementId) {
            cancel()
            return false
        }
        cancel()
        activeElementId = elementId
        activeMenu = menu
        activeAction = action
        holdPointer = -1
        tapPointer = -1
        this.anchorX = anchorX
        this.anchorY = anchorY
        this.surfaceWidth = surfaceWidth
        this.surfaceHeight = surfaceHeight
        this.density = density
        geometry = VirtualMenuLayoutGeometry.compute(menu, action, anchorX, anchorY, surfaceWidth, surfaceHeight, density)
        hoveredIndex = -1
        movedBeyondSlop = false
        tapPressedClose = false
        hasFinger = false
        return true
    }

    fun tapDown(pointer: Int, x: Float, y: Float): TapDownResult {
        if (!isTapToggleOpen || tapPointer >= 0) return TapDownResult.IGNORED
        val geom = geometry ?: return TapDownResult.IGNORED
        if (geom.hitsClose(x, y)) {
            tapPointer = pointer
            tapPressedClose = true
            hoveredIndex = -1
            return TapDownResult.CLOSE
        }
        val hit = geom.hitTest(x, y, allowOutsideOuterRadius = false)
        if (hit >= 0) {
            tapPointer = pointer
            tapPressedClose = false
            hoveredIndex = hit
            return TapDownResult.ITEM
        }
        if (!geom.hitsBounds(x, y)) {
            cancel()
            return TapDownResult.OUTSIDE
        }
        tapPointer = pointer
        tapPressedClose = false
        hoveredIndex = -1
        return TapDownResult.IGNORED
    }

    fun tapMove(pointer: Int, x: Float, y: Float): Boolean {
        if (!isTapPointer(pointer) || tapPressedClose) return false
        val geom = geometry ?: return false
        val prev = hoveredIndex
        hoveredIndex = geom.hitTest(x, y, allowOutsideOuterRadius = false)
        return hoveredIndex != prev
    }

    fun tapUp(pointer: Int, cancelled: Boolean, x: Float? = null, y: Float? = null): VirtualMenuItem? {
        if (!isTapPointer(pointer)) return null
        val wasClose = tapPressedClose
        val idx = hoveredIndex
        val menu = activeMenu
        val action = activeAction
        val geom = geometry
        tapPointer = -1
        tapPressedClose = false
        if (cancelled) {
            hoveredIndex = -1
            return null
        }
        if (wasClose) {
            if (x == null || y == null || geom?.hitsClose(x, y) == true) cancel()
            return null
        }
        val item = menu?.items?.getOrNull(idx)
        if (item != null) {
            if (action?.closeOnTrigger != false) cancel() else hoveredIndex = -1
            return item
        }
        hoveredIndex = -1
        return null
    }

    fun refreshMenu(updated: SavedVirtualMenu?) {
        if (!isOpen) return
        if (updated == null || updated.items.isEmpty()) {
            cancel()
            return
        }
        val action = activeAction ?: run {
            cancel()
            return
        }
        activeMenu = updated
        geometry = VirtualMenuLayoutGeometry.compute(updated, action, anchorX, anchorY, surfaceWidth, surfaceHeight, density)
        if (hoveredIndex !in updated.items.indices) hoveredIndex = -1
    }

    fun cancel() {
        activeElementId = null
        activeMenu = null
        activeAction = null
        geometry = null
        hoveredIndex = -1
        holdPointer = -1
        tapPointer = -1
        fingerX = 0f
        fingerY = 0f
        hasFinger = false
        anchorX = 0f
        anchorY = 0f
        surfaceWidth = 0f
        surfaceHeight = 0f
        density = 1f
        startX = 0f
        startY = 0f
        movedBeyondSlop = false
        tapPressedClose = false
    }
}

class VirtualMenuPulseEmitter internal constructor(
    private val scheduler: SlideStickScheduler,
    private val onKeysDown: (List<Int>) -> Unit,
    private val onKeysUp: (List<Int>) -> Unit,
    private val onMouseButton: (Int, Boolean) -> Unit,
    private val onGamepadSync: (Set<InputControl>) -> Unit,
    private val onCommand: (InputCommand) -> Unit,
) {
    constructor(
        scheduler: SlideStickScheduler,
        router: InputRouter?,
        pad: PadBridge?,
        role: InputRole,
    ) : this(
        scheduler = scheduler,
        onKeysDown = { codes -> router?.pressVirtualKeys(codes) },
        onKeysUp = { codes -> router?.releaseVirtualKeys(codes) },
        onMouseButton = { code, down -> router?.setVirtualButton(code, down) },
        onGamepadSync = runtimeGamepadSync(pad, role),
        onCommand = { command -> router?.sendVirtualCommand(command, role) },
    )

    private class PendingPulse(val release: () -> Unit) {
        var token: Any? = null
        var finished = false
    }

    private val keyCounts = LinkedHashMap<Int, Int>()
    private val mouseCounts = LinkedHashMap<Int, Int>()
    private val gamepadCounts = LinkedHashMap<InputControl, Int>()
    private val pending = LinkedHashSet<PendingPulse>()

    fun trigger(action: VirtualMenuAction) {
        when (action) {
            VirtualMenuAction.None -> Unit
            is VirtualMenuAction.Keys -> {
                val unique = action.codes.distinct()
                if (unique.isEmpty()) return
                val newlyPressed = ArrayList<Int>(unique.size)
                for (code in unique) {
                    val count = keyCounts[code] ?: 0
                    if (count == 0) newlyPressed.add(code)
                    keyCounts[code] = count + 1
                }
                if (newlyPressed.isNotEmpty()) onKeysDown(newlyPressed)
                schedule(action.holdMs.toLong().coerceAtLeast(0L)) {
                    val released = ArrayList<Int>(unique.size)
                    for (code in unique.asReversed()) {
                        val next = (keyCounts[code] ?: 0) - 1
                        if (next <= 0) {
                            if (keyCounts.remove(code) != null) released.add(code)
                        } else {
                            keyCounts[code] = next
                        }
                    }
                    if (released.isNotEmpty()) onKeysUp(released)
                }
            }
            is VirtualMenuAction.MouseButton -> {
                val code = action.code
                val count = mouseCounts[code] ?: 0
                mouseCounts[code] = count + 1
                if (count == 0) onMouseButton(code, true)
                schedule(action.holdMs.toLong().coerceAtLeast(0L)) {
                    val next = (mouseCounts[code] ?: 0) - 1
                    if (next <= 0) {
                        if (mouseCounts.remove(code) != null) onMouseButton(code, false)
                    } else {
                        mouseCounts[code] = next
                    }
                }
            }
            is VirtualMenuAction.GamepadButton -> {
                val control = action.control
                val count = gamepadCounts[control] ?: 0
                gamepadCounts[control] = count + 1
                if (count == 0) onGamepadSync(gamepadCounts.keys.toSet())
                schedule(action.holdMs.toLong().coerceAtLeast(0L)) {
                    val next = (gamepadCounts[control] ?: 0) - 1
                    if (next <= 0) {
                        if (gamepadCounts.remove(control) != null) onGamepadSync(gamepadCounts.keys.toSet())
                    } else {
                        gamepadCounts[control] = next
                    }
                }
            }
            is VirtualMenuAction.Command -> onCommand(action.command)
        }
    }

    fun cancelAll() {
        val active = pending.toList()
        pending.clear()
        for (pulse in active) {
            pulse.finished = true
            pulse.token?.let { scheduler.cancel(it) }
        }
        if (keyCounts.isNotEmpty()) {
            val released = keyCounts.keys.toList().asReversed()
            keyCounts.clear()
            onKeysUp(released)
        }
        if (mouseCounts.isNotEmpty()) {
            val released = mouseCounts.keys.toList()
            mouseCounts.clear()
            for (code in released) onMouseButton(code, false)
        }
        if (gamepadCounts.isNotEmpty()) {
            gamepadCounts.clear()
            onGamepadSync(emptySet())
        }
    }

    private fun schedule(delayMs: Long, release: () -> Unit) {
        lateinit var pulse: PendingPulse
        pulse = PendingPulse {
            if (pulse.finished) return@PendingPulse
            pulse.finished = true
            pending.remove(pulse)
            release()
        }
        pending.add(pulse)
        val token = scheduler.postDelayed(delayMs) { pulse.release() }
        if (!pulse.finished) pulse.token = token
    }

    companion object {
        private fun runtimeGamepadSync(pad: PadBridge?, role: InputRole): (Set<InputControl>) -> Unit {
            val padOwner = Any()
            var padHeld = false
            // DeckControls.Source.native holds a single control per source.
            val deckSources = HashMap<InputControl, DeckControls.Source>()
            return { controls ->
                val padControls = controls.filter { it.isPad }
                if (padControls.isNotEmpty()) {
                    padHeld = true
                    pad?.applyRoutedTouch(padOwner, role) { state ->
                        state.clear()
                        for (control in padControls) state.add(control, 1f)
                    }
                } else if (padHeld) {
                    padHeld = false
                    pad?.releaseTouch(padOwner)
                }

                val deckControls = controls.filterTo(LinkedHashSet()) { !it.isPad }
                val iterator = deckSources.entries.iterator()
                while (iterator.hasNext()) {
                    val (control, source) = iterator.next()
                    if (control !in deckControls) {
                        source.close()
                        iterator.remove()
                    }
                }
                for (control in deckControls) {
                    if (control !in deckSources) {
                        val source = DeckControls.source(role, routed = true)
                        deckSources[control] = source
                        source.native(control, 1f, 0f, false)
                    }
                }
            }
        }
    }
}
