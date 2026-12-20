package dev.antomanc.kateki.ui.trend

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import dev.antomanc.kateki.core.model.ExpenditurePoint
import dev.antomanc.kateki.ui.components.LocalInkHaptics
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiColors
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

private val ChartHeight = 132.dp
private val LabelColumnWidth = 44.dp
private val PlotLeft = 4.dp
private const val MIN_SPAN_KCAL = 100
private const val STEP_SMALL = 50
private const val STEP_LARGE = 100
private const val LARGE_STEP_THRESHOLD = 260
private const val SIGNIFICANT_DELTA_KCAL = 10
private const val WASH_TOP_ALPHA = 0.14f

private class ExpenditurePlotX(
    private val points: List<ExpenditurePoint>,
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

    fun of(point: ExpenditurePoint): Float = left + ChronoUnit.DAYS.between(firstDate, point.date) / totalDays * (right - left)

    fun nearest(x: Float): Int = points.indices.minBy { abs(of(points[it]) - x) }
}

private data class KcalAxis(
    val min: Int,
    val max: Int,
    val ticks: List<Int>,
) {
    companion object {
        fun of(low: Int, high: Int): KcalAxis {
            val spread = (high - low).coerceAtLeast(MIN_SPAN_KCAL)
            val step = if (spread > LARGE_STEP_THRESHOLD) STEP_LARGE else STEP_SMALL
            val mid = (low + high) / 2
            val minVal =
                if (high - low < MIN_SPAN_KCAL) {
                    floor((mid - MIN_SPAN_KCAL / 2.0) / step).toInt() * step
                } else {
                    floor(low.toDouble() / step).toInt() * step
                }
            val maxVal =
                if (high - low < MIN_SPAN_KCAL) {
                    ceil((mid + MIN_SPAN_KCAL / 2.0) / step).toInt() * step
                } else {
                    ceil(high.toDouble() / step).toInt() * step
                }.coerceAtLeast(minVal + step)
            val ticks =
                buildList {
                    var v = minVal
                    while (v <= maxVal) {
                        add(v)
                        v += step
                    }
                }
            return KcalAxis(minVal, maxVal, ticks)
        }
    }
}

/**
 * Editorial expenditure curve over time: hairline kcal grid, soft accent wash, continuous ink line,
 * X-axis date bounds, and tap/drag scrubbing with haptic ticks.
 */
@Composable
internal fun ExpenditureChart(
    points: ImmutableList<ExpenditurePoint>,
    modifier: Modifier = Modifier,
) {
    if (points.size < 2) return
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val measurer = rememberTextMeasurer()
    val labelStyle = remember(colors.inkSecondary, type.rulerLabel) { type.rulerLabel.copy(color = colors.inkSecondary) }
    val haptics = LocalInkHaptics.current
    var selected by remember(points) { mutableStateOf<Int?>(null) }
    val chartDesc = stringResource(R.string.trend_tdee_chart_cd, points.size)

    fun pick(index: Int) {
        if (index != selected) haptics.tick()
        selected = index
    }

    Column(modifier.fillMaxWidth()) {
        ExpenditureReadout(points, selected, formats)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(ChartHeight)
                .testTag("trend_tdee_chart")
                .semantics { contentDescription = chartDesc }
                .pointerInput(points) {
                    val plot = ExpenditurePlotX(points, size.width.toFloat(), this)
                    detectTapGestures(onPress = { pick(plot.nearest(it.x)) })
                }.pointerInput(points) {
                    val plot = ExpenditurePlotX(points, size.width.toFloat(), this)
                    detectHorizontalDragGestures(onDragStart = { pick(plot.nearest(it.x)) }) { change, _ ->
                        pick(plot.nearest(change.position.x))
                    }
                },
        ) {
            drawExpenditureChart(points, selected, colors, measurer, labelStyle, formats)
        }
    }
}

