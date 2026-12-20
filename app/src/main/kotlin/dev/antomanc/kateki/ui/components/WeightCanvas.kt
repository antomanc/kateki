package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.core.model.WeightTrendPoint
import dev.antomanc.kateki.ui.format.axisWeight
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiColors
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.trend.WeightAxis
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import java.time.LocalDate
import java.util.Locale

/** The chart's height on the cover display; the 720 dp pane passes [WeightCanvasExpandedHeight]. */
val WeightCanvasHeight = 200.dp
val WeightCanvasExpandedHeight = 300.dp

private val TopPad = 18.dp
private val BottomPad = 20.dp
private val TrendStroke = 2.dp
private val ProjectionStroke = 2.dp
private val RawRadius = 2.5.dp
private val PickRadius = 4.dp
private const val RAW_DOT_ALPHA = 0.45f

/** One projected day right of today: the expected weight and its cone. */
@Immutable
data class ProjectedWeight(
    val date: LocalDate,
    val weightKg: Double,
    val lowKg: Double,
    val highKg: Double,
)

/** Where a phase begins, marked by a hairline and a mono [tag] ("CUT", "PAUSA", "MANT.", "BULK"). */
@Immutable
data class PhaseBoundary(
    val date: LocalDate,
    val tag: String,
)

/**
 * A run of days drawn hatched: a diet break from [start] up to, not including, [end]. [label]
 * names it quietly at the foot ("assestamento" during the grace window).
 */
@Immutable
data class ChartWindow(
    val start: LocalDate,
    val end: LocalDate,
    val label: String? = null,
)

/** Dynamic maintenance's tolerance band, in kg, from the day the maintenance phase began. */
@Immutable
data class MaintenanceBand(
    val lowKg: Double,
    val highKg: Double,
    val from: LocalDate,
)

/** Everything [WeightCanvas] draws; [range] is the window it shows, shared with [EnergyLane]. */
@Immutable
data class WeightCanvasData(
    val range: ChartDateRange,
    val points: ImmutableList<WeightTrendPoint>,
    val projection: ImmutableList<ProjectedWeight> = persistentListOf(),
    val targetWeightKg: Double? = null,
    val maintenanceBand: MaintenanceBand? = null,
    val dietBreaks: ImmutableList<ChartWindow> = persistentListOf(),
    val phaseBoundaries: ImmutableList<PhaseBoundary> = persistentListOf(),
)

/**
 * The journey's weight chart on `Andamento`, evolving `TrendChart`: in order, the maintenance
 * band as a `track` wash, hatched diet breaks, phase boundaries with their tags, the dashed
 * target, the dotted projection with its cone right of today, quiet raw weigh-ins under the
 * ink trend curve (ink-drawn on first appearance), and the picked day. [selectedDate] and
 * [onSelectDate] are shared with the [EnergyLane] below, so scrubbing either moves both; the
 * picked day's dot is the chart's one accent.
 */
@Composable
fun WeightCanvas(
    data: WeightCanvasData,
    selectedDate: LocalDate?,
    onSelectDate: (LocalDate) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = WeightCanvasHeight,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val measurer = rememberTextMeasurer()
    val axisLabels = remember(measurer, colors, type) { LabelCache(measurer, type.rulerLabel.copy(color = colors.inkSecondary)) }
    val tagLabels = remember(measurer, colors, type) { LabelCache(measurer, type.badge.copy(color = colors.inkSecondary)) }
    val draw by rememberInkDraw()
    val scrub = rememberDateScrub(data.range, onSelectDate)

    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = description }
            .then(scrub),
    ) {
        val x = DateX(data.range, size.width, this)
        val plot = Rect(x.left, TopPad.toPx(), x.right, size.height - BottomPad.toPx())
        val axis = weightAxis(data) ?: return@Canvas
        val y = { kg: Double -> plot.bottom - ((kg - axis.min) / (axis.max - axis.min)).toFloat().coerceIn(0f, 1f) * plot.height }

        for (kg in axis.ticks) {
            drawLine(colors.hairline, Offset(plot.left, y(kg)), Offset(plot.right, y(kg)), strokeWidth = 1.dp.toPx())
            val layout = axisLabels.measure(formats.axisWeight(kg, axis.decimals))
            drawText(layout, topLeft = Offset(plot.right + 6.dp.toPx(), y(kg) - layout.size.height / 2f))
        }
        val dateY = plot.bottom + 4.dp.toPx()
        val startDateLayout = axisLabels.measure(formats.dayMonth(data.range.start))
        val endDateLayout = axisLabels.measure(formats.dayMonth(data.range.end))
        drawText(startDateLayout, topLeft = Offset(plot.left, dateY))
        drawText(endDateLayout, topLeft = Offset((plot.right - endDateLayout.size.width).coerceAtLeast(plot.left), dateY))
        clipRect(plot.left, 0f, plot.right, size.height) {
            data.maintenanceBand?.let { band ->
                val from = x.of(band.from).coerceAtLeast(plot.left)
                drawRect(colors.track, Offset(from, y(band.highKg)), Size(plot.right - from, y(band.lowKg) - y(band.highKg)))
            }
            data.dietBreaks.forEach { window -> drawBreakWindow(window, x, plot, colors, tagLabels) }
            data.phaseBoundaries.forEach { boundary ->
                val bx = x.of(boundary.date)
                drawLine(colors.rule, Offset(bx, plot.top - TopPad.toPx() / 2f), Offset(bx, plot.bottom), strokeWidth = 1.dp.toPx())
                drawText(tagLabels.measure(boundary.tag.uppercase(Locale.ROOT)), topLeft = Offset(bx + 3.dp.toPx(), 0f))
            }
            data.targetWeightKg?.let { target ->
                drawLine(
                    colors.rule,
                    Offset(plot.left, y(target)),
                    Offset(plot.right, y(target)),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dashes(),
                )
            }
            revealed(draw, plot.left, plot.right) {
                drawProjection(data, x, y, colors)
                drawTrend(data.points, x, y, colors)
            }
        }
        selectedDate?.let { date ->
            val sx = x.of(date)
            if (sx < plot.left || sx > plot.right) return@let
            drawLine(colors.rule, Offset(sx, plot.top), Offset(sx, plot.bottom), strokeWidth = 1.dp.toPx())
            weightOn(data, date)?.let { kg -> drawCircle(colors.accent, PickRadius.toPx(), Offset(sx, y(kg))) }
        }
    }
}

