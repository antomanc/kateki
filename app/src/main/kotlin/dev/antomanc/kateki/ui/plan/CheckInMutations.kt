package dev.antomanc.kateki.ui.plan

import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInAlternative
import dev.antomanc.kateki.core.model.CheckInDecision
import dev.antomanc.kateki.core.model.MacroContext
import dev.antomanc.kateki.core.model.MacroPlanner
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseCheckInPlan
import dev.antomanc.kateki.core.model.PhaseCloseReason
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import dev.antomanc.kateki.ui.shared.AppMessage
import kotlin.math.max

/** What finishing the milestone leads to: nothing more, or Phase Setup for the cut chosen next. */
internal enum class MilestoneOutcome { DONE, SETUP_CUT }

/**
 * Completing the weekly check-in and the milestone: each writes its log, its budget and the
 * phase as it changed in one transaction, then marks the week's check-in as done.
 */
internal class CheckInMutations(
    private val core: PlanCore,
    private val phases: PhaseMutations,
) {
    /** Does [choice] (or keeps everything with [keep]); returns the toast to show. */
    suspend fun complete(
        now: PlanNow,
        state: CheckInRitualState.Proposal,
        keep: Boolean,
    ): AppMessage? {
        val phase = now.phase ?: return null
        val plan = state.plan
        val progressedPhase = phase.copy(maxProgressRatio = max(phase.maxProgressRatio, plan.ledger.progress))
        val progressed = now.withPhase(progressedPhase)
        val alternative = (state.selectedChoice as? CheckInChoice.Alternative)?.alternative?.takeUnless { keep }
        val (decision, change) =
            when {
                keep -> {
                    CheckInDecision.KEPT to PhaseChange(progressedPhase, null)
                }

                alternative != null -> {
                    alternative(progressed, alternative) ?: return null
                }

                else -> {
                    val proposed = plan.primaryProposal.targets
                    val ended = if (plan.isDietBreakEnding) phases.endedBreak(progressed, proposed) else null
                    CheckInDecision.APPLIED to
                        (ended ?: PhaseChange(progressedPhase, core.budget(proposed, now.budget.training, BudgetOrigin.CHECK_IN)))
                }
            }
        val log = log(now, plan, state.biofeedback, decision, change.budget?.average ?: now.budget.average)
        core.repos.plan.recordCheckIn(log, change.budget, change.phase)
        markDone()
        if (alternative is CheckInAlternative.TransitionToMaintenance) {
            val fresh = core.now()
            val draft = PhaseSetupDraft.defaults(PhaseStrategy.DYNAMIC_MAINTENANCE, fresh.weightKg ?: anchorOf(now), fresh.plan.profile)
            phases.startPhase(fresh, draft, fresh.day, reason = PhaseCloseReason.GUARDRAIL_EXIT)
            return AppMessage.PhaseStarted(PhaseStrategy.DYNAMIC_MAINTENANCE)
        }
        return message(alternative, change)
    }

    private suspend fun alternative(
        now: PlanNow,
        alternative: CheckInAlternative,
    ): Pair<CheckInDecision, PhaseChange>? {
        val phase = now.phase ?: return null
        val change =
            when (alternative) {
                is CheckInAlternative.StartDietBreak -> phases.dietBreak(now, alternative.weeks, alternative.targets)
                is CheckInAlternative.RecordInformalBreak -> phases.recordedInformalBreak(now, alternative)
                is CheckInAlternative.ExtendDietBreak -> phases.extendedBreak(now, alternative.weeks)
                is CheckInAlternative.ResumeCut -> phases.endedBreak(now, alternative.targets)
                is CheckInAlternative.SlowBulk -> phases.slowerBulk(now, alternative.newRatePct, alternative.targets)
                is CheckInAlternative.TransitionToMaintenance -> PhaseChange(phase, null)
            } ?: return null
        val decision =
            when (alternative) {
                is CheckInAlternative.StartDietBreak,
                is CheckInAlternative.RecordInformalBreak,
                is CheckInAlternative.ExtendDietBreak,
                -> CheckInDecision.DIET_BREAK

                is CheckInAlternative.TransitionToMaintenance -> CheckInDecision.PHASE_CHANGE

                else -> CheckInDecision.APPLIED
            }
        return decision to change
    }

    /** Archives the completed phase with the recap's figures and starts what was chosen. */
    suspend fun finishMilestone(
        now: PlanNow,
        state: MilestoneState.NextPhase,
        plan: PhaseCheckInPlan?,
    ): MilestoneOutcome {
        val closure = state.recap.closure
        val maintenance = MacroPlanner.recommendedMacros(roundedKcal(now.bestTdee, now.hardFloor), maintenanceContext(now))
        val applied =
            when (state.selected) {
                NextPhaseChoice.CUT -> now.budget.average
                else -> maintenance
            }
        val log = log(now, plan, Biofeedback(), CheckInDecision.MILESTONE_COMPLETE, applied)
        core.repos.plan.recordCheckIn(log)
        val strategy = state.selected.strategy
        when (state.selected) {
            NextPhaseChoice.MAINTENANCE, NextPhaseChoice.LEAN_BULK -> {
                val draft =
                    PhaseSetupDraft.defaults(
                        strategy ?: PhaseStrategy.DYNAMIC_MAINTENANCE,
                        now.weightKg ?: anchorOf(now),
                        now.plan.profile,
                    )
                phases.startPhase(now, draft, now.day, closure)
            }

            NextPhaseChoice.CUT -> {
                core.repos.plan.closeActivePhase(closure)
            }

            NextPhaseChoice.LATER -> {
                core.repos.plan.closeActivePhase(closure)
                core.save(maintenance, now.budget.training, BudgetOrigin.CHECK_IN)
            }
        }
        markDone()
        return if (state.selected == NextPhaseChoice.CUT) MilestoneOutcome.SETUP_CUT else MilestoneOutcome.DONE
    }

    private fun maintenanceContext(now: PlanNow) = MacroContext(PhaseKind.MAINTAIN, now.weightKg, now.plan.profile, now.plan.macroStyle)

    private suspend fun markDone() = core.repos.settings.update { it.copy(plan = it.plan.copy(lastCheckIn = core.today())) }

    private fun anchorOf(now: PlanNow): Double = now.phase?.startWeightKg ?: MacroPlanner.FALLBACK_WEIGHT_KG

    private fun log(
        now: PlanNow,
        plan: PhaseCheckInPlan?,
        biofeedback: Biofeedback,
        decision: CheckInDecision,
        applied: Targets,
    ): WeeklyCheckInLog =
        WeeklyCheckInLog(
            id = core.newId(),
            date = now.day,
            phaseId = now.phase?.id,
            trendWeightKg = now.snapshot.latestEwmaKg,
            estimatedTdeeKcal = now.estimatedTdee,
            previousKcal = now.budget.average.kcal,
            proposedKcal = plan?.primaryProposal?.targets?.kcal ?: applied.kcal,
            appliedKcal = applied.kcal,
            appliedProteinG = applied.protein,
            appliedCarbsG = applied.carbs,
            appliedFatG = applied.fat,
            decision = decision,
            biofeedback = biofeedback,
            guardrails =
                plan
                    ?.guardrails
                    ?.active
                    .orEmpty()
                    .map { it.snapshot() },
        )

    private fun message(
        alternative: CheckInAlternative?,
        change: PhaseChange,
    ): AppMessage? =
        when (alternative) {
            is CheckInAlternative.StartDietBreak -> AppMessage.DietBreakStarted
            is CheckInAlternative.RecordInformalBreak -> AppMessage.InformalBreakRecorded
            is CheckInAlternative.ExtendDietBreak -> AppMessage.DietBreakExtended
            else -> change.budget?.let { AppMessage.AdaptiveTargetsApplied(it.average.kcal) }
        }
}

/** The same moment with the active phase replaced by [phase]. */
private fun PlanNow.withPhase(phase: Phase): PlanNow =
    PlanNow(day, settings, budgets, snapshot, phase, history, logs)
