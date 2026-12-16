package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.GuardrailLevel
import dev.antomanc.kateki.core.model.MacroContext
import dev.antomanc.kateki.core.model.MacroPlanner
import dev.antomanc.kateki.core.model.PhaseEngine
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseProjection
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PhaseTrajectoryPoint
import dev.antomanc.kateki.ui.components.MarginNote
import dev.antomanc.kateki.ui.components.MarginNoteModel
import dev.antomanc.kateki.ui.components.PhaseGlyph
import dev.antomanc.kateki.ui.components.PhaseTrajectoryChart
import dev.antomanc.kateki.ui.components.StepBack
import dev.antomanc.kateki.ui.components.StepSheet
import dev.antomanc.kateki.ui.components.TrajectoryChartData
import dev.antomanc.kateki.ui.components.TrajectoryChartLabels
import dev.antomanc.kateki.ui.components.TwoColumnStepLayout
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.format.weightString
import dev.antomanc.kateki.ui.shared.pigmentMacroLetters
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

private const val SETUP_STEPS = 3

/** Weeks at the start of an inverse cut that may sit under resting energy with only a note. */
private const val EARLY_WEEKS = 4

/** Phase Setup: `Scegli → Imposta → Anteprima`, with the live trajectory beside the controls on the inner display. */
@Composable
internal fun PhaseSetupSheet(
    setup: PlanFlowOverlay.Setup,
    plan: PlanUiState,
    actions: PlanActions,
    modifier: Modifier = Modifier,
) {
    val flows = actions.phases
    val step =
        when (setup.state) {
            is PhaseSetupState.Choosing -> 1
            is PhaseSetupState.Configuring -> 2
            is PhaseSetupState.Previewing -> 3
        }
    FlowPage("phase_setup", modifier) {
        StepSheet(
            title = stringResource(R.string.setup_title),
            step = step,
            stepCount = SETUP_STEPS,
            back = StepBack(stringResource(R.string.flow_back), flows::onFlowBack),
        ) { shown ->
            when (val state = setup.state) {
                is PhaseSetupState.Choosing -> if (shown == 1) ChooseStep(state, setup.context, flows::onPickStrategy)
                is PhaseSetupState.Configuring -> if (shown == 2) ConfigureStep(state, setup.context, plan, actions)
                is PhaseSetupState.Previewing -> if (shown == 3) PreviewStep(state, setup.context, plan, flows)
            }
        }
    }
}

/** Step 1: the six strategies with their glyphs, one marked `CONSIGLIATO`. */
@Composable
private fun ChooseStep(
    state: PhaseSetupState.Choosing,
    context: SetupContext,
    onPick: (PhaseStrategy) -> Unit,
) {
    val recommended = stringResource(R.string.setup_recommended)
    Column(Modifier.padding(top = 8.dp).selectableGroup()) {
        Text(stringResource(R.string.setup_choose_title), style = KatekiTheme.type.small, color = KatekiTheme.colors.inkSecondary)
        PhaseStrategy.entries.forEachIndexed { index, strategy ->
            if (index > 0) Hairline()
            val name = phaseName(strategy)
            RadioRow(
                title = name,
                body = phaseDescription(strategy),
                selected = state.previous?.strategy == strategy,
                tag = "setup_strategy_${strategy.name.lowercase()}",
                onSelect = { onPick(strategy) },
                badge = recommended.takeIf { strategy == context.recommended },
                leading = { PhaseGlyph(strategy) },
            )
        }
    }
}

/** Step 2: the strategy's controls, the curve live beside (or above) them. */
@Composable
private fun ConfigureStep(
    state: PhaseSetupState.Configuring,
    context: SetupContext,
    plan: PlanUiState,
    actions: PlanActions,
) {
    val flows = actions.phases
    val focus = LocalFocusManager.current
    Column(Modifier.padding(top = 8.dp)) {
        TwoColumnStepLayout(
            controls = {
                Column {
                    SetupControls(state.draft, state.projection, plan, actions)
                    Spacer(Modifier.height(20.dp))
                    if (!state.draft.isValid) Hint(stringResource(R.string.setup_invalid), Modifier.padding(bottom = 10.dp), warning = true)
                    WideInkButton(stringResource(R.string.setup_next), "setup_next", {
                        focus.clearFocus()
                        flows.onSetupNext()
                    }, enabled = state.draft.isValid)
                }
            },
            preview = {
                TrajectoryPreview(state.draft, state.projection, state.selectedWeek, context, flows::onSelectWeek)
            },
        )
    }
}

