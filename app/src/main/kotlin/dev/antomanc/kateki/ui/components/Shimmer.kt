package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion

private const val SWEEP_MILLIS = 1400

/** Placeholder for a figure that is still being estimated. Holds still when motion is reduced. */
@Composable
fun ShimmerBlock(modifier: Modifier = Modifier) {
    val colors = KatekiTheme.colors
    val shape = RoundedCornerShape(2.dp)
    if (LocalReducedMotion.current) {
        Box(modifier.clip(shape).background(colors.track))
        return
    }
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(SWEEP_MILLIS, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )
    Box(
        modifier.clip(shape).drawBehind {
            val x = progress * size.width
            drawRect(
                Brush.linearGradient(
                    listOf(colors.track, colors.rule, colors.track),
                    start = Offset(x - size.width, 0f),
                    end = Offset(x, 0f),
                ),
            )
        },
    )
}
