package dev.antomanc.kateki.ui.day

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.ui.components.BarSegment
import dev.antomanc.kateki.ui.components.InkProgressBar
import dev.antomanc.kateki.ui.components.MacroRow
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlin.math.abs

/**
 * Frameless hero: what is left as one large numeral with its unit on the baseline, what was
 * eaten right-aligned above the ink bar, then the three macros.
 */
@Composable
fun Hero(
    summary: DaySummary,
    meals: ImmutableList<Meal>,
    selectedMealId: Long?,
    wide: Boolean,
    gutter: Dp,
    onSegmentClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val target = summary.targets.kcal
    val segments =
        meals
            .filter { it.status == MealStatus.READY }
            .map { BarSegment(it.id, if (target > 0) it.totalKcalRounded.toFloat() / target else 0f) }
            .toImmutableList()
    Column(modifier.fillMaxWidth().padding(start = gutter, end = gutter, top = 8.dp, bottom = 12.dp)) {
        Row {
            OdometerNumber(
                value = abs(summary.remainingKcal),
                style = if (wide) type.displayWide else type.display,
                color = colors.ink,
                modifier = Modifier.alignByBaseline(),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(if (summary.remainingKcal < 0) R.string.kcal_over else R.string.kcal_left),
                style = type.small,
                color = colors.inkSecondary,
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
            OdometerNumber(summary.consumed.kcal, type.labelMedium, colors.ink)
            Text(" " + stringResource(R.string.kcal_of_target, formats.integer(target)), style = type.label, color = colors.inkSecondary)
        }
        Spacer(Modifier.height(2.dp))
        InkProgressBar(
            segments = segments,
            selectedMealId = selectedMealId,
            description = stringResource(R.string.bar_description, formats.integer(summary.consumed.kcal), formats.integer(target)),
            onSegmentClick = onSegmentClick,
        )
        MacroRow(
            consumed = summary.consumed,
            targets = summary.targets,
            labels = macroLabels(),
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
