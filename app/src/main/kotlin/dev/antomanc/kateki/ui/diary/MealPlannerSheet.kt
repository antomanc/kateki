package dev.antomanc.kateki.ui.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.NutrientIntake
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.after
import dev.antomanc.kateki.core.model.remaining
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.liftInk
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme

internal val PlannerGutter = 22.dp
private const val PLANNING_ALPHA = 0.4f

/**
 * "Programma pasto": the target, the plan with what it leaves of the day, its ingredients (each
 * with an editor and a lock), the products waiting for the next turn, and the composer. The plan
 * scrolls; the log button and the composer stay at the foot of the sheet. While a turn is with
 * the AI ([MealPlannerStatus.Planning]) the plan is dimmed and takes no edits.
 */
@Composable
fun MealPlannerSheetContent(
    summary: DaySummary,
    planner: DayOverlay.MealPlanner,
    isSaved: Boolean,
    listening: Boolean,
    actions: DayActions,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    isToday: Boolean = true,
    toPlate: Boolean = false,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val plan = actions.planner
    val proposal = planner.draft.proposal
    val planning = planner.isPlanning

    Column(modifier.windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime))) {
        // A pending request, an error and a full proposal share the same writing surface.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            PlannerTarget(summary, planner, plan, isToday = isToday, modifier = Modifier.padding(horizontal = PlannerGutter))
            if (planner.draft.isStale && !planning) {
                PlannerAdjustment(planner, summary, plan, Modifier.padding(start = PlannerGutter, end = PlannerGutter, top = 8.dp))
            }
            Column(Modifier.liftInk(planner.status::class)) {
                PlannerStatusLine(planner.status, onOpenSettings, Modifier.padding(start = PlannerGutter, end = PlannerGutter, top = 14.dp))
                if (proposal != null) {
                    Proposal(summary, planner, proposal, plan)
                } else if (planner.status == MealPlannerStatus.Idle) {
                    Text(
                        stringResource(if (isToday) R.string.planner_empty else R.string.planner_empty_day),
                        style = type.small,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(start = PlannerGutter, end = PlannerGutter, top = 16.dp),
                    )
                }
            }
            if (planner.draft.scannedProducts.isNotEmpty()) {
                ScannedProducts(planner, plan, Modifier.padding(top = 18.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        if (proposal != null && proposal.items.isNotEmpty()) {
            PlannerFinalActions(
                isSaved = isSaved,
                enabled = !planning,
                onSave = plan::onPlannerSaveAsPreset,
                onLog = plan::onPlannerLogMeal,
                toPlate = toPlate,
                modifier = Modifier.padding(start = PlannerGutter - 8.dp, end = PlannerGutter, top = 10.dp),
            )
        }
        PlannerComposer(
            planner = planner,
            listening = listening,
            actions = actions,
            modifier = Modifier.padding(start = PlannerGutter, end = PlannerGutter, top = 10.dp, bottom = 14.dp),
        )
    }
}

/** The plan: title, total, what the day keeps after it, the note, and the ingredient rows. */
@Composable
private fun Proposal(
    summary: DaySummary,
    planner: DayOverlay.MealPlanner,
    proposal: MealPlanProposal,
    plan: PlannerActions,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val items = planner.liveItems
    val totals = remember(items) { NutritionCalculator.mealTotals(items) }
    val after = remember(summary, items) { summary.after(items) }
    val intake = remember(items) { NutrientIntake.of(items) }
    val knownShare = remember(items) { NutrientIntake.knownShare(items) }
    val planning = planner.isPlanning
    val letters = macroLetters()

    Column(Modifier.alpha(if (planning) PLANNING_ALPHA else 1f).testTag("planner_proposal")) {
        Text(
            proposal.title,
            style = type.title,
            color = colors.ink,
            modifier = Modifier.padding(start = PlannerGutter, end = PlannerGutter, top = 18.dp).semantics { heading() },
        )
        Row(
            Modifier.fillMaxWidth().padding(start = PlannerGutter, end = PlannerGutter, top = 10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            OdometerNumber(totals.kcal, type.headline, colors.ink, Modifier.alignByBaseline())
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.kcal_unit), style = type.label, color = colors.inkSecondary, modifier = Modifier.alignByBaseline())
            Spacer(Modifier.weight(1f))
            Text(
                buildAnnotatedString { appendMacros(totals, letters, leadingSeparator = false) },
                style = type.label,
                color = colors.inkSecondary,
                modifier = Modifier.alignByBaseline(),
            )
        }
        Text(
            afterLine(after),
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.padding(start = PlannerGutter, end = PlannerGutter, top = 8.dp).testTag("planner_after"),
        )
        MealNutrients(
            intake = intake,
            knownShare = knownShare,
            expanded = planner.showNutrients,
            onToggle = plan::onPlannerToggleNutrients,
            modifier = Modifier.padding(start = PlannerGutter, end = PlannerGutter, top = 6.dp),
        )
        if (proposal.note.isNotBlank()) {
            PlannerNote(proposal.note, Modifier.padding(start = PlannerGutter, end = PlannerGutter, top = 10.dp))
        }
        Box(
            Modifier
                .padding(start = PlannerGutter, end = PlannerGutter, top = 12.dp)
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.hairline),
        )
        if (proposal.items.isEmpty()) {
            Text(
                stringResource(R.string.planner_no_items),
                style = type.small,
                color = colors.inkSecondary,
                modifier = Modifier.padding(horizontal = PlannerGutter, vertical = 14.dp),
            )
        }
        proposal.items.forEachIndexed { index, planned ->
            val item = items[index]
            key(item.id) {
                IngredientRow(
                    item = item,
                    expanded = planner.expandedItem?.itemId == item.id,
                    showDivider = index > 0,
                    enabled = !planning,
                    onClick = { plan.onPlannerItemClick(item.id) },
                    onRemove = { plan.onPlannerRemoveItem(item.id) },
                    onGramsChange = { plan.onPlannerGramsChange(item.id, it) },
                    onGramsSettle = { plan.onPlannerGramsSettle(item.id) },
                    pin = IngredientPin(planned.pinned) { plan.onPlannerTogglePin(item.id) },
                )
            }
        }
    }
}

