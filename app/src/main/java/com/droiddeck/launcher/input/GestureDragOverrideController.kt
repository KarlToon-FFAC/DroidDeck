package com.droiddeck.launcher.input

import java.util.concurrent.CopyOnWriteArrayList

class GestureDragOverrideController {
    private var heldAction: InputAction.GestureDragOverride? = null
    private var heldCount = 0
    private var latchedAction: InputAction.GestureDragOverride? = null

    val activeAction: InputAction.GestureDragOverride?
        get() = heldAction ?: latchedAction

    val isActive: Boolean
        get() = activeAction != null

    fun onTrigger(action: InputAction.GestureDragOverride, down: Boolean): Boolean {
        val before = activeAction
        when (action.trigger) {
            GestureDragTrigger.HOLD -> {
                if (down) {
                    heldCount++
                    heldAction = action
                } else {
                    heldCount = (heldCount - 1).coerceAtLeast(0)
                    if (heldCount == 0) heldAction = null
                }
            }
            GestureDragTrigger.TOGGLE -> {
                if (down) {
                    latchedAction = if (latchedAction?.trigger == GestureDragTrigger.TOGGLE && latchedAction?.target == action.target) {
                        null
                    } else {
                        action
                    }
                }
            }
            GestureDragTrigger.ONE_SHOT -> {
                if (down) {
                    latchedAction = if (latchedAction?.trigger == GestureDragTrigger.ONE_SHOT && latchedAction?.target == action.target) {
                        null
                    } else {
                        action
                    }
                }
            }
        }
        return activeAction != before
    }

    fun onDragCompleted(): Boolean {
        return if (heldAction == null && latchedAction?.trigger == GestureDragTrigger.ONE_SHOT) {
            latchedAction = null
            true
        } else {
            false
        }
    }

    fun releaseHeld(): Boolean {
        val before = activeAction
        heldCount = 0
        heldAction = null
        return activeAction != before
    }

    fun clearAll(): Boolean {
        val before = activeAction
        heldCount = 0
        heldAction = null
        latchedAction = null
        return activeAction != before
    }
}

object GestureDragOverrideState {
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    var activeAction: InputAction.GestureDragOverride? = null
        private set

    fun setActive(action: InputAction.GestureDragOverride?) {
        if (activeAction == action) return
        activeAction = action
        listeners.forEach { it() }
    }

    fun isHighlighted(action: InputAction.GestureDragOverride): Boolean =
        activeAction?.let { it.target == action.target && it.trigger == action.trigger } == true

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }
}
