package dev.antomanc.kateki.ui.diary

import androidx.compose.runtime.Immutable
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.shared.Toast
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import java.time.LocalDate
import java.time.LocalTime

/** Which sheet is open over the day. */
@Immutable
sealed interface DaySheet {
    data class MealDetail(
        val mealId: Long,
    ) : DaySheet

    data object Camera : DaySheet
}

/** Where a launcher shortcut or the widget drops the user: typing, dictating or the camera. */
enum class QuickLog { WRITE, DICTATE, CAMERA }

@Immutable
data class DayUiState(
    val date: LocalDate,
    val today: LocalDate,
    val meals: ImmutableList<Meal>,
    val summary: DaySummary,
    val dayKind: DayKind? = null,
    val presets: ImmutableList<Preset>,
    val settings: UserSettings,
    val hasPreviousDayMeals: Boolean = false,
    val draft: String = "",
    /** A photo attached to the draft, sent with it. */
    val draftPhoto: String? = null,
    val isDictating: Boolean = false,
    /** A scanned barcode is being looked up; the camera shows it and ignores further codes. */
    val isLookingUpProduct: Boolean = false,
    val selectedMealId: Long? = null,
    val sheet: DaySheet? = null,
    val expandedItemId: Long? = null,
    val isRefining: Boolean = false,
    val toast: Toast? = null,
    /** A shortcut asked to start logging; the dock acts on it once and reports back. */
    val quickLog: QuickLog? = null,
    /** False only for the placeholder state shown before the repositories first emit. */
    val isLoaded: Boolean = true,
) {
    val isToday: Boolean get() = date == today

    val openMeal: Meal?
        get() = (sheet as? DaySheet.MealDetail)?.let { open -> meals.firstOrNull { it.id == open.mealId } }

    /** A meal counts as saved when a preset carries its name. */
    val isOpenMealSaved: Boolean
        get() = openMeal?.let { meal -> presets.any { it.name.equals(meal.title, ignoreCase = true) } } == true

    /** First-launch setup, only on a fresh install with no meals or provider yet. */
    val showOnboarding: Boolean
        get() = isLoaded && !settings.onboardingDone && sheet == null && meals.isEmpty() && settings.ai == null

    companion object {
        fun empty(
            date: LocalDate,
            settings: UserSettings,
        ) = DayUiState(
            date = date,
            today = date,
            meals = persistentListOf(),
            summary = DaySummary(RoundedNutrients.ZERO, Targets.DEFAULT, Targets.DEFAULT.kcal),
            presets = persistentListOf(),
            settings = settings,
            isLoaded = false,
        )
    }
}

/** What the meal sheet does with the open meal as a whole. */
interface MealActions {
    /** Logs the open meal again, today at the current time (yesterday's lunch, a second coffee). */
    fun onRepeatMeal()

    /**
     * Batch cooking: the open meal was a whole pot or tray. It becomes one portion ([share] of
     * it), and that portion is saved as a usual for the next servings.
     */
    fun onSplitMeal(share: Double)

    fun onSaveAsPreset()

    fun onRefine(instruction: String)

    fun onUpdateMealTime(time: LocalTime)
}

/** Ingredient-level gestures and editing inside an open meal. */
interface IngredientActions {
    fun onItemClick(itemId: Long)

    fun onGramsChange(
        itemId: Long,
        grams: Int,
    )

    fun onGramsSettle(itemId: Long)

    fun onRemoveItem(itemId: Long)
}

/** Saved usuals on the day: quick-log and delete (the settings tab renames them). */
interface PresetActions {
    fun onQuickAdd(presetId: Long)

    fun onDeletePreset(presetId: Long)
}

/** Navigating between days and copying a previous day onto an empty day. */
interface DayNavigationActions {
    fun onPreviousDay()

    fun onNextDay()

    fun onJumpToToday()

    fun onCopyPreviousDay()

    /** Flips the viewed day between training and rest targets when cycling is enabled. */
    fun onToggleDayKind()
}

/** Every user intent on the day screen. The ViewModel implements it; previews and tests can stub it. */
interface DayActions :
    MealActions,
    IngredientActions,
    PresetActions,
    DayNavigationActions {
    fun onDraftChange(text: String)

    fun onSubmit()

    /** Starts dictation, or stops it while listening. The UI has the microphone permission by then. */
    fun onDictate()

    /** The user declined the microphone permission. */
    fun onDictationDenied()

    fun onOpenCamera()

    fun onPhotoTaken(uri: String)

    fun onPhotoFailed()

    fun onRemovePhoto()

    /** The user declined the camera permission. */
    fun onCameraDenied()

    /** The camera read a barcode: look the product up and log it at its declared serving. */
    fun onBarcode(code: String)

    fun onMealClick(mealId: Long)

    fun onDismissSheet()

    fun onClarificationAnswer(
        mealId: Long,
        optionIndex: Int,
    )

    /** Deletes a whole meal, undoable from the toast. */
    fun onDeleteMeal(mealId: Long)

    /** The toast's button: undo, or (with the screen opening the settings tab) dismiss. */
    fun onToastAction()

    fun onToastTimeout(toastId: Long)

    /** A launcher shortcut or the widget: back to today with nothing open, then the dock takes over. */
    fun onQuickLog(request: QuickLog)

    /** The dock focused the field, started dictation or opened the camera for [DayUiState.quickLog]. */
    fun onQuickLogHandled()
}
