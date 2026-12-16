package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.ShimmerBlock
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion

private fun Modifier.busy(label: String) =
    semantics {
        liveRegion = LiveRegionMode.Polite
        contentDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    }

@Composable
internal fun PendingMacros(modifier: Modifier = Modifier, label: String = stringResource(R.string.meal_estimating)) {
    ShimmerBlock(modifier.busy(label).fillMaxWidth(0.55f).height(9.dp))
}

/** A single sweep across the ingredient, amount and energy columns. Only drawing reads the frame clock. */
@Composable
internal fun EstimateSkeleton(label: String, modifier: Modifier = Modifier) {
    val colors = KatekiTheme.colors
    val reduced = LocalReducedMotion.current
    val phase by if (reduced) {
        rememberUpdatedState(-1f)
    } else {
        rememberInfiniteTransition(label = "ingredients").animateFloat(
            initialValue = -0.5f,
            targetValue = 1.5f,
            animationSpec = infiniteRepeatable(tween(1450, easing = LinearEasing)),
            label = "ingredient sweep",
        )
    }
    Canvas(modifier.fillMaxWidth().height(180.dp).busy(label)) {
        val x = size.width * phase
        val brush = Brush.horizontalGradient(listOf(colors.rule, colors.track, colors.rule), x - size.width * 0.35f, x + size.width * 0.35f)

        fun bar(left: Float, y: Float, width: Float, height: Float) {
            drawRoundRect(
                brush,
                Offset(size.width * left, size.height * y),
                Size(size.width * width, size.height * height),
                CornerRadius(4.dp.toPx()),
            )
        }
        listOf(0.46f, 0.33f, 0.52f).forEachIndexed { index, length ->
            val y = index / 3f
            bar(0f, y + 0.08f, length, 0.075f)
            bar(0f, y + 0.20f, length * 0.65f, 0.045f)
            bar(0.66f, y + 0.13f, 0.13f, 0.065f)
            bar(0.89f, y + 0.13f, 0.11f, 0.065f)
        }
    }
}
