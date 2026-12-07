package dev.antomanc.kateki.ui.settings

import androidx.compose.runtime.Immutable
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.shared.Toast
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import java.time.DayOfWeek

/** What the settings tab shows: the preferences, the usuals to rename or delete, and its toast. */
@Immutable
data class SettingsUiState(
    val settings: UserSettings,
    val presets: ImmutableList<Preset> = persistentListOf(),
    val toast: Toast? = null,
)

/** Preference changes from the settings tab, and the usuals it manages. */
interface SettingsActions {
    fun onThemeChange(theme: ThemePreference)

    fun onDietProfileChange(profile: DietaryProfile)

    fun onDietNotesChange(notes: String)

    /** Turns the Health Connect meal mirror on (permission already granted) or off. */
    fun onHealthConnectChange(enabled: Boolean)

    /** Turns weight sync with Health Connect (read and write) on (permissions granted) or off. */
    fun onHealthWeightChange(enabled: Boolean)

    /** Adds a supplement ([SupplementDraft.id] null) or replaces the one with that id. */
    fun onSaveSupplement(draft: SupplementDraft)

    fun onDeleteSupplement(id: Long)

    fun onRenamePreset(
        presetId: Long,
        name: String,
    )

    /** Deletes a usual, undoable from the toast. */
    fun onDeletePreset(presetId: Long)

    /** The toast's undo. */
    fun onToastAction()

    fun onToastTimeout(toastId: Long)
}

/** A supplement being written in settings: doses per day taken, on [days] (empty: every day). */
@Immutable
data class SupplementDraft(
    val id: Long? = null,
    val name: String = "",
    val doses: Map<Nutrient, Double> = emptyMap(),
    val days: Set<DayOfWeek> = emptySet(),
)
