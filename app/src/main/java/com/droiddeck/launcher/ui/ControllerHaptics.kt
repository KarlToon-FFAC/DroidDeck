package com.droiddeck.launcher.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.InputDevice
import android.view.KeyEvent
import kotlin.math.roundToInt

object ControllerHaptics {
    private const val PREVIEW_THROTTLE_MS = 60L

    @Volatile private var lastPreviewMs = -PREVIEW_THROTTLE_MS

    data class KeyTickParams(
        val enabled: Boolean,
        val primitiveScale: Float,
        val amplitude: Int,
        val durationMs: Long,
    )

    private val navKeys = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
        KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
    )

    fun onKey(context: Context, event: KeyEvent) {
        if (event.action != KeyEvent.ACTION_DOWN || event.keyCode !in navKeys) return
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_A && event.repeatCount > 0) return
        val fromController = event.isFromSource(InputDevice.SOURCE_GAMEPAD) ||
            event.isFromSource(InputDevice.SOURCE_DPAD) || event.isFromSource(InputDevice.SOURCE_JOYSTICK)
        if (!fromController) return
        tick(context)
    }

    fun tick(context: Context) = vibrate(context, VibrationEffect.EFFECT_TICK, 10)

    fun click(context: Context) = vibrate(context, VibrationEffect.EFFECT_CLICK, 20)

    fun resolveKeyTickParams(strength: Int, strong: Boolean = false): KeyTickParams {
        if (strength <= 0) return KeyTickParams(false, 0f, 0, 0L)
        val clamped = strength.coerceIn(1, 100)
        val effective = if (strong) (clamped * 1.25f).roundToInt().coerceAtMost(100) else clamped
        val primitiveScale = (effective / 100f).coerceIn(0.05f, 1f)
        val amplitude = ((effective / 100f) * 255f).roundToInt().coerceIn(1, 255)
        val durationMs = (if (strong) 12L else 8L) + (effective * 10L / 100L)
        return KeyTickParams(true, primitiveScale, amplitude, durationMs)
    }

    fun keyTick(context: Context, strength: Int, strong: Boolean = false) {
        val params = resolveKeyTickParams(strength, strong)
        if (!params.enabled) return
        val vibrator = vibrator(context) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT < 26) {
                @Suppress("DEPRECATION") vibrator.vibrate(params.durationMs)
                return@runCatching
            }
            val effect = if (Build.VERSION.SDK_INT >= 30 &&
                vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)
            ) {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, params.primitiveScale)
                    .compose()
            } else {
                val amplitude = if (vibrator.hasAmplitudeControl()) params.amplitude else VibrationEffect.DEFAULT_AMPLITUDE
                VibrationEffect.createOneShot(params.durationMs, amplitude)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                val attrs = VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_TOUCH).build()
                vibrator.vibrate(effect, attrs)
            } else {
                vibrator.vibrate(effect)
            }
        }
    }

    fun previewKeyTick(context: Context, strength: Int) {
        if (strength <= 0) return
        val now = SystemClock.uptimeMillis()
        if (now >= lastPreviewMs && now - lastPreviewMs < PREVIEW_THROTTLE_MS) return
        lastPreviewMs = now
        keyTick(context, strength)
    }

    private fun vibrator(context: Context): Vibrator? {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return null
        return vibrator.takeIf { it.hasVibrator() }
    }

    private fun vibrate(context: Context, predefined: Int, fallbackMs: Long) {
        val vibrator = vibrator(context) ?: return
        if (Build.VERSION.SDK_INT >= 29) {
            vibrator.vibrate(VibrationEffect.createPredefined(predefined))
        } else if (Build.VERSION.SDK_INT >= 26) {
            vibrator.vibrate(VibrationEffect.createOneShot(fallbackMs, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION") vibrator.vibrate(fallbackMs)
        }
    }
}
