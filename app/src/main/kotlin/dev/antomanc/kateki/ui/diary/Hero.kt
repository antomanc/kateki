package dev.antomanc.kateki.ui.diary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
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
import dev.antomanc.kateki.ui.components.pressScale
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
    onTargetClick: () -> Unit = {},
    /** Opens the macro closer; null (another day than today) leaves the macros untappable. */
    onMacrosClick: (() -> Unit)? = null,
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
                modifier = Modifier.alignBy(LastBaseline),
            )
            Spacer(Modifier.width(10.dp))
            // Wraps rather than clips beside the narrower wide numeral; its last line then sits on
            // the numeral's baseline, so the unit still ends where the figure does.
            Text(
                stringResource(if (summary.remainingKcal < 0) R.string.kcal_over else R.string.kcal_left),
                style = type.small,
                color = colors.inkSecondary,
                maxLines = 2,
                modifier = Modifier.alignBy(LastBaseline).weight(1f, fill = false),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            // The target opens the plan; the row keeps a 48dp touch height around the small text.
            Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .pressScale(onClickLabel = stringResource(R.string.hero_open_plan), onClick = onTargetClick)
                    .testTag("hero_target"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OdometerNumber(summary.consumed.kcal, type.labelMedium, colors.ink)
                Text(" ", style = type.label)
                Text(
                    stringResource(R.string.kcal_of_target, formats.integer(target)),
                    style = type.label,
                    color = colors.inkSecondary,
                    textDecoration = TextDecoration.Underline,
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        InkProgressBar(
            segments = segments,
            selectedMealId = selectedMealId,
            description = stringResource(R.string.bar_description, formats.integer(summary.consumed.kcal), formats.integer(target)),
            onSegmentClick = onSegmentClick,
        )
        // The macros open the closer; nothing marks them at rest.
        val openCloser = stringResource(R.string.hero_open_closer)
        MacroRow(
            consumed = summary.consumed,
            targets = summary.targets,
            labels = macroLabels(),
            modifier =
                Modifier
                    .padding(top = 6.dp)
                    .then(if (onMacrosClick != null) Modifier.pressScale(onClickLabel = openCloser, onClick = onMacrosClick) else Modifier)
                    .testTag("hero_macros"),
        )
    }
}
