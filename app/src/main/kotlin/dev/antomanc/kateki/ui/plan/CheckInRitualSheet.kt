package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.CheckInAlternative
import dev.antomanc.kateki.core.model.CheckInHoldReason
import dev.antomanc.kateki.core.model.CheckInLedger
import dev.antomanc.kateki.core.model.CycleStatus
import dev.antomanc.kateki.core.model.Guardrail
import dev.antomanc.kateki.core.model.GuardrailAction
import dev.antomanc.kateki.core.model.PhaseCheckInPlan
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.SignalLevel
import dev.antomanc.kateki.ui.components.LedgerRow
import dev.antomanc.kateki.ui.components.LedgerTable
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.StepBack
import dev.antomanc.kateki.ui.components.StepSheet
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.format.weightString
import dev.antomanc.kateki.ui.shared.pigmentMacroLetters
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.toImmutableList

private const val CHECK_IN_STEPS = 3
private const val DAYS_IN_WEEK = 7

/**
 * The weekly check-in ritual in three calm steps (~30 s):
 * 1. `Come è andata?` (optional signals, unselected by default, skippable)
 * 2. `Il conto` (transparent ledger of TDEE, rate, inverse-cut taper, adherence)
 * 3. `La proposta` (odometer roll + primary action + guardrail alternatives)
 */
@Composable
internal fun CheckInRitualSheet(
    overlay: PlanFlowOverlay.CheckIn,
    plan: PlanUiState,
    flows: PhaseFlowActions,
    modifier: Modifier = Modifier,
) {
    val step =
        when (overlay.state) {
            is CheckInRitualState.Signals -> 1
            is CheckInRitualState.Ledger -> 2
            is CheckInRitualState.Proposal -> 3
        }
    FlowPage("check_in_ritual", modifier) {
        StepSheet(
            title = stringResource(R.string.checkin_title),
            step = step,
            stepCount = CHECK_IN_STEPS,
            back = StepBack(stringResource(R.string.flow_back), flows::onFlowBack),
        ) { shown ->
            when (val state = overlay.state) {
                is CheckInRitualState.Signals -> if (shown == 1) SignalsStep(state.biofeedback, plan, flows)
                is CheckInRitualState.Ledger -> if (shown == 2) LedgerStep(state.plan, flows)
                is CheckInRitualState.Proposal -> if (shown == 3) ProposalStep(state, plan, flows)
            }
        }
    }
}

