package com.droiddeck.launcher.input

/**
 * "Touch holds the left mouse button": while the mode is on, the first finger on the game screen presses the left
 * button at once and keeps it down through every move (locked-cursor aiming included) until the primary finger or the
 * last finger lifts, or the stream is cancelled. Pure state machine; the activity feeds it touch actions.
 */
class TouchHoldLeftClick(
    private val press: () -> Unit,
    private val release: () -> Unit,
) {
    enum class Action { DOWN, POINTER_DOWN, MOVE, POINTER_UP, UP, CANCEL, OTHER }

    var enabled = false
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
    fun setEnabled(on: Boolean): Boolean {
        if (enabled == on) return false
        enabled = on
        if (!on) releaseHold()
        return true
    }

    /**
     * Feeds one touch event. [pointerId] is the id of the pointer that changed (action index), [present] all pointer ids
     * in the event. Returns true when the event belongs to the hold mode and must not reach the normal touch logic.
     */
    fun onTouch(action: Action, pointerId: Int, present: IntArray): Boolean {
        if (!enabled && !tracking) return false
        when (action) {
            Action.DOWN -> {
                fingers.clear()
                fingers.add(pointerId)
                activePointerId = pointerId
                tracking = true
                releasedEarly = false
                if (enabled) hold()
            }
            Action.POINTER_DOWN -> {
                if (!tracking) return enabled
                fingers.add(pointerId)
            }
            Action.MOVE -> {
                if (!tracking) return enabled
            }
            Action.POINTER_UP -> {
                if (!tracking) return enabled
                fingers.remove(pointerId)
                if (pointerId == activePointerId) {
                    releaseHold()
                    releasedEarly = true
                }
                if (fingers.isEmpty()) reset()
            }
            Action.UP, Action.CANCEL -> {
                reset()
            }
            Action.OTHER -> return tracking
        }
        return true
    }

    /** Safe release (menu opened, focus lost, paused, session ended). The mode itself stays as it is. */
    fun abort() {
        reset()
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

    private fun reset() {
        releaseHold()
        tracking = false
        releasedEarly = false
        activePointerId = -1
        fingers.clear()
    }
}

/** Session-wide runtime state shared by the floating button, layout buttons bound to the toggle action and the menu. */
object TouchHoldLeftState {
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    @Volatile var active = false
        private set

    @Volatile var buttonShown = true
        private set

    /** Set by the running session; layout buttons call it when pressed. */
    @Volatile var toggleRequest: (() -> Unit)? = null

    fun setActive(on: Boolean) {
        if (active == on) return
        active = on
        notifyChanged()
    }

    fun setButtonShown(shown: Boolean) {
        if (buttonShown == shown) return
        buttonShown = shown
        notifyChanged()
    }

    fun requestToggle() { toggleRequest?.invoke() }

    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }
    private fun notifyChanged() { listeners.forEach { it() } }
}
