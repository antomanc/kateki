package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

/** Ink draw: curves trace in over 900 ms on the ink ease (DESIGN.md, Motion Signature). */
internal const val INK_DRAW_MILLIS = 900

/** The projection cone and similar washes: `fill` at 40 %. */
internal const val CONE_ALPHA = 0.4f

/** A dash this short with a round cap draws a dot. */
private const val DOT_DASH_PX = 0.1f

private val HatchSpacing = 4.dp
private val HatchStroke = 1.dp

/**
 * The ink-draw progress, 0 to 1, run once when the chart first appears; already 1 under
 * [LocalReducedMotion]. Charts reveal their data layers left to right up to this fraction, which
 * reads as a path trim on curves that advance in time.
 */
@Composable
internal fun rememberInkDraw(): State<Float> {
    val reduced = LocalReducedMotion.current
    val progress = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(progress) {
        if (progress.value < 1f) progress.animateTo(1f, tween(INK_DRAW_MILLIS, easing = Motion.InkEase))
    }
    return progress.asState()
}

/** Draws only the part of [block] left of [fraction] of the area between [left] and [right]. */
internal inline fun DrawScope.revealed(
    fraction: Float,
    left: Float,
    right: Float,
    block: DrawScope.() -> Unit,
) {
    if (fraction >= 1f) {
        block()
    } else {
        clipRect(right = left + (right - left) * fraction, block = block)
    }
}

/** Diagonal hatching inside [rect]: diet breaks and under-BMR weeks. */
internal fun DrawScope.drawHatch(
    rect: Rect,
    color: Color,
) {
    if (rect.width <= 0f || rect.height <= 0f) return
    val spacing = HatchSpacing.toPx()
    val stroke = HatchStroke.toPx()
    clipRect(rect.left, rect.top, rect.right, rect.bottom) {
        var x = rect.left - rect.height
        while (x < rect.right) {
            drawLine(color, Offset(x, rect.bottom), Offset(x + rect.height, rect.top), strokeWidth = stroke)
            x += spacing
        }
    }
}

/** A dashed hairline effect: target and BMR reference lines. */
internal fun DrawScope.dashes(): PathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))

/** Round dots along a line: projections. Pair with [StrokeCap.Round]. */
internal fun DrawScope.dots(): PathEffect = PathEffect.dashPathEffect(floatArrayOf(DOT_DASH_PX, 4.dp.toPx()))

/** Measures chart labels once per text and style. */
internal class LabelCache(
    private val measurer: TextMeasurer,
    private val style: TextStyle,
) {
    private val cache = HashMap<String, TextLayoutResult>()

    fun measure(text: String): TextLayoutResult = cache.getOrPut(text) { measurer.measure(text, style) }
}
