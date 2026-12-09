package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiColors
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableSet

private val StripHeight = 10.dp
private val SegmentHeight = 5.dp
private val CurrentHeight = 9.dp
private val SegmentGap = 2.dp
private val GhostWidth = 18.dp
private const val GHOST_ALPHA = 0.3f

/**
 * A phase's weeks as a strip of ticks, in the grammar of [InkProgressBar]: done weeks in ink, the
 * current one taller, weeks ahead on the track, diet-break weeks hatched. [currentWeek] is
 * 0-based; [dietBreakWeeks] holds 0-based week indices. With [nextPhaseLabel] a hairline and a
 * faint ghost tick name what follows ("Mant.").
 */
@Composable
fun PhaseTimeline(
    totalWeeks: Int,
    currentWeek: Int,
    dietBreakWeeks: ImmutableSet<Int>,
    description: String,
    modifier: Modifier = Modifier,
    nextPhaseLabel: String? = null,
) {
    val colors = KatekiTheme.colors
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.weight(1f).height(StripHeight)) {
            drawWeeks(totalWeeks.coerceAtLeast(1), currentWeek, dietBreakWeeks, colors)
        }
        if (nextPhaseLabel != null) {
            Canvas(Modifier.padding(start = 6.dp).width(GhostWidth + 7.dp).height(StripHeight)) {
                drawLine(colors.rule, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = 1.dp.toPx())
                val segment = SegmentHeight.toPx()
                drawRoundRect(
                    colors.ink.copy(alpha = GHOST_ALPHA),
                    Offset(7.dp.toPx(), (size.height - segment) / 2f),
                    Size(GhostWidth.toPx(), segment),
                    CornerRadius(2.dp.toPx()),
                )
            }
            Text(
                nextPhaseLabel,
                style = KatekiTheme.type.label,
                color = colors.inkSecondary,
                maxLines = 1,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

private fun DrawScope.drawWeeks(
    weeks: Int,
    currentWeek: Int,
    breaks: Set<Int>,
    colors: KatekiColors,
) {
    val gap = SegmentGap.toPx()
    val width = ((size.width - gap * (weeks - 1)) / weeks).coerceAtLeast(1f)
    val radius = CornerRadius(2.dp.toPx())
    for (week in 0 until weeks) {
        val x = week * (width + gap)
        val current = week == currentWeek
        val height = (if (current) CurrentHeight else SegmentHeight).toPx()
        val top = (size.height - height) / 2f
        when {
            week in breaks && !current -> {
                drawRoundRect(colors.track, Offset(x, top), Size(width, height), radius)
                drawHatch(Rect(Offset(x, top), Size(width, height)), if (week < currentWeek) colors.inkSecondary else colors.rule)
            }

            week <= currentWeek -> {
                drawRoundRect(colors.ink, Offset(x, top), Size(width, height), radius)
            }

            else -> {
                drawRoundRect(colors.track, Offset(x, top), Size(width, height), radius)
            }
        }
    }
}
