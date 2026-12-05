package dev.antomanc.kateki.ui.day

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.WeightTrendPoint
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max

private const val MIN_CHART_SPAN_KG = 1.0
private const val Y_PADDING_FRACTION = 0.15
private const val RAW_DOT_ALPHA = 0.45f
private const val GRID_STEPS = 3

/**
 * Editorial Japanese graph-paper weight chart: hairline grid, quiet raw scale dots in
 * `inkSecondary`, continuous EWMA ink curve in `ink`, and today's seal dot in `accent`.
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

    Canvas(
        modifier
            .fillMaxWidth()
            .height(148.dp)
            .semantics { contentDescription = chartDesc },
    ) {
        val rawMin = points.minOf { minOf(it.rawKg, it.ewmaKg) }
        val rawMax = points.maxOf { maxOf(it.rawKg, it.ewmaKg) }
        val span = max(MIN_CHART_SPAN_KG, rawMax - rawMin)
        val minY = rawMin - span * Y_PADDING_FRACTION
        val maxY = rawMax + span * Y_PADDING_FRACTION
        val rangeY = (maxY - minY).coerceAtLeast(MIN_CHART_SPAN_KG)

        val labelColWidth = 38.dp.toPx()
        val topPad = 12.dp.toPx()
        val bottomPad = 14.dp.toPx()
        val plotLeft = 6.dp.toPx()
        val plotRight = (size.width - labelColWidth).coerceAtLeast(plotLeft + 1f)
        val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        val firstDate = points.first().date
        val totalDays =
            ChronoUnit.DAYS
                .between(firstDate, points.last().date)
                .coerceAtLeast(1L)
                .toFloat()

        fun xFor(point: WeightTrendPoint): Float {
            val dayOffset = ChronoUnit.DAYS.between(firstDate, point.date).toFloat()
            return plotLeft + (dayOffset / totalDays) * (plotRight - plotLeft)
        }

        fun yFor(kg: Double): Float {
            val norm = ((kg - minY) / rangeY).toFloat().coerceIn(0f, 1f)
            return topPad + (1f - norm) * plotHeight
        }

        // Hairline horizontal guide lines + right-aligned tabular labels.
        for (i in 0 until GRID_STEPS) {
            val fraction = i.toFloat() / (GRID_STEPS - 1).toFloat()
            val y = topPad + fraction * plotHeight
            val kg = maxY - fraction * rangeY
            drawLine(colors.hairline, Offset(plotLeft, y), Offset(plotRight, y), strokeWidth = 1.dp.toPx())
            val layout = measurer.measure(String.format(Locale.getDefault(), "%.1f", kg), labelStyle)
            drawText(layout, topLeft = Offset(plotRight + 6.dp.toPx(), y - layout.size.height / 2f))
        }

        // Raw scale readings as quiet dots.
        val rawRadius = 2.5.dp.toPx()
        points.forEach { point ->
            drawCircle(
                color = colors.inkSecondary.copy(alpha = RAW_DOT_ALPHA),
                radius = rawRadius,
                center = Offset(xFor(point), yFor(point.rawKg)),
            )
        }

        // Smooth EWMA trend line.
        val path = Path()
        points.forEachIndexed { idx, point ->
            val x = xFor(point)
            val y = yFor(point.ewmaKg)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = colors.ink,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // One Seal Rule: latest EWMA point in vermilion accent.
        val last = points.last()
        drawCircle(
            color = colors.accent,
            radius = 4.dp.toPx(),
            center = Offset(xFor(last), yFor(last.ewmaKg)),
        )
    }
}
