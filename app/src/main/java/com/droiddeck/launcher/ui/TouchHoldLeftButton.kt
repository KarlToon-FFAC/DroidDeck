package com.droiddeck.launcher.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF

/** Shared look of layout buttons bound to the touch-hold left action. */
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
