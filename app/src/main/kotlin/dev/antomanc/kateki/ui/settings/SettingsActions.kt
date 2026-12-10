package dev.antomanc.kateki.ui.settings

import androidx.compose.runtime.Immutable
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.shared.Toast
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import java.time.DayOfWeek

/** What the settings tab shows: the preferences, the usuals and learned portions to manage, and its toast. */
@Immutable
data class SettingsUiState(
    val settings: UserSettings,
    val presets: ImmutableList<Preset> = persistentListOf(),
    val memories: ImmutableList<FoodMemory> = persistentListOf(),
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

    /** Turns on-device Android AppFunctions exposure on or off. */
    fun onAppFunctionsChange(enabled: Boolean)

    /** Adds a supplement ([SupplementDraft.id] null) or replaces the one with that id. */
    fun onSaveSupplement(draft: SupplementDraft)

    fun onDeleteSupplement(id: Long)

    fun onRenamePreset(
        presetId: Long,
        name: String,
    )

    /** Deletes a usual, undoable from the toast. */
    fun onDeletePreset(presetId: Long)

    /** Sets the portion learned for a food by hand (1–3000 g). */
    fun onUpdateMemoryGrams(
        canonicalKey: String,
        grams: Int,
    )

    /** Forgets a learned portion, undoable from the toast. */
    fun onDeleteMemory(canonicalKey: String)

    /** The undo of toast [toastId]; nothing if another toast has replaced it. */
    fun onToastAction(toastId: Long)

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

/** The supplements list: nothing open, or one supplement (new when its id is null) being written. */
@Immutable
sealed interface SupplementEditorState {
    data object Idle : SupplementEditorState

    data class Editing(
        val draft: SupplementDraft,
        /** The nutrient list is open to add a dose; it opens by itself while there is none. */
        val pickingNutrient: Boolean = draft.doses.isEmpty(),
    ) : SupplementEditorState
}

/** The usuals in settings: none renamed, or one with the name being typed. */
@Immutable
sealed interface UsualEditState {
    data object Idle : UsualEditState

    data class Renaming(
        val presetId: Long,
        val draft: String,
    ) : UsualEditState
}

/** The learned portions in settings: none edited, or one with the grams being typed. */
@Immutable
sealed interface FoodMemoryEditState {
    data object Idle : FoodMemoryEditState

    /** [draftText] is the field as typed, empty or out of range included; [grams] is what Save would save. */
    data class Editing(
        val canonicalKey: String,
        val draftText: String,
    ) : FoodMemoryEditState {
        val grams: Int? get() = draftText.toIntOrNull()?.takeIf { it in GRAMS }
    }

    companion object {
        /** A portion set by hand: at least a gram, at most a big pot. */
        val GRAMS = 1..3000
    }
}
