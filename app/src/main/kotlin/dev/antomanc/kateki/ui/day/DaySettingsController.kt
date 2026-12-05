package dev.antomanc.kateki.ui.day

import dev.antomanc.kateki.core.data.DailyTargetRepository
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.WeightRepository
import dev.antomanc.kateki.core.model.AdaptiveSettings
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.MetabolicEngine
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.TargetOrigin
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingTargets
import dev.antomanc.kateki.core.model.UserSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Owns settings mutations, training/rest day overrides, weight logging, and Adaptive TDEE
 * check-ins so [DayViewModel] stays focused on diary logging and editing.
 */
internal class DaySettingsController(
    private val scope: CoroutineScope,
    private val settings: SettingsRepository,
    private val dailyTargets: DailyTargetRepository,
    private val weights: WeightRepository,
    private val diary: DiaryRepository,
    private val currentDay: () -> LocalDate,
    private val currentSnapshot: () -> MetabolicSnapshot?,
    private val openTrendSheet: () -> Unit,
    private val showToast: (DayMessage) -> Unit,
) : SettingsActions,
    TrendActions {
    fun observeMetabolic(today: LocalDate): Flow<MetabolicSnapshot> =
        combine(
            weights.weights,
            diary.mealsInRange(today.minusDays(TREND_WINDOW_DAYS), today),
            settings.settings,
        ) { weightEntries, rangeMeals, current ->
            val dailyIntakes =
                rangeMeals.mapValues { (_, dayMeals) ->
                    NutritionCalculator.summary(dayMeals, current.targets).consumed
                }
            MetabolicEngine.analyze(today, weightEntries, dailyIntakes, current)
        }

    override fun onThemeChange(theme: ThemePreference) = update { it.copy(theme = theme) }

    override fun onDietProfileChange(profile: DietaryProfile) = update { it.copy(diet = it.diet.copy(profile = profile)) }

    override fun onDietNotesChange(notes: String) =
        update { it.copy(diet = it.diet.copy(notes = notes.replace('\n', ' ').take(MAX_NOTES))) }

    override fun onTargetsChange(targets: Targets) = update { it.copy(targets = targets) }

    override fun onTrainingTargetsChange(trainingTargets: TrainingTargets) = update { it.copy(trainingTargets = trainingTargets) }

    override fun onAdaptiveSettingsChange(adaptive: AdaptiveSettings) = update { it.copy(adaptive = adaptive) }

    override fun onHealthConnectChange(enabled: Boolean) = update { it.copy(healthConnect = enabled) }

    override fun onOpenTrend() = openTrendSheet()

    override fun onLogWeight(weightKg: Double) {
        val day = currentDay()
        scope.launch {
            weights.log(day, weightKg)
            showToast(DayMessage.WeightLogged(weightKg))
        }
    }

    override fun onApplyTargetProposal() {
        val proposal = currentSnapshot()?.proposal ?: return
        scope.launch {
            settings.update { it.copy(targets = proposal.targets) }
            showToast(DayMessage.AdaptiveTargetsApplied(proposal.targets.kcal))
        }
    }

    fun toggleDayKind() {
        val day = currentDay()
        scope.launch {
            val current = settings.settings.first()
            if (!current.trainingTargets.enabled) return@launch
            val override = dailyTargets.observe(day).first()
            val (_, currentKind) = current.resolveDayTargets(day, override)
            val nextKind = if (currentKind == DayKind.TRAINING) DayKind.REST else DayKind.TRAINING
            val scheduledKind =
                if (day.dayOfWeek.value in current.trainingTargets.trainingDays) DayKind.TRAINING else DayKind.REST
            if (nextKind == scheduledKind) {
                dailyTargets.clear(day)
            } else {
                val target = if (nextKind == DayKind.TRAINING) current.trainingTargets.training else current.targets
                dailyTargets.set(day, target, TargetOrigin.MANUAL)
            }
        }
    }

    fun completeOnboarding() = update { it.copy(onboardingDone = true) }

    suspend fun learnItemGestures() {
        if (!settings.settings.first().knowsItemGestures) {
            settings.update { it.copy(knowsItemGestures = true) }
        }
    }

    private fun update(transform: (UserSettings) -> UserSettings) {
        scope.launch { settings.update(transform) }
    }

    private companion object {
        const val TREND_WINDOW_DAYS = 28L
        const val MAX_NOTES = 120
    }
}
