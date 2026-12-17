package dev.antomanc.kateki.ui.plan

import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.WeightRepository
import dev.antomanc.kateki.core.data.plan.PlanRepository
import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInDecision
import dev.antomanc.kateki.core.model.CheckIns
import dev.antomanc.kateki.core.model.EnergyMath
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MacroContext
import dev.antomanc.kateki.core.model.MacroPlanner
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseCheckInContext
import dev.antomanc.kateki.core.model.PhaseCheckInPlan
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanCalculator
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate

/** Where the plan's data comes from. */
class PlanRepositories(
    val settings: SettingsRepository,
    val plan: PlanRepository,
    val weights: WeightRepository,
    val diary: DiaryRepository,
    val steps: Flow<Map<LocalDate, Long>> = flowOf(emptyMap()),
)

/** The plan as saved right now, read for each change instead of from the screen's last state. */
internal class PlanNow(
    val day: LocalDate,
    val settings: UserSettings,
    val budgets: List<PlanBudget>,
    val snapshot: MetabolicSnapshot,
    val phase: Phase?,
    val history: List<Phase>,
    val logs: List<WeeklyCheckInLog>,
) {
    val plan: PlanSettings get() = settings.plan
    val budget: PlanBudget = PlanBudget.on(budgets, day)
    val weightKg: Double? = snapshot.latestEwmaKg ?: snapshot.latestRawKg
    val estimatedTdee: Int? get() = snapshot.estimatedTdee

    /** The adaptive expenditure, else the profile's, else today's kcal: what a phase starts from. */
    val bestTdee: Int
        get() = snapshot.estimatedTdee ?: EnergyMath.estimatedTdee(plan.profile, weightKg, day.year) ?: budget.average.kcal

    val hardFloor: Int get() = EnergyMath.hardFloorKcal(plan.profile, weightKg)

    /** Phase-aware macros for [kcal] when they are automatic, else the person's protein and style. */
    fun macros(
        kcal: Int,
        kind: PhaseKind,
        settings: PlanSettings = plan,
    ): Targets =
        if (settings.autoMacros) {
            MacroPlanner.recommendedMacros(kcal, MacroContext(kind, weightKg, settings.profile, settings.macroStyle))
        } else {
            PlanCalculator.targets(settings, kcal, weightKg)
        }

    /** The cut's [cutTargets] with a break's extra energy, up to [kcal], all as carbs. */
    fun breakMacros(
        kcal: Int,
        cutTargets: Targets,
    ): Targets =
        MacroPlanner.recommendedMacros(
            kcal,
            MacroContext(PhaseKind.CUT, weightKg, plan.profile, plan.macroStyle, isDietBreak = true, preBreakTargets = cutTargets),
        )

    /** The check-in of the active phase, counting this week's [biofeedback] as if already logged. */
    fun checkInPlan(biofeedback: Biofeedback = Biofeedback()): PhaseCheckInPlan? {
        val active = phase ?: return null
        val withWeek = if (biofeedback.isEmpty) logs else listOf(provisionalLog(active, biofeedback)) + logs
        return CheckIns.evaluatePhase(PhaseCheckInContext(day, plan, active, budget.average, snapshot, withWeek))
    }

    private fun provisionalLog(
        active: Phase,
        biofeedback: Biofeedback,
    ): WeeklyCheckInLog {
        val current = budget.average
        return WeeklyCheckInLog(
            id = PROVISIONAL_ID,
            date = day,
            phaseId = active.id,
            trendWeightKg = snapshot.latestEwmaKg,
            estimatedTdeeKcal = snapshot.estimatedTdee,
            previousKcal = current.kcal,
            proposedKcal = current.kcal,
            appliedKcal = current.kcal,
            appliedProteinG = current.protein,
            appliedCarbsG = current.carbs,
            appliedFatG = current.fat,
            decision = CheckInDecision.KEPT,
            biofeedback = biofeedback,
        )
    }

    private companion object {
        const val PROVISIONAL_ID = "this-week"
    }
}

/**
 * What the plan's view model and its phase flows share: reading the plan as saved, running
 * changes one at a time, saving budget versions and showing toasts.
 */
internal class PlanCore(
    val repos: PlanRepositories,
    val ids: IdSource,
    val clock: Clock,
    private val scope: CoroutineScope,
    private val toast: MutableStateFlow<Toast?>,
) {
    /** Plan changes run one at a time, each on the plan as it is saved: rapid taps never overwrite each other. */
    private val mutations = Mutex()

    fun today(): LocalDate = LocalDate.now(clock)

    suspend fun now(): PlanNow {
        val day = today()
        return PlanNow(
            day = day,
            settings = repos.settings.settings.first(),
            budgets = repos.plan.budgets.first(),
            snapshot = metabolicSnapshots(day, repos.weights, repos.diary, repos.plan, repos.settings, repos.steps).first(),
            phase = repos.plan.observeActivePhase().first(),
            history = repos.plan.observePhaseHistory().first(),
            logs = repos.plan.observeCheckInLogs().first(),
        )
    }

    fun mutate(block: suspend () -> Unit) {
        scope.launch { mutations.withLock { block() } }
    }

    fun show(message: AppMessage) {
        toast.value = Toast(ids.next(), message)
    }

    fun newId(): String = ids.next().toString()

    /** Saves a version from [from]; before the first one, the default keeps the days already logged. */
    suspend fun save(
        average: Targets,
        training: TrainingSplit,
        origin: BudgetOrigin,
        from: LocalDate = today(),
    ) {
        repos.plan.put(budget(average, training, origin, from))
    }

    /** The version to save, after making sure the days before it keep the default. */
    suspend fun budget(
        average: Targets,
        training: TrainingSplit,
        origin: BudgetOrigin,
        from: LocalDate = today(),
    ): PlanBudget {
        if (repos.plan.budgets
                .first()
                .isEmpty()
        ) {
            repos.plan.put(PlanBudget.DEFAULT)
        }
        return PlanBudget(from, average, training, origin)
    }
}
