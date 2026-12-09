package dev.antomanc.kateki.ui.plan

import dev.antomanc.kateki.core.data.dismissGuardrail
import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.CheckInAlternative
import dev.antomanc.kateki.core.model.Guardrail
import dev.antomanc.kateki.core.model.GuardrailAction
import dev.antomanc.kateki.core.model.MacroPlanner
import dev.antomanc.kateki.core.model.PhaseCloseReason
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhasePresets
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.TrajectoryStart
import dev.antomanc.kateki.ui.shared.AppMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import java.time.LocalDate

/**
 * The guided phase flows ([PlanFlowOverlay]): Phase Setup, the weekly check-in ritual, diet
 * breaks, the milestone and the guardrails' `Perché?`. Moving between steps only changes [flow];
 * every write goes through [PhaseMutations] and [CheckInMutations], one at a time.
 */
internal class PhaseFlows(
    private val core: PlanCore,
    private val flow: MutableStateFlow<PlanFlowOverlay>,
) : PhaseFlowActions {
    private val mutations = PhaseMutations(core)
    private val checkIns = CheckInMutations(core, mutations)

    override fun onOpenPhaseSetup() = core.mutate { flow.value = setup(core.now()) }

    override fun onPickStrategy(strategy: PhaseStrategy) =
        updateSetup { state, context ->
            val previous = (state as? PhaseSetupState.Choosing)?.previous?.takeIf { it.strategy == strategy }
            val draft = previous ?: PhaseSetupDraft.defaults(strategy, context.start.weightKg, context.start.profile)
            PhaseSetupState.Configuring(draft, draft.project(context.start))
        }

    override fun onDraftChange(draft: PhaseSetupDraft) =
        updateSetup { state, context ->
            when (state) {
                is PhaseSetupState.Configuring -> PhaseSetupState.Configuring(draft, draft.project(context.start), state.selectedWeek)
                else -> state
            }
        }

    override fun onSetupNext() =
        updateSetup { state, _ ->
            if (state is PhaseSetupState.Configuring && state.draft.isValid) {
                PhaseSetupState.Previewing(state.draft, state.projection, state.selectedWeek)
            } else {
                state
            }
        }

    override fun onSelectWeek(week: Int) =
        updateSetup { state, _ ->
            when (state) {
                is PhaseSetupState.Configuring -> state.copy(selectedWeek = week)
                is PhaseSetupState.Previewing -> state.copy(selectedWeek = week)
                is PhaseSetupState.Choosing -> state
            }
        }

    override fun onStartPhase(startDate: LocalDate) =
        core.mutate {
            val setup = flow.value as? PlanFlowOverlay.Setup ?: return@mutate
            val draft = (setup.state as? PhaseSetupState.Previewing)?.draft ?: return@mutate
            mutations.startPhase(core.now(), draft, startDate, reason = setup.context.closeReason)
            flow.value = PlanFlowOverlay.None
            core.show(AppMessage.PhaseStarted(draft.strategy))
        }

    override fun onOpenCheckIn() =
        core.mutate {
            val now = core.now()
            val plan = now.checkInPlan() ?: return@mutate
            flow.value =
                if (plan.isMilestone) {
                    milestone(now) ?: return@mutate
                } else {
                    PlanFlowOverlay.CheckIn(CheckInRitualState.Signals())
                }
        }

    override fun onBiofeedbackChange(biofeedback: Biofeedback) =
        flow.update { overlay ->
            val signals = (overlay as? PlanFlowOverlay.CheckIn)?.state as? CheckInRitualState.Signals ?: return@update overlay
            PlanFlowOverlay.CheckIn(signals.copy(biofeedback = biofeedback))
        }

    override fun onCheckInNext() {
        when (val state = (flow.value as? PlanFlowOverlay.CheckIn)?.state) {
            is CheckInRitualState.Signals -> toLedger(state.biofeedback)
            is CheckInRitualState.Ledger -> flow.value = PlanFlowOverlay.CheckIn(CheckInRitualState.Proposal(state.biofeedback, state.plan))
            else -> Unit
        }
    }

    override fun onSkipSignals() = toLedger(Biofeedback())

    private fun toLedger(biofeedback: Biofeedback) =
        core.mutate {
            val plan = core.now().checkInPlan(biofeedback) ?: return@mutate
            flow.value = PlanFlowOverlay.CheckIn(CheckInRitualState.Ledger(biofeedback, plan))
        }

    override fun onCheckInChoice(choice: CheckInChoice) =
        flow.update { overlay ->
            val proposal = (overlay as? PlanFlowOverlay.CheckIn)?.state as? CheckInRitualState.Proposal ?: return@update overlay
            PlanFlowOverlay.CheckIn(proposal.copy(selectedChoice = choice))
        }

    override fun onConfirmCheckIn() = completeCheckIn(keep = false)

    override fun onKeepProposal() = completeCheckIn(keep = true)

    private fun completeCheckIn(keep: Boolean) =
        core.mutate {
            val proposal = (flow.value as? PlanFlowOverlay.CheckIn)?.state as? CheckInRitualState.Proposal ?: return@mutate
            val message = checkIns.complete(core.now(), proposal, keep)
            flow.value = PlanFlowOverlay.None
            core.show(message ?: AppMessage.CheckInKept)
        }

    override fun onOpenDietBreak() =
        core.mutate {
            val now = core.now()
            val phase = now.phase?.takeIf { it.kind == PhaseKind.CUT } ?: return@mutate
            val running = phase.activeDietBreakOn(now.day)
            flow.value =
                PlanFlowOverlay.Break(
                    running?.let { DietBreakDraft.Running(it, now.day) } ?: now.dietBreakPlan(PhasePresets.DEFAULT_DIET_BREAK_WEEKS),
                )
        }

    override fun onDietBreakWeeksChange(weeks: Int) =
        flow.update { overlay ->
            val planning = (overlay as? PlanFlowOverlay.Break)?.draft as? DietBreakDraft.Planning ?: return@update overlay
            PlanFlowOverlay.Break(planning.copy(weeks = weeks))
        }

    override fun onStartDietBreak() =
        core.mutate {
            val planning = (flow.value as? PlanFlowOverlay.Break)?.draft as? DietBreakDraft.Planning ?: return@mutate
            val now = core.now()
            mutations.apply(mutations.dietBreak(now, planning.weeks, now.dietBreakPlan(planning.weeks).targets))
            flow.value = PlanFlowOverlay.None
            core.show(AppMessage.DietBreakStarted)
        }

    override fun onExtendDietBreak() =
        core.mutate {
            mutations.apply(mutations.extendedBreak(core.now(), weeks = 1))
            flow.value = PlanFlowOverlay.None
            core.show(AppMessage.DietBreakExtended)
        }

    override fun onEndDietBreak() =
        core.mutate {
            mutations.apply(mutations.endedBreak(core.now()))
            flow.value = PlanFlowOverlay.None
            core.show(AppMessage.DietBreakEnded)
        }

    override fun onMilestoneNext() =
        flow.update { overlay ->
            val recap = (overlay as? PlanFlowOverlay.Milestone)?.state as? MilestoneState.Recap ?: return@update overlay
            PlanFlowOverlay.Milestone(MilestoneState.NextPhase(recap, NextPhaseChoice.after(recap.phase.kind).first()))
        }

    override fun onNextPhaseChoice(choice: NextPhaseChoice) =
        flow.update { overlay ->
            val next = (overlay as? PlanFlowOverlay.Milestone)?.state as? MilestoneState.NextPhase ?: return@update overlay
            PlanFlowOverlay.Milestone(next.copy(selected = choice))
        }

    override fun onFinishMilestone() =
        core.mutate {
            val next = (flow.value as? PlanFlowOverlay.Milestone)?.state as? MilestoneState.NextPhase ?: return@mutate
            val now = core.now()
            val outcome = checkIns.finishMilestone(now, next, now.checkInPlan())
            flow.value =
                if (outcome == MilestoneOutcome.SETUP_CUT) {
                    val fresh = core.now()
                    val context = setupContext(fresh, PhaseCloseReason.USER_CHANGED)
                    val draft = PhaseSetupDraft.defaults(PhaseStrategy.INVERSE_CUT, context.start.weightKg, context.start.profile)
                    PlanFlowOverlay.Setup(PhaseSetupState.Configuring(draft, draft.project(context.start)), context)
                } else {
                    PlanFlowOverlay.None
                }
            val strategy = next.selected.strategy
            if (outcome == MilestoneOutcome.DONE) core.show(strategy?.let(AppMessage::PhaseStarted) ?: AppMessage.PhaseCompleted)
        }

    override fun onOpenGuardrail(guardrail: Guardrail) =
        flow.update { overlay ->
            val back = (overlay as? PlanFlowOverlay.GuardrailWhy)?.returnTo ?: overlay
            PlanFlowOverlay.GuardrailWhy(guardrail, back)
        }

    override fun onGuardrailAction(guardrail: Guardrail) {
        val returnTo = (flow.value as? PlanFlowOverlay.GuardrailWhy)?.returnTo
        // From the check-in, the guardrail's action is the matching choice under `Oppure`.
        val proposal = (returnTo as? PlanFlowOverlay.CheckIn)?.state as? CheckInRitualState.Proposal
        val matching = proposal?.plan?.alternatives?.firstOrNull { it.answers(guardrail.primaryAction) }
        if (proposal != null && matching != null) {
            flow.value = PlanFlowOverlay.CheckIn(proposal.copy(selectedChoice = CheckInChoice.Alternative(matching)))
            return
        }
        when (guardrail.primaryAction) {
            GuardrailAction.START_DIET_BREAK -> onOpenDietBreak()
            GuardrailAction.TRANSITION_MAINTENANCE -> openMaintenanceSetup()
            GuardrailAction.SLOW_BULK_RATE -> slowBulk()
            GuardrailAction.RAISE_FAT -> afterAction { mutations.raiseFat(core.now()) }
            GuardrailAction.SWITCH_MANUAL -> afterAction { switchToManual() }
            GuardrailAction.ACKNOWLEDGE, null -> onDismissGuardrail(guardrail)
        }
    }

    override fun onDismissGuardrail(guardrail: Guardrail) =
        core.mutate {
            core.repos.settings.dismissGuardrail(guardrail.kind, guardrail.severity)
            flow.update { (it as? PlanFlowOverlay.GuardrailWhy)?.returnTo ?: it }
        }

    override fun onMaintenanceChange(
        anchorKg: Double,
        bandPct: Double,
    ) = core.mutate { mutations.maintenance(core.now(), anchorKg, bandPct) }

    override fun onFlowBack() =
        flow.update { overlay ->
            when (overlay) {
                is PlanFlowOverlay.Setup -> setupBack(overlay)
                is PlanFlowOverlay.CheckIn -> checkInBack(overlay.state)
                is PlanFlowOverlay.Milestone -> (overlay.state as? MilestoneState.NextPhase)?.let { PlanFlowOverlay.Milestone(it.recap) }
                is PlanFlowOverlay.GuardrailWhy -> overlay.returnTo
                else -> null
            } ?: PlanFlowOverlay.None
        }

    override fun onCloseFlow() {
        flow.value = PlanFlowOverlay.None
    }

    private fun updateSetup(transform: (PhaseSetupState, SetupContext) -> PhaseSetupState) =
        flow.update { overlay ->
            val setup = overlay as? PlanFlowOverlay.Setup ?: return@update overlay
            setup.copy(state = transform(setup.state, setup.context))
        }

    private fun setup(
        now: PlanNow,
        reason: PhaseCloseReason = PhaseCloseReason.USER_CHANGED,
    ): PlanFlowOverlay.Setup = PlanFlowOverlay.Setup(PhaseSetupState.Choosing(), setupContext(now, reason))

    /** The milestone's recap: the phase as it went, and the figures archiving will write. */
    private suspend fun milestone(now: PlanNow): PlanFlowOverlay.Milestone? {
        val phase = now.phase ?: return null
        val reached = phase.targetWeightKg != null && phase.kind != PhaseKind.MAINTAIN
        val closure = mutations.closureOf(now, phase, if (reached) PhaseCloseReason.TARGET_REACHED else PhaseCloseReason.DURATION_ENDED)
        val trajectory =
            phaseRecap(
                phase,
                now.day,
                core.repos.weights.weights
                    .first(),
                now.budgets,
            )
        return PlanFlowOverlay.Milestone(MilestoneState.Recap(phase, closure, trajectory))
    }

    /** A guardrail's way out of a cut or a bulk: Phase Setup at dynamic maintenance, archived as a guardrail exit. */
    private fun openMaintenanceSetup() =
        core.mutate {
            val context = setupContext(core.now(), PhaseCloseReason.GUARDRAIL_EXIT)
            val draft = PhaseSetupDraft.defaults(PhaseStrategy.DYNAMIC_MAINTENANCE, context.start.weightKg, context.start.profile)
            flow.value = PlanFlowOverlay.Setup(PhaseSetupState.Configuring(draft, draft.project(context.start)), context)
        }

    private fun slowBulk() =
        afterAction {
            val now = core.now()
            val rate = mutations.slowerBulkRate(now) ?: return@afterAction
            mutations.apply(mutations.slowerBulk(now, rate))
            core.show(
                AppMessage.AdaptiveTargetsApplied(
                    core
                        .now()
                        .budget.average.kcal,
                ),
            )
        }

    private suspend fun switchToManual() = core.repos.settings.update { it.copy(plan = it.plan.copy(mode = PlanMode.MANUAL)) }

    /** Runs a guardrail's action, then goes back to where its `Perché?` was opened from. */
    private fun afterAction(block: suspend () -> Unit) =
        core.mutate {
            block()
            flow.update { (it as? PlanFlowOverlay.GuardrailWhy)?.returnTo ?: it }
        }
}

