package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.core.model.PhaseTrajectoryPoint
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.format.axisWeight
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiColors
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.trend.WeightAxis
import kotlinx.collections.immutable.ImmutableList
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

private val WeightLane = 130.dp
private val LaneGap = 18.dp
private val KcalLane = 90.dp
private val LaneTop = 8.dp
private val LabelColumn = 38.dp
private val PlotStart = 6.dp
private val WeightStroke = 2.dp
private val KcalStroke = 1.8.dp
private const val KCAL_ROUNDING = 100.0
private const val BREAK_WASH_ALPHA = 0.55f

/**
 * What [PhaseTrajectoryChart] draws: the projected weeks, the target weight as a dashed line, a
 * maintenance band in kg, and a resting-energy line for weeks whose point carries no BMR.
 */
@Immutable
data class TrajectoryChartData(
    val points: ImmutableList<PhaseTrajectoryPoint>,
    val targetWeightKg: Double? = null,
    val maintenanceBand: Pair<Double, Double>? = null,
    val bmrKcal: Int? = null,
)

/** The chart's words, from string resources: the `BMR` tag and the TalkBack summary. */
@Immutable
data class TrajectoryChartLabels(
    val bmrTag: String,
    val contentDescription: String,
)

/**
 * A phase before it starts, in two lanes that share one week axis. Above, the projected weight
 * with its uncertainty cone, the dashed target and the maintenance band; below, each week's
 * daily kcal as a step line (an inverse cut climbs toward maintenance), the dashed BMR line with
 * hatching where a week falls under it, washed diet-break weeks and a dashed maintenance tail.
 * The curves ink-draw in on first appearance. Tapping or sliding sideways on either lane picks a
 * week ([selectedWeek], reported to [onSelectWeek] with a tick per week); vertical drags still
 * scroll the sheet. The scrub stays in ink: the sheet's ruler holds the one seal.
 */
@Composable
fun PhaseTrajectoryChart(
    data: TrajectoryChartData,
    labels: TrajectoryChartLabels,
    selectedWeek: Int?,
    onSelectWeek: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val haptics = LocalInkHaptics.current
    val measurer = rememberTextMeasurer()
    val axisLabels = remember(measurer, colors, type) { LabelCache(measurer, type.rulerLabel.copy(color = colors.inkSecondary)) }
    val tagLabels = remember(measurer, colors, type) { LabelCache(measurer, type.badge.copy(color = colors.inkSecondary)) }
    val draw by rememberInkDraw()
    val currentSelected by rememberUpdatedState(selectedWeek)
    val select by rememberUpdatedState(onSelectWeek)
    val weeks = data.points.size

    fun pick(index: Int) {
        if (index != currentSelected) {
            haptics.tick()
            select(index)
        }
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(WeightLane + LaneGap + KcalLane)
            .semantics { contentDescription = labels.contentDescription }
            .pointerInput(weeks) {
                if (weeks == 0) return@pointerInput
                detectTapGestures(onPress = { pick(WeekX(weeks, size.width.toFloat(), this).weekAt(it.x)) })
            }.pointerInput(weeks) {
                if (weeks == 0) return@pointerInput
                val axis = WeekX(weeks, size.width.toFloat(), this)
                detectHorizontalDragGestures(onDragStart = { pick(axis.weekAt(it.x)) }) { change, _ ->
                    pick(axis.weekAt(change.position.x))
                }
            },
    ) {
        if (weeks == 0) return@Canvas
        val x = WeekX(weeks, size.width, this)
        val ink = TrajectoryInk(colors, formats, axisLabels, tagLabels)
        val weightLane = Rect(x.left, LaneTop.toPx(), x.right, WeightLane.toPx())
        val kcalLane = Rect(x.left, (WeightLane + LaneGap).toPx(), x.right, size.height - 1.dp.toPx())
        drawBreakWashes(data.points, x, listOf(weightLane, kcalLane), colors)
        drawWeightLane(data, x, weightLane, ink, draw)
        drawKcalLane(data, x, kcalLane, ink, labels.bmrTag, draw)
        selectedWeek?.takeIf { it in data.points.indices }?.let { week ->
            drawWeekScrub(data, week, x, weightLane, kcalLane, colors)
        }
    }
}

/** Weeks map to equal columns between [left] and [right]; a week's point sits at its column's start. */
private class WeekX(
    private val weeks: Int,
    width: Float,
    density: Density,
) {
    val left = with(density) { PlotStart.toPx() }
    val right = (width - with(density) { LabelColumn.toPx() }).coerceAtLeast(left + 1f)
    private val column = (right - left) / weeks

    fun of(week: Number): Float = left + week.toFloat() * column

    fun weekAt(px: Float): Int = floor((px - left) / column).toInt().coerceIn(0, weeks - 1)
}

