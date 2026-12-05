package dev.antomanc.kateki.ui.day

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingTargets
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightGoal
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The settings tab: preferences, targets, the weight goal and the Health Connect switches. */
class SettingsViewModel(
    private val settings: SettingsRepository,
    initialSettings: UserSettings,
) : ViewModel(),
    SettingsActions {
    val state: StateFlow<UserSettings> =
        settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), initialSettings)

    override fun onThemeChange(theme: ThemePreference) = update { it.copy(theme = theme) }

    override fun onDietProfileChange(profile: DietaryProfile) = update { it.copy(diet = it.diet.copy(profile = profile)) }

    override fun onDietNotesChange(notes: String) =
        update { it.copy(diet = it.diet.copy(notes = notes.replace('\n', ' ').take(MAX_NOTES))) }

    override fun onTargetsChange(targets: Targets) = update { it.copy(targets = targets) }

    override fun onTrainingTargetsChange(trainingTargets: TrainingTargets) = update { it.copy(trainingTargets = trainingTargets) }

    override fun onWeightGoalChange(goal: WeightGoal) = update { it.copy(goal = goal) }

    override fun onHealthConnectChange(enabled: Boolean) = update { it.copy(healthConnect = enabled) }

    override fun onHealthWeightChange(enabled: Boolean) = update { it.copy(healthWeight = enabled) }

    private fun update(transform: (UserSettings) -> UserSettings) {
        viewModelScope.launch { settings.update(transform) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val MAX_NOTES = 120
    }
}
