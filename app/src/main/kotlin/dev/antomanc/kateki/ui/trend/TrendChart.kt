package dev.antomanc.kateki.ui.trend

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.WeightTrendPoint
import dev.antomanc.kateki.ui.components.LocalInkHaptics
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiColors
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

private const val MIN_CHART_SPAN_KG = 1.0
private const val Y_PADDING_FRACTION = 0.15
private const val RAW_DOT_ALPHA = 0.45f
private const val GRID_STEPS = 3
private val LabelColumnWidth = 38.dp
private val PlotLeft = 6.dp

/** The plot's horizontal extent: days map linearly from [left] to [right]. */
private class PlotX(
    private val points: List<WeightTrendPoint>,
    width: Float,
    density: Density,
) {
    private val firstDate = points.first().date
    private val totalDays =
        ChronoUnit.DAYS
            .between(firstDate, points.last().date)
            .coerceAtLeast(1L)
            .toFloat()
    val left = with(density) { PlotLeft.toPx() }
    val right = (width - with(density) { LabelColumnWidth.toPx() }).coerceAtLeast(left + 1f)

    fun of(point: WeightTrendPoint): Float = left + ChronoUnit.DAYS.between(firstDate, point.date) / totalDays * (right - left)

    /** The weigh-in closest to [x]. */
    fun nearest(x: Float): Int = points.indices.minBy { abs(of(points[it]) - x) }
}

/**
 * Editorial Japanese graph-paper weight chart: hairline grid, quiet raw scale dots in
 * `inkSecondary`, the continuous EWMA curve in `ink`, and the readout's day as an `ink` dot. A readout
 * above it gives one day's scale and trend weight: the latest by default, or the day picked by
 * tapping or sliding sideways (a tick per day crossed). The pick stays after lifting the finger,
 * and vertical drags still scroll the page.
 */
@Composable
internal fun TrendChart(
    points: ImmutableList<WeightTrendPoint>,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    if (points.size < 2) {
        Box(
            modifier
                .fillMaxWidth()
                .height(112.dp)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(stringResource(R.string.trend_chart_empty), style = type.small, color = colors.inkSecondary)
        }
        return
    }
    val measurer = rememberTextMeasurer()
    val labelStyle = remember(colors.inkSecondary, type.rulerLabel) { type.rulerLabel.copy(color = colors.inkSecondary) }
    val chartDesc = stringResource(R.string.trend_chart_cd, points.size)
    val haptics = LocalInkHaptics.current
    var selected by remember(points) { mutableStateOf<Int?>(null) }

    fun pick(index: Int) {
        if (index != selected) haptics.tick()
        selected = index
    }

    Column(modifier.fillMaxWidth()) {
        ChartReadout(points[selected ?: points.lastIndex])
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(148.dp)
                .testTag("trend_chart")
                .semantics { contentDescription = chartDesc }
                .pointerInput(points) {
                    val plot = PlotX(points, size.width.toFloat(), this)
                    detectTapGestures(onPress = { pick(plot.nearest(it.x)) })
                }.pointerInput(points) {
                    val plot = PlotX(points, size.width.toFloat(), this)
                    detectHorizontalDragGestures(onDragStart = { pick(plot.nearest(it.x)) }) { change, _ ->
                        pick(plot.nearest(change.position.x))
                    }
                },
        ) {
            drawChart(points, selected, colors, measurer, labelStyle)
        }
    }
}

/** "3 dic" on the left, "Bilancia 74,8 · tendenza 75,0 kg" on the right. */
@Composable
private fun ChartReadout(point: WeightTrendPoint) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            formats.dayMonth(point.date),
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.testTag("trend_readout_date"),
        )
        Text(
            stringResource(
                R.string.trend_chart_readout,
                String.format(formats.locale, "%.1f", point.rawKg),
                String.format(formats.locale, "%.1f", point.ewmaKg),
            ),
            style = type.label,
            color = colors.ink,
            modifier = Modifier.testTag("trend_readout_values"),
        )
    }
}

private fun DrawScope.drawChart(
    points: List<WeightTrendPoint>,
    selected: Int?,
    colors: KatekiColors,
    measurer: TextMeasurer,
    labelStyle: TextStyle,
) {
    val rawMin = points.minOf { minOf(it.rawKg, it.ewmaKg) }
    val rawMax = points.maxOf { maxOf(it.rawKg, it.ewmaKg) }
    val span = max(MIN_CHART_SPAN_KG, rawMax - rawMin)
    val minY = rawMin - span * Y_PADDING_FRACTION
    val maxY = rawMax + span * Y_PADDING_FRACTION
    val rangeY = (maxY - minY).coerceAtLeast(MIN_CHART_SPAN_KG)

    val topPad = 12.dp.toPx()
    val bottomPad = 14.dp.toPx()
    val plot = PlotX(points, size.width, this)
    val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)

    fun yFor(kg: Double): Float {
        val norm = ((kg - minY) / rangeY).toFloat().coerceIn(0f, 1f)
        return topPad + (1f - norm) * plotHeight
    }

    // Hairline horizontal guide lines + right-aligned tabular labels.
    for (i in 0 until GRID_STEPS) {
        val fraction = i.toFloat() / (GRID_STEPS - 1).toFloat()
        val y = topPad + fraction * plotHeight
        val kg = maxY - fraction * rangeY
        drawLine(colors.hairline, Offset(plot.left, y), Offset(plot.right, y), strokeWidth = 1.dp.toPx())
        val layout = measurer.measure(String.format(Locale.getDefault(), "%.1f", kg), labelStyle)
        drawText(layout, topLeft = Offset(plot.right + 6.dp.toPx(), y - layout.size.height / 2f))
    }

    // The picked day: a hairline from top to bottom of the plot.
    selected?.let { index ->
        val x = plot.of(points[index])
        drawLine(colors.rule, Offset(x, topPad), Offset(x, topPad + plotHeight), strokeWidth = 1.dp.toPx())
    }

    // Raw scale readings as quiet dots; the picked one in ink.
    val rawRadius = 2.5.dp.toPx()
    points.forEachIndexed { index, point ->
        drawCircle(
            color = if (index == selected) colors.ink else colors.inkSecondary.copy(alpha = RAW_DOT_ALPHA),
            radius = if (index == selected) rawRadius * 1.4f else rawRadius,
            center = Offset(plot.of(point), yFor(point.rawKg)),
        )
    }

    // Smooth EWMA trend line.
    val path = Path()
    points.forEachIndexed { idx, point ->
        val x = plot.of(point)
        val y = yFor(point.ewmaKg)
        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(
        path = path,
        color = colors.ink,
        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    // The day the readout shows, the latest by default, in ink: the weight ruler above holds the tab's one seal.
    val sealed = points[selected ?: points.lastIndex]
    drawCircle(
        color = colors.ink,
        radius = 4.dp.toPx(),
        center = Offset(plot.of(sealed), yFor(sealed.ewmaKg)),
    )
}