/** Step 3: the whole phase, its numbers, and the start. */
@Composable
private fun PreviewStep(
    state: PhaseSetupState.Previewing,
    context: SetupContext,
    plan: PlanUiState,
    flows: PhaseFlowActions,
) {
    val formats = rememberFormats()
    val projection = state.projection
    val active = projection.points.filterNot { it.isMaintenanceTail }
    Column(Modifier.padding(top = 8.dp).testTag("setup_preview")) {
        Text(phaseName(state.draft.strategy), style = KatekiTheme.type.title, color = KatekiTheme.colors.ink)
        Text(
            durationLine(projection),
            style = KatekiTheme.type.small,
            color = KatekiTheme.colors.ink,
            modifier = Modifier.padding(top = 4.dp),
        )
        val first = active.firstOrNull()
        val last = active.lastOrNull()
        if (first != null && last != null) {
            val line =
                if (state.draft.kind == PhaseKind.MAINTAIN || first.targetKcal == last.targetKcal) {
                    stringResource(R.string.setup_kcal_flat, formats.integer(first.targetKcal))
                } else {
                    stringResource(R.string.setup_kcal_range, formats.integer(first.targetKcal), formats.integer(last.targetKcal))
                }
            Hint(line, Modifier.padding(top = 2.dp))
        }
        Spacer(Modifier.height(14.dp))
        TrajectoryPreview(state.draft, projection, state.selectedWeek, context, flows::onSelectWeek)
        if (active.any { it.isUnderBmr && it.weekIndex < EARLY_WEEKS }) {
            MarginNote(
                MarginNoteModel(GuardrailLevel.INFO, stringResource(R.string.setup_under_bmr)),
                Modifier.padding(top = 12.dp),
            )
        }
        first?.let { point ->
            val macros =
                MacroPlanner.recommendedMacros(
                    point.targetKcal,
                    MacroContext(state.draft.kind, state.draft.startWeightKg, context.start.profile, plan.settings.macroStyle),
                )
            FieldLabel(stringResource(R.string.setup_macros, kindBadge(state.draft.kind)))
            Text(pigmentMacroLetters(macrosLine(macros)), style = KatekiTheme.type.macro, color = KatekiTheme.colors.inkSecondary)
        }
        Spacer(Modifier.height(24.dp))
        val today = context.start.date
        WideInkButton(stringResource(R.string.setup_start_today), "setup_start_today", { flows.onStartPhase(today) })
        if (today.dayOfWeek != context.checkInDay) {
            val next = today.with(TemporalAdjusters.next(context.checkInDay))
            Spacer(Modifier.height(10.dp))
            WideInkButton(
                stringResource(R.string.setup_start_on, formats.weekday(next).lowercase()),
                "setup_start_check_in_day",
                { flows.onStartPhase(next) },
                primary = false,
            )
        }
    }
}

/** "~14 weeks · arriving around 12 Mar", or "More than 40 weeks" when the end is beyond the horizon. */
@Composable
private fun durationLine(projection: PhaseProjection): String {
    val formats = rememberFormats()
    val end = projection.endDate ?: return stringResource(R.string.setup_open_ended, projection.totalWeeks)
    val weeks = pluralStringResource(R.plurals.weeks, projection.totalWeeks, projection.totalWeeks)
    return stringResource(R.string.setup_duration, weeks, unbroken(formats.dayMonth(end)))
}

/** The dual-lane chart with the picked week's figures above it. */
@Composable
internal fun TrajectoryPreview(
    draft: PhaseSetupDraft,
    projection: PhaseProjection,
    selectedWeek: Int?,
    context: SetupContext,
    onSelectWeek: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val formats = rememberFormats()
    val points = projection.points
    val shown = points.getOrNull(selectedWeek ?: 0)
    Column(modifier) {
        shown?.let { WeekReadout(it) }
        val band =
            if (draft.kind == PhaseKind.MAINTAIN) {
                PhaseEngine.maintenanceBand(draft.toPhase(PREVIEW_ID, context.start.date, context.start.tdeeKcal))?.let {
                    it.lowKg to
                        it.highKg
                }
            } else {
                null
            }
        PhaseTrajectoryChart(
            data =
                TrajectoryChartData(
                    points = points.toImmutableList(),
                    targetWeightKg = draft.targetWeightKg.takeIf { draft.kind != PhaseKind.MAINTAIN },
                    maintenanceBand = band,
                ),
            labels =
                TrajectoryChartLabels(
                    bmrTag = stringResource(R.string.setup_bmr_tag),
                    contentDescription =
                        weightString(
                            R.string.setup_chart_cd,
                            phaseName(draft.strategy),
                            projection.totalWeeks,
                            points.lastOrNull()?.let { formats.mass(it.projectedWeightKg) }.orEmpty(),
                        ),
                ),
            selectedWeek = selectedWeek,
            onSelectWeek = onSelectWeek,
            modifier = Modifier.padding(top = 8.dp).testTag("setup_chart"),
        )
    }
}

private const val PREVIEW_ID = "preview"

/** "Week 3 · 1,990 kcal · 0.82 %/wk · 75.1 kg". */
@Composable
private fun WeekReadout(point: PhaseTrajectoryPoint) {
    val formats = rememberFormats()
    val text =
        weightString(
            R.string.setup_week_readout,
            point.weekIndex + 1,
            formats.integer(point.targetKcal),
            formats.decimal2(point.ratePct),
            formats.mass(point.projectedWeightKg),
        )
    Text(text, style = KatekiTheme.type.label, color = KatekiTheme.colors.inkSecondary, modifier = Modifier.testTag("setup_week_readout"))
}

/** The first day of the next check-in week after [today], for `Inizia lunedì`. */
internal fun nextCheckInDay(
    today: LocalDate,
    context: SetupContext,
): LocalDate = today.with(TemporalAdjusters.next(context.checkInDay))
