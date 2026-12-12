package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.MealPlanNumbers
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlin.math.abs

private data class Axis(
    val label: String,
    val ink: Color,
    val before: Int,
    val after: Int,
    val goal: Int,
    val tolerance: Double = MealPlanNumbers.MACRO_TOLERANCE_G,
) {
    val hit: Boolean get() = abs(after - goal) <= tolerance
}

/** Only explicit constraints get an axis. The dot travels from the previous result to the preview. */
@Composable
internal fun FitReadout(
    target: MealPlanNumbers,
    before: RoundedNutrients,
    after: RoundedNutrients,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val axes =
        listOfNotNull(
            target.kcal?.let {
                Axis(stringResource(R.string.kcal_unit), colors.ink, before.kcal, after.kcal, it, it * MealPlanNumbers.KCAL_TOLERANCE)
            },
            target.protein?.let { Axis(stringResource(R.string.macro_protein_letter), colors.protein, before.protein, after.protein, it) },
            target.carbs?.let { Axis(stringResource(R.string.macro_carbs_letter), colors.carbs, before.carbs, after.carbs, it) },
            target.fat?.let { Axis(stringResource(R.string.macro_fat_letter), colors.fat, before.fat, after.fat, it) },
        )
    val reduced = LocalReducedMotion.current
    val reveal = remember(before, after) { Animatable(0f) }
    LaunchedEffect(reveal, reduced) {
        if (reduced) reveal.snapTo(1f) else reveal.animateTo(1f, Motion.ease())
    }
    Column(modifier.testTag("fit_readout"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.fit_axes, axes.count { it.hit }, axes.size), style = type.smallMedium, color = colors.ink)
        for (axis in axes) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(axis.label, style = type.labelMedium, color = axis.ink)
                Canvas(Modifier.weight(1f).height(12.dp)) {
                    val peak = maxOf(axis.goal + axis.tolerance, axis.before.toDouble(), axis.after.toDouble(), 1.0)

                    fun point(value: Double) = Offset((size.width * (value / peak)).toFloat().coerceIn(0f, size.width), center.y)
                    drawLine(colors.track, point(0.0), point(peak), 1.dp.toPx())
                    drawLine(colors.rule, point(axis.goal - axis.tolerance), point(axis.goal + axis.tolerance), 6.dp.toPx())
                    val start = point(axis.before.toDouble())
                    val current = point(axis.before + (axis.after - axis.before) * reveal.value.toDouble())
                    drawLine(axis.ink, start, current, 2.dp.toPx())
                    drawCircle(axis.ink, 3.dp.toPx(), current)
                }
                val a = formats.integer(axis.before)
                val b = formats.integer(axis.after)
                Text("$a → $b / ${formats.integer(axis.goal)}", style = type.label, color = colors.ink)
            }
        }
    }
}