@Composable
private fun ExpenditureReadout(
    points: ImmutableList<ExpenditurePoint>,
    selected: Int?,
    formats: Formats,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val picked = selected?.let { points[it] }
    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        if (picked != null) {
            Text(formats.dayMonth(picked.date), style = type.label, color = colors.inkSecondary)
            Text(
                stringResource(R.string.unit_kcal, formats.integer(picked.kcal)),
                style = type.labelMedium,
                color = colors.ink,
            )
        } else {
            val delta = points.last().kcal - points.first().kcal
            Text(
                "${formats.dayMonth(points.first().date)} – ${formats.dayMonth(points.last().date)}",
                style = type.label,
                color = colors.inkSecondary,
            )
            if (abs(delta) >= SIGNIFICANT_DELTA_KCAL) {
                val sign = if (delta > 0) "+" else "−"
                Text(
                    stringResource(R.string.unit_kcal, "$sign${formats.integer(abs(delta))}"),
                    style = type.labelMedium,
                    color = colors.ink,
                )
            }
        }
    }
}

private fun DrawScope.drawExpenditureChart(
    points: List<ExpenditurePoint>,
    selected: Int?,
    colors: KatekiColors,
    measurer: TextMeasurer,
    labelStyle: TextStyle,
    formats: Formats,
) {
    val axis = KcalAxis.of(points.minOf { it.kcal }, points.maxOf { it.kcal })
    val rangeY = (axis.max - axis.min).coerceAtLeast(1).toFloat()
    val topPad = 10.dp.toPx()
    val bottomPad = 20.dp.toPx()
    val plot = ExpenditurePlotX(points, size.width, this)
    val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)
    val plotBottom = topPad + plotHeight

    fun yFor(kcal: Int): Float {
        val norm = ((kcal - axis.min) / rangeY).coerceIn(0f, 1f)
        return plotBottom - norm * plotHeight
    }

    for (kcal in axis.ticks) {
        val y = yFor(kcal)
        drawLine(colors.hairline, Offset(plot.left, y), Offset(plot.right, y), strokeWidth = 1.dp.toPx())
        val layout = measurer.measure(formats.integer(kcal), labelStyle)
        drawText(layout, topLeft = Offset(plot.right + 6.dp.toPx(), y - layout.size.height / 2f))
    }

    // Quiet X-axis date bounds under the baseline.
    val firstLabel = measurer.measure(formats.dayMonth(points.first().date), labelStyle)
    val lastLabel = measurer.measure(formats.dayMonth(points.last().date), labelStyle)
    val dateY = plotBottom + 5.dp.toPx()
    drawText(firstLabel, topLeft = Offset(plot.left, dateY))
    drawText(lastLabel, topLeft = Offset((plot.right - lastLabel.size.width).coerceAtLeast(plot.left), dateY))

    val linePath = Path()
    val areaPath = Path()
    points.forEachIndexed { idx, point ->
        val x = plot.of(point)
        val y = yFor(point.kcal)
        if (idx == 0) {
            linePath.moveTo(x, y)
            areaPath.moveTo(x, plotBottom)
            areaPath.lineTo(x, y)
        } else {
            linePath.lineTo(x, y)
            areaPath.lineTo(x, y)
        }
    }
    areaPath.lineTo(plot.of(points.last()), plotBottom)
    areaPath.close()

    drawPath(
        path = areaPath,
        brush =
            Brush.verticalGradient(
                colors = listOf(colors.accent.copy(alpha = WASH_TOP_ALPHA), Color.Transparent),
                startY = topPad,
                endY = plotBottom,
            ),
    )
    drawPath(
        path = linePath,
        color = colors.ink,
        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    selected?.let { index ->
        val sx = plot.of(points[index])
        drawLine(colors.rule, Offset(sx, topPad), Offset(sx, plotBottom), strokeWidth = 1.dp.toPx())
    }
    val active = points[selected ?: points.lastIndex]
    drawCircle(
        color = colors.accent,
        radius = 4.dp.toPx(),
        center = Offset(plot.of(active), yFor(active.kcal)),
    )
}
