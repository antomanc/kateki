package dev.antomanc.kateki.ui.day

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.ui.components.BarSegment
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.InkProgressBar
import dev.antomanc.kateki.ui.components.MacroRow
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import java.util.Locale
import kotlin.math.abs

/**
 * Frameless hero: what is left as one large numeral with its unit on the baseline, what was
 * eaten right-aligned above the ink bar (with optional quiet Trend marginalia on the left),
 * then the three macros.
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
    showTrend: Boolean = false,
    trendWeightKg: Double? = null,
    hasProposal: Boolean = false,
    onOpenTrend: () -> Unit = {},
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
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showTrend) {
                HeroTrendLink(trendWeightKg, hasProposal, onOpenTrend)
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.End) {
                OdometerNumber(summary.consumed.kcal, type.labelMedium, colors.ink)
                Text(
                    " " + stringResource(R.string.kcal_of_target, formats.integer(target)),
                    style = type.label,
                    color = colors.inkSecondary,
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
        MacroRow(
            consumed = summary.consumed,
            targets = summary.targets,
            labels = macroLabels(),
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun HeroTrendLink(
    trendWeightKg: Double?,
    hasProposal: Boolean,
    onOpenTrend: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val label =
        trendWeightKg?.let { String.format(Locale.getDefault(), "%.1f kg", it) } ?: stringResource(R.string.hero_trend)
    val cd = stringResource(R.string.hero_trend_cd)
    Row(
        Modifier
            .pressScale(onClickLabel = cd, onClick = onOpenTrend)
            .padding(vertical = 4.dp)
            .testTag("hero_trend_button"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(InkIcons.Trend, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(14.dp))
        Text(label, style = type.label, color = colors.inkSecondary, maxLines = 1)
        if (hasProposal) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(colors.accent))
        }
    }
}
