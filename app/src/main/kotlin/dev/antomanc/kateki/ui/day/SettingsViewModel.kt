package dev.antomanc.kateki.ui.day

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.SupplementHistory
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

/** The settings tab: preferences and the Health Connect switches. The plan has its own sheet. */
class SettingsViewModel(
    private val settings: SettingsRepository,
    initialSettings: UserSettings,
    private val ids: IdSource,
    private val clock: Clock,
) : ViewModel(),
    SettingsActions {
    val state: StateFlow<UserSettings> =
        settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), initialSettings)

    override fun onThemeChange(theme: ThemePreference) = update { it.copy(theme = theme) }

    override fun onDietProfileChange(profile: DietaryProfile) = update { it.copy(diet = it.diet.copy(profile = profile)) }

    override fun onDietNotesChange(notes: String) =
        update { it.copy(diet = it.diet.copy(notes = notes.replace('\n', ' ').take(MAX_NOTES))) }

    override fun onHealthConnectChange(enabled: Boolean) = update { it.copy(healthConnect = enabled) }

    override fun onHealthWeightChange(enabled: Boolean) = update { it.copy(healthWeight = enabled) }

    /**
     * Saves a supplement; a new dose or schedule counts from today and leaves the past as it was
     * (SupplementHistory). Nameless or empty ones are not saved.
     */
    override fun onSaveSupplement(draft: SupplementDraft) {
        val name = draft.name.trim().take(MAX_NAME)
        val doses = draft.doses.filterValues { it > 0.0 }
        if (name.isEmpty() || doses.isEmpty()) return
        update { current ->
            val today = LocalDate.now(clock)
            current.copy(supplements = SupplementHistory.save(current.supplements, draft.id, name, doses, draft.days, today, ids::next))
        }
    }

    /** Stops a supplement from today: the days it was taken keep counting. */
    override fun onDeleteSupplement(id: Long) =
        update { current -> current.copy(supplements = SupplementHistory.stop(current.supplements, id, LocalDate.now(clock))) }

    private fun update(transform: (UserSettings) -> UserSettings) {
        viewModelScope.launch { settings.update(transform) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val MAX_NOTES = 120
        const val MAX_NAME = 40
    }
}
