package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.QuickAddTelemetryMode
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlin.math.abs

private const val BASE_BAR_ALPHA = 0.42f
private const val DELTA_FILL_ALPHA = 0.25f

/**
 * Dual-layer visual progress strip at the top of Quick-Add: shows what was eaten today (solid)
 * plus the plate/preview being built (hatched ink/pigment), switching cleanly between
 * [QuickAddTelemetryMode.BOTH], [QuickAddTelemetryMode.REMAINING], and [QuickAddTelemetryMode.MEAL_ONLY].
 */
@Composable
internal fun QuickAddTelemetryStrip(
    summary: DaySummary,
    plateTotals: RoundedNutrients,
    mode: QuickAddTelemetryMode,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val headerText =
        stringResource(
            if (mode == QuickAddTelemetryMode.MEAL_ONLY) {
                R.string.quick_add_telemetry_header_meal
            } else {
                R.string.quick_add_telemetry_header_left
            },
        )

    Column(modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(colors.sheet)
                .padding(horizontal = 18.dp, vertical = 9.dp)
                .testTag("quick_add_telemetry"),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(headerText, style = type.badge, color = colors.inkSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegendSwatch(colors.ink.copy(alpha = BASE_BAR_ALPHA), stringResource(R.string.quick_add_legend_today))
                    LegendSwatch(colors.ink, stringResource(R.string.quick_add_legend_plate))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TelemetryColumn(
                    label = stringResource(R.string.kcal_unit),
                    tint = colors.ink,
                    base = summary.consumed.kcal,
                    delta = plateTotals.kcal,
                    target = summary.targets.kcal,
                    unit = "",
                    mode = mode,
                    modifier = Modifier.weight(1.25f),
                )
                TelemetryColumn(
                    label = stringResource(R.string.macro_protein_letter),
                    tint = colors.protein,
                    base = summary.consumed.protein,
                    delta = plateTotals.protein,
                    target = summary.targets.protein,
                    unit = "g",
                    mode = mode,
                    modifier = Modifier.weight(1f),
                )
                TelemetryColumn(
                    label = stringResource(R.string.macro_carbs_letter),
                    tint = colors.carbs,
                    base = summary.consumed.carbs,
                    delta = plateTotals.carbs,
                    target = summary.targets.carbs,
                    unit = "g",
                    mode = mode,
                    modifier = Modifier.weight(1f),
                )
                TelemetryColumn(
                    label = stringResource(R.string.macro_fat_letter),
                    tint = colors.fat,
                    base = summary.consumed.fat,
                    delta = plateTotals.fat,
                    target = summary.targets.fat,
                    unit = "g",
                    mode = mode,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
    }
}

@Composable
private fun LegendSwatch(
    color: Color,
    label: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(width = 8.dp, height = 3.dp).clip(RoundedCornerShape(1.dp)).background(color))
        Text(label, style = KatekiTheme.type.badge, color = KatekiTheme.colors.inkSecondary)
    }
}

@Composable
private fun TelemetryColumn(
    label: String,
    tint: Color,
    base: Int,
    delta: Int,
    target: Int,
    unit: String,
    mode: QuickAddTelemetryMode,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val still = LocalReducedMotion.current
    val safeTarget = target.coerceAtLeast(1).toFloat()
    val baseTarget = if (mode == QuickAddTelemetryMode.MEAL_ONLY) 0f else (base / safeTarget).coerceIn(0f, 1f)
    val deltaTarget = (delta / safeTarget).coerceIn(0f, (1f - baseTarget).coerceAtLeast(0f))
    val baseFraction by animateFloatAsState(
        targetValue = baseTarget,
        animationSpec = if (still) snap() else Motion.settle(),
        label = "telBase_$label",
    )
    val deltaFraction by animateFloatAsState(
        targetValue = deltaTarget,
        animationSpec = if (still) snap() else Motion.settle(),
        label = "telDelta_$label",
    )
    val remAfter = target - base - delta
    val isOver = remAfter < 0
    val deltaTint = if (isOver) colors.error else tint
    val mainText =
        when (mode) {
            QuickAddTelemetryMode.BOTH, QuickAddTelemetryMode.REMAINING -> {
                val sign = if (remAfter < 0) "−" else ""
                "$sign${formats.integer(abs(remAfter))}$unit"
            }

            QuickAddTelemetryMode.MEAL_ONLY -> {
                "+${formats.integer(delta)}$unit"
            }
        }
    val subText =
        when (mode) {
            QuickAddTelemetryMode.BOTH -> {
                if (delta > 0) {
                    stringResource(R.string.quick_add_plate_delta, formats.integer(delta))
                } else {
                    stringResource(if (isOver) R.string.quick_add_over_short else R.string.quick_add_left_short)
                }
            }

            QuickAddTelemetryMode.REMAINING -> {
                stringResource(if (isOver) R.string.quick_add_over_short else R.string.quick_add_left_short)
            }

            QuickAddTelemetryMode.MEAL_ONLY -> {
                stringResource(R.string.quick_add_of_target_short, formats.integer(target))
            }
        }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = type.badge.copy(fontWeight = FontWeight.SemiBold), color = tint, maxLines = 1)
        Text(
            text = mainText,
            style = type.labelMedium,
            color = if (isOver && mode != QuickAddTelemetryMode.MEAL_ONLY) colors.error else colors.ink,
            maxLines = 1,
        )
        DualLayerBar(
            baseFraction = baseFraction,
            deltaFraction = deltaFraction,
            baseColor = tint.copy(alpha = BASE_BAR_ALPHA),
            deltaColor = deltaTint,
            trackColor = colors.track,
        )
        Text(
            text = subText,
            style = type.badge,
            color = if (delta > 0 && mode == QuickAddTelemetryMode.BOTH) colors.accent else colors.inkSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun DualLayerBar(
    baseFraction: Float,
    deltaFraction: Float,
    baseColor: Color,
    deltaColor: Color,
    trackColor: Color,
) {
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp)),
    ) {
        val corner = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        drawRoundRect(trackColor, cornerRadius = corner)
        val baseW = size.width * baseFraction
        if (baseW > 0f) {
            drawRoundRect(baseColor, topLeft = Offset.Zero, size = Size(baseW, size.height), cornerRadius = corner)
        }
        val deltaW = size.width * deltaFraction
        if (deltaW > 0f) {
            drawRect(deltaColor.copy(alpha = DELTA_FILL_ALPHA), topLeft = Offset(baseW, 0f), size = Size(deltaW, size.height))
            val step = 5.dp.toPx()
            val stroke = 1.5.dp.toPx()
            var x = baseW
            while (x < baseW + deltaW + size.height) {
                val startX = x.coerceIn(baseW, baseW + deltaW)
                val endX = (x - size.height).coerceIn(baseW, baseW + deltaW)
                drawLine(deltaColor, Offset(startX, 0f), Offset(endX, size.height), strokeWidth = stroke)
                x += step
            }
        }
    }
}
