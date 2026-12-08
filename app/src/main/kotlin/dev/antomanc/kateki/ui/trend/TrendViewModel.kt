package dev.antomanc.kateki.ui.trend

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.model.CoachDay
import dev.antomanc.kateki.core.model.CoachInput
import dev.antomanc.kateki.core.model.CoachSummary
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.NutrientReport
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.ui.plan.PlanRepositories
import dev.antomanc.kateki.ui.plan.metabolicSnapshots
import dev.antomanc.kateki.ui.plan.withNutrients
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.Toast
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

@Immutable
data class TrendUiState(
    val today: LocalDate,
    val snapshot: MetabolicSnapshot? = null,
    val toast: Toast? = null,
    /** The week's nutrients; null until the first snapshot. */
    val nutrients: NutrientReport? = null,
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
    /** The tab came on screen: the day may have changed, and Health Connect may have new weights. */
    fun onShown()

    fun onLogWeight(weightKg: Double)

    /** Copies the last two weeks as Markdown, for pasting into an AI assistant. */
    fun onCopyForCoach()

    fun onToastTimeout(toastId: Long)
}

/**
 * The Andamento tab: the weight trend, the estimated TDEE and the last week, all computed from
 * the diary and the weight log for the current date, which follows the clock across midnight.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrendViewModel(
    private val repos: PlanRepositories,
    private val ids: IdSource,
    private val clock: Clock,
    private val syncWeights: suspend () -> Unit = {},
    private val copyText: (String) -> Unit = {},
) : ViewModel(),
    TrendActions {
    private val today = MutableStateFlow(LocalDate.now(clock))
    private val toast = MutableStateFlow<Toast?>(null)

    private val week =
        today.flatMapLatest { day ->
            val snapshots = metabolicSnapshots(day, repos.weights, repos.diary, repos.plan, repos.settings)
            withNutrients(day, snapshots, repos.diary, repos.settings).map { (snapshot, nutrients) ->
                TrendUiState(day, snapshot, nutrients = nutrients)
            }
        }

    val state: StateFlow<TrendUiState> =
        combine(week, toast) { current, message -> current.copy(toast = message) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TrendUiState(LocalDate.now(clock)))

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
            val days =
                generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(day) }.map { date ->
                    val targets = PlanBudget.on(budgets, date).on(date, kinds[date])
                    CoachDay(date, meals[date].orEmpty(), targets.targets, targets.kind, weights[date])
                }
            // Computed for the tapped date, not taken from the screen, which may still show yesterday.
            val snapshots = metabolicSnapshots(day, repos.weights, repos.diary, repos.plan, repos.settings)
            val (snapshot, nutrients) = withNutrients(day, snapshots, repos.diary, repos.settings).first()
            val input = CoachInput(days.toList(), settings.plan, settings.diet, snapshot, nutrients, settings.supplements)
            copyText(CoachSummary.markdown(input))
        }
    }

    override fun onToastTimeout(toastId: Long) = toast.update { if (it?.id == toastId) null else it }

    private fun show(message: AppMessage) {
        toast.value = Toast(ids.next(), message)
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
