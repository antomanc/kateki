package dev.antomanc.kateki.ui.day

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

/** Holds the active undoable action and applies either its reversal or its final commit. */
internal class DayUndoController(
    private val diary: DiaryRepository,
    private val presets: PresetRepository,
    private val foodMemory: FoodMemoryRepository,
) {
    private var pending: Undoable? = null

    /**
     * Closes the previous undo window synchronously and optionally stages [next]. Returns a
     * removed ingredient whose portion should now be learned, or null if nothing needs recording.
     */
    fun rotate(next: Undoable? = null): MealItem? {
        val previous = pending
        pending = next
        return (previous as? Undoable.ItemRemoval)?.item
    }

    suspend fun recordFinalized(item: MealItem?) {
        if (item != null) foodMemory.recordRemoval(item)
    }

    suspend fun undo(): Boolean {
        val undoable = pending ?: return false
        pending = null
        when (undoable) {
            is Undoable.ItemRemoval -> {
                diary.updateMeal(undoable.date, undoable.mealId) { meal ->
                    val items = meal.items.toMutableList()
                    items.add(undoable.index.coerceAtMost(items.size), undoable.item)
                    meal.copy(items = items)
                }
            }

            is Undoable.MealDeletion -> {
                diary.upsert(undoable.date, undoable.meal)
            }

            is Undoable.Repeat -> {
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
        return true
    }
}
