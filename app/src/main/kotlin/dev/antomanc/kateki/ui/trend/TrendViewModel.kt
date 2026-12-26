package dev.antomanc.kateki.ui.trend

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.model.CoachDay
import dev.antomanc.kateki.core.model.CoachInput
import dev.antomanc.kateki.core.model.CoachSummary
import dev.antomanc.kateki.core.model.GuardrailInputs
import dev.antomanc.kateki.core.model.Guardrails
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.IntakeReview
import dev.antomanc.kateki.core.model.MetabolicEngine
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.NutrientReport
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseEngine
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.WeightTrendPoint
import dev.antomanc.kateki.ui.components.KcalTargetStep
import dev.antomanc.kateki.ui.plan.PlanRepositories
import dev.antomanc.kateki.ui.plan.metabolicSnapshots
import dev.antomanc.kateki.ui.plan.withNutrients
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.Toast
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import dev.antomanc.kateki.ui.components.DayIntake as ChartDayIntake

private const val HISTORY_DAYS = 180L

@Immutable
data class TrendUiState(
    val today: LocalDate,
    val snapshot: MetabolicSnapshot? = null,
    val toast: Toast? = null,
    /** The week's nutrients; null until the first snapshot. */
    val nutrients: NutrientReport? = null,
    /** Full weight trend history for the `Fase` and `6 mesi` chart ranges. */
    val allTrendPoints: ImmutableList<WeightTrendPoint> = persistentListOf(),
    /** Active and archived phases oldest-first, for vertical phase boundary markers. */
    val allPhases: ImmutableList<Phase> = persistentListOf(),
    /** Daily logged kcal over the last 6 months, for `EnergyLane`. */
    val dailyIntakes: ImmutableList<ChartDayIntake> = persistentListOf(),
    /** Budget kcal steps over time, for `EnergyLane`. */
    val kcalSteps: ImmutableList<KcalTargetStep> = persistentListOf(),
) {
    /** Today's scale reading, once logged. */
    val todayWeightKg: Double?
        get() =
            snapshot
                ?.trendPoints
                ?.lastOrNull()
                ?.takeIf { it.date == today }
                ?.rawKg
}

/** What the Andamento tab does: log the morning weight. The plan has its own actions. */
interface TrendActions {
    fun onReview(date: LocalDate, review: IntakeReview?)

    /** The day may have changed and Health Connect may have new weights. */
    fun onShown()

    fun onLogWeight(weightKg: Double)

    /** Copies the last two weeks as Markdown, for pasting into an AI assistant. */
    fun onCopyForCoach()

    fun onToastTimeout(toastId: Long)
}

