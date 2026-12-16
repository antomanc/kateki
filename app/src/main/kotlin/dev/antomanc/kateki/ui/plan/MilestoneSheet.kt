package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.GuardrailLevel
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.ui.components.HankoSeal
import dev.antomanc.kateki.ui.components.LedgerRow
import dev.antomanc.kateki.ui.components.LedgerTable
import dev.antomanc.kateki.ui.components.MarginNote
import dev.antomanc.kateki.ui.components.MarginNoteModel
import dev.antomanc.kateki.ui.components.PhaseGlyph
import dev.antomanc.kateki.ui.components.PhaseTrajectoryChart
import dev.antomanc.kateki.ui.components.StepBack
import dev.antomanc.kateki.ui.components.StepSheet
import dev.antomanc.kateki.ui.components.TrajectoryChartData
import dev.antomanc.kateki.ui.components.TrajectoryChartLabels
import dev.antomanc.kateki.ui.format.glycogenRange
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.format.weightString
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.toImmutableList

private const val MILESTONE_STEPS = 2

/** Phase completion ritual: Step 1 `Traguardo` (seal + curve + ledger), Step 2 `Cosa viene ora`. */
@Composable
internal fun MilestoneSheet(
    overlay: PlanFlowOverlay.Milestone,
    flows: PhaseFlowActions,
    modifier: Modifier = Modifier,
) {
    val step = if (overlay.state is MilestoneState.Recap) 1 else 2
    FlowPage("milestone_sheet", modifier) {
        StepSheet(
            title = stringResource(R.string.milestone_title),
            step = step,
            stepCount = MILESTONE_STEPS,
            back = StepBack(stringResource(R.string.flow_back), flows::onFlowBack),
        ) { shown ->
            when (val state = overlay.state) {
                is MilestoneState.Recap -> if (shown == 1) RecapStep(state, flows)
                is MilestoneState.NextPhase -> if (shown == 2) NextPhaseStep(state, flows)
            }
        }
    }
}

@Composable
private fun RecapStep(
    state: MilestoneState.Recap,
    flows: PhaseFlowActions,
) {
    val formats = rememberFormats()
    val phase = state.phase
    val closure = state.closure
    val startKg = phase.startWeightKg
    val endKg = closure.endWeightKg
    val deltaKg = if (startKg != null && endKg != null) endKg - startKg else null
    val weeks = state.trajectory.totalWeeks.coerceAtLeast(1)
    Column(Modifier.padding(top = 8.dp).testTag("milestone_recap")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(phaseName(phase.strategy), style = KatekiTheme.type.title, color = KatekiTheme.colors.ink)
                deltaKg?.let { kgDelta ->
                    Text(
                        weightString(
                            R.string.milestone_headline,
                            signedKg(kgDelta, formats),
                            pluralStringResource(R.plurals.weeks, weeks, weeks),
                        ),
                        style = KatekiTheme.type.small,
                        color = KatekiTheme.colors.inkSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            HankoSeal(contentDescription = stringResource(R.string.milestone_seal_cd))
        }
        if (state.trajectory.points.size >= 2) {
            Spacer(Modifier.height(14.dp))
            PhaseTrajectoryChart(
                data =
                    TrajectoryChartData(
                        points = state.trajectory.points.toImmutableList(),
                        targetWeightKg = phase.targetWeightKg,
                    ),
                labels =
                    TrajectoryChartLabels(
                        bmrTag = stringResource(R.string.setup_bmr_tag),
                        contentDescription = stringResource(R.string.milestone_chart_cd, phaseName(phase.strategy)),
                    ),
                selectedWeek = null,
                onSelectWeek = {},
            )
        }
        Spacer(Modifier.height(14.dp))
        LedgerTable(rows = recapRows(state).toImmutableList())
        Spacer(Modifier.height(24.dp))
        WideInkButton(stringResource(R.string.milestone_continue), "milestone_next", flows::onMilestoneNext)
    }
}

@Composable
private fun recapRows(state: MilestoneState.Recap): List<LedgerRow> {
    val formats = rememberFormats()
    val phase = state.phase
    val closure = state.closure
    val rows = mutableListOf<LedgerRow>()
    val startKg = phase.startWeightKg
    val endKg = closure.endWeightKg
    if (startKg != null && endKg != null) {
        rows +=
            LedgerRow(
                label = stringResource(R.string.milestone_row_weight),
                value = "${kg1(startKg, formats)} → ${kg1(endKg, formats)} ${formats.units.weight.symbol}",
            )
    }
    closure.avgAdherencePct?.let { pct ->
        rows += LedgerRow(label = stringResource(R.string.milestone_row_adherence), value = "$pct%")
    }
    if (phase.dietBreaks.isNotEmpty()) {
        rows += LedgerRow(label = stringResource(R.string.milestone_row_breaks), value = phase.dietBreaks.size.toString())
    }
    closure.avgKcal?.let { kcal ->
        rows +=
            LedgerRow(
                label = stringResource(R.string.milestone_row_avg_kcal),
                value = stringResource(R.string.unit_kcal, formats.integer(kcal)),
            )
    }
    val startTdee = phase.startTdeeKcal
    val endTdee = closure.endTdeeKcal
    if (startTdee != null && endTdee != null) {
        rows +=
            LedgerRow(
                label = stringResource(R.string.milestone_row_tdee),
                value = "${formats.integer(startTdee)} → ${formats.integer(endTdee)}",
            )
    }
    return rows
}

@Composable
private fun NextPhaseStep(
    state: MilestoneState.NextPhase,
    flows: PhaseFlowActions,
) {
    val choices = NextPhaseChoice.after(state.completed.kind)
    val recommended = stringResource(R.string.setup_recommended)
    Column(Modifier.padding(top = 8.dp).testTag("milestone_next_phase")) {
        StepHeading(stringResource(R.string.milestone_next_title))
        Column(Modifier.selectableGroup()) {
            choices.forEachIndexed { index, choice ->
                if (index > 0) Hairline()
                val strategy = choice.strategy
                RadioRow(
                    title = nextPhaseLabel(choice),
                    body = nextPhaseDescription(choice),
                    selected = state.selected == choice,
                    tag = "milestone_choice_${choice.name.lowercase()}",
                    onSelect = { flows.onNextPhaseChoice(choice) },
                    badge = recommended.takeIf { index == 0 },
                    leading = strategy?.let { { PhaseGlyph(it) } },
                )
            }
        }
        if (state.completed.kind == PhaseKind.CUT) {
            MarginNote(
                MarginNoteModel(
                    level = GuardrailLevel.INFO,
                    body = stringResource(R.string.milestone_glycogen_note, glycogenRange()),
                ),
                Modifier.padding(top = 12.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        WideInkButton(stringResource(R.string.milestone_finish), "milestone_finish", flows::onFinishMilestone)
    }
}

@Composable
private fun nextPhaseDescription(choice: NextPhaseChoice): String =
    when (choice) {
        NextPhaseChoice.MAINTENANCE -> stringResource(R.string.milestone_next_maintenance_body)
        NextPhaseChoice.LEAN_BULK -> stringResource(R.string.phase_lean_bulk_body)
        NextPhaseChoice.CUT -> stringResource(R.string.phase_inverse_cut_body)
        NextPhaseChoice.LATER -> stringResource(R.string.milestone_next_later_body)
    }
