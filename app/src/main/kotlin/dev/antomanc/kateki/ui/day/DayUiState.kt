package dev.antomanc.kateki.ui.day

import androidx.compose.runtime.Immutable
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.model.AdaptiveSettings
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingTargets
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.platform.DictationProblem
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

    data class FoodSearch(
        val mealId: Long,
    ) : DaySheet

    data object Settings : DaySheet

    data object Camera : DaySheet

    data object Trend : DaySheet
}

/** One offline food candidate shown in the ingredient picker (from user memory or `nutrition_core.db`). */
@Immutable
data class FoodSearchCandidate(
    val foodKey: String,
    val name: String,
    val defaultGrams: Int,
    val per100g: Nutrients,
    val weightState: WeightState,
    val source: NutritionSource,
    val isAddedFat: Boolean = false,
    val fromMemory: Boolean = false,
)

/** Confirmations, resolved to localized text by the UI. */
@Immutable
sealed interface DayMessage {
    data class GramsRemembered(
        val grams: Int,
        val itemName: String,
    ) : DayMessage

    data class ItemRemoved(
        val itemName: String,
    ) : DayMessage

    data class ClarificationAnswered(
        val answer: String,
    ) : DayMessage

    data class PresetAdded(
        val name: String,
    ) : DayMessage

    data class PresetDeleted(
        val name: String,
    ) : DayMessage

    data class PresetRenamed(
        val name: String,
    ) : DayMessage

    data class IngredientAdded(
        val name: String,
    ) : DayMessage

    data class WeightStateConverted(
        val itemName: String,
        val state: WeightState,
    ) : DayMessage

    data class WeightStateUnavailable(
        val itemName: String,
    ) : DayMessage

    data object DayCopied : DayMessage

    data class TimeUpdated(
        val time: LocalTime,
    ) : DayMessage

    data object MealDeleted : DayMessage

    data object SavedAsPreset : DayMessage

    data object Repeated : DayMessage

    /** The meal is now one portion of the batch, saved among the usuals. */
    data class Split(
        val kcal: Int,
    ) : DayMessage

    data object Refined : DayMessage

    data class DictationFailed(
        val problem: DictationProblem,
    ) : DayMessage

    data object MicrophoneDenied : DayMessage

    /** The barcode is not on Open Food Facts, or its entry lacks nutrition facts. */
    data object ProductNotFound : DayMessage

    data object ProductLookupFailed : DayMessage

    data object PhotoFailed : DayMessage

    data object CameraDenied : DayMessage

    /** No network (or the user's own server is down): the meal waits and is estimated later. */
    data object Queued : DayMessage

    /** A meal or a correction could not be estimated, and why. */
    data class EstimateFailed(
        val reason: EstimationException.Reason,
    ) : DayMessage

    data class WeightLogged(
        val weightKg: Double,
    ) : DayMessage

    data class AdaptiveTargetsApplied(
        val kcal: Int,
    ) : DayMessage
}

/** Where a launcher shortcut or the widget drops the user: typing, dictating or the camera. */
enum class QuickLog { WRITE, DICTATE, CAMERA }

/** What the toast's one button does. */
enum class ToastAction { UNDO, OPEN_SETTINGS }

@Immutable
data class Toast(
    val id: Long,
    val message: DayMessage,
    val action: ToastAction? = null,
)

@Immutable
data class DayUiState(
    val date: LocalDate,
    val today: LocalDate,
    val meals: ImmutableList<Meal>,
    val summary: DaySummary,
    val dayKind: DayKind? = null,
    val metabolic: MetabolicSnapshot? = null,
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
    val foodSearchQuery: String = "",
    val foodSearchResults: ImmutableList<FoodSearchCandidate> = persistentListOf(),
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

    /** First-launch serene setup sheet, only on a fresh install with no meals or provider yet. */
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
            summary = DaySummary(RoundedNutrients.ZERO, settings.targets, settings.targets.kcal),
            presets = persistentListOf(),
            settings = settings,
            isLoaded = false,
        )
    }
}

/** Preference changes from the settings sheet. */
interface SettingsActions {
    fun onThemeChange(theme: ThemePreference)

    fun onDietProfileChange(profile: DietaryProfile)

    fun onDietNotesChange(notes: String)

    fun onTargetsChange(targets: Targets)

    fun onTrainingTargetsChange(trainingTargets: TrainingTargets)

    fun onAdaptiveSettingsChange(adaptive: AdaptiveSettings)

    /** Turns the Health Connect mirror on (permission already granted) or off. */
    fun onHealthConnectChange(enabled: Boolean)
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

    fun onOpenFoodSearch()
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

    /** Converts a RAW item to COOKED (or vice versa) using its yield factor in `nutrition_core.db`. */
    fun onToggleItemWeightState(itemId: Long)
}

/** Saved usuals: quick-log, rename, delete. */
interface PresetActions {
    fun onQuickAdd(presetId: Long)

    fun onDeletePreset(presetId: Long)

    fun onRenamePreset(
        presetId: Long,
        name: String,
    )
}

/** Offline ingredient picker over personal memory + `nutrition_core.db`. */
interface FoodSearchActions {
    fun onFoodSearchQueryChange(query: String)

    fun onAddIngredient(candidate: FoodSearchCandidate)

    fun onCloseFoodSearch()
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

/** First-launch setup dismissal. */
interface OnboardingActions {
    fun onCompleteOnboarding(openSettings: Boolean)
}

/** Weight trend and Adaptive TDEE check-in actions. */
interface TrendActions {
    fun onOpenTrend()

    fun onLogWeight(weightKg: Double)

    fun onApplyTargetProposal()
}

/** Every user intent on the day screen. The ViewModel implements it; previews and tests can stub it. */
interface DayActions :
    SettingsActions,
    MealActions,
    IngredientActions,
    PresetActions,
    FoodSearchActions,
    DayNavigationActions,
    OnboardingActions,
    TrendActions {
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

    /** The toast's button: undo, or open settings to fix the provider. */
    fun onToastAction()

    fun onOpenSettings()

    fun onToastTimeout(toastId: Long)

    /** A launcher shortcut or the widget: back to today with nothing open, then the dock takes over. */
    fun onQuickLog(request: QuickLog)

    /** The dock focused the field, started dictation or opened the camera for [DayUiState.quickLog]. */
    fun onQuickLogHandled()
}
