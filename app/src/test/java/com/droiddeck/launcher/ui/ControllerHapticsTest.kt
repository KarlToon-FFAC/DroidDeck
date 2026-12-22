package com.droiddeck.launcher.ui

import android.content.Context
import com.droiddeck.launcher.input.ControllerPrefs
import com.droiddeck.launcher.input.OnScreenControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class ControllerHapticsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test fun zeroAndNegativeStrengthDisablesKeyTick() {
        for (strength in listOf(0, -1, -50)) {
            val params = ControllerHaptics.resolveKeyTickParams(strength)
            assertFalse("strength=$strength", params.enabled)
            assertEquals(0f, params.primitiveScale, 0f)
            assertEquals(0, params.amplitude)
            assertEquals(0L, params.durationMs)
        }
    }

    @Test fun midStrengthProducesCrispKeyTickParams() {
        val params = ControllerHaptics.resolveKeyTickParams(50)
        assertTrue(params.enabled)
        assertEquals(0.5f, params.primitiveScale, 0.0001f)
        assertTrue(params.amplitude in 125..130)
        assertTrue(params.durationMs in 8L..18L)
    }

    @Test fun fullStrengthReachesMaximumScaleAndAmplitude() {
        val params = ControllerHaptics.resolveKeyTickParams(100)
        assertTrue(params.enabled)
        assertEquals(1f, params.primitiveScale, 0.0001f)
        assertEquals(255, params.amplitude)
        assertTrue(params.durationMs in 8L..18L)
    }

    @Test fun lowStrengthMaintainsMinimumPrimitiveScaleAndAmplitude() {
        val params = ControllerHaptics.resolveKeyTickParams(5)
        assertTrue(params.enabled)
        assertEquals(0.05f, params.primitiveScale, 0.0001f)
        assertTrue(params.amplitude >= 1)
    }

    @Test fun strongTickScalesHigherAndCapsAtMaximum() {
        val normal = ControllerHaptics.resolveKeyTickParams(60, strong = false)
        val strong = ControllerHaptics.resolveKeyTickParams(60, strong = true)
        assertTrue(strong.enabled)
        assertTrue(strong.primitiveScale > normal.primitiveScale)
        assertTrue(strong.amplitude > normal.amplitude)
        assertTrue(strong.durationMs > normal.durationMs)
        assertTrue(strong.primitiveScale <= 1f)
        assertTrue(strong.amplitude <= 255)

        val capped = ControllerHaptics.resolveKeyTickParams(90, strong = true)
        assertEquals(1f, capped.primitiveScale, 0.0001f)
        assertEquals(255, capped.amplitude)
    }

    @Test fun onScreenHapticsPreferenceDefaultsPersistsAndClamps() {
        assertEquals(ControllerPrefs.DEFAULT_ON_SCREEN_HAPTICS, ControllerPrefs.onScreenHaptics(context))
        assertEquals(50, ControllerPrefs.read(context).onScreenHaptics)

        ControllerPrefs.setOnScreenHaptics(context, 0)
        assertEquals(0, ControllerPrefs.onScreenHaptics(context))
        assertEquals(0, ControllerPrefs.read(context).onScreenHaptics)

        ControllerPrefs.setOnScreenHaptics(context, 75)
        assertEquals(75, ControllerPrefs.onScreenHaptics(context))
        assertEquals(75, ControllerPrefs.read(context).onScreenHaptics)

        ControllerPrefs.setOnScreenHaptics(context, -25)
        assertEquals(0, ControllerPrefs.onScreenHaptics(context))
        assertEquals(0, ControllerPrefs.read(context).onScreenHaptics)

        ControllerPrefs.setOnScreenHaptics(context, 150)
        assertEquals(100, ControllerPrefs.onScreenHaptics(context))
        assertEquals(100, ControllerPrefs.read(context).onScreenHaptics)
    }

    @Test fun onScreenControlsSyncsAndClampsHapticStrength() {
        assertEquals(0, InputSurfaceView(context, haptics = false).hapticStrength)
        assertEquals(ControllerPrefs.DEFAULT_ON_SCREEN_HAPTICS, InputSurfaceView(context, haptics = true).hapticStrength)

        ControllerPrefs.setOnScreenHaptics(context, 75)
        val controls = OnScreenControls(context, null)
        assertEquals(75, controls.inputSurface.hapticStrength)

        controls.updateHaptics(0)
        assertEquals(0, controls.inputSurface.hapticStrength)

        controls.updateHaptics(150)
        assertEquals(100, controls.inputSurface.hapticStrength)

        controls.updateHaptics(-10)
        assertEquals(0, controls.inputSurface.hapticStrength)
    }
}
