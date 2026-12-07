package dev.antomanc.kateki.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.WeightRepository
import dev.antomanc.kateki.core.data.plan.PlanRepository
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInStatus
import dev.antomanc.kateki.core.model.CheckIns
import dev.antomanc.kateki.core.model.EnergyMath
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MacroPlanner
import dev.antomanc.kateki.core.model.MacroStyle
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanCalculator
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.Toast
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate

/** Where the plan's data comes from. */
class PlanRepositories(
    val settings: SettingsRepository,
    val plan: PlanRepository,
    val weights: WeightRepository,
    val diary: DiaryRepository,
)

/**
 * The calorie plan for both tabs: the plan sheet, the onboarding and the weekly check-in card.
 * A guided plan recomputes its numbers whenever a choice changes; a manual one only re-splits
 * the macros. Every change is a budget version starting today, so past days keep theirs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlanViewModel(
    private val repos: PlanRepositories,
    private val ids: IdSource,
    private val clock: Clock,
) : ViewModel(),
    PlanActions {
    private val today = MutableStateFlow(LocalDate.now(clock))
    private val toast = MutableStateFlow<Toast?>(null)

    private val snapshot =
        today.flatMapLatest { day -> metabolicSnapshots(day, repos.weights, repos.diary, repos.plan, repos.settings) }

    private val dayTargets =
        today.flatMapLatest { day ->
            combine(repos.plan.budgets, repos.plan.dayKinds(day, day)) { budgets, kinds ->
                val budget = PlanBudget.on(budgets, day)
                budget to budget.on(day, kinds[day])
            }
        }

    val state: StateFlow<PlanUiState> =
        combine(snapshot, dayTargets, repos.settings.settings, toast, today) { metabolic, (budget, targets), settings, message, day ->
            buildState(day, metabolic, budget, settings).copy(todayTargets = targets, toast = message)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), PlanUiState(LocalDate.now(clock)))

    override fun onShown() {
        today.value = LocalDate.now(clock)
    }

    override fun onModeChange(mode: PlanMode) =
        edit { plan ->
            if (mode == PlanMode.COLLABORATIVE) plan.copy(mode = mode, lastCheckIn = LocalDate.now(clock)) else plan.copy(mode = mode)
        }

    override fun onProfileChange(profile: BodyProfile) = edit { it.copy(profile = profile) }

    override fun onWeightChange(weightKg: Double) {
        viewModelScope.launch {
            repos.weights.log(LocalDate.now(clock), weightKg)
            recompute(
                repos.settings.settings
                    .first()
                    .plan,
                weightKg,
            )
        }
    }

    override fun onGoalChange(goal: PlanGoal) = edit { it.copy(goal = goal) }

    override fun onProteinPerKgChange(perKg: Double) = edit { it.copy(proteinPerKg = perKg) }

    override fun onMacroStyleChange(style: MacroStyle) = edit { it.copy(macroStyle = style, customFat = false) }

    override fun onManualKcalChange(kcal: Int) = manual { current, plan -> split(plan, kcal, current.protein, current.fat) }

    override fun onManualProteinChange(grams: Int) = manual { current, plan -> split(plan, current.kcal, grams, current.fat) }

    override fun onManualFatChange(grams: Int) {
        viewModelScope.launch {
            repos.settings.update { it.copy(plan = it.plan.copy(customFat = true)) }
            val current = state.value.budget.average
            val plan =
                repos.settings.settings
                    .first()
                    .plan
            save(split(plan, current.kcal, current.protein, grams), state.value.budget.training, BudgetOrigin.MANUAL)
        }
    }

    override fun onTrainingChange(split: TrainingSplit) {
        viewModelScope.launch { save(state.value.budget.average, split, BudgetOrigin.MANUAL) }
    }

    override fun onCheckInDayChange(day: DayOfWeek) {
        viewModelScope.launch {
            // Moving the day never makes a check-in due at once: this week counts as done.
            repos.settings.update { it.copy(plan = it.plan.copy(checkInDay = day, lastCheckIn = LocalDate.now(clock))) }
        }
    }

    override fun onApplyCheckIn() {
        val due = state.value.checkIn as? CheckInStatus.Due ?: return
        viewModelScope.launch {
            save(due.proposal.targets, state.value.budget.training, BudgetOrigin.CHECK_IN)
            repos.settings.update { settings ->
                val goal = if (due.goalReached) settings.plan.goal.copy(direction = GoalDirection.MAINTAIN) else settings.plan.goal
                settings.copy(plan = settings.plan.copy(goal = goal, lastCheckIn = LocalDate.now(clock)))
            }
            show(AppMessage.AdaptiveTargetsApplied(due.proposal.targets.kcal))
        }
    }

    override fun onKeepCheckIn() {
        viewModelScope.launch {
            repos.settings.update { it.copy(plan = it.plan.copy(lastCheckIn = LocalDate.now(clock))) }
        }
    }

    override fun onFinishOnboarding() {
        val current = state.value
        viewModelScope.launch {
            val guided = current.guidedTargets
            val day = LocalDate.now(clock)
            repos.settings.update { settings ->
                val mode = if (guided != null) PlanMode.COLLABORATIVE else PlanMode.MANUAL
                settings.copy(onboardingDone = true, plan = settings.plan.copy(mode = mode, lastCheckIn = day))
            }
            // Nothing is logged yet, so the first plan reaches back to any day.
            repos.plan.put(PlanBudget(PlanBudget.SINCE_ALWAYS, guided ?: Targets.DEFAULT, current.budget.training, BudgetOrigin.SETUP))
        }
    }

    override fun onToastTimeout(toastId: Long) = toast.update { if (it?.id == toastId) null else it }

    private fun show(message: AppMessage) {
        toast.value = Toast(ids.next(), message)
    }

    private fun edit(transform: (PlanSettings) -> PlanSettings) {
        viewModelScope.launch {
            repos.settings.update { it.copy(plan = transform(it.plan)) }
            recompute(
                repos.settings.settings
                    .first()
                    .plan,
                state.value.weightKg,
            )
        }
    }

    private fun manual(next: (Targets, PlanSettings) -> Targets) {
        viewModelScope.launch {
            val plan =
                repos.settings.settings
                    .first()
                    .plan
            save(next(state.value.budget.average, plan), state.value.budget.training, BudgetOrigin.MANUAL)
        }
    }

    private fun split(
        plan: PlanSettings,
        kcal: Int,
        protein: Int,
        fat: Int,
    ): Targets = MacroPlanner.split(kcal, protein, plan.macroStyle, state.value.weightKg, fat.takeIf { plan.customFat })

    /** A guided plan follows its choices; a manual one keeps kcal and protein and re-splits the rest. */
    private suspend fun recompute(
        plan: PlanSettings,
        weightKg: Double?,
    ) {
        val current = state.value
        // During the first-launch setup nothing is saved until it ends.
        if (!current.onboardingDone) return
        val average = current.budget.average
        val next =
            if (plan.mode == PlanMode.COLLABORATIVE) {
                guidedTargets(plan, weightKg, current.estimatedTdee, current.today) ?: PlanCalculator.targets(plan, average.kcal, weightKg)
            } else {
                MacroPlanner.split(average.kcal, average.protein, plan.macroStyle, weightKg, average.fat.takeIf { plan.customFat })
            }
        if (next != average) save(next, current.budget.training, BudgetOrigin.MANUAL)
    }

    /** Saves today's version; before the first one, the default keeps the days already logged. */
    private suspend fun save(
        average: Targets,
        training: TrainingSplit,
        origin: BudgetOrigin,
    ) {
        if (repos.plan.budgets
                .first()
                .isEmpty()
        ) {
            repos.plan.put(PlanBudget.DEFAULT)
        }
        repos.plan.put(PlanBudget(LocalDate.now(clock), average, training, origin))
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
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

internal fun buildState(
    day: LocalDate,
    metabolic: MetabolicSnapshot,
    budget: PlanBudget,
    settings: UserSettings,
): PlanUiState {
    val plan = settings.plan
    val weight = metabolic.latestEwmaKg ?: metabolic.latestRawKg
    val floor = EnergyMath.floorKcal(plan.profile, weight, day.year)
    val profileTdee = EnergyMath.estimatedTdee(plan.profile, weight, day.year)
    val warnings =
        buildSet {
            val target = plan.goal.targetWeightKg
            val height = plan.profile.heightCm
            if (target != null && height != null &&
                EnergyMath.bmi(target, height) < EnergyMath.MIN_HEALTHY_BMI
            ) {
                add(PlanWarning.GOAL_BMI_LOW)
            }
            if (plan.goal.direction == GoalDirection.GAIN &&
                plan.goal.weeklyRatePct > PlanGoal.GAIN_WARNING_RATE_PCT
            ) {
                add(PlanWarning.FAST_GAIN)
            }
            val tdee = metabolic.estimatedTdee ?: profileTdee
            if (plan.mode == PlanMode.COLLABORATIVE && tdee != null && weight != null) {
                val wanted = tdee + EnergyMath.dailyAdjustmentKcal(plan.goal, weight)
                if (wanted < floor) add(PlanWarning.AT_FLOOR)
            }
            if (!plan.profile.isComplete) add(PlanWarning.PROFILE_INCOMPLETE)
        }
    return PlanUiState(
        today = day,
        settings = plan,
        budget = budget,
        weightKg = weight,
        estimatedTdee = metabolic.estimatedTdee,
        confidence = metabolic.confidence,
        profileTdee = profileTdee,
        floorKcal = floor,
        guidedTargets = guidedTargets(plan, weight, metabolic.estimatedTdee, day),
        projectedDate = EnergyMath.projectedDate(plan.goal, weight, day),
        weeklyRateKg = weight?.let { EnergyMath.weeklyRateKg(plan.goal, it) },
        checkIn = CheckIns.evaluate(day, plan, budget.average, metabolic.checkInInputs(), floor),
        warnings = warnings.toImmutableSet(),
        onboardingDone = settings.onboardingDone,
        isLoaded = true,
    )
}
