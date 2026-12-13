package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.ImmutableList

@Immutable
data class BarSegment(
    val mealId: Long,
    val fraction: Float,
)

private val BarHeight = 3.5.dp
private val Gap = 3.dp
private val MinSegment = 2.dp
private const val DIMMED = 0.3f

private class InkShare(val id: Long, val fraction: State<Float>, val emphasis: State<Float>)

/**
 * Share a single coordinate system between the finger and the ink. Gaps come out of the
 * filled area. Over budget, scale all shares together instead of clipping the last sitting.
 * Read the animated fractions in draw/input, never recompose a row for each frame.
 */
private inline fun Density.measureShares(
    shares: List<InkShare>,
    width: Float,
    visit: (InkShare, Float, Float) -> Unit,
) {
    val total = shares.fold(0f) { sum, share -> sum + share.fraction.value }
    if (total <= 0f || width <= 0f) return
    val filled = width * total.coerceAtMost(1f)
    val gap = minOf(Gap.toPx(), filled / (2 * shares.size))
    val room = filled - gap * (shares.size - 1)
    val minimum = minOf(MinSegment.toPx(), room / shares.size)
    val free = (room - minimum * shares.size).coerceAtLeast(0f)
    var x = 0f
    for (share in shares) {
        val size = minimum + free * (share.fraction.value / total)
        visit(share, x, size)
        x += size + gap
    }
}

@Composable
private fun rememberShares(
    segments: ImmutableList<BarSegment>,
    selected: Long?,
): List<InkShare> {
    val reduced = LocalReducedMotion.current
    val initial = remember { segments.mapTo(mutableSetOf()) { it.mealId } }
    return segments.map { segment ->
        key(segment.mealId) {
            val value = segment.fraction.coerceAtLeast(0f)
            val fraction = remember { Animatable(if (segment.mealId in initial || reduced) value else 0f) }
            LaunchedEffect(value, reduced) {
                if (reduced) fraction.snapTo(value) else fraction.animateTo(value, Motion.ease(420))
            }
            val emphasis =
                animateFloatAsState(
                    when (selected) {
                        null -> 0f
                        segment.mealId -> 1f
                        else -> -1f
                    },
                    if (reduced) snap() else Motion.ease(220),
                    label = "meal selection",
                )
            InkShare(segment.mealId, fraction.asState(), emphasis)
        }
    }
}

@Composable
fun InkProgressBar(
    segments: ImmutableList<BarSegment>,
    selectedMealId: Long?,
    description: String,
    onSegmentClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val direction = LocalLayoutDirection.current
    val shares by rememberUpdatedState(rememberShares(segments, selectedMealId))
    val currentClick by rememberUpdatedState(onSegmentClick)
    Box(
        modifier
            .fillMaxWidth()
            .height(16.dp)
            .semantics { contentDescription = description }
            .pointerInput(direction) {
                detectTapGestures { tap ->
                    val width = size.width.toFloat()
                    val at = if (direction == LayoutDirection.Rtl) width - tap.x else tap.x
                    measureShares(shares, width) { share, start, span ->
                        if (at in start..(start + span)) {
                            currentClick(share.id)
                            return@detectTapGestures
                        }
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
                    val radius = CornerRadius(1.dp.toPx())
                    measureShares(shares, size.width) { share, start, span ->
                        val emphasis = share.emphasis.value
                        val color =
                            if (emphasis > 0f) {
                                lerp(colors.ink, colors.accent, emphasis)
                            } else {
                                colors.ink.copy(alpha = 1f + (1f - DIMMED) * emphasis)
                            }
                        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - start - span else start
                        drawRoundRect(color, Offset(x, 0f), Size(span, size.height), radius)
                    }
                },
        )
    }
}
