package dev.antomanc.kateki.ui.components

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

    override fun tick() {
        view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK)
    }

    override fun confirm() {
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }
}

val LocalInkHaptics = staticCompositionLocalOf { InkHaptics.None }

@Composable
fun rememberInkHaptics(): InkHaptics {
    val view = LocalView.current
    return remember(view) { ViewInkHaptics(view) }
}
