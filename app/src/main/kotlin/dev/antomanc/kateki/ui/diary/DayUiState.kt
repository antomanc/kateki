package dev.antomanc.kateki.ui.diary

import androidx.compose.runtime.Immutable
import dev.antomanc.kateki.core.model.CloserSuggestion
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.MacroFocus
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanDraft
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.MealSittings
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.shared.Toast
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import java.time.LocalDate
import java.time.LocalTime

/**
 * What is open over the day, one thing at a time: nothing (a meal may stay selected in the hero),
 * the camera, one meal's sheet, the macro closer, or the meal planner.
 */
@Immutable
sealed interface DayOverlay {
    data class None(
        val selectedMealId: Long? = null,
    ) : DayOverlay

    /**
     * Unified full-screen Quick-Add workspace pinned to [targetTime]: 0-token database search with
     * MacroFactor-style [plate] basket, live dual-layer macro telemetry, AI free-form, Usuals,
     * MacroCloser (`Rapido`), and AI Meal Planner (`Componi`).
     */
    data class QuickAdd(
        val targetTime: LocalTime,
        val stateFilter: WeightState? = null,
        val plate: ImmutableList<PlateEntry> = persistentListOf(),
        val focusInput: Boolean = true,
        val anchorId: Long? = null,
        val estimateRequest: Long? = null,
        val offlineInput: MealInput? = null,
        val reviewId: Long? = null,
    ) : DayOverlay

    data class Camera(
        val scanState: BarcodeScanState = BarcodeScanState.Scanning,
        val target: CameraTarget = CameraTarget.Dock,
    ) : DayOverlay

    data class MealDetail(
        val sittingKey: String,
        val anchorMealId: Long,
        val expandedItem: ExpandedItem? = null,
        /** Entry targeted by the inline AI refine field inside a multi-entry sitting. */
        val refineMealId: Long? = null,
        /** Entry being batch-split when [activePanel] is [MealPanel.Splitting]. */
        val splitMealId: Long? = null,
        /** Multi-entry sitting subheader whose overflow actions are currently expanded. */
        val expandedEntryMenuMealId: Long? = null,
        /** A correction is with the AI: the sheet takes no edits until it lands. */
        val isRefining: Boolean = false,
        /** Only a successful correction resets the input. */
        val correctionRevision: Int = 0,
        val activePanel: MealPanel = MealPanel.None,
    ) : DayOverlay {
        constructor(
            mealId: Long,
            expandedItem: ExpandedItem? = null,
            isRefining: Boolean = false,
            correctionRevision: Int = 0,
            activePanel: MealPanel = MealPanel.None,
        ) : this(
            sittingKey = "m:$mealId",
            anchorMealId = mealId,
            expandedItem = expandedItem?.let { if (it.mealId == 0L) it.copy(mealId = mealId) else it },
            isRefining = isRefining,
            correctionRevision = correctionRevision,
            activePanel = activePanel,
        )

        val mealId: Long get() = refineMealId ?: splitMealId ?: anchorMealId
    }

    /**
     * Unified single-food editor opened either from a logged food row on the diary timeline or from
     * Quick-Add search, recents, or staged plate.
     */
    data class FoodEditor(
        val mode: FoodEditorMode,
    ) : DayOverlay

    /** Unified Copy / Move view for a meal, sitting, or single ingredient. */
    data class MealTransfer(
        val subject: TransferSubject,
        val mode: TransferMode,
        val selectedDates: ImmutableSet<LocalDate>,
        val targetTime: LocalTime,
        val weekStart: LocalDate,
        val itemDestination: ItemDestination = ItemDestination.NewMeal,
        val targetDaySittings: ImmutableList<MealSitting> = persistentListOf(),
    ) : DayOverlay

    /** Ways to close the day's [focus] macro gap from the user's own foods and the core's staples. */
    data class MacroCloser(
        val focus: MacroFocus,
        val suggestions: CloserSuggestions = CloserSuggestions.Loading,
    ) : DayOverlay