@Composable
private fun SignalsStep(
    biofeedback: Biofeedback,
    plan: PlanUiState,
    flows: PhaseFlowActions,
) {
    val showCycle = plan.settings.profile.sex == Sex.FEMALE
    val levels = listOf(SignalLevel.LOW, SignalLevel.MODERATE, SignalLevel.GOOD).toImmutableList()
    Column(Modifier.padding(top = 8.dp).testTag("checkin_signals")) {
        StepHeading(stringResource(R.string.checkin_signals_title))
        Hint(stringResource(R.string.checkin_signals_body))
        FieldLabel(stringResource(R.string.signal_energy))
        OptionPills(
            options = levels,
            selected = biofeedback.energy,
            label = { signalLabel(it) },
            onSelect = { flows.onBiofeedbackChange(biofeedback.copy(energy = toggle(biofeedback.energy, it))) },
            tagPrefix = "signal_energy",
        )
        FieldLabel(stringResource(R.string.signal_sleep))
        OptionPills(
            options = levels,
            selected = biofeedback.sleep,
            label = { signalLabel(it) },
            onSelect = { flows.onBiofeedbackChange(biofeedback.copy(sleep = toggle(biofeedback.sleep, it))) },
            tagPrefix = "signal_sleep",
        )
        FieldLabel(stringResource(R.string.signal_hunger))
        OptionPills(
            options = levels,
            selected = biofeedback.hunger,
            label = { hungerLabel(it) },
            onSelect = { flows.onBiofeedbackChange(biofeedback.copy(hunger = toggle(biofeedback.hunger, it))) },
            tagPrefix = "signal_hunger",
        )
        FieldLabel(stringResource(R.string.signal_training))
        OptionPills(
            options = levels,
            selected = biofeedback.training,
            label = { trainingSignalLabel(it) },
            onSelect = { flows.onBiofeedbackChange(biofeedback.copy(training = toggle(biofeedback.training, it))) },
            tagPrefix = "signal_training",
        )
        if (showCycle) {
            FieldLabel(stringResource(R.string.signal_cycle))
            OptionPills(
                options = CycleStatus.entries.toImmutableList(),
                selected = biofeedback.cycle,
                label = { cycleLabel(it) },
                onSelect = { flows.onBiofeedbackChange(biofeedback.copy(cycle = toggle(biofeedback.cycle, it))) },
                tagPrefix = "signal_cycle",
            )
        }
        Spacer(Modifier.height(22.dp))
        WideInkButton(stringResource(R.string.onboarding_next), "checkin_signals_next", flows::onCheckInNext)
        Spacer(Modifier.height(6.dp))
        TextAction(
            label = stringResource(R.string.checkin_signals_skip),
            tag = "checkin_signals_skip",
            onClick = flows::onSkipSignals,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

@Composable
private fun LedgerStep(
    plan: PhaseCheckInPlan,
    flows: PhaseFlowActions,
) {
    val formats = rememberFormats()
    val ledger = plan.ledger
    Column(Modifier.padding(top = 8.dp).testTag("checkin_ledger")) {
        StepHeading(stringResource(R.string.checkin_ledger_title))
        ledger.actualWeeklyKg?.let { actual ->
            Hint(
                weightString(
                    R.string.checkin_ledger_summary,
                    signedKg(actual, formats),
                    signedKg(ledger.expectedWeeklyKg, formats),
                ),
                Modifier.padding(bottom = 14.dp),
            )
        }
        LedgerTable(
            rows = ledgerRows(ledger).toImmutableList(),
            totalRow =
                LedgerRow(
                    label = stringResource(R.string.checkin_ledger_total),
                    value = formats.integer(ledger.targetKcal),
                    delta = signedKcal(ledger.deltaKcal, formats),
                ),
        )
        ledgerNote(ledger)?.let { note ->
            Hint(note, Modifier.padding(top = 10.dp))
        }
        Spacer(Modifier.height(24.dp))
        WideInkButton(stringResource(R.string.onboarding_next), "checkin_ledger_next", flows::onCheckInNext)
    }
}

@Composable
private fun ledgerNote(ledger: CheckInLedger): String? =
    when {
        ledger.holdReason == CheckInHoldReason.HIGH_INTAKE_WEEK -> {
            stringResource(R.string.checkin_ledger_held_high_intake)
        }

        ledger.holdReason == CheckInHoldReason.INCOMPLETE_WEEK -> {
            stringResource(R.string.checkin_ledger_held_incomplete, ledger.completeDays)
        }

        ledger.isCapped -> {
            stringResource(R.string.checkin_ledger_capped)
        }

        ledger.isHighIntakeWeek -> {
            stringResource(R.string.checkin_ledger_high_intake_note)
        }

        else -> {
            null
        }
    }

@Composable
private fun ledgerRows(ledger: CheckInLedger): List<LedgerRow> {
    val formats = rememberFormats()
    val rows = mutableListOf<LedgerRow>()
    rows +=
        LedgerRow(
            label = stringResource(R.string.checkin_ledger_tdee),
            value = formats.integer(ledger.estimatedTdeeKcal),
        )
    if (ledger.ratePct > 0.0) {
        val phaseDelta = ledger.rawTargetKcal - ledger.estimatedTdeeKcal
        rows +=
            LedgerRow(
                label = stringResource(R.string.checkin_ledger_rate, formats.decimal2(ledger.ratePct)),
                value = signedKcal(phaseDelta, formats),
            )
    }
    val prevRate = ledger.previousRatePct
    if (prevRate != null && ledger.taperDeltaKcal != 0) {
        rows +=
            LedgerRow(
                label = stringResource(R.string.checkin_ledger_taper, formats.decimal2(prevRate)),
                value = "(${signedKcal(ledger.taperDeltaKcal, formats)})",
                indented = true,
                muted = true,
            )
    }
    if (ledger.maintenanceDeltaKcal != 0) {
        rows +=
            LedgerRow(
                label = stringResource(R.string.checkin_ledger_band),
                value = signedKcal(ledger.maintenanceDeltaKcal, formats),
            )
    }
    ledger.adherencePct?.let { pct ->
        val value = if (ledger.completeDays in 1 until DAYS_IN_WEEK) "$pct% · ${ledger.completeDays}/$DAYS_IN_WEEK" else "$pct%"
        rows +=
            LedgerRow(
                label = stringResource(R.string.checkin_ledger_adherence),
                value = value,
                muted = true,
            )
    }
    return rows
}

@Composable
private fun ProposalStep(
    state: CheckInRitualState.Proposal,
    plan: PlanUiState,
    flows: PhaseFlowActions,
) {
    val formats = rememberFormats()
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val proposal = state.plan.primaryProposal
    val shownTargets = selectedTargets(state.selectedChoice, proposal.targets)
    val delta = shownTargets.kcal - plan.budget.average.kcal
    Column(Modifier.padding(top = 8.dp).testTag("checkin_proposal")) {
        StepHeading(
            if (state.plan.isDietBreakEnding) {
                stringResource(R.string.diet_break_ending_title)
            } else {
                stringResource(R.string.checkin_proposal_title)
            },
        )
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
            OdometerNumber(shownTargets.kcal, type.headline, colors.ink, Modifier.alignByBaseline())
            Text(
                " " + stringResource(R.string.kcal_unit),
                style = type.small,
                color = colors.inkSecondary,
                modifier = Modifier.alignByBaseline(),
            )
            if (delta != 0) {
                Text(
                    signedKcal(delta, formats),
                    style = type.label,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(start = 10.dp).alignByBaseline(),
                )
            }
        }
        Text(
            pigmentMacroLetters(macrosLine(shownTargets)),
            style = type.macro,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 6.dp),
        )
        if (state.selectedChoice == CheckInChoice.Apply && state.plan.ledger.holdReason != null) {
            ledgerNote(state.plan.ledger)?.let { note ->
                Hint(note, Modifier.padding(top = 8.dp))
            }
        }
        if (state.plan.alternatives.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Hairline()
            FieldLabel(stringResource(R.string.checkin_or))
            Column(Modifier.selectableGroup()) {
                RadioRow(
                    title = stringResource(R.string.checkin_apply_kcal, formats.integer(proposal.targets.kcal)),
                    body = null,
                    selected = state.selectedChoice == CheckInChoice.Apply,
                    tag = "checkin_choice_apply",
                    onSelect = { flows.onCheckInChoice(CheckInChoice.Apply) },
                )
                state.plan.alternatives.forEachIndexed { idx, alternative ->
                    Hairline()
                    val guardrail = matchingGuardrail(alternative, state.plan.guardrails.active)
                    val selected = state.selectedChoice == CheckInChoice.Alternative(alternative)
                    val body =
                        if (alternative is CheckInAlternative.RecordInformalBreak) {
                            stringResource(R.string.checkin_alt_informal_break_body)
                        } else {
                            guardrail?.let { guardrailBody(it) }
                        }
                    RadioRow(
                        title = alternativeLine(alternative, formats),
                        body = body,
                        selected = selected,
                        tag = "checkin_choice_alt_$idx",
                        onSelect = { flows.onCheckInChoice(CheckInChoice.Alternative(alternative)) },
                    )
                    guardrail?.let { match ->
                        TextAction(
                            label = stringResource(R.string.guardrail_why),
                            tag = "checkin_alt_why_$idx",
                            onClick = { flows.onOpenGuardrail(match) },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WideInkButton(
                label = choiceAction(state.selectedChoice),
                tag = "checkin_confirm",
                onClick = flows::onConfirmCheckIn,
                modifier = Modifier.weight(1f),
            )
            WideInkButton(
                label = stringResource(R.string.checkin_keep),
                tag = "checkin_keep_ritual",
                onClick = flows::onKeepProposal,
                primary = false,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun selectedTargets(
    choice: CheckInChoice,
    fallback: dev.antomanc.kateki.core.model.Targets,
): dev.antomanc.kateki.core.model.Targets =
    when (choice) {
        CheckInChoice.Apply -> {
            fallback
        }

        is CheckInChoice.Alternative -> {
            when (val alt = choice.alternative) {
                is CheckInAlternative.StartDietBreak -> alt.targets
                is CheckInAlternative.RecordInformalBreak -> alt.targets
                is CheckInAlternative.TransitionToMaintenance -> alt.targets
                is CheckInAlternative.ResumeCut -> alt.targets
                is CheckInAlternative.SlowBulk -> alt.targets
                is CheckInAlternative.ExtendDietBreak -> fallback
            }
        }
    }

private fun matchingGuardrail(
    alternative: CheckInAlternative,
    active: List<Guardrail>,
): Guardrail? {
    val action =
        when (alternative) {
            is CheckInAlternative.StartDietBreak -> GuardrailAction.START_DIET_BREAK

            is CheckInAlternative.TransitionToMaintenance -> GuardrailAction.TRANSITION_MAINTENANCE

            is CheckInAlternative.SlowBulk -> GuardrailAction.SLOW_BULK_RATE

            is CheckInAlternative.ExtendDietBreak,
            is CheckInAlternative.ResumeCut,
            is CheckInAlternative.RecordInformalBreak,
            -> return null
        }
    return active.firstOrNull { it.primaryAction == action }
}

private fun <T> toggle(
    current: T?,
    picked: T,
): T? = if (current == picked) null else picked

@Composable
private fun hungerLabel(level: SignalLevel): String =
    stringResource(
        when (level) {
            SignalLevel.LOW -> R.string.signal_hunger_high
            SignalLevel.MODERATE -> R.string.signal_hunger_manageable
            SignalLevel.GOOD -> R.string.signal_hunger_low
        },
    )

@Composable
private fun trainingSignalLabel(level: SignalLevel): String =
    stringResource(
        when (level) {
            SignalLevel.LOW -> R.string.signal_training_worse
            SignalLevel.MODERATE -> R.string.signal_training_same
            SignalLevel.GOOD -> R.string.signal_training_better
        },
    )
