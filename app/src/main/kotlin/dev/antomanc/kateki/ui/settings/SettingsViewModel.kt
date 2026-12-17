package dev.antomanc.kateki.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.data.FoodMemoryRepository
import dev.antomanc.kateki.core.data.PresetRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.model.DiaryDisplayPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MeasurementUnits
import dev.antomanc.kateki.core.model.SupplementHistory
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.Toast
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

/**
 * The settings tab: preferences, the Health Connect switches, the usuals and the learned
 * portions. The plan has its own sheet, the AI provider and the backup their own ViewModels.
 */
class SettingsViewModel(
    private val settings: SettingsRepository,
    private val presets: PresetRepository,
    private val foodMemory: FoodMemoryRepository,
    initialSettings: UserSettings,
    private val ids: IdSource,
    private val clock: Clock,
) : ViewModel(),
    SettingsActions {
    /** The toast on screen and, for something deleted, how its undo puts it back. */
    private data class ActiveToast(
        val toast: Toast,
        val undo: (suspend () -> Unit)? = null,
    )

    private val active = MutableStateFlow<ActiveToast?>(null)

    val state: StateFlow<SettingsUiState> =
        combine(settings.settings, presets.presets, foodMemory.memories, active) { current, usuals, memories, shown ->
            SettingsUiState(current, usuals.toImmutableList(), memories.toImmutableList(), shown?.toast)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SettingsUiState(initialSettings))

    override fun onUnitsChange(units: MeasurementUnits) = update { it.copy(units = units) }

    override fun onThemeChange(theme: ThemePreference) = update { it.copy(theme = theme) }

    override fun onDiaryDisplayChange(display: DiaryDisplayPreferences) = update { it.copy(diaryDisplay = display) }

    override fun onDietProfileChange(profile: DietaryProfile) = update { it.copy(diet = it.diet.copy(profile = profile)) }

    override fun onDietNotesChange(notes: String) =
        update { it.copy(diet = it.diet.copy(notes = notes.replace('\n', ' ').take(MAX_NOTES))) }

    override fun onHealthConnectChange(enabled: Boolean) = update { it.copy(healthConnect = enabled) }

    override fun onHealthStepsChange(enabled: Boolean) = update { it.copy(healthSteps = enabled) }

    override fun onHealthWeightChange(enabled: Boolean) = update { it.copy(healthWeight = enabled) }

    override fun onAppFunctionsChange(enabled: Boolean) = update { it.copy(appFunctions = enabled) }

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

    override fun onRenamePreset(
        presetId: Long,
        name: String,
    ) {
        val cleaned = name.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            presets.rename(presetId, cleaned)
            show(ActiveToast(Toast(ids.next(), AppMessage.PresetRenamed(cleaned))))
        }
    }

    override fun onDeletePreset(presetId: Long) {
        viewModelScope.launch {
            val preset = presets.presets.first().firstOrNull { it.id == presetId } ?: return@launch
            presets.remove(presetId)
            show(ActiveToast(Toast(ids.next(), AppMessage.PresetDeleted(preset.name), ToastAction.UNDO)) { presets.add(preset) })
        }
    }

    /** Forgets a saved product, undoable from the toast. */
    override fun onDeleteMemory(canonicalKey: String) {
        viewModelScope.launch {
            val memory = foodMemory.remove(canonicalKey) ?: return@launch
            val toast = Toast(ids.next(), AppMessage.MemoryDeleted(memory.preferredName), ToastAction.UNDO)
            show(ActiveToast(toast) { foodMemory.restore(memory) })
        }
    }

    override fun onToastAction(toastId: Long) {
        val pressed = active.getAndUpdate { if (it?.toast?.id == toastId) null else it }?.takeIf { it.toast.id == toastId }
        val undo = pressed?.undo ?: return
        viewModelScope.launch { undo() }
    }

    override fun onToastTimeout(toastId: Long) = active.update { if (it?.toast?.id == toastId) null else it }

    private fun show(toast: ActiveToast) {
        active.value = toast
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
