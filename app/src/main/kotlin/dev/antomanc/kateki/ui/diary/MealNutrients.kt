package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutrientIntake
import dev.antomanc.kateki.core.model.NutrientUnit
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import dev.antomanc.kateki.ui.trend.amount
import dev.antomanc.kateki.ui.trend.nutrientGroupName
import dev.antomanc.kateki.ui.trend.nutrientName
import dev.antomanc.kateki.ui.trend.unitSymbol
import kotlin.math.roundToInt

/** The four a label leads with; salt stands in for sodium, as on a European label. */
private val Headline = listOf(Nutrient.FIBER, Nutrient.SUGARS, Nutrient.SATURATED_FAT, Nutrient.SODIUM)
private const val G_PER_MG = 0.001
private const val PERCENT = 100
private const val QUARTER_TURN = 90f

/** Keeps "Sale 1,2 g" on one line, so the summary wraps only between nutrients. */
private const val NBSP = '\u00A0'

/**
 * The meal's nutrients beyond the macros: one quiet line (fibre, sugars, saturated fat, salt)
 * that unfolds into every nutrient the meal's foods report, grouped, with how much of the meal's
 * energy the tables cover. Shows nothing when no item reports any.
 */
@Composable
internal fun MealNutrients(
    intake: NutrientIntake,
    knownShare: Double,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (intake.amounts.isEmpty()) return
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val toggleLabel = stringResource(if (expanded) R.string.meal_nutrients_hide else R.string.meal_nutrients_show)
    val summary =
        Headline.mapNotNull { nutrient ->
            val value = intake[nutrient] ?: return@mapNotNull null
            if (nutrient == Nutrient.SODIUM) {
                stringResource(R.string.nutrient_salt) + NBSP +
                    formats.amount(value * Nutrient.SALT_PER_SODIUM * G_PER_MG) + NBSP + unitSymbol(NutrientUnit.G)
            } else {
                val name =
                    if (nutrient ==
                        Nutrient.SATURATED_FAT
                    ) {
                        stringResource(R.string.nutrient_saturated_fat_short)
                    } else {
                        nutrientName(nutrient)
                    }
                name.replace(' ', NBSP) + NBSP + formats.amount(value) + NBSP + unitSymbol(nutrient.unit)
            }
        }
    val turn by animateFloatAsState(if (expanded) QUARTER_TURN else 0f, Motion.settle(), label = "nutrients_chevron")

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp)
                .pressScale(onClickLabel = toggleLabel, onClick = onToggle)
                .semantics(mergeDescendants = true) { contentDescription = toggleLabel }
                .testTag("meal_nutrients"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Open, the list below says it all: the line just offers to close it. Closed, the
            // separator clings to the item before it, so a wrapped line never starts with "·".
            Text(
                if (expanded) toggleLabel else summary.ifEmpty { listOf(toggleLabel) }.joinToString("$NBSP· "),
                style = type.label,
                color = colors.inkSecondary,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(14.dp).rotate(turn))
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
            exit = fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
        ) {
            NutrientList(intake, knownShare)
        }
    }
}

@Composable
private fun NutrientList(
    intake: NutrientIntake,
    knownShare: Double,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val groups = Nutrient.entries.filter { it in intake.amounts }.groupBy { it.group }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        groups.entries.forEachIndexed { index, (group, nutrients) ->
            if (index > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .height(1.dp)
                        .background(colors.hairline),
                )
            }
            Text(
                nutrientGroupName(group),
                style = type.small,
                color = colors.ink,
                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
            )
            nutrients.forEach { nutrient ->
                Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(nutrientName(nutrient), style = type.small, color = colors.inkSecondary, modifier = Modifier.weight(1f))
                    Text(
                        formats.amount(intake.getValue(nutrient)) + " " + unitSymbol(nutrient.unit),
                        style = type.label,
                        color = colors.ink,
                    )
                }
            }
        }
        if (knownShare < 1.0) {
            Text(
                stringResource(R.string.meal_nutrients_coverage, (knownShare * PERCENT).roundToInt()),
                style = type.small,
                color = colors.inkSecondary,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

private fun NutrientIntake.getValue(nutrient: Nutrient): Double = amounts.getValue(nutrient)
