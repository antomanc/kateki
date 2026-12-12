package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.MealPlanDraftRepository
import dev.antomanc.kateki.core.data.PresetRepository
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanDraft
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.PlannedIngredient
import dev.antomanc.kateki.core.model.Preset
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/** What the undo toast can still reverse. */
internal sealed interface Undoable {
    data class Correction(
        val date: LocalDate,
        val before: Meal,
        val applied: MealState,
    ) : Undoable {
        fun restore(current: Meal): Meal = if (current.state == applied) current.copy(state = before.state) else current
    }

    data class ItemRemoval(
        val date: LocalDate,
        val mealId: Long,
        val index: Int,
        val item: MealItem,
    ) : Undoable

    data class MealDeletion(
        val date: LocalDate,
        val meal: Meal,
    ) : Undoable

    data class Repeat(
        val copies: Map<LocalDate, Long>,
    ) : Undoable

    /** A ready meal from the macro closer or an explicit offline selection. */
    data class DirectAdd(
        val date: LocalDate,
        val mealId: Long,
    ) : Undoable

    data class Split(
        val date: LocalDate,
        val meal: Meal,
        val presetId: Long,
    ) : Undoable

    data class PresetDeletion(
        val preset: Preset,
    ) : Undoable

    data class DayCopy(
        val date: LocalDate,
        val mealIds: List<Long>,
    ) : Undoable

    /** An item taken out of the planner's proposal, and the exclusions from before it. */
    data class PlannedItemRemoval(
        val dateKey: String,
        val index: Int,
        val item: PlannedIngredient,
        val excludedBefore: List<String>,
    ) : Undoable

    /** A plan logged as a meal; undo deletes the meal and brings the plan's draft back. */
    data class PlanLogged(
        val date: LocalDate,
        val mealId: Long,
        val draft: MealPlanDraft,
    ) : Undoable

    /** Undoables for peer-sitting grouping and sitting-wide actions. */
    sealed interface SittingUndo : Undoable

    /**
     * A meal joined a sitting (auto-joined on submit/scan, or manually joined to the previous sitting).
     * Reversing restores [mealId]'s prior group and demotes [promotedPartnerId] if it was promoted just for this join.
     */
    data class SittingJoin(
        val date: LocalDate,
        val mealId: Long,
        val previousGroupId: String?,
        val promotedPartnerId: Long?,
        val previousPartnerGroupId: String?,
    ) : SittingUndo

    /** One meal was detached from [groupId]; undo restores it and any lone partner whose group was cleared. */
    data class SittingDetach(
        val date: LocalDate,
        val mealId: Long,
        val groupId: String,
        val demotedPartnerId: Long?,
    ) : SittingUndo

    data class SittingDeletion(
        val date: LocalDate,
        val meals: List<Meal>,
    ) : SittingUndo

    data class SittingRepeat(
        val date: LocalDate,
        val mealIds: List<Long>,
    ) : SittingUndo
}

/** Puts an item back into the planner's proposal, open or saved. */
internal fun interface PlannedItemRestore {
    suspend fun restore(removal: Undoable.PlannedItemRemoval)
}

/**
 * Applies an [Undoable]: its reversal when the toast's undo is tapped. Holds no state: which
 * undoable is live travels with its toast ([ActiveToast]).
 */
internal class DayUndoController(
    private val diary: DiaryRepository,
    private val presets: PresetRepository,
    private val planDrafts: MealPlanDraftRepository,
    private val plannedItems: PlannedItemRestore,
) {
    suspend fun undo(undoable: Undoable) {
        when (undoable) {
            is Undoable.Correction -> {
                diary.updateMeal(undoable.date, undoable.before.id, undoable::restore)
            }

            is Undoable.ItemRemoval -> {
                diary.updateMeal(undoable.date, undoable.mealId) { meal ->
                    val items = meal.items.toMutableList()
                    items.add(undoable.index.coerceAtMost(items.size), undoable.item)
                    meal.withItems(items)
                }
            }

            is Undoable.MealDeletion -> {
                diary.upsert(undoable.date, undoable.meal)
            }

            is Undoable.Repeat -> {
                diary.undoSchedule(undoable.copies)
            }

            is Undoable.DirectAdd -> {
                diary.delete(undoable.date, undoable.mealId)
            }

            is Undoable.Split -> {
                diary.upsert(undoable.date, undoable.meal)
                presets.remove(undoable.presetId)
            }

            is Undoable.PresetDeletion -> {
                presets.add(undoable.preset)
            }

            is Undoable.DayCopy -> {
                undoable.mealIds.forEach { diary.delete(undoable.date, it) }
            }

            is Undoable.PlannedItemRemoval -> {
                plannedItems.restore(undoable)
            }

            // The draft comes back unless a new plan was started meanwhile.
            is Undoable.PlanLogged -> {
                diary.delete(undoable.date, undoable.mealId)
                if (planDrafts.observe(undoable.draft.dateKey).first() == null) planDrafts.save(undoable.draft)
            }

            is Undoable.SittingUndo -> {
                undoSitting(undoable)
            }
        }
    }

    private suspend fun undoSitting(undoable: Undoable.SittingUndo) {
        when (undoable) {
            is Undoable.SittingJoin -> {
                diary.updateMeal(undoable.date, undoable.mealId) { it.copy(groupId = undoable.previousGroupId) }
                undoable.promotedPartnerId?.let { partnerId ->
                    diary.updateMeal(undoable.date, partnerId) { it.copy(groupId = undoable.previousPartnerGroupId) }
                }
            }

            is Undoable.SittingDetach -> {
                diary.updateMeal(undoable.date, undoable.mealId) { it.copy(groupId = undoable.groupId) }
                undoable.demotedPartnerId?.let { partnerId ->
                    diary.updateMeal(undoable.date, partnerId) { it.copy(groupId = undoable.groupId) }
                }
            }

            is Undoable.SittingDeletion -> {
                undoable.meals.forEach { meal ->
                    val restored = if (meal.state is MealState.Pending) meal.markFailed(EstimationErrorReason.OFFLINE) else meal
                    diary.upsert(undoable.date, restored)
                }
            }

            is Undoable.SittingRepeat -> {
                undoable.mealIds.forEach { diary.delete(undoable.date, it) }
            }
        }
    }
}
