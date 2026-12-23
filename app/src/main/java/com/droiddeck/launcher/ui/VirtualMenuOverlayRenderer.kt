package com.droiddeck.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import com.droiddeck.launcher.R
import com.droiddeck.launcher.input.InputAction
import com.droiddeck.launcher.input.InputButtonIcons
import com.droiddeck.launcher.input.InputCommand
import com.droiddeck.launcher.input.PointerGestures
import com.droiddeck.launcher.input.SavedVirtualMenu
import com.droiddeck.launcher.input.VirtualMenuAction
import com.droiddeck.launcher.input.VirtualMenuItem
import com.droiddeck.launcher.input.VirtualMenuLayoutGeometry
import com.droiddeck.launcher.input.VirtualMenuOverlayController
import com.droiddeck.launcher.input.VirtualMenuPosition
import com.droiddeck.launcher.input.VirtualMenuStyle
import com.droiddeck.launcher.input.VirtualMenuTrigger
import com.droiddeck.launcher.input.pcKeyLabel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal fun virtualMenuActionShortLabel(context: Context, action: VirtualMenuAction): String = when (action) {
    VirtualMenuAction.None -> ""
    is VirtualMenuAction.Keys -> action.codes.joinToString("+") { pcKeyLabel(context, it) }
    is VirtualMenuAction.MouseButton -> when (action.code) {
        PointerGestures.BTN_LEFT -> context.getString(R.string.input_mouse_left)
        PointerGestures.BTN_RIGHT -> context.getString(R.string.input_mouse_right)
        PointerGestures.BTN_MIDDLE -> context.getString(R.string.input_mouse_middle)
        else -> "M${action.code - PointerGestures.BTN_LEFT + 1}"
    }
    is VirtualMenuAction.GamepadButton -> action.control.label
    is VirtualMenuAction.Command -> context.getString(
        when (action.command) {
            InputCommand.MENU -> R.string.input_command_menu
            InputCommand.KEYBOARD -> R.string.input_command_keyboard
            InputCommand.STEAM -> R.string.input_command_steam
            InputCommand.QUICK_ACCESS -> R.string.input_command_qam
            InputCommand.GAME_ZOOM_IN -> R.string.input_command_zoom_in
            InputCommand.GAME_ZOOM_OUT -> R.string.input_command_zoom_out
        },
    )
}

