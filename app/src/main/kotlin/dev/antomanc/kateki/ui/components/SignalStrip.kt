package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.core.model.CycleStatus
import dev.antomanc.kateki.core.model.SignalLevel
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList

/** Weeks the strip shows, the latest on the right. */
const val SIGNAL_STRIP_WEEKS = 8

private val GlyphBox = 10.dp
private val LowStroke = 1.6.dp
private val ModerateStroke = 1.2.dp
private val UnknownRadius = 1.5.dp
private val LabelWidth = 84.dp
private const val UNKNOWN_ALPHA = 0.5f

/**
 * One signal across the weeks, oldest first; null where the week was skipped. [description]
 * is what TalkBack reads for the whole row ("Energia: buona 5 settimane, bassa 1").
 */
@Immutable
data class SignalStripRow(
    val label: String,
    val signals: ImmutableList<SignalLevel?>,
    val description: String,
)

/** A cycle answer on the strip's scale: regular is good, irregular moderate, absent the critical one. */
fun CycleStatus.toSignalLevel(): SignalLevel =
    when (this) {
        CycleStatus.REGULAR -> SignalLevel.GOOD
        CycleStatus.IRREGULAR -> SignalLevel.MODERATE
        CycleStatus.ABSENT -> SignalLevel.LOW
    }

/**
 * The biofeedback of the last [weeks] check-ins as a matrix of shapes, one row per signal:
 * `●` good, `◐` moderate, `○` low, `·` skipped. Shape, not colour, carries the level, so it
 * reads in both themes and for colour-blind eyes. Rows with fewer weeks are padded on the left.
 */
@Composable
fun SignalStrip(
    rows: ImmutableList<SignalStripRow>,
    modifier: Modifier = Modifier,
    weeks: Int = SIGNAL_STRIP_WEEKS,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(modifier.fillMaxWidth()) {
        rows.forEach { row ->
            val shown = List((weeks - row.signals.size).coerceAtLeast(0)) { null } + row.signals.takeLast(weeks)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp)
                    .clearAndSetSemantics { contentDescription = row.description },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(row.label, style = type.small, color = colors.inkSecondary, maxLines = 1, modifier = Modifier.width(LabelWidth))
                shown.forEach { level ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { SignalGlyph(level) }
                }
            }
        }
    }
}

@Composable
private fun SignalGlyph(
    level: SignalLevel?,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Canvas(modifier.size(GlyphBox)) {
        val radius = size.minDimension / 2f
        when (level) {
            SignalLevel.GOOD -> {
                drawCircle(colors.ink, radius)
            }

            SignalLevel.MODERATE -> {
                val stroke = ModerateStroke.toPx()
                drawArc(
                    colors.ink,
                    startAngle = 90f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = Offset.Zero,
                    size = Size(size.width, size.height),
                )
                drawCircle(colors.ink, radius - stroke / 2f, style = Stroke(stroke))
            }

            SignalLevel.LOW -> {
                val stroke = LowStroke.toPx()
                drawCircle(colors.ink, radius - stroke / 2f, style = Stroke(stroke))
            }

            null -> {
                drawCircle(colors.inkSecondary.copy(alpha = UNKNOWN_ALPHA), UnknownRadius.toPx())
            }
        }
    }
}
