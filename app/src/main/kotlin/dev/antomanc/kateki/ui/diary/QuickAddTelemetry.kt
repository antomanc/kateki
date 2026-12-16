package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlin.math.abs

private const val BASE_BAR_ALPHA = 0.42f
private const val DELTA_FILL_ALPHA = 0.22f

/**
 * Compact paper-ground remaining-budget strip (~58dp) shared across Quick-Add, Rapido, and Componi.
 * Shows live remaining kcal/P/C/F after any staged plate items, with subtle dual-layer bars
 * (solid eaten-today + hatched plate addition). Zero toggles, zero white boxes, stable height.
 */
@Composable
internal fun QuickAddTelemetryStrip(
    summary: DaySummary,
    plateTotals: RoundedNutrients,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val remKcal = summary.targets.kcal - summary.consumed.kcal - plateTotals.kcal
    val eyebrow =
        stringResource(
            if (remKcal < 0) R.string.quick_add_eyebrow_over else R.string.quick_add_eyebrow_remaining,
        )

    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .testTag("quick_add_telemetry"),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            eyebrow,
            style = type.label,
            color = if (remKcal < 0) colors.error else colors.inkSecondary,
            maxLines = 1,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TelemetryColumn(
                unitLabel = stringResource(R.string.kcal_unit),
                unitTint = colors.inkSecondary,
                barTint = colors.ink,
                base = summary.consumed.kcal,
                delta = plateTotals.kcal,
                target = summary.targets.kcal,
                modifier = Modifier.weight(1.35f),
            )
            TelemetryColumn(
                unitLabel = stringResource(R.string.macro_protein_letter),
                unitTint = colors.protein,
                barTint = colors.protein,
                base = summary.consumed.protein,
                delta = plateTotals.protein,
                target = summary.targets.protein,
                modifier = Modifier.weight(1f),
            )
            TelemetryColumn(
                unitLabel = stringResource(R.string.macro_carbs_letter),
                unitTint = colors.carbs,
                barTint = colors.carbs,
                base = summary.consumed.carbs,
                delta = plateTotals.carbs,
                target = summary.targets.carbs,
                modifier = Modifier.weight(1f),
            )
            TelemetryColumn(
                unitLabel = stringResource(R.string.macro_fat_letter),
                unitTint = colors.fat,
                barTint = colors.fat,
                base = summary.consumed.fat,
                delta = plateTotals.fat,
                target = summary.targets.fat,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TelemetryColumn(
    unitLabel: String,
    unitTint: Color,
    barTint: Color,
    base: Int,
    delta: Int,
    target: Int,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val still = LocalReducedMotion.current
    val safeTarget = target.coerceAtLeast(1).toFloat()
    val baseTarget = (base / safeTarget).coerceIn(0f, 1f)
    val deltaTarget = (delta / safeTarget).coerceIn(0f, (1f - baseTarget).coerceAtLeast(0f))
    val baseFraction by animateFloatAsState(
        targetValue = baseTarget,
        animationSpec = if (still) snap() else Motion.settle(),
        label = "telBase_$unitLabel",
    )
    val deltaFraction by animateFloatAsState(
        targetValue = deltaTarget,
        animationSpec = if (still) snap() else Motion.settle(),
        label = "telDelta_$unitLabel",
    )
    val remAfter = target - base - delta
    val isOver = remAfter < 0
    val sign = if (isOver) "−" else ""
    val valueText =
        buildAnnotatedString {
            withStyle(SpanStyle(color = if (isOver) colors.error else colors.ink)) {
                append("$sign${formats.integer(abs(remAfter))} ")
            }
            withStyle(SpanStyle(color = unitTint)) {
                append(unitLabel)
            }
        }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = valueText,
            style = type.labelMedium,
            maxLines = 1,
        )
        DualLayerBar(
            baseFraction = baseFraction,
            deltaFraction = deltaFraction,
            baseColor = barTint.copy(alpha = BASE_BAR_ALPHA),
            deltaColor = if (isOver) colors.error else barTint,
            trackColor = colors.track,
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
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp)),
    ) {
        val r = CornerRadius(size.height / 2f)
        drawRoundRect(trackColor, cornerRadius = r)
        val baseWidth = size.width * baseFraction
        if (baseWidth > 0f) {
            drawRoundRect(baseColor, size = Size(baseWidth, size.height), cornerRadius = r)
        }
        val deltaWidth = size.width * deltaFraction
        if (deltaWidth > 0f) {
            val left = baseWidth
            val right = (left + deltaWidth).coerceAtMost(size.width)
            clipRect(left = left, top = 0f, right = right, bottom = size.height) {
                drawRect(deltaColor.copy(alpha = DELTA_FILL_ALPHA), topLeft = Offset(left, 0f), size = Size(right - left, size.height))
                val step = 5.dp.toPx()
                var x = left - size.height
                while (x < right + size.height) {
                    drawLine(
                        color = deltaColor,
                        start = Offset(x, size.height),
                        end = Offset(x + size.height, 0f),
                        strokeWidth = 1.4.dp.toPx(),
                    )
                    x += step
                }
            }
        }
    }
}