/** Whether this alternative is what [action] asks for. */
private fun CheckInAlternative.answers(action: GuardrailAction?): Boolean =
    when (this) {
        is CheckInAlternative.StartDietBreak -> action == GuardrailAction.START_DIET_BREAK
        is CheckInAlternative.TransitionToMaintenance -> action == GuardrailAction.TRANSITION_MAINTENANCE
        is CheckInAlternative.SlowBulk -> action == GuardrailAction.SLOW_BULK_RATE
        else -> false
    }

private fun setupBack(setup: PlanFlowOverlay.Setup): PlanFlowOverlay? =
    when (val state = setup.state) {
        is PhaseSetupState.Choosing -> null
        is PhaseSetupState.Configuring -> setup.copy(state = PhaseSetupState.Choosing(previous = state.draft))
        is PhaseSetupState.Previewing -> setup.copy(state = PhaseSetupState.Configuring(state.draft, state.projection, state.selectedWeek))
    }

private fun checkInBack(state: CheckInRitualState): PlanFlowOverlay? =
    when (state) {
        is CheckInRitualState.Signals -> null
        is CheckInRitualState.Ledger -> PlanFlowOverlay.CheckIn(CheckInRitualState.Signals(state.biofeedback))
        is CheckInRitualState.Proposal -> PlanFlowOverlay.CheckIn(CheckInRitualState.Ledger(state.biofeedback, state.plan))
    }

/** What Phase Setup projects from, read when it opens. */
private fun setupContext(
    now: PlanNow,
    reason: PhaseCloseReason,
) = SetupContext(
    start = TrajectoryStart(now.day, now.weightKg ?: MacroPlanner.FALLBACK_WEIGHT_KG, now.bestTdee, now.plan.profile),
    recommended = recommendedStrategy(now.phase, now.history),
    checkInDay = now.plan.checkInDay,
    closeReason = reason,
)
