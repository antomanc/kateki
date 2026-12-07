package dev.antomanc.kateki.ui.day

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.NutrientReport
import dev.antomanc.kateki.ui.plan.PlanRepositories
import dev.antomanc.kateki.ui.plan.metabolicSnapshots
import dev.antomanc.kateki.ui.plan.withNutrients
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
            show(DayMessage.WeightLogged(weightKg))
        }
    }

    override fun onToastTimeout(toastId: Long) = toast.update { if (it?.id == toastId) null else it }

    private fun show(message: DayMessage) {
        toast.value = Toast(ids.next(), message)
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