/** The colours, number formats and measured labels the lanes share. */
private class TrajectoryInk(
    val colors: KatekiColors,
    val formats: Formats,
    val axisLabels: LabelCache,
    val tagLabels: LabelCache,
)

/** A linear scale from [min]..[max] onto [lane], top to bottom. */
private class LaneY(
    private val lane: Rect,
    val min: Double,
    val max: Double,
) {
    fun of(value: Double): Float {
        val norm = ((value - min) / (max - min).coerceAtLeast(1e-6)).toFloat().coerceIn(0f, 1f)
        return lane.bottom - norm * lane.height
    }
}

private fun DrawScope.drawBreakWashes(
    points: List<PhaseTrajectoryPoint>,
    x: WeekX,
    lanes: List<Rect>,
    colors: KatekiColors,
) {
    points.forEachIndexed { week, point ->
        if (!point.isDietBreak) return@forEachIndexed
        lanes.forEach { lane ->
            drawRect(
                colors.fill.copy(alpha = BREAK_WASH_ALPHA),
                Offset(x.of(week), lane.top),
                Size(x.of(week + 1) - x.of(week), lane.height),
            )
        }
    }
}

private fun DrawScope.drawWeightLane(
    data: TrajectoryChartData,
    x: WeekX,
    lane: Rect,
    ink: TrajectoryInk,
    draw: Float,
) {
    val colors = ink.colors
    val points = data.points
    val axis = weightAxis(data)
    val y = LaneY(lane, axis.min, axis.max)

    for (kg in axis.ticks) {
        drawLine(colors.hairline, Offset(lane.left, y.of(kg)), Offset(lane.right, y.of(kg)), strokeWidth = 1.dp.toPx())
        val layout = ink.axisLabels.measure(ink.formats.axisWeight(kg, axis.decimals))
        drawText(layout, topLeft = Offset(lane.right + 6.dp.toPx(), y.of(kg) - layout.size.height / 2f))
    }
    data.maintenanceBand?.let { (low, high) ->
        drawRect(colors.track, Offset(lane.left, y.of(high)), Size(lane.width, y.of(low) - y.of(high)))
    }
    data.targetWeightKg?.let { target ->
        drawLine(
            colors.rule,
            Offset(lane.left, y.of(target)),
            Offset(lane.right, y.of(target)),
            strokeWidth = 1.dp.toPx(),
            pathEffect = dashes(),
        )
    }
    revealed(draw, lane.left, lane.right) {
        val cone =
            Path().apply {
                moveTo(x.of(0), y.of(points.first().highWeightKg))
                points.forEachIndexed { week, point -> lineTo(x.of(week), y.of(point.highWeightKg)) }
                lineTo(x.of(points.size), y.of(points.last().highWeightKg))
                lineTo(x.of(points.size), y.of(points.last().lowWeightKg))
                for (week in points.indices.reversed()) lineTo(x.of(week), y.of(points[week].lowWeightKg))
                close()
            }
        drawPath(cone, colors.fill.copy(alpha = CONE_ALPHA))
        val tailStart = points.indexOfFirst { it.isMaintenanceTail }.takeIf { it >= 0 } ?: points.size
        val main = Path()
        for (week in 0..tailStart.coerceAtMost(points.lastIndex)) {
            val py = y.of(points[week].projectedWeightKg)
            if (week == 0) main.moveTo(x.of(week), py) else main.lineTo(x.of(week), py)
        }
        if (tailStart == points.size) main.lineTo(x.of(points.size), y.of(points.last().projectedWeightKg))
        drawPath(main, colors.ink, style = Stroke(WeightStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (tailStart < points.size) {
            val ty = y.of(points[tailStart].projectedWeightKg)
            drawLine(
                colors.inkSecondary,
                Offset(x.of(tailStart), ty),
                Offset(x.of(points.size), y.of(points.last().projectedWeightKg)),
                strokeWidth = WeightStroke.toPx(),
                pathEffect = dashes(),
            )
        }
    }
}

/** The weight lane's scale: the cone, the target and the band, in round steps. */
private fun weightAxis(data: TrajectoryChartData): WeightAxis {
    val extremes =
        data.points.flatMap { listOf(it.lowWeightKg, it.highWeightKg) } +
            listOfNotNull(data.targetWeightKg, data.maintenanceBand?.first, data.maintenanceBand?.second)
    return WeightAxis.of(extremes.min(), extremes.max())
}

/** The kcal lane's scale: the weeks' kcal and BMR, padded to whole hundreds. */
private fun kcalY(
    data: TrajectoryChartData,
    lane: Rect,
): LaneY {
    val values = data.points.map { it.targetKcal } + data.points.mapNotNull { bmrOf(it, data) }
    val low = floor(values.min() / KCAL_ROUNDING) * KCAL_ROUNDING - KCAL_ROUNDING
    val high = ceil(values.max() / KCAL_ROUNDING) * KCAL_ROUNDING + KCAL_ROUNDING
    return LaneY(lane, low, high)
}

private fun bmrOf(
    point: PhaseTrajectoryPoint,
    data: TrajectoryChartData,
): Int? = point.bmrKcal ?: data.bmrKcal

private fun DrawScope.drawKcalLane(
    data: TrajectoryChartData,
    x: WeekX,
    lane: Rect,
    ink: TrajectoryInk,
    bmrTag: String,
    draw: Float,
) {
    val colors = ink.colors
    val points = data.points
    val y = kcalY(data, lane)
    listOf(y.max, y.min).forEach { kcal ->
        val layout = ink.axisLabels.measure(ink.formats.integer(kcal.toInt()))
        val top = (y.of(kcal) - layout.size.height / 2f).coerceIn(lane.top, lane.bottom - layout.size.height)
        drawText(layout, topLeft = Offset(lane.right + 6.dp.toPx(), top))
    }
    drawLine(colors.hairline, Offset(lane.left, lane.bottom), Offset(lane.right, lane.bottom), strokeWidth = 1.dp.toPx())

    drawBmrLine(data, x, y, ink, bmrTag)
    revealed(draw, lane.left, lane.right) {
        points.forEachIndexed { week, point ->
            val bmr = bmrOf(point, data)
            if (!point.isUnderBmr) return@forEachIndexed
            val top = bmr?.let { y.of(it.toDouble()) } ?: y.of(point.targetKcal.toDouble())
            val bottom = if (bmr != null) y.of(point.targetKcal.toDouble()) else lane.bottom
            drawHatch(Rect(x.of(week), top, x.of(week + 1), bottom), colors.rule)
        }
        drawKcalSteps(points, x, y, colors)
    }
}

/** Each week's kcal as a step line in ink; the maintenance tail continues it dashed and muted. */
private fun DrawScope.drawKcalSteps(
    points: List<PhaseTrajectoryPoint>,
    x: WeekX,
    y: LaneY,
    colors: KatekiColors,
) {
    val main = Path()
    val tail = Path()
    var previousY: Float? = null
    var tailStarted = false
    points.forEachIndexed { week, point ->
        val ky = y.of(point.targetKcal.toDouble())
        val path = if (point.isMaintenanceTail) tail else main
        when {
            point.isMaintenanceTail && !tailStarted -> {
                tail.moveTo(x.of(week), previousY ?: ky)
                tail.lineTo(x.of(week), ky)
                tailStarted = true
            }

            previousY == null -> {
                main.moveTo(x.of(week), ky)
            }

            else -> {
                path.lineTo(x.of(week), ky)
            }
        }
        path.lineTo(x.of(week + 1), ky)
        previousY = ky
    }
    val stroke = KcalStroke.toPx()
    drawPath(main, colors.ink, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    if (tailStarted) drawPath(tail, colors.inkSecondary, style = Stroke(stroke, pathEffect = dashes()))
}

/** Resting energy as a dashed step line, tagged at its start. */
private fun DrawScope.drawBmrLine(
    data: TrajectoryChartData,
    x: WeekX,
    y: LaneY,
    ink: TrajectoryInk,
    bmrTag: String,
) {
    val path = Path()
    var firstY: Float? = null
    data.points.forEachIndexed { week, point ->
        val by = y.of((bmrOf(point, data) ?: return@forEachIndexed).toDouble())
        if (firstY == null) {
            path.moveTo(x.of(week), by)
            firstY = by
        } else {
            path.lineTo(x.of(week), by)
        }
        path.lineTo(x.of(week + 1), by)
    }
    val tagY = firstY ?: return
    drawPath(path, ink.colors.rule, style = Stroke(1.dp.toPx(), pathEffect = dashes()))
    val tag = ink.tagLabels.measure(bmrTag.uppercase(Locale.ROOT))
    drawText(tag, topLeft = Offset(x.left + 2.dp.toPx(), tagY - tag.size.height - 1.dp.toPx()))
}

private fun DrawScope.drawWeekScrub(
    data: TrajectoryChartData,
    week: Int,
    x: WeekX,
    weightLane: Rect,
    kcalLane: Rect,
    colors: KatekiColors,
) {
    val point = data.points[week]
    val sx = (x.of(week) + x.of(week + 1)) / 2f
    drawLine(colors.rule, Offset(sx, weightLane.top), Offset(sx, kcalLane.bottom), strokeWidth = 1.dp.toPx())
    val axis = weightAxis(data)
    val next = data.points.getOrNull(week + 1) ?: point
    val weightAtMid = (point.projectedWeightKg + next.projectedWeightKg) / 2.0
    drawCircle(colors.ink, 3.5.dp.toPx(), Offset(sx, LaneY(weightLane, axis.min, axis.max).of(weightAtMid)))
    drawCircle(colors.ink, 3.dp.toPx(), Offset(sx, kcalY(data, kcalLane).of(point.targetKcal.toDouble())))
}
