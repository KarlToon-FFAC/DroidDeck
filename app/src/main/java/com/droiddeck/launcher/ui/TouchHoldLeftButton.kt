package com.droiddeck.launcher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.droiddeck.launcher.R
import com.droiddeck.launcher.input.TouchHoldLeftState
import kotlin.math.hypot

/** Shared look of the touch-hold toggle, used by the floating button and by layout buttons bound to the action. */
internal object TouchHoldLeftStyle {
    fun draw(canvas: Canvas, bounds: RectF, radius: Float, active: Boolean, density: Float, label: String,
        fill: Paint, stroke: Paint, text: Paint) {
        if (active) {
            // glow
            stroke.style = Paint.Style.STROKE
            for (i in 3 downTo 1) {
                stroke.strokeWidth = (2f + i * 2.5f) * density
                stroke.color = Color.argb(40 + (3 - i) * 25, 255, 170, 40)
                canvas.drawRoundRect(bounds, radius, radius, stroke)
            }
            fill.style = Paint.Style.FILL
            fill.color = Color.argb(235, 255, 140, 0)
            canvas.drawRoundRect(bounds, radius, radius, fill)
            stroke.strokeWidth = 3f * density
            stroke.color = Color.rgb(255, 236, 170)
            canvas.drawRoundRect(bounds, radius, radius, stroke)
            text.color = Color.rgb(40, 20, 0)
        } else {
            fill.style = Paint.Style.FILL
            fill.color = Color.argb(150, 40, 42, 46)
            canvas.drawRoundRect(bounds, radius, radius, fill)
            stroke.style = Paint.Style.STROKE
            stroke.strokeWidth = 1.25f * density
            stroke.color = Color.argb(170, 220, 222, 226)
            canvas.drawRoundRect(bounds, radius, radius, stroke)
            text.color = Color.WHITE
        }
        if (label.isNotEmpty()) {
            text.textAlign = Paint.Align.CENTER
            val w = bounds.width() * .86f
            val h = bounds.height()
            text.textSize = minOf(h * .34f, 15f * density)
            val measured = text.measureText(label)
            if (measured > w && measured > 0f) text.textSize *= w / measured
            canvas.drawText(label, bounds.centerX(), bounds.centerY() + text.textSize * .35f, text)
        }
        if (active) {
            // lit status dot in the top-right corner
            val r = minOf(bounds.width(), bounds.height()) * .11f + 1.5f * density
            val cx = bounds.right - r * 1.4f
            val cy = bounds.top + r * 1.4f
            fill.color = Color.WHITE
            canvas.drawCircle(cx, cy, r, fill)
            fill.color = Color.rgb(60, 220, 90)
            canvas.drawCircle(cx, cy, r * .62f, fill)
        }
    }
}

/** Draggable floating toggle for "touch holds the left mouse button". Consumes every touch on itself. */
internal class TouchHoldLeftButton(context: Context, private val onToggle: () -> Unit, private val onMoved: (Float, Float) -> Unit) : View(context) {
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD }
    private val bounds = RectF()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0f
    private var startY = 0f
    private var dragging = false
    private val listener: () -> Unit = { postInvalidate() }

    init {
        isClickable = true
        contentDescription = context.getString(R.string.touch_hold_left)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); TouchHoldLeftState.addListener(listener); invalidate() }
    override fun onDetachedFromWindow() { TouchHoldLeftState.removeListener(listener); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val pad = 5f * density
        bounds.set(pad, pad, width - pad, height - pad)
        val active = TouchHoldLeftState.active
        val label = context.getString(if (active) R.string.touch_hold_left_on else R.string.touch_hold_left)
        TouchHoldLeftStyle.draw(canvas, bounds, bounds.height() / 2f, active, density, label, fill, stroke, text)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val parent = parent as? View ?: return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX; downRawY = event.rawY
                startX = x; startY = y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && hypot(dx, dy) > slop) dragging = true
                if (dragging) {
                    x = (startX + dx).coerceIn(0f, (parent.width - width).coerceAtLeast(0).toFloat())
                    y = (startY + dy).coerceIn(0f, (parent.height - height).coerceAtLeast(0).toFloat())
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    onMoved(x / (parent.width - width).coerceAtLeast(1).toFloat(), y / (parent.height - height).coerceAtLeast(1).toFloat())
                } else if (event.x in 0f..width.toFloat() && event.y in 0f..height.toFloat()) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onToggle()
                    performClick()
                }
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) onMoved(x / (parent.width - width).coerceAtLeast(1).toFloat(), y / (parent.height - height).coerceAtLeast(1).toFloat())
                dragging = false
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
