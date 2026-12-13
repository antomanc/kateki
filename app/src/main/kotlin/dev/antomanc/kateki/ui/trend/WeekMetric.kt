package dev.antomanc.kateki.ui.trend

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DayIntake
import dev.antomanc.kateki.core.model.WeeklyIntakeSummary
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

/** Only kcal have a historical daily target. Macro guides are averages, never invented targets. */
internal enum class WeekMetric(
    val label: Int,
    val nameRes: Int,
    val unit: String,
    val value: (DayIntake) -> Int,
    val mean: (WeeklyIntakeSummary) -> Int,
) {
    ENERGY(R.string.kcal_unit, R.string.kcal_unit, "kcal", { it.nutrients.kcal }, { it.avgKcal }),
    PROTEIN(R.string.macro_protein_letter, R.string.macro_protein_name, "g", { it.nutrients.protein }, { it.avgProtein }),
    CARBS(R.string.macro_carbs_letter, R.string.macro_carbs_name, "g", { it.nutrients.carbs }, { it.avgCarbs }),
    FAT(R.string.macro_fat_letter, R.string.macro_fat_name, "g", { it.nutrients.fat }, { it.avgFat }),
    ;

    fun guide(day: DayIntake, summary: WeeklyIntakeSummary): Int = if (this == ENERGY) day.targetKcal else mean(summary)

    @Composable
    fun ink(): Color {
        val colors = KatekiTheme.colors
        return when (this) {
            ENERGY -> colors.ink
            PROTEIN -> colors.protein
            CARBS -> colors.carbs
            FAT -> colors.fat
        }
    }
}

@Composable
internal fun WeekMetricPicker(
    summary: WeeklyIntakeSummary,
    metric: WeekMetric,
    onSelect: (WeekMetric) -> Unit,
    modifier: Modifier = Modifier,
) {
    val type = KatekiTheme.type
    val colors = KatekiTheme.colors
    val formats = rememberFormats()
    val cursor by animateFloatAsState(
        metric.ordinal.toFloat(),
        if (LocalReducedMotion.current) snap() else Motion.ease(280),
        label = "week underline",
    )
    Row(
        modifier.fillMaxWidth().selectableGroup().drawBehind {
            val width = size.width / WeekMetric.entries.size
            val x = (cursor + .5f) * width
            val middle = if (layoutDirection == LayoutDirection.Rtl) size.width - x else x
            val y = size.height - 1.dp.toPx()
            val reach = minOf(16.dp.toPx(), width / 3)
            drawLine(colors.ink, Offset(middle - reach, y), Offset(middle + reach, y), 2.dp.toPx(), StrokeCap.Round)
        },
    ) {
        WeekMetric.entries.forEach { axis ->
            val active = metric == axis
            val label = stringResource(axis.nameRes)
            val avg = if (summary.daysLogged == 0) "—" else formats.integer(axis.mean(summary))
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .pressScale(role = Role.RadioButton, onClickLabel = label) { onSelect(axis) }
                    .testTag("week_axis_${axis.name}")
                    .semantics {
                        contentDescription = if (summary.daysLogged == 0) label else "$label · $avg ${axis.unit}"
                        selected = active
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(axis.label), style = type.labelMedium, color = axis.ink())
                Text(avg, style = type.rowKcal, color = if (active) colors.ink else colors.inkSecondary)
                androidx.compose.foundation.layout
                    .Spacer(Modifier.height(6.dp))
            }
        }
    }
}
