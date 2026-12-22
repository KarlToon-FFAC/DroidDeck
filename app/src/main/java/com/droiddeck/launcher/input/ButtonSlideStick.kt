package com.droiddeck.launcher.input

import kotlin.math.hypot
import kotlin.math.min

/** Which stick a virtual button drives while it is held and the finger slides. */
enum class SlideStickTarget(val key: String) {
    NONE(""), LEFT("left"), RIGHT("right");

    val control: InputControl? get() = when (this) { LEFT -> InputControl.LS; RIGHT -> InputControl.RS; NONE -> null }

    companion object {
        fun fromKey(key: String?): SlideStickTarget = entries.firstOrNull { it != NONE && it.key == key } ?: NONE
    }
}

enum class SlideStickTrigger(val key: String) {
    ON_RELEASE("on-release"),
    WHILE_SLIDING("while-sliding");

    companion object {
        fun fromKey(key: String?): SlideStickTrigger =
            entries.firstOrNull { it.key == key } ?: ON_RELEASE
    }
}

/** Most radial menus pick the highlighted entry when the button that opened them is released. */
internal const val SLIDE_STICK_RELEASE_HOLD_MS = 60L
internal const val SLIDE_STICK_RELEASE_LEAD_MS = 35L
internal const val SLIDE_STICK_DEAD_ZONE = 0.11f

/**
 * Turns a finger offset from where the button was pressed into a stick vector in [-1, 1].
 * Inside the dead zone the stick stays centred; past [radius] it is clamped to the unit circle.
 */
internal fun slideStickVector(dx: Float, dy: Float, radius: Float, deadZone: Float = SLIDE_STICK_DEAD_ZONE): Pair<Float, Float> {
    if (!dx.isFinite() || !dy.isFinite() || radius <= 0f) return 0f to 0f
    val length = hypot(dx, dy)
    val dead = radius * deadZone
    if (length <= dead || length == 0f) return 0f to 0f
    val magnitude = min(1f, (length - dead) / (radius - dead))
    return dx / length * magnitude to dy / length * magnitude
}

/** Effective slide radius: grows with the button but never gets smaller than a comfortable thumb sweep. */
internal fun slideStickRadius(buttonMinSide: Float, density: Float): Float =
    maxOf(buttonMinSide * 1.1f, 64f * density)

interface SlideStickScheduler {
    fun postDelayed(delayMs: Long, action: () -> Unit): Any
    fun cancel(token: Any)
}

/**
 * State machine for a button with "slide controls stick". The button action is pressed on touch down and stays
 * pressed wherever the finger slides. In [SlideStickTrigger.ON_RELEASE] mode, stick output is deferred until
 * lift (with [releaseLeadMs] before releasing the button so radial menus read the direction), then centred after
 * [holdMs]. In [SlideStickTrigger.WHILE_SLIDING] mode, stick output follows the finger continuously.
 */
class ButtonSlideStick(
    private val scheduler: SlideStickScheduler,
    private val pressButton: () -> Unit,
    private val releaseButton: (cancelled: Boolean) -> Unit,
    private val stick: (Float, Float) -> Unit,
    private val holdMs: Long = SLIDE_STICK_RELEASE_HOLD_MS,
    private val releaseLeadMs: Long = SLIDE_STICK_RELEASE_LEAD_MS,
) {
    var active = false
        private set
    var pointer = -1
        private set
    var radius = 1f
        private set
    var originX = 0f
        private set
    var originY = 0f
        private set
    var x = 0f
        private set
    var y = 0f
        private set
    private var activeDeadZone = SLIDE_STICK_DEAD_ZONE
    private var activeHoldMs = holdMs
    private var activeTrigger = SlideStickTrigger.ON_RELEASE
    private var pendingReleaseButton = false
    private var pending: Any? = null

    val holdingAfterRelease get() = pending != null
    val outsideDeadZone get() = active && (x != 0f || y != 0f)
    /** Stick deflection shown by the indicator; zero once the finger is up. */
    val visualX get() = if (active) x else 0f
    val visualY get() = if (active) y else 0f

    fun down(
        pointer: Int,
        px: Float,
        py: Float,
        radius: Float,
        deadZone: Float = SLIDE_STICK_DEAD_ZONE,
        holdMs: Long = this.holdMs,
        trigger: SlideStickTrigger = SlideStickTrigger.ON_RELEASE,
    ) {
        dropPending(centre = true, finishRelease = true)
        if (active) {
            active = false
            releaseButton(false)
        }
        active = true
        this.pointer = pointer
        originX = px; originY = py
        this.radius = radius
        activeDeadZone = deadZone
        activeHoldMs = holdMs
        activeTrigger = trigger
        x = 0f; y = 0f
        pressButton()
        stick(0f, 0f)
    }

    fun move(pointer: Int, px: Float, py: Float) {
        if (!active || pointer != this.pointer) return
        val (nx, ny) = slideStickVector(px - originX, py - originY, radius, activeDeadZone)
        if (nx == x && ny == y) return
        x = nx; y = ny
        if (activeTrigger == SlideStickTrigger.WHILE_SLIDING) stick(nx, ny)
    }

    fun up(pointer: Int) {
        if (!active || pointer != this.pointer) return
        active = false
        this.pointer = -1
        if (activeTrigger == SlideStickTrigger.WHILE_SLIDING) {
            releaseButton(false)
            if (x == 0f && y == 0f) {
                stick(0f, 0f)
                return
            }
            if (activeHoldMs <= 0L) {
                x = 0f; y = 0f
                stick(0f, 0f)
                return
            }
            pending = scheduler.postDelayed(activeHoldMs) {
                pending = null
                x = 0f; y = 0f
                stick(0f, 0f)
            }
            return
        }
        if (x == 0f && y == 0f) {
            releaseButton(false)
            stick(0f, 0f)
            return
        }
        stick(x, y)
        if (releaseLeadMs <= 0L) {
            releaseButton(false)
            if (activeHoldMs <= 0L) {
                x = 0f; y = 0f
                stick(0f, 0f)
            } else {
                pending = scheduler.postDelayed(activeHoldMs) {
                    pending = null
                    x = 0f; y = 0f
                    stick(0f, 0f)
                }
            }
            return
        }
        pendingReleaseButton = true
        pending = scheduler.postDelayed(releaseLeadMs) {
            pending = null
            pendingReleaseButton = false
            releaseButton(false)
            if (activeHoldMs <= 0L) {
                x = 0f; y = 0f
                stick(0f, 0f)
            } else {
                pending = scheduler.postDelayed(activeHoldMs) {
                    pending = null
                    x = 0f; y = 0f
                    stick(0f, 0f)
                }
            }
        }
    }

    /** Cancel, menu, pause, releaseInputs or destroy: release the button and centre the stick right away. */
    fun cancel() {
        val wasPending = pending != null
        val hadPendingRelease = pendingReleaseButton
        dropPending(centre = false, finishRelease = false)
        if (active || hadPendingRelease) {
            active = false
            pointer = -1
            pendingReleaseButton = false
            releaseButton(true)
        }
        if (wasPending || x != 0f || y != 0f) stick(0f, 0f)
        x = 0f; y = 0f
    }

    private fun dropPending(centre: Boolean, finishRelease: Boolean) {
        val token = pending ?: return
        pending = null
        scheduler.cancel(token)
        if (pendingReleaseButton) {
            pendingReleaseButton = false
            if (finishRelease) releaseButton(false)
        }
        if (centre) {
            x = 0f; y = 0f
            stick(0f, 0f)
        }
    }
}
