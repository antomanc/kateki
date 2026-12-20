package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.MealSittings
import dev.antomanc.kateki.core.model.MealStatus

data class SelectedRow(val mealId: Long, val itemId: Long? = null)

internal fun Meal.selectionRows(): List<SelectedRow> =
    when {
        status == MealStatus.PENDING -> emptyList()
        status == MealStatus.READY && items.isNotEmpty() -> items.map { SelectedRow(id, it.id) }
        else -> listOf(SelectedRow(id))
    }

internal fun Meal.selectedPart(rows: Set<SelectedRow>): Meal? {
    val selected = selectionRows().filter { it in rows }
    if (selected.isEmpty()) return null
    if (selected.size == selectionRows().size) return this
    return withItems(items.filter { SelectedRow(id, it.id) in rows })
}

internal fun Meal.remainder(part: Meal): Meal? {
    val taken = part.items.mapTo(mutableSetOf()) { it.id }
    return items.filterNot { it.id in taken }.takeIf { it.isNotEmpty() }?.let(::withItems)
}

internal fun hourlySittings(meals: List<Meal>): List<MealSitting> =
    MealSittings.group(meals).groupBy { it.startTime.hour }.values.map { peers ->
        if (peers.size == 1) return@map peers.single()
        val entries = peers.flatMap { it.meals }.sortedBy { it.time }
        MealSitting(peers.first().key, null, entries)
    }
