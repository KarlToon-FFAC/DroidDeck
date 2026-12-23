package com.droiddeck.launcher.session

import android.os.Build
import android.view.RoundedCorner
import android.view.WindowInsets
import kotlin.math.ceil
import kotlin.math.round
import kotlin.math.sqrt

data class PictureMargins(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0) {
    val isZero: Boolean get() = left == 0 && top == 0 && right == 0 && bottom == 0
    val isSymmetric: Boolean get() = left == right && top == bottom
    val horizontal: Int get() = (left + right + 1) / 2
    val vertical: Int get() = (top + bottom + 1) / 2

    fun clamped() = PictureMargins(
        left.coerceIn(0, MAX_PERCENT),
        top.coerceIn(0, MAX_PERCENT),
        right.coerceIn(0, MAX_PERCENT),
        bottom.coerceIn(0, MAX_PERCENT),
    )

    fun withHorizontal(percent: Int): PictureMargins {
        val v = percent.coerceIn(0, MAX_PERCENT)
        return copy(left = v, right = v)
    }

    fun withVertical(percent: Int): PictureMargins {
        val v = percent.coerceIn(0, MAX_PERCENT)
        return copy(top = v, bottom = v)
    }

    fun encode(): String =
        "${left.coerceIn(0, MAX_PERCENT)},${top.coerceIn(0, MAX_PERCENT)},${right.coerceIn(0, MAX_PERCENT)},${bottom.coerceIn(0, MAX_PERCENT)}"

    companion object {
        const val MAX_PERCENT = 25
        val ZERO = PictureMargins()

        fun parse(raw: String?): PictureMargins {
            val parts = raw?.split(',')?.takeIf { it.size == 4 } ?: return ZERO
            val values = parts.map { it.trim().toIntOrNull() ?: return ZERO }
            return PictureMargins(values[0], values[1], values[2], values[3]).clamped()
        }
    }
}

data class PictureInsetsBp(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0) {
    companion object {
        val ZERO = PictureInsetsBp()
        const val MAX_EDGE_BP = 4000
        const val MAX_AXIS_BP = 7000
    }
}

object PictureMarginsMath {
    fun cornerInsetPx(radiusPx: Int): Int =
        if (radiusPx <= 0) 0 else ceil(radiusPx * (1.0 - sqrt(0.5))).toInt()

    fun computeAutoInsetsPx(
        cutoutLeft: Int,
        cutoutTop: Int,
        cutoutRight: Int,
        cutoutBottom: Int,
        topLeftRadius: Int,
        topRightRadius: Int,
        bottomLeftRadius: Int,
        bottomRightRadius: Int,
        rootPadLeft: Int = 0,
        rootPadTop: Int = 0,
        rootPadRight: Int = 0,
        rootPadBottom: Int = 0,
    ): IntArray {
        val l = (maxOf(cutoutLeft.coerceAtLeast(0), cornerInsetPx(topLeftRadius), cornerInsetPx(bottomLeftRadius)) - rootPadLeft.coerceAtLeast(0)).coerceAtLeast(0)
        val t = (maxOf(cutoutTop.coerceAtLeast(0), cornerInsetPx(topLeftRadius), cornerInsetPx(topRightRadius)) - rootPadTop.coerceAtLeast(0)).coerceAtLeast(0)
        val r = (maxOf(cutoutRight.coerceAtLeast(0), cornerInsetPx(topRightRadius), cornerInsetPx(bottomRightRadius)) - rootPadRight.coerceAtLeast(0)).coerceAtLeast(0)
        val b = (maxOf(cutoutBottom.coerceAtLeast(0), cornerInsetPx(bottomLeftRadius), cornerInsetPx(bottomRightRadius)) - rootPadBottom.coerceAtLeast(0)).coerceAtLeast(0)
        return intArrayOf(l, t, r, b)
    }

    fun extractAutoInsetsPx(
        insets: WindowInsets?,
        rootPadLeft: Int = 0,
        rootPadTop: Int = 0,
        rootPadRight: Int = 0,
        rootPadBottom: Int = 0,
    ): IntArray {
        if (insets == null) return IntArray(4)
        val cutout = if (Build.VERSION.SDK_INT >= 28) insets.displayCutout else null
        val tl = if (Build.VERSION.SDK_INT >= 31) insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0 else 0
        val tr = if (Build.VERSION.SDK_INT >= 31) insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius ?: 0 else 0
        val bl = if (Build.VERSION.SDK_INT >= 31) insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0 else 0
        val br = if (Build.VERSION.SDK_INT >= 31) insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0 else 0
        return computeAutoInsetsPx(
            cutoutLeft = cutout?.safeInsetLeft ?: 0,
            cutoutTop = cutout?.safeInsetTop ?: 0,
            cutoutRight = cutout?.safeInsetRight ?: 0,
            cutoutBottom = cutout?.safeInsetBottom ?: 0,
            topLeftRadius = tl,
            topRightRadius = tr,
            bottomLeftRadius = bl,
            bottomRightRadius = br,
            rootPadLeft = rootPadLeft,
            rootPadTop = rootPadTop,
            rootPadRight = rootPadRight,
            rootPadBottom = rootPadBottom,
        )
    }

    fun resolveBasisPoints(
        autoAvoid: Boolean,
        autoPx: IntArray,
        manual: PictureMargins,
        viewWidth: Int,
        viewHeight: Int,
    ): PictureInsetsBp {
        val useAuto = autoAvoid && viewWidth > 0 && viewHeight > 0 && autoPx.size >= 4
        fun autoBp(index: Int, dim: Int): Int =
            if (useAuto) round(autoPx[index].coerceAtLeast(0) * 10000f / dim).toInt().coerceIn(0, PictureInsetsBp.MAX_EDGE_BP) else 0
        val autoL = autoBp(0, viewWidth)
        val autoT = autoBp(1, viewHeight)
        val autoR = autoBp(2, viewWidth)
        val autoB = autoBp(3, viewHeight)
        val m = manual.clamped()
        var l = (autoL + m.left * 100).coerceIn(0, PictureInsetsBp.MAX_EDGE_BP)
        var t = (autoT + m.top * 100).coerceIn(0, PictureInsetsBp.MAX_EDGE_BP)
        var r = (autoR + m.right * 100).coerceIn(0, PictureInsetsBp.MAX_EDGE_BP)
        var b = (autoB + m.bottom * 100).coerceIn(0, PictureInsetsBp.MAX_EDGE_BP)
        if (l + r > PictureInsetsBp.MAX_AXIS_BP) {
            val sum = l + r
            l = (l * PictureInsetsBp.MAX_AXIS_BP) / sum
            r = PictureInsetsBp.MAX_AXIS_BP - l
        }
        if (t + b > PictureInsetsBp.MAX_AXIS_BP) {
            val sum = t + b
            t = (t * PictureInsetsBp.MAX_AXIS_BP) / sum
            b = PictureInsetsBp.MAX_AXIS_BP - t
        }
        return PictureInsetsBp(l, t, r, b)
    }
}
