package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.FoodMemoryRepository
import dev.antomanc.kateki.core.data.PresetRepository
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Preset
import java.time.LocalDate

/** What the undo toast can still reverse. */
internal sealed interface Undoable {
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
        val date: LocalDate,
        val mealId: Long,
    ) : Undoable

    /** A meal the macro closer logged. */
    data class CloserAdd(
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
}

/**
 * Applies an [Undoable]: its reversal when the toast's undo is tapped, or its final commit when
 * the toast goes. Holds no state: which undoable is live travels with its toast ([ActiveToast]).
 */
internal class DayUndoController(
    private val diary: DiaryRepository,
    private val presets: PresetRepository,
    private val foodMemory: FoodMemoryRepository,
) {
    /** The undo window closed: a removed ingredient is now learned as unwanted. */
    suspend fun finalize(undoable: Undoable) {
        if (undoable is Undoable.ItemRemoval) foodMemory.recordRemoval(undoable.item)
    }

    suspend fun undo(undoable: Undoable) {
        when (undoable) {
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
                diary.delete(undoable.date, undoable.mealId)
            }

            is Undoable.CloserAdd -> {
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
        }
    }
}
