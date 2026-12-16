package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.GuardrailLevel
import dev.antomanc.kateki.ui.components.DayDots
import dev.antomanc.kateki.ui.components.DietBreakGlyph
import dev.antomanc.kateki.ui.components.MarginNote
import dev.antomanc.kateki.ui.components.MarginNoteModel
import dev.antomanc.kateki.ui.format.glycogenRange
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.shared.pigmentMacroLetters
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.persistentListOf

private val BreakDurationOptions = persistentListOf(1, 2)

/** Starting a diet break on a cut, or extending / ending the one currently running. */
@Composable
internal fun DietBreakSheet(
    draft: DietBreakDraft,
    flows: PhaseFlowActions,
    modifier: Modifier = Modifier,
) {
    FlowPage("diet_break_sheet", modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DietBreakGlyph(Modifier.padding(end = 12.dp))
            Text(
                stringResource(R.string.diet_break_title),
                style = KatekiTheme.type.titleItalic,
                color = KatekiTheme.colors.ink,
                modifier = Modifier.semantics { heading() },
            )
        }
        when (draft) {
            is DietBreakDraft.Planning -> PlanningBreak(draft, flows)
            is DietBreakDraft.Running -> RunningBreak(draft, flows)
        }
    }
}

@Composable
private fun PlanningBreak(
    draft: DietBreakDraft.Planning,
    flows: PhaseFlowActions,
) {
    val formats = rememberFormats()
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val deltaKcal = draft.targets.kcal - draft.cutTargets.kcal
    val deltaCarbs = draft.targets.carbs - draft.cutTargets.carbs
    Column(Modifier.padding(top = 12.dp).testTag("diet_break_planning")) {
        FieldLabel(stringResource(R.string.diet_break_duration))
        OptionPills(
            options = BreakDurationOptions,
            selected = draft.weeks,
            label = { pluralStringResource(R.plurals.weeks, it, it) },
            onSelect = flows::onDietBreakWeeksChange,
            tagPrefix = "diet_break_weeks",
        )
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(
                R.string.diet_break_kcal_jump,
                formats.integer(draft.cutTargets.kcal),
                formats.integer(draft.targets.kcal),
                signedKcal(deltaKcal, formats),
            ),
            style = type.title,
            color = colors.ink,
        )
        Text(
            pigmentMacroLetters(macrosLine(draft.targets)),
            style = type.macro,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (deltaCarbs > 0) {
            Hint(stringResource(R.string.diet_break_carbs_note, deltaCarbs), Modifier.padding(top = 4.dp))
        }
        MarginNote(
            MarginNoteModel(
                level = GuardrailLevel.ADVISORY,
                title = stringResource(R.string.diet_break_glycogen_title, glycogenRange()),
                body = stringResource(R.string.diet_break_glycogen_body),
            ),
            Modifier.padding(top = 16.dp),
        )
        Hint(
            stringResource(R.string.diet_break_resume_note, unbroken(formats.dayMonth(draft.resumeDate))),
            Modifier.padding(top = 14.dp),
        )
        Spacer(Modifier.height(22.dp))
        WideInkButton(stringResource(R.string.diet_break_start), "diet_break_confirm", flows::onStartDietBreak)
    }
}

@Composable
private fun RunningBreak(
    draft: DietBreakDraft.Running,
    flows: PhaseFlowActions,
) {
    val formats = rememberFormats()
    val elapsed = draft.dietBreak.actualDays(draft.today)
    val total = draft.dietBreak.plannedDays
    val remaining = draft.dietBreak.remainingDays(draft.today)
    Column(Modifier.padding(top = 14.dp).testTag("diet_break_running")) {
        Text(
            stringResource(R.string.diet_break_progress, elapsed, total),
            style = KatekiTheme.type.title,
            color = KatekiTheme.colors.ink,
        )
        DayDots(
            completedDays = elapsed,
            totalDays = total,
            description = stringResource(R.string.diet_break_progress, elapsed, total),
            modifier = Modifier.padding(top = 10.dp),
        )
        Hint(
            stringResource(
                R.string.diet_break_running_note,
                pluralStringResource(R.plurals.days, remaining, remaining),
                unbroken(formats.dayMonth(draft.dietBreak.plannedEndDate)),
            ),
            Modifier.padding(top = 12.dp),
        )
        Spacer(Modifier.height(22.dp))
        WideInkButton(stringResource(R.string.diet_break_end_now), "diet_break_end", flows::onEndDietBreak)
        Spacer(Modifier.height(10.dp))
        WideInkButton(
            stringResource(R.string.diet_break_extend),
            "diet_break_extend",
            flows::onExtendDietBreak,
            primary = false,
        )
    }
}
