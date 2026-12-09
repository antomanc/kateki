package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme

private val DotSize = 7.dp
private val DotGap = 6.dp
private val RingStroke = 1.dp

/**
 * A diet break's countdown: one 7 dp dot per day, [completedDays] in ink and the rest on the
 * track inside a hairline ring. Long breaks wrap onto a second line.
 */
@Composable
fun DayDots(
    completedDays: Int,
    totalDays: Int,
    description: String,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    FlowRow(
        modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(DotGap),
        verticalArrangement = Arrangement.spacedBy(DotGap),
    ) {
        repeat(totalDays.coerceAtLeast(0)) { day ->
            Canvas(Modifier.size(DotSize)) {
                val radius = size.minDimension / 2f
                if (day < completedDays) {
                    drawCircle(colors.ink, radius)
                } else {
                    val stroke = RingStroke.toPx()
                    drawCircle(colors.track, radius)
                    drawCircle(colors.rule, radius - stroke / 2f, style = Stroke(stroke))
                }
            }
        }
    }
}
