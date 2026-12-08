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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    /** Plan changes run one at a time, each on the plan as it is saved: rapid taps never overwrite each other. */
    private val mutations = Mutex()

    /** The plan as saved right now, read for each change instead of from the screen's last state. */
    private class Current(
        val day: LocalDate,
        val settings: UserSettings,
        val budget: PlanBudget,
        val weightKg: Double?,
        val estimatedTdee: Int?,
    ) {
        val plan: PlanSettings get() = settings.plan
    }

    private suspend fun current(): Current {
        val day = LocalDate.now(clock)
        val metabolic = metabolicSnapshots(day, repos.weights, repos.diary, repos.plan, repos.settings).first()
        return Current(
            day = day,
            settings = repos.settings.settings.first(),
            budget = PlanBudget.on(repos.plan.budgets.first(), day),
            weightKg = metabolic.latestEwmaKg ?: metabolic.latestRawKg,
            estimatedTdee = metabolic.estimatedTdee,
        )
    }

    private fun mutate(block: suspend () -> Unit) {
        viewModelScope.launch { mutations.withLock { block() } }
    }

    override fun onModeChange(mode: PlanMode) =
        edit { plan ->
            if (mode == PlanMode.COLLABORATIVE) plan.copy(mode = mode, lastCheckIn = LocalDate.now(clock)) else plan.copy(mode = mode)
        }

    override fun onProfileChange(profile: BodyProfile) = edit { it.copy(profile = profile) }

    /** Logs today's weigh-in; a guided plan follows the new weight at once. */
    override fun onWeightChange(weightKg: Double) =
        mutate {
            repos.weights.log(LocalDate.now(clock), weightKg)
            recompute(current(), weightKg)
        }

    override fun onGoalChange(goal: PlanGoal) = edit { it.copy(goal = goal) }

    override fun onProteinPerKgChange(perKg: Double) = edit { it.copy(proteinPerKg = perKg) }

    override fun onMacroStyleChange(style: MacroStyle) = edit { it.copy(macroStyle = style, customFat = false) }

    override fun onManualKcalChange(kcal: Int) = manual { average -> average.copy(kcal = kcal) }

    override fun onManualProteinChange(grams: Int) = manual { average -> average.copy(protein = grams) }

    override fun onManualFatChange(grams: Int) =
        mutate {
            repos.settings.update { it.copy(plan = it.plan.copy(customFat = true)) }
            val now = current()
            val average = now.budget.average
            save(split(now, average.kcal, average.protein, grams), now.budget.training, BudgetOrigin.MANUAL)
        }

    override fun onTrainingChange(change: TrainingChange) =
        mutate {
            val budget = current().budget
            val next = change.applyTo(budget.training)
            if (next != budget.training) save(budget.average, next, BudgetOrigin.MANUAL)
        }

    override fun onCheckInDayChange(day: DayOfWeek) =
        mutate {
            // Moving the day never makes a check-in due at once: this week counts as done.
            repos.settings.update { it.copy(plan = it.plan.copy(checkInDay = day, lastCheckIn = LocalDate.now(clock))) }
        }

    /** Applies the proposal the card showed. */
    override fun onApplyCheckIn() {
        val due = state.value.checkIn as? CheckInStatus.Due ?: return
        mutate {
            save(due.proposal.targets, current().budget.training, BudgetOrigin.CHECK_IN)
            repos.settings.update { settings ->
                val goal = if (due.goalReached) settings.plan.goal.copy(direction = GoalDirection.MAINTAIN) else settings.plan.goal
                settings.copy(plan = settings.plan.copy(goal = goal, lastCheckIn = LocalDate.now(clock)))
            }
            show(AppMessage.AdaptiveTargetsApplied(due.proposal.targets.kcal))
        }
    }

    override fun onKeepCheckIn() =
        mutate {
            repos.settings.update { it.copy(plan = it.plan.copy(lastCheckIn = LocalDate.now(clock))) }
        }

    /** Ends the setup with what was chosen in it, read after every choice made in it has landed. */
    override fun onFinishOnboarding() =
        mutate {
            val now = current()
            val guided = guidedTargets(now.plan, now.weightKg, now.estimatedTdee, now.day)
            repos.settings.update { settings ->
                val mode = if (guided != null) PlanMode.COLLABORATIVE else PlanMode.MANUAL
                settings.copy(onboardingDone = true, plan = settings.plan.copy(mode = mode, lastCheckIn = now.day))
            }
            // Nothing is logged yet, so the first plan reaches back to any day.
            repos.plan.put(PlanBudget(PlanBudget.SINCE_ALWAYS, guided ?: Targets.DEFAULT, now.budget.training, BudgetOrigin.SETUP))
        }

    override fun onToastTimeout(toastId: Long) = toast.update { if (it?.id == toastId) null else it }

    private fun show(message: AppMessage) {
        toast.value = Toast(ids.next(), message)
    }

    private fun edit(transform: (PlanSettings) -> PlanSettings) =
        mutate {
            repos.settings.update { it.copy(plan = transform(it.plan)) }
            val now = current()
            recompute(now, now.weightKg)
        }

    /** A manual change to kcal or protein: the rest is split again around it. */
    private fun manual(change: (Targets) -> Targets) =
        mutate {
            val now = current()
            val wanted = change(now.budget.average)
            save(split(now, wanted.kcal, wanted.protein, wanted.fat), now.budget.training, BudgetOrigin.MANUAL)
        }

    private fun split(
        now: Current,
        kcal: Int,
        protein: Int,
        fat: Int,
    ): Targets = MacroPlanner.split(kcal, protein, now.plan.macroStyle, now.weightKg, fat.takeIf { now.plan.customFat })

    /** A guided plan follows its choices; a manual one keeps kcal and protein and re-splits the rest. */
    private suspend fun recompute(
        now: Current,
        weightKg: Double?,
    ) {
        // During the first-launch setup nothing is saved until it ends.
        if (!now.settings.onboardingDone) return
        val plan = now.plan
        val average = now.budget.average
        val next =
            if (plan.mode == PlanMode.COLLABORATIVE) {
                guidedTargets(plan, weightKg, now.estimatedTdee, now.day) ?: PlanCalculator.targets(plan, average.kcal, weightKg)
            } else {
                MacroPlanner.split(average.kcal, average.protein, plan.macroStyle, weightKg, average.fat.takeIf { plan.customFat })
            }
        if (next != average) save(next, now.budget.training, BudgetOrigin.MANUAL)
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
