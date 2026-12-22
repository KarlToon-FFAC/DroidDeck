package com.droiddeck.launcher.input

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.hypot

enum class PointerMoveMode { LOCKED_DELTA, RELATIVE_ABSOLUTE, DIRECT_ABSOLUTE }

fun resolveTouchHoldMoveMode(
    dragMode: TouchHoldDragMode,
    pointerLocked: Boolean,
    programLocksPointer: Boolean,
    touchUsesPad: Boolean,
): PointerMoveMode = when {
    dragMode == TouchHoldDragMode.DIRECT -> PointerMoveMode.DIRECT_ABSOLUTE
    pointerLocked || programLocksPointer -> PointerMoveMode.LOCKED_DELTA
    dragMode == TouchHoldDragMode.RELATIVE -> PointerMoveMode.RELATIVE_ABSOLUTE
    touchUsesPad -> PointerMoveMode.RELATIVE_ABSOLUTE
    else -> PointerMoveMode.DIRECT_ABSOLUTE
}

fun touchHoldNeedsRelativeMouse(
    active: Boolean,
    dragMode: TouchHoldDragMode,
    touchUsesPad: Boolean,
): Boolean = active && when (dragMode) {
    TouchHoldDragMode.DIRECT -> false
    TouchHoldDragMode.RELATIVE -> true
    TouchHoldDragMode.AUTO -> touchUsesPad
}

class SyntheticTouchHold(
    private val sendDown: (x: Float, y: Float) -> Unit,
    private val sendMove: (x: Float, y: Float) -> Unit,
    private val sendUp: (x: Float, y: Float) -> Unit,
) {
    var down: Boolean = false
        private set
    var lastX: Float = 0f
        private set
    var lastY: Float = 0f
        private set

    fun pressOrMove(x: Float, y: Float) {
        lastX = x
        lastY = y
        if (!down) {
            down = true
            sendDown(x, y)
        } else {
            sendMove(x, y)
        }
    }

    fun moveIfDown(x: Float, y: Float) {
        if (!down) return
        lastX = x
        lastY = y
        sendMove(x, y)
    }

    fun release() {
        if (!down) return
        down = false
        sendUp(lastX, lastY)
    }

    fun markCancelled() {
        down = false
    }
}

fun shouldMoveCursor(
    dxFromDown: Float,
    dyFromDown: Float,
    deadzonePx: Float,
    alreadyMoving: Boolean,
): Boolean = alreadyMoving || deadzonePx <= 0f || hypot(dxFromDown, dyFromDown) >= deadzonePx

fun computeRelativeOverflow(
    current: Float,
    delta: Float,
    minBound: Float,
    maxBound: Float,
): Pair<Float, Float> {
    val raw = current + delta
    val clamped = raw.coerceIn(minBound, maxBound)
    return clamped to (raw - clamped)
}

/**
 * Pure state machine for "hold left click" touch modes. In [enabled] mode, the first finger presses the left button
 * until that finger or the last finger lifts. In [lockActive] or [buttonHoldActive] mode, the button is already held
 * and screen touches only track cursor movement.
 */
