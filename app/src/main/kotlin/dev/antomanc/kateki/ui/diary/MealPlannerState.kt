package dev.antomanc.kateki.ui.diary

import androidx.compose.runtime.Immutable
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanDraft
import dev.antomanc.kateki.core.model.MealPlanTarget

/** Where the camera's photo or scanned product goes: the dock, Quick-Add, or the planner it was opened from. */
@Immutable
sealed interface CameraTarget {
    data object Dock : CameraTarget

    /** The camera was opened from [quickAdd]: returns there with the photo or logs barcodes at its target time. */
    data class QuickAdd(
        val quickAdd: DayOverlay.QuickAdd,
    ) : CameraTarget

    /** The camera covers [planner], which it gives back, with what it found, when it closes. */
    data class Planner(
        val planner: DayOverlay.MealPlanner,
    ) : CameraTarget
}

/** The planner's request: none running, one with the AI, or the last one failed (the plan so far stays). */
@Immutable
sealed interface MealPlannerStatus {
    data object Idle : MealPlannerStatus

    data object Planning : MealPlannerStatus

    data class Error(
        val reason: EstimationErrorReason,
    ) : MealPlannerStatus
}

/** The three ways the planner aims a meal, as the switch shows them. */
enum class MealPlanTargetMode { FREE, REMAINING_TODAY, CUSTOM }

val MealPlanTarget.mode: MealPlanTargetMode
    get() =
        when (this) {
            MealPlanTarget.Free -> MealPlanTargetMode.FREE
            MealPlanTarget.RemainingToday -> MealPlanTargetMode.REMAINING_TODAY
            is MealPlanTarget.Custom -> MealPlanTargetMode.CUSTOM
        }

/** One number of a custom target. */
enum class PlannerTargetField { KCAL, PROTEIN, CARBS, FAT }

/** What the day's entry to the planner says: nothing planned yet, or today's draft (with its kcal once planned). */
@Immutable
sealed interface PlannerEntry {
    data object New : PlannerEntry

    data class Draft(
        val kcal: Int?,
    ) : PlannerEntry

    companion object {
        fun of(draft: MealPlanDraft?): PlannerEntry = draft?.let { Draft(it.proposal?.totals?.kcal) } ?: New
    }
}

/** The proposal's items with the open editor's unsaved grams in place, so totals follow the editor live. */
val DayOverlay.MealPlanner.liveItems: List<MealItem>
    get() {
        val items = draft.proposal?.asMealItems().orEmpty()
        val expanded = expandedItem ?: return items
        val grams = expanded.draftGrams ?: return items
        return items.map { if (it.id == expanded.itemId) it.copy(grams = grams) else it }
    }

val DayOverlay.MealPlanner.isPlanning: Boolean get() = status is MealPlannerStatus.Planning

/** The draft holds something to start over from: a plan, products, exclusions or a conversation. */
val DayOverlay.MealPlanner.canReset: Boolean
    get() =
        draft.proposal != null ||
            draft.scannedProducts.isNotEmpty() ||
            draft.excludedNames.isNotEmpty() ||
            draft.history.isNotEmpty()

/**
 * Whether send has something to say: words, a photo or products not sent yet, or, before the
 * first plan, just the target. Refining with nothing new would plan the same meal again.
 */
val DayOverlay.MealPlanner.canSubmit: Boolean
    get() =
        !isPlanning &&
            (instruction.isNotBlank() || photoUri != null || draft.scannedProducts.isNotEmpty() || draft.proposal == null)

/** A fresh planner for [dateKey], aimed at what suits the day [summary] describes. */
internal fun freshPlanner(
    dateKey: String,
    summary: DaySummary,
): DayOverlay.MealPlanner = DayOverlay.MealPlanner(MealPlanDraft(dateKey, MealPlanTarget.defaultFor(summary)))

/** The planner reopened on a saved [draft], its custom numbers back in their fields. */
internal fun plannerFor(draft: MealPlanDraft): DayOverlay.MealPlanner {
    val custom = draft.target as? MealPlanTarget.Custom ?: return DayOverlay.MealPlanner(draft)
    return DayOverlay.MealPlanner(
        draft = draft,
        customKcal = custom.kcal?.toString().orEmpty(),
        customProtein = custom.protein?.toString().orEmpty(),
        customCarbs = custom.carbs?.toString().orEmpty(),
        customFat = custom.fat?.toString().orEmpty(),
    )
}

/** The custom target the fields spell; an empty or zero field asks nothing of its number. */
internal val DayOverlay.MealPlanner.customTarget: MealPlanTarget.Custom
    get() {
        fun String.number() = toIntOrNull()?.takeIf { it > 0 }
        return MealPlanTarget.Custom(customKcal.number(), customProtein.number(), customCarbs.number(), customFat.number())
    }

/** The planner's intents: the target, the words and pictures of a turn, and editing the proposal. */
interface PlannerActions {
    /** Opens today's planner on the saved draft, or a fresh one aimed at what suits the day. */
    fun onOpenMealPlanner()

    /** A new target never calls the AI: an existing plan is marked out of date until recalculated. */
    fun onPlannerTargetModeChange(mode: MealPlanTargetMode)

    fun onPlannerCustomFieldChange(
        field: PlannerTargetField,
        value: String,
    )

    fun onPlannerInstructionChange(text: String)

    /** Starts dictating into the planner's field, or stops it. The UI has the microphone permission by then. */
    fun onPlannerDictate()

    /** Opens the camera for the planner: its photo and its products come back here. The UI has the permission. */
    fun onPlannerOpenCamera()

    fun onPlannerRemovePhoto()

    fun onPlannerRemoveScannedProduct(barcode: String)

    fun onPlannerToggleScannedPin(barcode: String)

    /** Sends the turn: the words, the photo and the scanned products, with the plan so far. */
    fun onPlannerSubmit()

    /** Adapts the current plan to a changed target, with no new words. */
    fun onPlannerRecalculate()

    /** Apply only the local adjustment the user just previewed. */
    fun onPlannerFit(preview: dev.antomanc.kateki.core.model.MealPlanProposal)

    fun onPlannerItemClick(itemId: Long)

    fun onPlannerGramsChange(
        itemId: Long,
        grams: Double?,
    )

    /** Quantity confirmed: the grams are kept and the item is pinned, so refinements leave it alone. */
    fun onPlannerGramsSettle(itemId: Long)

    fun onPlannerTogglePin(itemId: Long)

    /** Removes an item, undoable from the toast; the planner will not bring it back. */
    fun onPlannerRemoveItem(itemId: Long)

    fun onPlannerToggleNutrients()

    fun onPlannerSaveAsPreset()

    /** Logs the plan as a meal now, drops the draft and closes the sheet, undoable from the toast. */
    fun onPlannerLogMeal()

    /** Drops the draft and starts over. */
    fun onPlannerReset()
}
