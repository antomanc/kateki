package dev.antomanc.kateki.ui.day

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Supplement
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

    /** A new supplement counts from today; an edited one keeps its start. Nameless or empty ones are not saved. */
    override fun onSaveSupplement(draft: SupplementDraft) {
        val name = draft.name.trim().take(MAX_NAME)
        val doses = draft.doses.filterValues { it > 0.0 }
        if (name.isEmpty() || doses.isEmpty()) return
        update { current ->
            val existing = current.supplements.firstOrNull { it.id == draft.id }
            val saved =
                existing?.copy(name = name, doses = doses, days = draft.days)
                    ?: Supplement(ids.next(), name, doses, draft.days, LocalDate.now(clock))
            val supplements =
                if (existing == null) current.supplements + saved else current.supplements.map { if (it.id == saved.id) saved else it }
            current.copy(supplements = supplements)
        }
    }

    override fun onDeleteSupplement(id: Long) =
        update { current ->
            current.copy(
                supplements = current.supplements.filterNot { it.id == id },
            )
        }

    private fun update(transform: (UserSettings) -> UserSettings) {
        viewModelScope.launch { settings.update(transform) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val MAX_NOTES = 120
        const val MAX_NAME = 40
    }
}
