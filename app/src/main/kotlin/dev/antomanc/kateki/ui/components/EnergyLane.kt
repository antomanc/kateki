package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import java.time.LocalDate

private val LaneHeight = 56.dp
private val LanePad = 6.dp
private val TargetStroke = 1.5.dp
private val MinTick = 2.dp
private val MinBar = 1.5.dp
private val MaxBar = 4.dp
private const val BAR_SHARE = 0.5f
private const val RANGE_PAD_SHARE = 0.1

/** The daily kcal target from [from] until the next step. */
@Immutable
data class KcalTargetStep(
    val from: LocalDate,
    val kcal: Int,
)

/** A complete logged day's intake. */
@Immutable
data class DayIntake(
    val date: LocalDate,
    val kcal: Int,
)

/** What [EnergyLane] draws over the [range] it shares with [WeightCanvas]. */
@Immutable
data class EnergyLaneData(
    val range: ChartDateRange,
    val targets: ImmutableList<KcalTargetStep>,
    val intakes: ImmutableList<DayIntake>,
)

/**
 * A 56 dp lane under [WeightCanvas] on the same days: the daily kcal target as a step line, each
 * complete day's intake as an ink tick from the target to what was eaten, and the shared picked
 * day as a hairline. The right column names the target on the picked day, or the latest one.
 */
@Composable
fun EnergyLane(
    data: EnergyLaneData,
    selectedDate: LocalDate?,
    onSelectDate: (LocalDate) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val measurer = rememberTextMeasurer()
    val labels = remember(measurer, colors, type) { LabelCache(measurer, type.rulerLabel.copy(color = colors.inkSecondary)) }
    val steps = remember(data.targets) { data.targets.sortedBy { it.from } }
    val scrub = rememberDateScrub(data.range, selectedDate, onSelectDate)

    Canvas(
        modifier
            .fillMaxWidth()
            .height(LaneHeight)
            .semantics { contentDescription = description }
            .then(scrub),
    ) {
        val x = DateX(data.range, size.width, this)
        val plot = Rect(x.left, LanePad.toPx(), x.right, size.height - LanePad.toPx())
        val values = steps.map { it.kcal } + data.intakes.map { it.kcal }
        if (values.isEmpty()) return@Canvas
        val pad = ((values.max() - values.min()) * RANGE_PAD_SHARE).coerceAtLeast(1.0)
        val low = values.min() - pad
        val high = values.max() + pad
        val y = { kcal: Int -> plot.bottom - ((kcal - low) / (high - low)).toFloat() * plot.height }
        val targetOn = { date: LocalDate -> steps.lastOrNull { !it.from.isAfter(date) }?.kcal }

        drawLine(colors.hairline, Offset(plot.left, plot.bottom), Offset(plot.right, plot.bottom), strokeWidth = 1.dp.toPx())
        clipRect(plot.left, 0f, plot.right, size.height) {
            val path = Path()
            steps.forEachIndexed { i, step ->
                val from = x.of(step.from).coerceAtLeast(plot.left)
                val to = steps.getOrNull(i + 1)?.let { x.of(it.from) } ?: plot.right
                if (i == 0) path.moveTo(from, y(step.kcal)) else path.lineTo(from, y(step.kcal))
                path.lineTo(to, y(step.kcal))
            }
            drawPath(path, colors.inkSecondary, style = Stroke(TargetStroke.toPx()))
            val bar = (x.day * BAR_SHARE).coerceIn(MinBar.toPx(), MaxBar.toPx())
            val minTick = MinTick.toPx()
            data.intakes.forEach { intake ->
                val ix = x.of(intake.date)
                val target = targetOn(intake.date)
                val eaten = y(intake.kcal)
                val from = target?.let(y) ?: eaten
                val top = minOf(from, eaten).coerceAtMost((from + eaten) / 2f - minTick / 2f)
                val bottom = maxOf(from, eaten).coerceAtLeast((from + eaten) / 2f + minTick / 2f)
                drawLine(colors.ink, Offset(ix, top), Offset(ix, bottom), strokeWidth = bar, cap = StrokeCap.Butt)
            }
        }
        val shownDate = selectedDate ?: data.range.end
        targetOn(shownDate)?.let { kcal ->
            val layout = labels.measure(formats.integer(kcal))
            val ty = (y(kcal) - layout.size.height / 2f).coerceIn(0f, size.height - layout.size.height)
            drawText(layout, topLeft = Offset(plot.right + 6.dp.toPx(), ty))
        }
        selectedDate?.let { date ->
            val sx = x.of(date)
            if (sx in plot.left..plot.right) {
                drawLine(colors.rule, Offset(sx, 0f), Offset(sx, size.height), strokeWidth = 1.dp.toPx())
            }
        }
    }
}
