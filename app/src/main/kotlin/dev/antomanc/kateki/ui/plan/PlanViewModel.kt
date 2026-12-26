package dev.antomanc.kateki.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInStatus
import dev.antomanc.kateki.core.model.EnergyMath
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MacroPlanner
import dev.antomanc.kateki.core.model.MacroStyle
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanCalculator
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.Toast
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * The calorie plan for both tabs: the plan sheet, the onboarding, the weekly check-in card and,
 * through [phases], the guided phase flows. A guided plan with a phase keeps its kcal between
 * check-ins and re-splits the macros when a choice changes; without a phase it follows the older
 * goal; a manual one only re-splits the macros. Every change is a budget version starting today,
 * so past days keep theirs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlanViewModel(
    repos: PlanRepositories,
    ids: IdSource,
    clock: Clock,
    background: kotlin.coroutines.CoroutineContext = kotlin.coroutines.EmptyCoroutineContext,
) : ViewModel(),
    PlanActions {
    private val today = MutableStateFlow(LocalDate.now(clock))
    private val toast = MutableStateFlow<Toast?>(null)
    private val flow = MutableStateFlow<PlanFlowOverlay>(PlanFlowOverlay.None)
    private val onboardingPhase = MutableStateFlow<PhaseSetupDraft?>(null)
    private val core = PlanCore(repos, ids, clock, viewModelScope, toast)
    private val phaseFlows = PhaseFlows(core, flow)
    override val phases: PhaseFlowActions get() = phaseFlows

    private val snapshot =
        today.flatMapLatest { day ->
            metabolicSnapshots(day, repos.weights, repos.diary, repos.plan, repos.settings, repos.steps, background)
        }

    private val dayTargets =
        today.flatMapLatest { day ->
            combine(repos.plan.budgets, repos.plan.dayKinds(day, day)) { budgets, kinds ->
                val budget = PlanBudget.on(budgets, day)
                budget to budget.on(day, kinds[day])
            }
        }

    private val phaseData =
        combine(repos.plan.observeActivePhase(), repos.plan.observePhaseHistory(), repos.plan.observeCheckInLogs(), ::PhaseData)

    private val transient = combine(toast, flow, onboardingPhase, ::Transient)

    val state: StateFlow<PlanUiState> =
        combine(snapshot, dayTargets, repos.settings.settings, phaseData, today) { metabolic, (budget, targets), settings, phases, day ->
            buildState(day, metabolic, budget, settings, phases).copy(todayTargets = targets)
        }.combine(transient) { built, extra ->
            val onboarding = extra.onboardingPhase
            built.copy(
                toast = extra.toast,
                flow = extra.flow,
                onboardingPhase = onboarding,
                guidedTargets = onboarding?.let { onboardingTargets(it, built) } ?: built.guidedTargets,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), PlanUiState(LocalDate.now(clock)))

    override fun onShown() {
        today.value = core.today()
    }

    override fun onModeChange(mode: PlanMode) =
        edit { plan ->
            if (mode == PlanMode.COLLABORATIVE) plan.copy(mode = mode, lastCheckIn = core.today()) else plan.copy(mode = mode)
        }

    override fun onProfileChange(profile: BodyProfile) = edit { it.copy(profile = profile) }

    /** Logs today's weigh-in; a guided plan follows the new weight at once. */
    override fun onWeightChange(weightKg: Double) =
        core.mutate {
            core.repos.weights.log(core.today(), weightKg)
            recompute(core.now())
        }

    override fun onGoalChange(goal: PlanGoal) = edit { it.copy(goal = goal) }

    override fun onProteinPerKgChange(perKg: Double) = edit { it.copy(proteinPerKg = perKg).handEdited() }

    override fun onMacroStyleChange(style: MacroStyle) = edit { it.copy(macroStyle = style, customFat = false).handEdited() }

    override fun onRestoreAutoMacros() = edit { it.copy(autoMacros = true) }

    override fun onManualKcalChange(kcal: Int) = manual { average -> average.copy(kcal = kcal) }

    override fun onManualProteinChange(grams: Int) = manual { average -> average.copy(protein = grams) }

    override fun onManualFatChange(grams: Int) =
        core.mutate {
            core.repos.settings.update { it.copy(plan = it.plan.copy(customFat = true)) }
            val now = core.now()
            val average = now.budget.average
            core.save(split(now, average.kcal, average.protein, grams), now.budget.training, BudgetOrigin.MANUAL)
        }

    override fun onTrainingChange(change: TrainingChange) =
        core.mutate {
            val budget = core.now().budget
            val next = change.applyTo(budget.training)
            if (next != budget.training) core.save(budget.average, next, BudgetOrigin.MANUAL)
        }

    override fun onCheckInDayChange(day: DayOfWeek) =
        core.mutate {
            // Moving the day never makes a check-in due at once: this week counts as done.
            core.repos.settings.update { it.copy(plan = it.plan.copy(checkInDay = day, lastCheckIn = core.today())) }
        }

    /** Applies the proposal the card showed; with a phase, the card opens the ritual instead. */
    override fun onApplyCheckIn() {
        if (state.value.phase != null) return phaseFlows.onOpenCheckIn()
        val due = state.value.checkIn as? CheckInStatus.Due ?: return
        core.mutate {
            core.save(due.proposal.targets, core.now().budget.training, BudgetOrigin.CHECK_IN)
            core.repos.settings.update { settings ->
                val goal = if (due.goalReached) settings.plan.goal.copy(direction = GoalDirection.MAINTAIN) else settings.plan.goal
                settings.copy(plan = settings.plan.copy(goal = goal, lastCheckIn = core.today()))
            }
            core.show(AppMessage.AdaptiveTargetsApplied(due.proposal.targets.kcal))
        }
    }

    override fun onKeepCheckIn() =
        core.mutate {
            core.repos.settings.update { it.copy(plan = it.plan.copy(lastCheckIn = core.today())) }
        }

    override fun onOnboardingPhaseChange(draft: PhaseSetupDraft?) {
        onboardingPhase.value = draft
    }

    /** Ends the setup with what was chosen in it, read after every choice made in it has landed. */
    override fun onFinishOnboarding() =
        core.mutate {
            val now = core.now()
            val draft = onboardingPhase.value
            if (draft != null) {
                startOnboardingPhase(core, now, draft)
                onboardingPhase.value = null
                return@mutate
            }
            val guided = guidedTargets(now.plan, now.weightKg, now.estimatedTdee, now.day)
            core.repos.settings.update { settings ->
                val mode = if (guided != null) PlanMode.COLLABORATIVE else PlanMode.MANUAL
                settings.copy(onboardingDone = true, plan = settings.plan.copy(mode = mode, lastCheckIn = now.day))
            }
            // Nothing is logged yet, so the first plan reaches back to any day.
            core.repos.plan.put(PlanBudget(PlanBudget.SINCE_ALWAYS, guided ?: Targets.DEFAULT, now.budget.training, BudgetOrigin.SETUP))
        }

    override fun onToastTimeout(toastId: Long) = toast.update { if (it?.id == toastId) null else it }

    /** A hand edit of a guided plan's macros stops them following the phase. */
    private fun PlanSettings.handEdited(): PlanSettings = if (mode == PlanMode.COLLABORATIVE) copy(autoMacros = false) else this

    private fun edit(transform: (PlanSettings) -> PlanSettings) =
        core.mutate {
            core.repos.settings.update { it.copy(plan = transform(it.plan)) }
            recompute(core.now())
        }

    /** A manual change to kcal or protein: the rest is split again around it. */
    private fun manual(change: (Targets) -> Targets) =
        core.mutate {
            val now = core.now()
            val wanted = change(now.budget.average)
            core.save(split(now, wanted.kcal, wanted.protein, wanted.fat), now.budget.training, BudgetOrigin.MANUAL)
        }

    private fun split(
        now: PlanNow,
        kcal: Int,
        protein: Int,
        fat: Int,
    ): Targets = MacroPlanner.split(kcal, protein, now.plan.macroStyle, now.weightKg, fat.takeIf { now.plan.customFat })

    /**
     * A guided phase keeps today's kcal and re-splits the macros; a guided plan without a phase
     * follows its goal; a manual one keeps kcal and protein and re-splits the rest.
     */
    private suspend fun recompute(now: PlanNow) {
        // During the first-launch setup nothing is saved until it ends.
        if (!now.settings.onboardingDone) return
        val plan = now.plan
        val average = now.budget.average
        val weightKg = now.weightKg
        val phase = now.phase
        val next =
            when {
                plan.mode == PlanMode.MANUAL -> {
                    MacroPlanner.split(average.kcal, average.protein, plan.macroStyle, weightKg, average.fat.takeIf { plan.customFat })
                }

                phase != null -> {
                    now.phaseMacros(average.kcal, phase)
                }

                else -> {
                    guidedTargets(plan, weightKg, now.estimatedTdee, now.day) ?: PlanCalculator.targets(plan, average.kcal, weightKg)
                }
            }
        if (next != average) core.save(next, now.budget.training, BudgetOrigin.MANUAL)
    }

    /** What the setup's result shows for the phase picked in it. */
    private fun onboardingTargets(
        draft: PhaseSetupDraft,
        built: PlanUiState,
    ): Targets? {
        val tdee = built.estimatedTdee ?: built.profileTdee ?: return null
        val phase = draft.toPhase(ONBOARDING_PREVIEW_ID, built.today, tdee)
        return phaseStartTargets(phase, built.today, built.weightKg, tdee, built.settings)
    }

    private data class Transient(
        val toast: Toast?,
        val flow: PlanFlowOverlay,
        val onboardingPhase: PhaseSetupDraft?,
    )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val ONBOARDING_PREVIEW_ID = "onboarding"
    }
}

/** What a guided plan sets from these choices: null without any expenditure to start from. */
internal fun guidedTargets(
    plan: PlanSettings,
    weightKg: Double?,
    estimatedTdee: Int?,
    today: LocalDate,
): Targets? {
    val tdee = estimatedTdee ?: EnergyMath.estimatedTdee(plan.profile, weightKg, today.year) ?: return null
    val floor = EnergyMath.floorKcal(plan.profile, weightKg, today.year)
    return PlanCalculator.targets(plan, PlanCalculator.goalKcal(tdee, plan.goal, weightKg, floor), weightKg)
}

/** The macros of [phase] at [kcal]: a running diet break keeps the cut's protein and fat and adds carbs. */
internal fun PlanNow.phaseMacros(
    kcal: Int,
    phase: Phase,
): Targets {
    val dietBreak = phase.activeDietBreakOn(day)
    if (dietBreak == null || !plan.autoMacros) return macros(kcal, phase.kind)
    return breakMacros(kcal, macros(dietBreak.preBreakKcal, PhaseKind.CUT))
}
