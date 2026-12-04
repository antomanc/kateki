package dev.antomanc.kateki.ui.components

import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/**
 * The app's three haptics. Devices with composition primitives (most recent flagships) get crisp
 * TICK/CLICK primitives; the rest fall back to the matching view haptic constants. Both paths are
 * touch-usage vibrations, so the user's touch-feedback setting and intensity still apply.
 */
@Stable
interface InkHaptics {
    /** A tap landed on something pressable. */
    fun press()

    /** A ruler crossed a 10 g step. */
    fun tick()

    /** A gesture crossed its commit threshold (swipe to remove). */
    fun confirm()

    companion object {
        val None: InkHaptics =
            object : InkHaptics {
                override fun press() = Unit

                override fun tick() = Unit

                override fun confirm() = Unit
            }
    }
}

private class AndroidInkHaptics(
    private val vibrator: Vibrator?,
    private val view: View,
) : InkHaptics {
    private val usePrimitives =
        vibrator != null &&
            vibrator.hasVibrator() &&
            vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK, VibrationEffect.Composition.PRIMITIVE_CLICK)

    override fun press() = play(VibrationEffect.Composition.PRIMITIVE_CLICK, PRESS_SCALE, HapticFeedbackConstants.KEYBOARD_TAP)

    override fun tick() = play(VibrationEffect.Composition.PRIMITIVE_TICK, TICK_SCALE, HapticFeedbackConstants.CLOCK_TICK)

    override fun confirm() = play(VibrationEffect.Composition.PRIMITIVE_CLICK, CONFIRM_SCALE, HapticFeedbackConstants.CONFIRM)

    private fun play(
        primitive: Int,
        scale: Float,
        fallback: Int,
    ) {
        if (usePrimitives && vibrator != null) {
            vibrator.vibrate(VibrationEffect.startComposition().addPrimitive(primitive, scale).compose(), TouchUsage)
        } else {
            view.performHapticFeedback(fallback)
        }
    }

    private companion object {
        const val PRESS_SCALE = 0.5f
        const val TICK_SCALE = 1f
        const val CONFIRM_SCALE = 1f
        val TouchUsage: VibrationAttributes = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
    }
}

val LocalInkHaptics = staticCompositionLocalOf { InkHaptics.None }

@Composable
fun rememberInkHaptics(): InkHaptics {
    val context = LocalContext.current
    val view = LocalView.current
    return remember(context, view) {
        AndroidInkHaptics(context.getSystemService(VibratorManager::class.java)?.defaultVibrator, view)
    }
}