/** "Dopo questo pasto: 328 kcal rimaste · 14 P · 42 C · 10 F", or how far over the day it goes. */
@Composable
private fun afterLine(after: DaySummary): AnnotatedString {
    val formats = rememberFormats()
    val letters = macroLetters()
    val left = stringResource(R.string.planner_after_left, formats.integer(after.remainingKcal))
    val over = stringResource(R.string.planner_after_over, formats.integer(-after.remainingKcal))
    return buildAnnotatedString {
        if (after.remainingKcal >= 0) {
            append(left)
            appendMacrosUnbroken(after.remaining, letters)
        } else {
            append(over)
        }
    }
}

/** The planner's short reason, set off by a thin rule rather than a box. */
@Composable
private fun PlannerNote(
    note: String,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.rule))
        Spacer(Modifier.width(10.dp))
        Text(note, style = KatekiTheme.type.small, color = colors.inkSecondary, maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * " · 14 P · 42 C · 10 F" (macros at zero or below skipped) that wraps only after a separator: the
 * number keeps its letter, and no line starts with "·".
 */
internal fun AnnotatedString.Builder.appendMacrosUnbroken(
    totals: RoundedNutrients,
    letters: List<Pair<String, Color>>,
) {
    listOf(totals.protein, totals.carbs, totals.fat).zip(letters).forEach { (value, letter) ->
        if (value <= 0) return@forEach
        append("$NO_BREAK· $value$NO_BREAK")
        withStyle(SpanStyle(color = letter.second, fontWeight = FontWeight.Medium)) { append(letter.first) }
    }
}

private const val NO_BREAK = '\u00A0'