/**
 * The Andamento tab: the weight trend, the estimated TDEE, phase charts and the last week,
 * all computed from the diary and the weight log for the current date.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrendViewModel(
    private val repos: PlanRepositories,
    private val ids: IdSource,
    private val clock: Clock,
    private val syncWeights: suspend () -> Unit = {},
    private val background: kotlin.coroutines.CoroutineContext = kotlin.coroutines.EmptyCoroutineContext,
    private val copyText: (String) -> Unit = {},
) : ViewModel(),
    TrendActions {
    private val today = MutableStateFlow(LocalDate.now(clock))
    private val toast = MutableStateFlow<Toast?>(null)

    private val history =
        today.flatMapLatest { day ->
            val from = day.minusDays(HISTORY_DAYS)
            combine(
                repos.weights.weights,
                repos.plan.observeAllPhases(),
                repos.plan.budgets,
                repos.diary.dailyTotals(from, day),
            ) { weights, phases, budgets, mealsByDay ->
                val trend = MetabolicEngine.computeEwma(weights).filter { !it.date.isAfter(day) }.toImmutableList()
                val intakes =
                    mealsByDay.entries
                        .sortedBy { it.key }
                        .mapNotNull { (date, totals) ->
                            val kcal = totals.kcal
                            if (kcal > 0) ChartDayIntake(date, kcal) else null
                        }.toImmutableList()
                val steps =
                    budgets
                        .sortedBy { it.effectiveFrom }
                        .map { KcalTargetStep(it.effectiveFrom, it.average.kcal) }
                        .toImmutableList()
                ChartHistory(trend, phases.toImmutableList(), intakes, steps)
            }.flowOn(background)
        }

    private val week =
        today.flatMapLatest { day ->
            val snapshots = metabolicSnapshots(day, repos.weights, repos.diary, repos.plan, repos.settings, repos.steps, background)
            combine(withNutrients(day, snapshots, repos.diary, repos.settings, background), history) { (snapshot, nutrients), chart ->
                TrendUiState(
                    today = day,
                    snapshot = snapshot,
                    nutrients = nutrients,
                    allTrendPoints = chart.trendPoints,
                    allPhases = chart.phases,
                    dailyIntakes = chart.intakes,
                    kcalSteps = chart.steps,
                )
            }
        }

    val state: StateFlow<TrendUiState> =
        combine(week, toast) { current, message -> current.copy(toast = message) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TrendUiState(LocalDate.now(clock)))

    override fun onReview(date: LocalDate, review: IntakeReview?) {
        if (date >= LocalDate.now(clock)) return
        viewModelScope.launch {
            repos.settings.update { settings ->
                val key = date.toString()
                val old = settings.plan.intakeReviews
                val updated = if (review == null) old - key else old + (key to review)
                settings.copy(plan = settings.plan.copy(intakeReviews = updated))
            }
        }
    }

    override fun onShown() {
        today.value = LocalDate.now(clock)
        viewModelScope.launch { syncWeights() }
    }

    /** The morning weigh-in goes on today, whatever day the diary shows. */
    override fun onLogWeight(weightKg: Double) {
        viewModelScope.launch {
            repos.weights.log(LocalDate.now(clock), weightKg)
            show(AppMessage.WeightLogged(weightKg))
        }
    }

    override fun onCopyForCoach() {
        viewModelScope.launch {
            val day = LocalDate.now(clock)
            val from = day.minusDays(CoachSummary.DAYS - 1L)
            val meals = repos.diary.mealsInRange(from, day).first()
            val budgets = repos.plan.budgets.first()
            val kinds = repos.plan.dayKinds(from, day).first()
            val weights =
                repos.weights.weights
                    .first()
                    .associate { it.date to it.weightKg }
            val settings = repos.settings.settings.first()
            val activePhase = repos.plan.observeActivePhase().first()
            val pastPhases = repos.plan.observePhaseHistory().first()
            val checkInLogs = repos.plan.observeCheckInLogs().first()
            val days =
                generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(day) }.map { date ->
                    val targets = PlanBudget.on(budgets, date).on(date, kinds[date])
                    CoachDay(date, meals[date].orEmpty(), targets.targets, targets.kind, weights[date])
                }
            val snapshots = metabolicSnapshots(day, repos.weights, repos.diary, repos.plan, repos.settings, repos.steps)
            val (snapshot, nutrients) = withNutrients(day, snapshots, repos.diary, repos.settings).first()
            val guardrails =
                Guardrails.evaluate(
                    GuardrailInputs(
                        today = day,
                        phase = activePhase,
                        profile = settings.plan.profile,
                        targets = PlanBudget.on(budgets, day).average,
                        trendWeightKg = snapshot.latestEwmaKg,
                        estimatedTdeeKcal = snapshot.estimatedTdee,
                        recentRatePct = PhaseEngine.recentRatePct(snapshot.trendPoints),
                        checkInLogs = checkInLogs,
                        dismissed = settings.plan.dismissedGuardrails,
                    ),
                )
            val input =
                CoachInput(
                    days = days.toList(),
                    plan = settings.plan,
                    diet = settings.diet,
                    snapshot = snapshot,
                    nutrients = nutrients,
                    supplements = settings.supplements,
                    activePhase = activePhase,
                    pastPhases = pastPhases,
                    checkInLogs = checkInLogs,
                    guardrails = guardrails,
                )
            copyText(CoachSummary.markdown(input))
        }
    }

    override fun onToastTimeout(toastId: Long) = toast.update { if (it?.id == toastId) null else it }

    private fun show(message: AppMessage) {
        toast.value = Toast(ids.next(), message)
    }

    private data class ChartHistory(
        val trendPoints: ImmutableList<WeightTrendPoint>,
        val phases: ImmutableList<Phase>,
        val intakes: ImmutableList<ChartDayIntake>,
        val steps: ImmutableList<KcalTargetStep>,
    )

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
