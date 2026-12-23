package com.droiddeck.launcher.session

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureMarginsTest {
    @Test fun parseHandlesValidWhitespaceClampingAndInvalidStrings() {
        assertEquals(PictureMargins.ZERO, PictureMargins.parse(null))
        assertEquals(PictureMargins.ZERO, PictureMargins.parse(""))
        assertEquals(PictureMargins.ZERO, PictureMargins.parse("1,2,3"))
        assertEquals(PictureMargins.ZERO, PictureMargins.parse("1,2,3,4,5"))
        assertEquals(PictureMargins.ZERO, PictureMargins.parse("1,bad,3,4"))
        assertEquals(PictureMargins.ZERO, PictureMargins.parse("1.5,2,3,4"))
        assertEquals(PictureMargins(2, 4, 6, 8), PictureMargins.parse("2,4,6,8"))
        assertEquals(PictureMargins(2, 4, 6, 8), PictureMargins.parse(" 2 , 4 , 6 , 8 "))
        assertEquals(PictureMargins(0, 25, 10, 25), PictureMargins.parse("-5,30,10,25"))
    }

    @Test fun helpersComputeSymmetryAveragesClampingAndEncoding() {
        assertTrue(PictureMargins.ZERO.isZero)
        assertTrue(PictureMargins.ZERO.isSymmetric)
        assertEquals("0,0,0,0", PictureMargins.ZERO.encode())

        val asymmetric = PictureMargins(1, 2, 2, 5)
        assertFalse(asymmetric.isZero)
        assertFalse(asymmetric.isSymmetric)
        assertEquals(2, asymmetric.horizontal)
        assertEquals(4, asymmetric.vertical)

        val symmetric = PictureMargins(3, 6, 3, 6)
        assertTrue(symmetric.isSymmetric)
        assertEquals(3, symmetric.horizontal)
        assertEquals(6, symmetric.vertical)

        assertEquals(PictureMargins(0, 25, 10, 25), PictureMargins(-4, 40, 10, 25).clamped())
        assertEquals("0,25,10,25", PictureMargins(-4, 40, 10, 25).encode())
        assertEquals(PictureMargins(25, 2, 25, 5), asymmetric.withHorizontal(30))
        assertEquals(PictureMargins(0, 2, 0, 5), asymmetric.withHorizontal(-1))
        assertEquals(PictureMargins(1, 7, 2, 7), asymmetric.withVertical(7))
        assertEquals(PictureMargins(1, 0, 2, 0), asymmetric.withVertical(-3))
    }

    @Test fun cornerInsetMatchesCircularSagittaCeiling() {
        assertEquals(0, PictureMarginsMath.cornerInsetPx(-10))
        assertEquals(0, PictureMarginsMath.cornerInsetPx(0))
        assertEquals(1, PictureMarginsMath.cornerInsetPx(1))
        assertEquals(30, PictureMarginsMath.cornerInsetPx(100))
    }

    @Test fun computeAutoInsetsTakesMaxPerEdgeAndSubtractsRootPadding() {
        val insets = PictureMarginsMath.computeAutoInsetsPx(
            cutoutLeft = 50,
            cutoutTop = 10,
            cutoutRight = 20,
            cutoutBottom = 5,
            topLeftRadius = 100,
            topRightRadius = 200,
            bottomLeftRadius = 0,
            bottomRightRadius = 100,
            rootPadLeft = 10,
            rootPadTop = 20,
            rootPadRight = 100,
            rootPadBottom = 0,
        )
        // cornerInsetPx(100) = 30, cornerInsetPx(200) = 59
        assertArrayEquals(intArrayOf(40, 39, 0, 30), insets)

        val clampedNegatives = PictureMarginsMath.computeAutoInsetsPx(
            cutoutLeft = -5,
            cutoutTop = -5,
            cutoutRight = -5,
            cutoutBottom = -5,
            topLeftRadius = -10,
            topRightRadius = -10,
            bottomLeftRadius = -10,
            bottomRightRadius = -10,
            rootPadLeft = -20,
            rootPadTop = -20,
            rootPadRight = -20,
            rootPadBottom = -20,
        )
        assertArrayEquals(intArrayOf(0, 0, 0, 0), clampedNegatives)
        assertArrayEquals(intArrayOf(0, 0, 0, 0), PictureMarginsMath.extractAutoInsetsPx(null, 5, 5, 5, 5))
    }

    @Test fun resolveBasisPointsCombinesAutoAndManualAndCapsEdgesAndAxes() {
        assertEquals(
            PictureInsetsBp(500, 1000, 200, 400),
            PictureMarginsMath.resolveBasisPoints(
                autoAvoid = false,
                autoPx = intArrayOf(100, 100, 100, 100),
                manual = PictureMargins(5, 10, 2, 4),
                viewWidth = 1000,
                viewHeight = 500,
            ),
        )
        assertEquals(
            PictureInsetsBp(1000, 2000, 500, 1000),
            PictureMarginsMath.resolveBasisPoints(
                autoAvoid = true,
                autoPx = intArrayOf(100, 100, 50, 50),
                manual = PictureMargins.ZERO,
                viewWidth = 1000,
                viewHeight = 500,
            ),
        )
        assertEquals(
            PictureInsetsBp(1500, 2500, 1000, 1500),
            PictureMarginsMath.resolveBasisPoints(
                autoAvoid = true,
                autoPx = intArrayOf(100, 100, 50, 50),
                manual = PictureMargins(5, 5, 5, 5),
                viewWidth = 1000,
                viewHeight = 500,
            ),
        )
        assertEquals(
            PictureInsetsBp(200, 300, 400, 500),
            PictureMarginsMath.resolveBasisPoints(
                autoAvoid = true,
                autoPx = intArrayOf(100, 100, 100, 100),
                manual = PictureMargins(2, 3, 4, 5),
                viewWidth = 0,
                viewHeight = 500,
            ),
        )
        assertEquals(
            PictureInsetsBp(200, 300, 400, 500),
            PictureMarginsMath.resolveBasisPoints(
                autoAvoid = true,
                autoPx = intArrayOf(10, 10),
                manual = PictureMargins(2, 3, 4, 5),
                viewWidth = 1000,
                viewHeight = 500,
            ),
        )

        val capped = PictureMarginsMath.resolveBasisPoints(
            autoAvoid = true,
            autoPx = intArrayOf(300, 500, 300, 500),
            manual = PictureMargins(25, 25, 25, 25),
            viewWidth = 1000,
            viewHeight = 1000,
        )
        // Each edge clamps at 4000, then each axis scales down proportionally to 7000.
        assertEquals(3500, capped.left)
        assertEquals(3500, capped.right)
        assertEquals(3500, capped.top)
        assertEquals(3500, capped.bottom)
        assertEquals(PictureInsetsBp.MAX_AXIS_BP, capped.left + capped.right)
        assertEquals(PictureInsetsBp.MAX_AXIS_BP, capped.top + capped.bottom)

        val proportional = PictureMarginsMath.resolveBasisPoints(
            autoAvoid = true,
            autoPx = intArrayOf(400, 0, 200, 0),
            manual = PictureMargins(0, 0, 20, 0),
            viewWidth = 1000,
            viewHeight = 1000,
        )
        // left=4000, right=4000 -> 3500/3500; test asymmetric axis sum with auto+manual
        assertEquals(PictureInsetsBp.MAX_AXIS_BP, proportional.left + proportional.right)

        val asymmetric = PictureMarginsMath.resolveBasisPoints(
            autoAvoid = true,
            autoPx = intArrayOf(400, 0, 150, 0),
            manual = PictureMargins(0, 0, 20, 0),
            viewWidth = 1000,
            viewHeight = 1000,
        )
        // left=4000, right=3500, sum=7500 -> left=(4000*7000)/7500=3733, right=3267
        assertEquals(3733, asymmetric.left)
        assertEquals(3267, asymmetric.right)
        assertEquals(PictureInsetsBp.MAX_AXIS_BP, asymmetric.left + asymmetric.right)
    }
}
