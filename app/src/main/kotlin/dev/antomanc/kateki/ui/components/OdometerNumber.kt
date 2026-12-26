package dev.antomanc.kateki.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlin.math.roundToInt

/**
 * A number whose digits roll vertically to their new value on a critically damped spring.
 * Uses the locale's grouping ("1.352" / "1,352") and tabular figures, so columns never jitter.
 */
@Composable
fun OdometerNumber(
    value: Int,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val text = rememberFormats().integer(value)
    // AnimatedContent stops reporting its child's baseline after a transition, so a sibling aligned
    // with alignByBaseline() would jump. Publish the baseline of the digits ourselves.
    val measurer = rememberTextMeasurer()
    val baseline = remember(style, measurer) { measurer.measure("0", style).firstBaseline.roundToInt() }
    val reduced = LocalReducedMotion.current
    Row(
        horizontalArrangement = Arrangement.Absolute.Left,
        modifier =
            modifier
                .then(if (reduced) Modifier else Modifier.animateContentSize(Motion.settle()))
                .clearAndSetSemantics { contentDescription = text }
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height, mapOf(FirstBaseline to baseline, LastBaseline to baseline)) {
                        placeable.place(0, 0)
                    }
                },
    ) {
        text.forEachIndexed { index, char ->
            // Key by position from the right, so units stay units when the number grows.
            key(text.length - index) {
                if (char.isDigit() && !LocalReducedMotion.current) {
                    Digit(char, style, color)
                } else {
                    Text(char.toString(), style = style, color = color)
                }
            }
        }
    }
}

@Composable
private fun Digit(
    char: Char,
    style: TextStyle,
    color: Color,
) {
    AnimatedContent(
        targetState = char,
        transitionSpec = {
            val up = targetState > initialState
            val enter = slideInVertically(Motion.settle<IntOffset>()) { if (up) it else -it } + fadeIn(Motion.settle())
            val exit = slideOutVertically(Motion.settle<IntOffset>()) { if (up) -it else it } + fadeOut(Motion.settle())
            (enter togetherWith exit).using(SizeTransform(clip = true))
        },
        label = "digit",
    ) { digit ->
        Text(digit.toString(), style = style, color = color)
    }
}
