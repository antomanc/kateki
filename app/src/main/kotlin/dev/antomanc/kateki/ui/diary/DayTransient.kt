package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.DayTargets
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.ui.shared.Toast
import java.time.LocalDate

/** UI-only state the repositories do not own. */
internal data class Transient(
    val draft: String = "",
    val draftPhoto: String? = null,
    val isDictating: Boolean = false,
    val isLookingUpProduct: Boolean = false,
    val selectedMealId: Long? = null,
    val sheet: DaySheet? = null,
    val expandedItemId: Long? = null,
    val isRefining: Boolean = false,
    val toast: Toast? = null,
    val gramsDraft: GramsDraft? = null,
    val quickLog: QuickLog? = null,
)

/** The ruler's value while it moves: shown live, saved once when the ruler settles. */
internal data class GramsDraft(
    val itemId: Long,
    val grams: Int,
)

internal fun List<Meal>.withDraft(draft: GramsDraft?): List<Meal> {
    if (draft == null) return this
    return map { meal ->
        if (meal.items.none { it.id == draft.itemId }) {
            meal
        } else {
            meal.withItems(meal.items.map { if (it.id == draft.itemId) it.copy(grams = draft.grams.toDouble()) else it })
        }
    }
}

internal data class DaySnapshot(
    val day: LocalDate,
    val meals: List<Meal>,
    val hasPreviousDayMeals: Boolean,
    val targets: DayTargets,
)