    /**
     * "Programma pasto": today's [draft] (target, scanned products, the conversation, the plan),
     * and the turn being written. The custom target's fields keep the digits as typed; [photoUri]
     * goes with the next turn only and is never saved with the draft or the logged meal.
     */
    data class MealPlanner(
        val draft: MealPlanDraft,
        val customKcal: String = "",
        val customProtein: String = "",
        val customCarbs: String = "",
        val customFat: String = "",
        val instruction: String = "",
        val photoUri: String? = null,
        val status: MealPlannerStatus = MealPlannerStatus.Idle,
        val expandedItem: ExpandedItem? = null,
        val showNutrients: Boolean = false,
    ) : DayOverlay
}

/** The closer's list: being ranked, or ranked (possibly empty: nothing fits what is left). */
@Immutable
sealed interface CloserSuggestions {
    data object Loading : CloserSuggestions

    data class Ready(
        val items: ImmutableList<CloserSuggestion>,
    ) : CloserSuggestions
}

/** Whether pressing Back from this overlay should restore a suspended Quick-Add session. */
internal fun DayOverlay.returnsToQuickAdd(): Boolean =
    this is DayOverlay.MacroCloser || this is DayOverlay.MealPlanner || this is DayOverlay.FoodEditor

/** How [DayOverlay.FoodEditor] was opened: editing an existing diary item or adding to the plate. */
@Immutable
sealed interface FoodEditorMode {
    data class EditLogged(
        val mealId: Long,
        val itemId: Long,
        val sittingKey: String,
        val focusQuantity: Boolean = false,
    ) : FoodEditorMode

    data class AddToPlate(
        val item: MealItem,
        val targetTime: LocalTime,
        val plateEntryId: Long? = null,
        val scan: ScannedFood? = null,
    ) : FoodEditorMode
}

/** One item staged in Quick-Add's plate/basket before logging to the target hour. */
@Immutable
data class PlateEntry(
    val id: Long,
    val item: MealItem,
    val estimate: Meal? = null,
    val answer: Int? = null,
)

/** The expanded ingredient and its live, uncommitted quantity. */
@Immutable
data class ExpandedItem(
    val itemId: Long,
    val draftGrams: Double? = null,
    val mealId: Long = 0L,
    val editingExactGrams: Boolean = false,
)

/** Active 1-tap inline gram editor directly inside the diary timeline. */
@Immutable
data class InlineGramEdit(
    val mealId: Long,
    val itemId: Long,
    val draftGrams: Double? = null,
)

/** The one panel open inside the food sheet: time editor, nutrients, batch split, or secondary actions. */
enum class MealPanel { None, EditingTime, Nutrients, Splitting, More }

/**
 * The camera's barcode reading. It reads codes until one is looked up; a code Open Food Facts
 * does not know offers to read the pack's nutrition label instead ([NotFound], then
 * [ScanningLabel] while the user aims at the table and [ExtractingLabel] while the AI reads it).
 *
 * Every lookup has its own [Session.session] id, kept through the label states, so a result that
 * lands after its scan was left behind never matches a later scan of the same code.
 */
@Immutable
sealed interface BarcodeScanState {
    /** A scan of one code, from its lookup to its label. */
    sealed interface Session : BarcodeScanState {
        val code: String
        val session: Long
    }

    data object Scanning : BarcodeScanState

    data class LookingUp(
        override val code: String,
        override val session: Long,
    ) : Session

    /** Open Food Facts does not know [code]; the camera ignores it until the user picks what to do. */
    data class NotFound(
        override val code: String,
        override val session: Long,
    ) : Session

    /** The shutter photographs [code]'s nutrition label; barcodes are not read meanwhile. */
    data class ScanningLabel(
        override val code: String,
        override val session: Long,
    ) : Session

    /** The label photo is with the AI; the shutter waits. */
    data class ExtractingLabel(
        override val code: String,
        override val session: Long,
    ) : Session

    /** [failedCode] found nothing; the camera ignores it until [untilMs] instead of asking again every frame. */
    data class Cooldown(
        val failedCode: String,
        val untilMs: Long,
    ) : BarcodeScanState
}

/** The dock's field: typed, or filled by dictation on top of what was typed ([baseText]). */
@Immutable
sealed interface ComposerState {
    data object Idle : ComposerState

    data class Dictating(
        val baseText: String,
    ) : ComposerState
}

/** Whether the dock starts a new sitting or attaches to an existing one. */
@Immutable
sealed interface DockTarget {
    /** Follow the proximity window on today (auto-join a recent sitting when one exists). */
    data object Auto : DockTarget

