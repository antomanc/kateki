package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.aim
import dev.antomanc.kateki.core.model.fitPortions
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

/** For a different target, offer a reversible preview before spending a provider call. */
@Composable
internal fun PlannerAdjustment(
    planner: DayOverlay.MealPlanner,
    summary: DaySummary,
    actions: PlannerActions,
    modifier: Modifier = Modifier,
) {
    val draft = planner.withQuantityCommitted().draft
    val current = draft.proposal ?: return
    val fit = remember(current, draft.target, summary) { current.fitPortions(draft.target.aim(summary).required) }
    if (fit == null) {
        StaleTarget(actions::onPlannerRecalculate, modifier)
        return
    }

    var expanded by remember(current, draft.target, fit) { mutableStateOf(false) }
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val resize = if (LocalReducedMotion.current) Modifier else Modifier.animateContentSize(Motion.settle())
    Column(modifier.fillMaxWidth().then(resize)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .pressScale { expanded = !expanded }
                .testTag("planner_fit"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.planner_fit), style = type.small, color = colors.ink, modifier = Modifier.weight(1f))
            Text(
                "${formats.integer(current.totals.kcal)} → ${formats.integer(fit.totals.kcal)} kcal",
                style = type.labelMedium,
                color = colors.ink,
            )
            Icon(InkIcons.ChevronRight, null, Modifier.size(14.dp).rotate(if (expanded) -90f else 90f), tint = colors.inkSecondary)
        }
        if (expanded) {
            FitReadout(draft.target.aim(summary).required, current.totals, fit.totals)
            FitChanges(current, fit)
            InkButton(
                stringResource(R.string.planner_fit_use),
                { actions.onPlannerFit(fit) },
                Modifier.fillMaxWidth().testTag("planner_apply_fit"),
                kind = InkButtonKind.SECONDARY,
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.planner_stale), style = type.small, color = colors.inkSecondary, modifier = Modifier.weight(1f))
            InkButton(
                stringResource(R.string.planner_fit_ai),
                actions::onPlannerRecalculate,
                Modifier.testTag("planner_recalculate"),
                kind = InkButtonKind.TEXT,
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
    }
}

@Composable
private fun FitChanges(current: MealPlanProposal, fit: MealPlanProposal) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val totals = fit.totals
    Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.plan_macros, totals.protein, totals.carbs, totals.fat), style = type.labelMedium, color = colors.ink)
        fit.items.forEachIndexed { index, after ->
            val before = current.items[index].item
            if (before.grams != after.item.grams) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(before.name, style = type.small, color = colors.inkSecondary, modifier = Modifier.weight(1f))
                    Text(
                        "${formats.decimal2(formats.units.food.display(before.grams))} → ${formats.portion(after.item.grams)}",
                        style = type.label,
                        color = colors.ink,
                    )
                }
            }
        }
        Text(stringResource(R.string.planner_fit_note), style = type.small, color = colors.inkSecondary)
    }
}