/** The vertical scale: weigh-ins, trend, cone, target and band, in round steps; null with nothing to show. */
private fun weightAxis(data: WeightCanvasData): WeightAxis? {
    val values =
        data.points.flatMap { listOf(it.rawKg, it.ewmaKg) } +
            data.projection.flatMap { listOf(it.lowKg, it.highKg) } +
            listOfNotNull(data.targetWeightKg, data.maintenanceBand?.lowKg, data.maintenanceBand?.highKg)
    if (values.isEmpty()) return null
    return WeightAxis.of(values.min(), values.max())
}

private fun DrawScope.drawBreakWindow(
    window: ChartWindow,
    x: DateX,
    plot: Rect,
    colors: KatekiColors,
    labels: LabelCache,
) {
    val area = Rect(x.of(window.start), plot.top, x.of(window.end), plot.bottom)
    drawHatch(area, colors.rule)
    window.label?.let { label ->
        val layout = labels.measure(label.uppercase(Locale.ROOT))
        drawText(layout, topLeft = Offset(area.left + 3.dp.toPx(), area.bottom - layout.size.height - 2.dp.toPx()))
    }
}

private fun DrawScope.drawProjection(
    data: WeightCanvasData,
    x: DateX,
    y: (Double) -> Float,
    colors: KatekiColors,
) {
    val projection = data.projection
    if (projection.isEmpty()) return
    val cone =
        Path().apply {
            projection.forEachIndexed { i, p -> if (i == 0) moveTo(x.of(p.date), y(p.highKg)) else lineTo(x.of(p.date), y(p.highKg)) }
            projection.asReversed().forEach { p -> lineTo(x.of(p.date), y(p.lowKg)) }
            close()
        }
    drawPath(cone, colors.fill.copy(alpha = CONE_ALPHA))
    val line = Path()
    data.points.lastOrNull()?.let { last -> line.moveTo(x.of(last.date), y(last.ewmaKg)) }
    projection.forEachIndexed { i, p ->
        if (i == 0 && data.points.isEmpty()) line.moveTo(x.of(p.date), y(p.weightKg)) else line.lineTo(x.of(p.date), y(p.weightKg))
    }
    drawPath(line, colors.ink, style = Stroke(ProjectionStroke.toPx(), cap = StrokeCap.Round, pathEffect = dots()))
}

private fun DrawScope.drawTrend(
    points: List<WeightTrendPoint>,
    x: DateX,
    y: (Double) -> Float,
    colors: KatekiColors,
) {
    val raw = colors.inkSecondary.copy(alpha = RAW_DOT_ALPHA)
    points.forEach { point -> drawCircle(raw, RawRadius.toPx(), Offset(x.of(point.date), y(point.rawKg))) }
    if (points.size < 2) return
    val path = Path()
    points.forEachIndexed { i, point ->
        if (i == 0) path.moveTo(x.of(point.date), y(point.ewmaKg)) else path.lineTo(x.of(point.date), y(point.ewmaKg))
    }
    drawPath(path, colors.ink, style = Stroke(TrendStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** The curve's weight on [date]: the trend between weigh-ins, the projection past them, else null. */
private fun weightOn(
    data: WeightCanvasData,
    date: LocalDate,
): Double? {
    val trend = data.points.map { it.date to it.ewmaKg }
    val projected = data.projection.map { it.date to it.weightKg }
    return interpolate(trend, date) ?: interpolate(listOfNotNull(trend.lastOrNull()) + projected, date)
}

private fun interpolate(
    series: List<Pair<LocalDate, Double>>,
    date: LocalDate,
): Double? {
    if (series.isEmpty() || date.isBefore(series.first().first) || date.isAfter(series.last().first)) return null
    val after = series.indexOfFirst { !it.first.isBefore(date) }
    val (d1, v1) = series[after]
    if (d1 == date || after == 0) return v1
    val (d0, v0) = series[after - 1]
    val span = (d1.toEpochDay() - d0.toEpochDay()).toDouble()
    return v0 + (v1 - v0) * (date.toEpochDay() - d0.toEpochDay()) / span
}