    /** The user dismissed the target chip: the next submission starts a new sitting. */
    data object Detached : DockTarget

    /** Explicitly attached via "+ Add" from a sitting sheet until sent, dismissed, or day changes. */
    data class Attached(
        val sittingKey: String,
        val anchorMealId: Long,
    ) : DockTarget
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
    val composer: ComposerState = ComposerState.Idle,
    val overlay: DayOverlay = DayOverlay.None(),
    val toast: Toast? = null,
    val updatedMeals: ImmutableSet<Long> = persistentSetOf(),
    /** A shortcut asked to start logging; the dock acts on it once and reports back. */
    val quickLog: QuickLog? = null,
    /** What the planner's entry on today says: a new plan, or today's draft. */
    val plannerEntry: PlannerEntry = PlannerEntry.New,
    /** Sitting the next dock or barcode submission will join, when one is active; null means a new sitting. */
    val dockTargetSitting: MealSitting? = null,
    /** False only for the placeholder state shown before the repositories first emit. */
    val isLoaded: Boolean = true,
    val recentFoods: ImmutableList<MealItem> = persistentListOf(),
    val products: ImmutableList<FoodMemory> = persistentListOf(),
    val searchingFoods: Boolean = false,
    val localBatch: Boolean = false,
    val localResults: ImmutableList<MealItem> = persistentListOf(),
    val now: LocalTime = LocalTime.NOON,
    /** Surrounding dates that already have logged/pre-logged meals, for dots in the week strip. */
    val loggedDates: ImmutableSet<LocalDate> = persistentSetOf(),
    /** Selected meals during timeline multi-select mode. */
    val selectedRows: ImmutableSet<SelectedRow> = persistentSetOf(),
    /** Active 1-tap inline gram edit directly on the timeline. */
    val inlineGramEdit: InlineGramEdit? = null,
    /** Whether the fast hour-picker sheet is open for moving multi-selected meals. */
    val quickMoveHourOpen: Boolean = false,
    /** Active Quick-Add parent session when stepped into Rapido or Componi (Back returns here). */
    val quickAddSession: DayOverlay.QuickAdd? = null,
    /** Unfinished plate preserved if the user backed out of Quick-Add, resumable from the dock. */
    val resumablePlate: ImmutableList<PlateEntry> = persistentListOf(),
    val resumablePlateTime: LocalTime? = null,
) {
    val selectedMealIds: Set<Long> get() = selectedRows.mapTo(mutableSetOf()) { it.mealId }
    val isSelecting: Boolean get() = selectedRows.isNotEmpty()

    val sittings: List<MealSitting> by lazy { hourlySittings(meals) }

    val isToday: Boolean get() = date == today

    val isFuture: Boolean get() = date.isAfter(today)

    val isTodayOrFuture: Boolean get() = !date.isBefore(today)

    val canGoForward: Boolean get() = date.isBefore(today.plusDays(MAX_FUTURE_DAYS))

    val isDictating: Boolean get() = composer is ComposerState.Dictating

    /** A scanned barcode is being looked up; the camera shows it and ignores further codes. */
    val isLookingUpProduct: Boolean
        get() = (overlay as? DayOverlay.Camera)?.scanState is BarcodeScanState.LookingUp

    /** The meal highlighted in the hero and the list: the open one, or the one last closed. */
    val selectedMealId: Long?
        get() =
            when (overlay) {
                is DayOverlay.None -> {
                    overlay.selectedMealId
                }

                is DayOverlay.MealDetail -> {
                    if (openSitting?.isGroup == true) null else overlay.anchorMealId
                }

                is DayOverlay.FoodEditor -> {
                    (overlay.mode as? FoodEditorMode.EditLogged)?.mealId
                }

                is DayOverlay.MealTransfer -> {
                    when (val subject = overlay.subject) {
                        is TransferSubject.SingleMeal -> subject.meal.id
                        is TransferSubject.SingleItem -> subject.mealId
                        is TransferSubject.Sitting -> subject.sitting.primaryId
                        is TransferSubject.MealBatch -> subject.meals.firstOrNull()?.id
                    }
                }

                is DayOverlay.QuickAdd, is DayOverlay.Camera, is DayOverlay.MacroCloser, is DayOverlay.MealPlanner -> {
                    null
                }
            }

    /** The sitting highlighted in the hero bar and the diary list. */
    val selectedSittingKey: String?
        get() =
            when (overlay) {
                is DayOverlay.MealDetail -> {
                    openSitting?.key ?: overlay.sittingKey
                }

                is DayOverlay.FoodEditor -> {
                    (overlay.mode as? FoodEditorMode.EditLogged)?.sittingKey
                }

                is DayOverlay.MealTransfer -> {
                    when (val subject = overlay.subject) {
                        is TransferSubject.Sitting -> subject.sitting.key
                        is TransferSubject.SingleMeal -> subject.sourceSittingKey ?: sittingForMeal(subject.meal.id)?.key
                        is TransferSubject.SingleItem -> subject.sourceSittingKey ?: sittingForMeal(subject.mealId)?.key
                        is TransferSubject.MealBatch -> null
                    }
                }

                is DayOverlay.None -> {
                    overlay.selectedMealId?.let { sittingForMeal(it)?.key }
                }

                is DayOverlay.QuickAdd, is DayOverlay.Camera, is DayOverlay.MacroCloser, is DayOverlay.MealPlanner -> {
                    null
                }
            }

    val mealDetail: DayOverlay.MealDetail? get() = overlay as? DayOverlay.MealDetail

    val openSitting: MealSitting?
        get() = mealDetail?.let(::sittingFor)

    fun sittingFor(detail: DayOverlay.MealDetail): MealSitting? =
        sittings.firstOrNull { it.key == detail.sittingKey }
            ?: sittingForMeal(detail.anchorMealId)

    val openMeal: Meal?
        get() = mealDetail?.let { open -> meals.firstOrNull { it.id == open.mealId } }

    fun sittingForMeal(mealId: Long): MealSitting? = sittings.firstOrNull { sitting -> sitting.meals.any { it.id == mealId } }

    fun previousSittingFor(mealId: Long): MealSitting? = MealSittings.previousSittingFor(sittings, mealId)

    /** The open food sheet counts as saved when a preset carries its name. */
    val isOpenSaved: Boolean
        get() {
            val sitting = openSitting ?: return false
            val targetName = if (sitting.isGroup) MealSittings.presetName(sitting) else sitting.meals.single().title
            return presets.any { it.name.equals(targetName, ignoreCase = true) }
        }

    /** The open plan counts as saved when a preset carries its title, as a meal does. */
    val isPlanSaved: Boolean
        get() {
            val title = (overlay as? DayOverlay.MealPlanner)?.draft?.proposal?.title ?: return false
            return presets.any { it.name.equals(title, ignoreCase = true) }
        }

    /** First-launch setup, only on a fresh install with no meals or provider yet. */
    val showOnboarding: Boolean
        get() = isLoaded && !settings.onboardingDone && overlay is DayOverlay.None && meals.isEmpty() && settings.ai == null

    companion object {
        /** Forward navigation horizon for pre-logging future days. */
        const val MAX_FUTURE_DAYS = 7L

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

/** What the unified food sheet does at the meal or sitting level. */
interface MealActions {
    /**
     * Batch cooking: the open (or targeted) meal was a whole pot or tray. It becomes one portion
     * ([share] of it), and that portion is saved as a usual for the next servings.
     */
    fun onSplitMeal(share: Double)

    fun onStartSplit(mealId: Long)

    fun onSaveAsPreset()

    fun onStartRefine(mealId: Long?)

    fun onRefine(instruction: String)

    fun onToggleEntryMenu(mealId: Long)

    fun onUpdateTime(time: LocalTime)

    /** Opens [panel] inside the food sheet, or closes it if it is the one open. */
    fun onTogglePanel(panel: MealPanel)

    fun onDeleteOpen()
}

/** Ingredient-level gestures and editing inside the open food sheet. */
interface IngredientActions {
    fun onItemClick(
        mealId: Long,
        itemId: Long,
    )

    fun onItemEditExactGrams(
        mealId: Long,
        itemId: Long,
    )

    /** The editor of [itemId] in [mealId]'s sheet moved; only the open editor is listened to, not one still closing. */
    fun onGramsChange(
        mealId: Long,
        itemId: Long,
        grams: Double?,
    )

    fun onGramsSettle(
        mealId: Long,
        itemId: Long,
    )

    fun onRemoveItem(
        mealId: Long,
        itemId: Long,
    )
}

/** Saved usuals on the day: quick-log and delete (the settings tab renames them). */
interface PresetActions {
    fun onQuickAdd(presetId: Long)

    fun onDeletePreset(presetId: Long)
}

/** The macro closer: open it, pick the macro to close, log a suggestion in one tap. */
interface CloserActions {
    /** Opens the closer on the viewed day, focused on the macro furthest from its target. */
    fun onOpenMacroCloser()

    fun onMacroCloserFocusChange(focus: MacroFocus)

    /** Logs the suggestion at [index] as a meal now, undoable from the toast. */
    fun onLogCloserSuggestion(index: Int)
}

/** Navigating between days and copying a previous day onto an empty day. */
interface DayNavigationActions {
    fun onPreviousDay()

    fun onNextDay()

    fun onOpenDiaryDate(date: LocalDate)

    fun onJumpToToday()

    fun onCopyPreviousDay()

    /** Flips the viewed day between training and rest targets when cycling is enabled. */
    fun onToggleDayKind()
}

/** Peer-sitting actions: opening a sitting, attaching the dock, detaching and joining. */
interface SittingActions {
    fun onSittingClick(sittingKey: String)

    /** Closes the sheet, attaches the dock to [sittingKey], and focuses input. */
    fun onAddToSitting(sittingKey: String)

    /** Dismisses the dock's target sitting chip so the next submission starts a new sitting. */
    fun onDetachDockTarget()

    /** Detaches [mealId] from its sitting into a standalone meal, undoable from the toast. */
    fun onDetachMeal(mealId: Long)

    /** Joins standalone [mealId] onto the immediately preceding sitting, undoable from the toast. */
    fun onJoinPreviousSitting(mealId: Long)
}

interface PlateActions {
    suspend fun plateAlternatives(text: String): List<MealItem>

    fun onReplacePlateItem(entryId: Long, item: MealItem)

    fun onPreferFood(query: String, key: String?)

    fun onPlateAnswer(estimateId: Long, option: Int)

    fun onPlateGrams(entryId: Long, grams: Double)

    fun onQuickAddRemoveStaged(entryId: Long)

    /** Clears Quick-Add's staging plate. */
    fun onQuickAddClearPlate()

    /** Logs all items staged in Quick-Add's plate to [DayOverlay.QuickAdd.targetTime] and closes Quick-Add. */
    fun onQuickAddCommitPlate()
}

/** Timeline Quick-Add (with plate basket), inline gram editing, and multi-select bulk actions. */
interface TimelineActions : PlateActions {
    fun onOpenQuickAdd(
        targetTime: LocalTime,
        focusInput: Boolean = true,
        anchorId: Long? = null,
    )

    fun onQuickAddTimeChange(targetTime: LocalTime)

    fun onQuickAddStateFilter(state: WeightState?)

    fun onCycleQuickAddTelemetry()

    /** Adds [item] to Quick-Add's staging plate/basket and clears the search bar for the next food. */
    fun onQuickAddStageItem(item: MealItem)

    /** Stages several items (e.g. a usual, Rapido suggestion, or Componi recipe) into the shared plate. */
    fun onQuickAddStageItems(items: List<MealItem>)

    fun onStartInlineGramEdit(
        mealId: Long,
        itemId: Long,
    )

    fun onInlineGramChange(
        mealId: Long,
        itemId: Long,
        grams: Double?,
    )

    fun onCommitInlineGramEdit(
        mealId: Long,
        itemId: Long,
    )

    fun onCancelInlineGramEdit()

    fun onToggleSelectItem(mealId: Long, itemId: Long)

    fun onToggleSelectMeal(mealId: Long)

    fun onToggleSelectHour(hour: Int)

    fun onToggleSelectAll()

    fun onClearSelection()

    fun onToggleQuickMoveHour(open: Boolean)

    fun onBulkMoveTime(targetTime: LocalTime)

    fun onBulkOpenTransfer()

    fun onBulkSaveAsPreset()

    fun onBulkDeleteSelected()

    /** Opens the unified single-food editor for an already-logged diary ingredient. */
    fun onOpenFoodEditor(
        mealId: Long,
        itemId: Long,
        focusQuantity: Boolean = false,
    )

    /** Opens the unified single-food editor from Quick-Add search, recents, or staged plate. */
    fun onOpenQuickAddFoodEditor(item: MealItem, plateEntryId: Long? = null)

    /** Saves the edited grams (and optional time) from the unified single-food editor. */
    fun onCommitFoodEditor(grams: Double, time: LocalTime?)

    /** Saves or clears a manual icon override for [foodKey] in [DiaryDisplayPreferences]. */
    fun onSetFoodIconOverride(foodKey: String, iconId: String?)
}

/** Every user intent on the day screen. The ViewModel implements it; previews and tests can stub it. */
interface DayActions :
    MealActions,
    IngredientActions,
    PresetActions,
    CloserActions,
    DayNavigationActions {
    /** The meal planner's intents, kept apart: its sheet is a tool of its own. */
    val planner: PlannerActions

    /** Peer-sitting intents (opening a sitting sheet, attaching the dock, detaching and joining). */
    val sittings: SittingActions

    /** Unified Copy / Move intents across meals, sittings, and single items. */
    val transfer: TransferActions

    interface PlateActions {
        suspend fun plateAlternatives(text: String): List<MealItem>

        fun onReplacePlateItem(entryId: Long, item: MealItem)

        fun onPreferFood(query: String, key: String?)

        fun onPlateAnswer(estimateId: Long, option: Int)

        fun onPlateGrams(entryId: Long, grams: Double)

        fun onQuickAddRemoveStaged(entryId: Long)

        /** Clears Quick-Add's staging plate. */
        fun onQuickAddClearPlate()

        /** Logs all items staged in Quick-Add's plate to [DayOverlay.QuickAdd.targetTime] and closes Quick-Add. */
        fun onQuickAddCommitPlate()
    }

/** Timeline Quick-Add, plate basket, inline gram edits, and multi-selection bulk intents. */
    val timeline: TimelineActions

    fun onDraftChange(text: String)

    fun onSubmit()

    fun onQueueEstimate()

    fun onRefinePlate(estimateId: Long, instruction: String)

    fun onCancelEstimate()

    fun onLogLocal(text: String, item: MealItem)

    /** Starts dictation, or stops it while listening. The UI has the microphone permission by then. */
    fun onDictate()

    /** The user declined the microphone permission. */
    fun onDictationDenied()

    fun onOpenCamera()

    fun onPhotoTaken(uri: String)

    fun onPhotoFailed()

    fun onRemovePhoto()

    /**
     * The user declined the camera permission: the sheet opens for the gallery, without the camera,
     * for the planner when it asked for the camera.
     */
    fun onCameraDenied()

    /** The camera read a barcode: look the product up and log it at its declared serving. */
    fun onBarcode(code: String)

    /** A barcode Open Food Facts does not know: the next photo is its nutrition label. */
    fun onScanLabel()

    /** Leaves the unknown barcode or its label behind and reads barcodes again. */
    fun onKeepScanning()

    /**
     * The label photo taken or picked while the camera was in [label]: read it, keep the product
     * for that code, and log it. A photo from a scan the camera has left since is deleted unread.
     */
    fun onLabelPhotoTaken(
        uri: String,
        label: BarcodeScanState.ScanningLabel,
    )

    fun onMealClick(mealId: Long, itemId: Long? = null)

    fun onDismissSheet()

    fun onClarificationAnswer(
        mealId: Long,
        optionIndex: Int,
    )

    /** Deletes a whole meal, undoable from the toast. */
    fun onDeleteMeal(mealId: Long)

    /**
     * The button of toast [toastId]: undo, or (with the screen opening the settings tab) dismiss.
     * Nothing if another toast has replaced it.
     */
    fun onToastAction(toastId: Long)

    fun onToastTimeout(toastId: Long)

    /** The app came to the foreground: the date may have changed overnight. */
    fun onShown()

    /** A launcher shortcut or the widget: back to today with nothing open, then the dock takes over. */
    fun onQuickLog(request: QuickLog)

    /** The dock focused the field, started dictation or opened the camera for [DayUiState.quickLog]. */
    fun onQuickLogHandled()
}

internal fun DayOverlay.scannedFood(): ScannedFood? =
    ((this as? DayOverlay.FoodEditor)?.mode as? FoodEditorMode.AddToPlate)?.scan