class TouchHoldLeftClick(
    private val press: () -> Unit,
    private val release: () -> Unit,
    private val lockPress: () -> Unit = press,
    private val lockRelease: () -> Unit = release,
) {
    enum class Action { DOWN, POINTER_DOWN, MOVE, POINTER_UP, UP, CANCEL, OTHER }

    var enabled = false
        private set

    var config: InputAction.TouchHoldLeft = InputAction.TouchHoldLeft()
        private set

    var lockActive: Boolean = false
        private set

    var buttonHoldActive: Boolean = false
        private set

    /** True while a captured finger stream is in progress (also after the mode was switched off mid-stream). */
    var tracking = false
        private set
    var holding = false
        private set
    /** The finger that started the stream; movement follows it only. */
    var activePointerId = -1
        private set
    private val fingers = LinkedHashSet<Int>()
    /** The stream lost its primary finger but other fingers remain; stay captured without holding. */
    private var releasedEarly = false

    /** Returns true when the mode changed. */
    fun setEnabled(on: Boolean, config: InputAction.TouchHoldLeft = this.config): Boolean {
        this.config = config
        if (on && lockActive) {
            lockActive = false
            lockRelease()
        }
        if (enabled == on) return false
        enabled = on
        if (!on) releaseHold()
        return true
    }

    /** Returns true when the lock state changed. */
    fun setLockActive(on: Boolean, config: InputAction.TouchHoldLeft = this.config): Boolean {
        this.config = config
        if (on && enabled) {
            enabled = false
            releaseHold()
        }
        if (lockActive == on) return false
        lockActive = on
        if (on) lockPress() else lockRelease()
        return true
    }

    /** Returns true when the virtual button hold-drag state changed. */
    fun setButtonHoldActive(on: Boolean, config: InputAction.TouchHoldLeft = this.config): Boolean {
        this.config = config
        if (buttonHoldActive == on) return false
        buttonHoldActive = on
        if (!on && !enabled && !lockActive) resetTracking()
        return true
    }

    /**
     * Feeds one touch event. [pointerId] is the id of the pointer that changed (action index), [present] all pointer ids
     * in the event. Returns true when the event belongs to the hold mode and must not reach the normal touch logic.
     */
    fun onTouch(
        action: Action,
        pointerId: Int,
        present: IntArray,
        beforePress: (() -> Unit)? = null,
    ): Boolean {
        if (!enabled && !lockActive && !buttonHoldActive && !tracking) return false
        when (action) {
            Action.DOWN -> {
                fingers.clear()
                fingers.add(pointerId)
                activePointerId = pointerId
                tracking = true
                releasedEarly = false
                beforePress?.invoke()
                if (enabled && !lockActive && !buttonHoldActive) hold()
            }
            Action.POINTER_DOWN -> {
                if (!tracking) return enabled || lockActive || buttonHoldActive
                fingers.add(pointerId)
            }
            Action.MOVE -> {
                if (!tracking) return enabled || lockActive || buttonHoldActive
            }
            Action.POINTER_UP -> {
                if (!tracking) return enabled || lockActive || buttonHoldActive
                fingers.remove(pointerId)
                if (pointerId == activePointerId) {
                    if (lockActive || buttonHoldActive) {
                        if (fingers.isNotEmpty()) {
                            activePointerId = fingers.first()
                        } else {
                            resetTracking()
                        }
                    } else {
                        releaseHold()
                        releasedEarly = true
                        if (fingers.isEmpty()) resetTracking()
                    }
                } else if (fingers.isEmpty()) {
                    resetTracking()
                }
            }
            Action.UP, Action.CANCEL -> {
                resetTracking()
            }
            Action.OTHER -> return tracking
        }
        return true
    }

    /** Safe release (menu opened, focus lost, paused, session ended). Touch-hold [enabled] stays as it is. */
    fun abort() {
        resetTracking()
        buttonHoldActive = false
        if (lockActive) {
            lockActive = false
            lockRelease()
        }
    }

    private fun hold() {
        if (holding) return
        holding = true
        press()
    }

    private fun releaseHold() {
        if (!holding) return
        holding = false
        release()
    }

    private fun resetTracking() {
        releaseHold()
        tracking = false
        releasedEarly = false
        activePointerId = -1
        fingers.clear()
    }
}

/** Session-wide runtime state shared by layout buttons and the menu. */
object TouchHoldLeftState {
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile var active = false
        private set

    @Volatile var activeTrigger: TouchHoldTrigger? = null
        private set

    @Volatile var config: InputAction.TouchHoldLeft = InputAction.TouchHoldLeft()
        private set

    @Volatile var dragFromButton: ((dx: Float, dy: Float, config: InputAction.TouchHoldLeft) -> Unit)? = null

    fun setActive(
        on: Boolean,
        trigger: TouchHoldTrigger? = if (on) TouchHoldTrigger.TOGGLE_TOUCH else null,
        config: InputAction.TouchHoldLeft = this.config,
    ) {
        val nextTrigger = if (on) trigger else null
        if (active == on && activeTrigger == nextTrigger && this.config == config) return
        active = on
        activeTrigger = nextTrigger
        this.config = config
        notifyChanged()
    }

    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }
    private fun notifyChanged() { listeners.forEach { it() } }
}
