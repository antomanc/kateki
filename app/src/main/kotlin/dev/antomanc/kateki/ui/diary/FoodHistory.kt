package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalDate

private const val LATEST = 3
private const val HISTORY_LIMIT = 12

/** Last used quantity, newest foods first, then frequent foods with recency breaking ties. */
internal fun historySuggestions(days: Map<LocalDate, List<Meal>>): ImmutableList<MealItem> {
    val foods =
        days
            .toSortedMap(reverseOrder())
            .values
            .flatMap { day -> day.sortedByDescending { it.time } }
            .flatMap { it.items }
            .groupBy { Triple(it.foodKey, it.name.lowercase(), it.weightState) }
            .values
    return (foods.take(LATEST) + foods.sortedByDescending { it.size })
        .map { it.first() }
        .distinctBy { it.id }
        .take(HISTORY_LIMIT)
        .toImmutableList()
}
