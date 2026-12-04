package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.ImmutableList

/** One meal's share of the daily target, as a fraction of the bar. */
@Immutable
data class BarSegment(
    val mealId: Long,
    val fraction: Float,
)

private val BarHeight = 3.5.dp
private val Gap = 3.dp
private val MinSegment = 2.dp
private const val DIMMED = 0.3f

/**
 * The day's ink bar: one segment per meal, 3 dp gaps, over a visible track. When a meal is
 * selected its segment takes the accent and the others step back.
 */
@Composable
fun InkProgressBar(
    segments: ImmutableList<BarSegment>,
    selectedMealId: Long?,
    description: String,
    onSegmentClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val fractions =
        segments.map { segment ->
            key(segment.mealId) { animateFloatAsState(segment.fraction, Motion.settle(), label = "segment").value }
        }
    val highlight by animateFloatAsState(if (selectedMealId != null) 1f else 0f, Motion.settle(), label = "highlight")
    val currentSegments by rememberUpdatedState(segments)
    val currentClick by rememberUpdatedState(onSegmentClick)
    Box(
        modifier
            .fillMaxWidth()
            .height(16.dp)
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    var x = 0f
                    currentSegments.forEachIndexed { i, segment ->
                        val width = (fractions.getOrElse(i) { segment.fraction } * size.width).coerceAtLeast(MinSegment.toPx())
                        if (tap.x in x..(x + width + Gap.toPx())) {
                            currentClick(segment.mealId)
                            return@detectTapGestures
                        }
                        x += width + Gap.toPx()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(BarHeight)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.track)
                .drawBehind {
                    var x = 0f
                    val radius = CornerRadius(1.dp.toPx())
                    segments.forEachIndexed { i, segment ->
                        val width = (fractions[i] * size.width).coerceAtLeast(MinSegment.toPx())
                        if (x >= size.width) return@drawBehind
                        val selected = segment.mealId == selectedMealId
                        val color: Color =
                            if (selected) {
                                colors.accent
                            } else {
                                colors.ink.copy(alpha = 1f - (1f - DIMMED) * highlight)
                            }
                        drawRoundRect(color, Offset(x, 0f), Size(width.coerceAtMost(size.width - x), size.height), radius)
                        x += width + Gap.toPx()
                    }
                },
        )
    }
}
