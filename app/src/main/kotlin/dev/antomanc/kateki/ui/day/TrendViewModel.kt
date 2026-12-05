package dev.antomanc.kateki.ui.day

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.WeightRepository
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MetabolicEngine
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.Targets
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

@Immutable
data class TrendUiState(
    val snapshot: MetabolicSnapshot? = null,
    val targets: Targets = Targets.DEFAULT,
    val toast: Toast? = null,
)

/** What the Andamento tab does: log the morning weight, take the weekly proposal. */
interface TrendActions {
    /** The tab came on screen: the day may have changed, and Health Connect may have new weights. */
    fun onShown()

    fun onLogWeight(weightKg: Double)

    fun onApplyTargetProposal()

    fun onToastTimeout(toastId: Long)
}

/**
 * The Andamento tab: the weight trend, the estimated TDEE and the last week, all computed from
 * the diary and the weight log for the current date, which follows the clock across midnight.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrendViewModel(
    private val settings: SettingsRepository,
    private val weights: WeightRepository,
    diary: DiaryRepository,
    private val ids: IdSource,
    private val clock: Clock,
    private val syncWeights: suspend () -> Unit = {},
) : ViewModel(),
    TrendActions {
    private val today = MutableStateFlow(LocalDate.now(clock))
    private val toast = MutableStateFlow<Toast?>(null)

    private val snapshot =
        today.flatMapLatest { day ->
            combine(
                weights.weights,
                diary.mealsInRange(day.minusDays(WINDOW_DAYS), day),
                settings.settings,
            ) { entries, meals, current ->
                val intakes = meals.mapValues { (_, dayMeals) -> NutritionCalculator.summary(dayMeals, current.targets).consumed }
                MetabolicEngine.analyze(day, entries, intakes, current) to current.targets
            }
        }

    val state: StateFlow<TrendUiState> =
        combine(snapshot, toast) { (metabolic, targets), message -> TrendUiState(metabolic, targets, message) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TrendUiState())

    override fun onShown() {
        today.value = LocalDate.now(clock)
        viewModelScope.launch { syncWeights() }
    }

    /** The morning weigh-in goes on today, whatever day the diary shows. */
    override fun onLogWeight(weightKg: Double) {
        viewModelScope.launch {
            weights.log(LocalDate.now(clock), weightKg)
            show(DayMessage.WeightLogged(weightKg))
        }
    }

    override fun onApplyTargetProposal() {
        val proposal = state.value.snapshot?.proposal ?: return
        viewModelScope.launch {
            settings.update { it.copy(targets = proposal.targets) }
            show(DayMessage.AdaptiveTargetsApplied(proposal.targets.kcal))
        }
    }

    override fun onToastTimeout(toastId: Long) = toast.update { if (it?.id == toastId) null else it }

    private fun show(message: DayMessage) {
        toast.value = Toast(ids.next(), message)
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val WINDOW_DAYS = 28L
    }
}