class VirtualMenuOverlayRenderer(private val context: Context) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.LEFT
        isFakeBoldText = true
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outerArcRect = RectF()
    private val innerArcRect = RectF()
    private val highlightArcRect = RectF()
    private val wedgePath = Path()
    private val drawableCache = HashMap<Int, Drawable?>()

    fun draw(canvas: Canvas, controller: VirtualMenuOverlayController) {
        val menu = controller.activeMenu ?: return
        val action = controller.activeAction ?: return
        val geom = controller.geometry ?: return
        val density = context.resources.displayMetrics.density.takeIf { it.isFinite() && it > 0f } ?: 1f
        val opacity = (action.opacityPercent / 100f).coerceIn(0f, 1f)
        val hovered = if (action.highlightActive) controller.hoveredIndex else -1
        drawMenu(
            canvas = canvas,
            menu = menu,
            geom = geom,
            hoveredIndex = hovered,
            opacity = opacity,
            density = density,
            showFinger = controller.isHoldOpen && controller.hasFinger,
            fingerX = controller.fingerX,
            fingerY = controller.fingerY,
        )
    }

    fun drawPreview(
        canvas: Canvas,
        menu: SavedVirtualMenu,
        width: Float,
        height: Float,
        density: Float,
        hoveredIndex: Int = -1,
    ) {
        if (width <= 0f || height <= 0f) return
        val safeDensity = if (density.isFinite() && density > 0f) density else 1f
        val previewAction = InputAction.VirtualMenu(
            menuId = menu.id,
            trigger = VirtualMenuTrigger.HOLD_SLIDE_RELEASE,
            position = VirtualMenuPosition.SCREEN_CENTER,
            sizeScale = 1f,
            deadZonePercent = 28,
            opacityPercent = 100,
            closeOnTrigger = true,
            highlightActive = true,
        )
        val geom = VirtualMenuLayoutGeometry.compute(
            menu = menu,
            action = previewAction,
            anchorX = width / 2f,
            anchorY = height / 2f,
            surfaceWidth = width,
            surfaceHeight = height,
            density = safeDensity,
        )
        val overflow = max(geom.panelRect.width() / width, geom.panelRect.height() / height)
        if (overflow > 1f) {
            val fit = 0.94f / overflow
            canvas.save()
            canvas.scale(fit, fit, width / 2f, height / 2f)
            drawMenu(canvas, menu, geom, hoveredIndex, 1f, safeDensity, false, 0f, 0f)
            canvas.restore()
        } else {
            drawMenu(canvas, menu, geom, hoveredIndex, 1f, safeDensity, false, 0f, 0f)
        }
    }

    private fun drawMenu(
        canvas: Canvas,
        menu: SavedVirtualMenu,
        geom: VirtualMenuLayoutGeometry,
        hoveredIndex: Int,
        opacity: Float,
        density: Float,
        showFinger: Boolean,
        fingerX: Float,
        fingerY: Float,
    ) {
        if (opacity <= 0f) return
        when (geom.style) {
            VirtualMenuStyle.RADIAL -> drawRadial(canvas, menu, geom, hoveredIndex, opacity, density, showFinger, fingerX, fingerY)
            VirtualMenuStyle.GRID -> drawGrid(canvas, menu, geom, hoveredIndex, opacity, density)
        }
    }

    private fun drawRadial(
        canvas: Canvas,
        menu: SavedVirtualMenu,
        geom: VirtualMenuLayoutGeometry,
        hoveredIndex: Int,
        opacity: Float,
        density: Float,
        showFinger: Boolean,
        fingerX: Float,
        fingerY: Float,
    ) {
        val cx = geom.centerX
        val cy = geom.centerY
        val outer = geom.outerRadius
        val inner = geom.innerRadius
        val count = menu.items.size
        val activeHovered = hoveredIndex in menu.items.indices

        fillPaint.color = withAlpha(SURFACE_RGB, scaleAlpha(220, opacity))
        canvas.drawCircle(cx, cy, outer, fillPaint)

        if (activeHovered && count > 0) {
            val arcStroke = (3.5f * density).coerceAtLeast(1.5f)
            val arcRadius = (outer - arcStroke / 2f).coerceAtLeast(inner)
            wedgePath.reset()
            if (count == 1) {
                wedgePath.fillType = Path.FillType.EVEN_ODD
                wedgePath.addCircle(cx, cy, outer, Path.Direction.CW)
                wedgePath.addCircle(cx, cy, inner, Path.Direction.CCW)
                fillPaint.color = withAlpha(ACCENT_RGB, scaleAlpha(96, opacity))
                canvas.drawPath(wedgePath, fillPaint)
                strokePaint.color = withAlpha(ACCENT_RGB, scaleAlpha(245, opacity))
                strokePaint.strokeWidth = arcStroke
                strokePaint.strokeCap = Paint.Cap.BUTT
                canvas.drawCircle(cx, cy, arcRadius, strokePaint)
            } else {
                val sweepDeg = 360f / count
                val startDeg = -90f + hoveredIndex * sweepDeg - sweepDeg / 2f
                outerArcRect.set(cx - outer, cy - outer, cx + outer, cy + outer)
                innerArcRect.set(cx - inner, cy - inner, cx + inner, cy + inner)
                wedgePath.fillType = Path.FillType.WINDING
                wedgePath.arcTo(outerArcRect, startDeg, sweepDeg, false)
                wedgePath.arcTo(innerArcRect, startDeg + sweepDeg, -sweepDeg, false)
                wedgePath.close()
                fillPaint.color = withAlpha(ACCENT_RGB, scaleAlpha(96, opacity))
                canvas.drawPath(wedgePath, fillPaint)

                highlightArcRect.set(cx - arcRadius, cy - arcRadius, cx + arcRadius, cy + arcRadius)
                strokePaint.color = withAlpha(ACCENT_RGB, scaleAlpha(245, opacity))
                strokePaint.strokeWidth = arcStroke
                strokePaint.strokeCap = Paint.Cap.BUTT
                canvas.drawArc(highlightArcRect, startDeg, sweepDeg, false, strokePaint)
            }
        }

        strokePaint.color = withAlpha(LINE_RGB, scaleAlpha(210, opacity))
        strokePaint.strokeWidth = (1.5f * density).coerceAtLeast(1f)
        strokePaint.strokeCap = Paint.Cap.BUTT
        canvas.drawCircle(cx, cy, outer, strokePaint)

        if (count > 1) {
            val step = 2.0 * PI / count
            strokePaint.color = withAlpha(LINE_RGB, scaleAlpha(185, opacity))
            strokePaint.strokeWidth = (1.2f * density).coerceAtLeast(1f)
            for (i in 0 until count) {
                val boundary = -PI / 2.0 + (i - 0.5) * step
                val cosB = cos(boundary).toFloat()
                val sinB = sin(boundary).toFloat()
                canvas.drawLine(
                    cx + cosB * inner,
                    cy + sinB * inner,
                    cx + cosB * outer,
                    cy + sinB * outer,
                    strokePaint,
                )
            }
        }

        if (count > 0) {
            val step = 2.0 * PI / count
            val midRadius = (inner + outer) / 2f
            val radialThickness = (outer - inner).coerceAtLeast(1f)
            val chordW = if (count == 1) radialThickness * 1.4f else (2.0 * midRadius * sin(PI / count)).toFloat() * 0.82f
            val maxW = min(chordW, radialThickness * 1.85f).coerceAtLeast(12f * density)
            val baseTextSize = (radialThickness * 0.24f).coerceIn(10f * density, 16f * density)
            val minTextSize = (8.5f * density).coerceAtMost(baseTextSize)
            val iconBox = min(radialThickness * 0.56f, maxW * 0.78f).coerceAtLeast(10f * density)
            for (i in 0 until count) {
                val item = menu.items[i]
                val mid = -PI / 2.0 + i * step
                val ix = cx + cos(mid).toFloat() * midRadius
                val iy = cy + sin(mid).toFloat() * midRadius
                val isHovered = i == hoveredIndex
                drawItemContent(
                    canvas = canvas,
                    item = item,
                    cx = ix,
                    cy = iy,
                    maxTextW = maxW,
                    iconBox = iconBox,
                    baseTextSize = baseTextSize,
                    minTextSize = minTextSize,
                    color = withAlpha(if (isHovered) TEXT_RGB else ITEM_TEXT_RGB, scaleAlpha(255, opacity)),
                    bold = isHovered,
                )
            }
        }

        fillPaint.color = withAlpha(HUB_RGB, scaleAlpha(238, opacity))
        canvas.drawCircle(cx, cy, inner, fillPaint)
        strokePaint.color = withAlpha(if (activeHovered) ACCENT_RGB else LINE_RGB, scaleAlpha(if (activeHovered) 220 else 210, opacity))
        strokePaint.strokeWidth = (if (activeHovered) 2f else 1.5f) * density
        canvas.drawCircle(cx, cy, inner, strokePaint)

        val cancelLabel = context.getString(R.string.input_virtual_menu_cancel)
        val hubMaxW = (inner * 1.56f).coerceAtLeast(10f * density)
        if (activeHovered) {
            val selected = itemDisplayLabel(menu.items[hoveredIndex])
            val baseSize = (inner * 0.34f).coerceIn(10f * density, 15f * density)
            textPaint.color = withAlpha(TEXT_RGB, scaleAlpha(255, opacity))
            textPaint.isFakeBoldText = true
            drawFittedText(canvas, selected, cx, cy, hubMaxW, baseSize, min(8.5f * density, baseSize), textPaint)
        } else if (inner >= 34f * density) {
            val crossArm = inner * 0.16f
            strokePaint.color = withAlpha(TEXT_DIM_RGB, scaleAlpha(235, opacity))
            strokePaint.strokeWidth = (1.8f * density).coerceAtLeast(1f)
            strokePaint.strokeCap = Paint.Cap.ROUND
            drawCross(canvas, cx, cy - inner * 0.18f, crossArm, strokePaint)
            val baseSize = (inner * 0.25f).coerceIn(8.5f * density, 12f * density)
            textPaint.color = withAlpha(TEXT_DIM_RGB, scaleAlpha(235, opacity))
            textPaint.isFakeBoldText = false
            drawFittedText(canvas, cancelLabel, cx, cy + inner * 0.24f, hubMaxW, baseSize, min(7.5f * density, baseSize), textPaint)
        } else {
            val baseSize = (inner * 0.32f).coerceIn(8.5f * density, 12f * density)
            textPaint.color = withAlpha(TEXT_DIM_RGB, scaleAlpha(235, opacity))
            textPaint.isFakeBoldText = false
            drawFittedText(canvas, cancelLabel, cx, cy, hubMaxW, baseSize, min(7.5f * density, baseSize), textPaint)
        }

        if (showFinger) {
            val dx = fingerX - cx
            val dy = fingerY - cy
            val dist = hypot(dx, dy)
            val clamped = min(dist, outer)
            val ux = if (dist > 0.001f) dx / dist else 0f
            val uy = if (dist > 0.001f) dy / dist else 0f
            val dotX = cx + ux * clamped
            val dotY = cy + uy * clamped
            if (clamped > inner) {
                strokePaint.color = withAlpha(ACCENT_RGB, scaleAlpha(170, opacity))
                strokePaint.strokeWidth = (2f * density).coerceAtLeast(1f)
                strokePaint.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(cx + ux * inner, cy + uy * inner, dotX, dotY, strokePaint)
            }
            val dotRadius = (5.5f * density).coerceAtLeast(3f)
            fillPaint.color = withAlpha(ACCENT_RGB, scaleAlpha(230, opacity))
            canvas.drawCircle(dotX, dotY, dotRadius, fillPaint)
            strokePaint.color = withAlpha(TEXT_RGB, scaleAlpha(220, opacity))
            strokePaint.strokeWidth = (1.5f * density).coerceAtLeast(1f)
            canvas.drawCircle(dotX, dotY, dotRadius, strokePaint)
        }
    }

    private fun drawGrid(
        canvas: Canvas,
        menu: SavedVirtualMenu,
        geom: VirtualMenuLayoutGeometry,
        hoveredIndex: Int,
        opacity: Float,
        density: Float,
    ) {
        val panel = geom.panelRect
        val corner = min(14f * density, min(panel.width(), panel.height()) * 0.16f)
        fillPaint.color = withAlpha(SURFACE_RGB, scaleAlpha(232, opacity))
        canvas.drawRoundRect(panel, corner, corner, fillPaint)
        strokePaint.color = withAlpha(LINE_RGB, scaleAlpha(220, opacity))
        strokePaint.strokeWidth = (1.5f * density).coerceAtLeast(1f)
        strokePaint.strokeCap = Paint.Cap.BUTT
        canvas.drawRoundRect(panel, corner, corner, strokePaint)

        val close = geom.closeRect
        val headerBottom = panel.top + (close.centerY() - panel.top) * 2f
        val padX = geom.cellRects.firstOrNull()?.let { it.left - panel.left } ?: (10f * density)

        strokePaint.color = withAlpha(LINE_RGB, scaleAlpha(170, opacity))
        strokePaint.strokeWidth = (1f * density).coerceAtLeast(0.75f)
        canvas.drawLine(panel.left + padX * 0.6f, headerBottom, panel.right - padX * 0.6f, headerBottom, strokePaint)

        val titleLeft = panel.left + padX
        val titleMaxW = (close.left - padX * 0.7f - titleLeft).coerceAtLeast(8f * density)
        val headerHeight = (headerBottom - panel.top).coerceAtLeast(1f)
        titlePaint.color = withAlpha(TEXT_RGB, scaleAlpha(245, opacity))
        drawFittedText(
            canvas = canvas,
            text = menu.name,
            x = titleLeft,
            cy = close.centerY(),
            maxW = titleMaxW,
            baseSize = (headerHeight * 0.46f).coerceIn(10f * density, 14.5f * density),
            minSize = (8.5f * density).coerceAtMost(headerHeight * 0.46f),
            paint = titlePaint,
        )

        val closeRadius = min(close.width(), close.height()) * 0.46f
        fillPaint.color = withAlpha(CELL_RGB, scaleAlpha(230, opacity))
        canvas.drawCircle(close.centerX(), close.centerY(), closeRadius, fillPaint)
        strokePaint.color = withAlpha(LINE_RGB, scaleAlpha(200, opacity))
        strokePaint.strokeWidth = (1f * density).coerceAtLeast(0.75f)
        canvas.drawCircle(close.centerX(), close.centerY(), closeRadius, strokePaint)
        strokePaint.color = withAlpha(TEXT_DIM_RGB, scaleAlpha(245, opacity))
        strokePaint.strokeWidth = (1.6f * density).coerceAtLeast(1f)
        strokePaint.strokeCap = Paint.Cap.ROUND
        drawCross(canvas, close.centerX(), close.centerY(), closeRadius * 0.36f, strokePaint)

        for (i in geom.cellRects.indices) {
            val rect = geom.cellRects[i]
            val item = menu.items.getOrNull(i) ?: continue
            val isHovered = i == hoveredIndex
            val cellCorner = min(10f * density, min(rect.width(), rect.height()) * 0.24f)
            fillPaint.color = withAlpha(if (isHovered) ACCENT_RGB else CELL_RGB, scaleAlpha(if (isHovered) 90 else 225, opacity))
            canvas.drawRoundRect(rect, cellCorner, cellCorner, fillPaint)
            strokePaint.color = withAlpha(if (isHovered) ACCENT_RGB else LINE_RGB, scaleAlpha(if (isHovered) 245 else 185, opacity))
            strokePaint.strokeWidth = (if (isHovered) 2f else 1f) * density
            strokePaint.strokeCap = Paint.Cap.BUTT
            canvas.drawRoundRect(rect, cellCorner, cellCorner, strokePaint)

            val maxW = (rect.width() * 0.86f).coerceAtLeast(8f * density)
            val baseTextSize = (rect.height() * 0.25f).coerceIn(9.5f * density, 14.5f * density)
            val minTextSize = (8f * density).coerceAtMost(baseTextSize)
            val iconBox = min(rect.width(), rect.height()) * 0.52f
            drawItemContent(
                canvas = canvas,
                item = item,
                cx = rect.centerX(),
                cy = rect.centerY(),
                maxTextW = maxW,
                iconBox = iconBox,
                baseTextSize = baseTextSize,
                minTextSize = minTextSize,
                color = withAlpha(if (isHovered) TEXT_RGB else ITEM_TEXT_RGB, scaleAlpha(255, opacity)),
                bold = isHovered,
            )
        }
    }

    private fun drawItemContent(
        canvas: Canvas,
        item: VirtualMenuItem,
        cx: Float,
        cy: Float,
        maxTextW: Float,
        iconBox: Float,
        baseTextSize: Float,
        minTextSize: Float,
        color: Int,
        bold: Boolean,
    ) {
        if (item.icon != 0) {
            iconPaint.color = color
            val drawable = drawableCache.getOrPut(item.icon) { InputButtonIcons.drawable(context, item.icon) }
            if (InputButtonIcons.draw(canvas, item.icon, cx, cy, iconBox, iconPaint, drawable)) return
        }
        textPaint.color = color
        textPaint.isFakeBoldText = bold
        drawFittedText(canvas, itemDisplayLabel(item), cx, cy, maxTextW, baseTextSize, minTextSize, textPaint)
    }

    private fun itemDisplayLabel(item: VirtualMenuItem): String {
        val trimmed = item.label.trim()
        return if (trimmed.isNotEmpty()) trimmed else virtualMenuActionShortLabel(context, item.action)
    }

    private fun drawFittedText(
        canvas: Canvas,
        text: String,
        x: Float,
        cy: Float,
        maxW: Float,
        baseSize: Float,
        minSize: Float,
        paint: Paint,
    ) {
        if (text.isEmpty()) return
        paint.textSize = baseSize
        val width = paint.measureText(text)
        val shown = if (width <= maxW) {
            text
        } else {
            val scaled = (baseSize * maxW / width.coerceAtLeast(1f)).coerceAtLeast(minSize)
            paint.textSize = scaled
            if (paint.measureText(text) <= maxW) text else ellipsize(text, maxW, paint)
        }
        val baseline = cy - (paint.ascent() + paint.descent()) / 2f
        canvas.drawText(shown, x, baseline, paint)
    }

    private fun ellipsize(text: String, maxW: Float, paint: Paint): String {
        val ellipsis = "…"
        if (paint.measureText(ellipsis) >= maxW) return ellipsis
        var end = text.length
        while (end > 0 && paint.measureText(text.substring(0, end) + ellipsis) > maxW) end--
        return if (end <= 0) ellipsis else text.substring(0, end).trimEnd() + ellipsis
    }

    private fun drawCross(canvas: Canvas, cx: Float, cy: Float, arm: Float, paint: Paint) {
        canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, paint)
        canvas.drawLine(cx + arm, cy - arm, cx - arm, cy + arm, paint)
    }

    private fun scaleAlpha(baseAlpha: Int, opacity: Float): Int =
        (baseAlpha * opacity).roundToInt().coerceIn(0, 255)

    private fun withAlpha(rgb: Int, alpha: Int): Int =
        (rgb and 0x00FFFFFF) or (alpha shl 24)

    companion object {
        private val ACCENT_RGB = PadArt.ACCENT
        private val SURFACE_RGB = Color.rgb(0x12, 0x16, 0x1E)
        private val HUB_RGB = InputSurfaceView.SURFACE
        private val CELL_RGB = Color.rgb(0x1B, 0x21, 0x2C)
        private val LINE_RGB = Color.rgb(0x3A, 0x43, 0x52)
        private val TEXT_RGB = InputSurfaceView.TEXT
        private val ITEM_TEXT_RGB = Color.rgb(0xE8, 0xEC, 0xF2)
        private val TEXT_DIM_RGB = Color.rgb(0x9A, 0xA4, 0xB2)
    }
}
