package dev.antomanc.kateki.ui.components

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView

/**
 * The app's three haptics, as standard view haptic constants. Each manufacturer maps these to
 * effects tuned for its own actuator (Samsung to its SemHaptic set, Pixel to tuned primitives),
 * which raw composition primitives are not: on a Galaxy Z Fold they play as faint 35 ms blips.
 * The user's touch-feedback setting and intensity apply as for any system haptic.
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

private class ViewInkHaptics(
    private val view: View,
) : InkHaptics {
    override fun press() {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private var lastTick = Long.MIN_VALUE / 2

    /**
     * KEYBOARD_TAP rather than the tick family: Samsung maps every tick constant (CLOCK_TICK,
     * SEGMENT_*_TICK, TEXT_HANDLE_MOVE) to one faint effect. Ticks are spaced so a fast drag
     * doesn't cancel each one after a few ms, which is what makes them imperceptible.
     */
    override fun tick() {
        val now = SystemClock.uptimeMillis()
        if (now - lastTick < MIN_TICK_INTERVAL_MS) return
        lastTick = now
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    override fun confirm() {
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }
}

private const val MIN_TICK_INTERVAL_MS = 60L

val LocalInkHaptics = staticCompositionLocalOf { InkHaptics.None }

@Composable
fun rememberInkHaptics(): InkHaptics {
    val view = LocalView.current
    return remember(view) { ViewInkHaptics(view) }
}
