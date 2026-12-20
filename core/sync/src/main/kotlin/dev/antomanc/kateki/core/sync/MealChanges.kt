package dev.antomanc.kateki.core.sync

import dev.antomanc.kateki.core.model.Meal
import java.time.LocalDate

const val MEAL_BATCH = "meal_batch_v1"
const val MAX_BATCH_CHANGES = 50

fun Meal.asDraft(date: LocalDate) =
    SyncMealDraft(
        date.toString(),
        time.withSecond(0).withNano(0).toString(),
        title,
        groupId,
        items.map {
            it.toSyncItem()
        },
    )

/** Merge non-overlapping edits only when indices still refer to the same original food. */
fun SyncMealDraft.mergeIndependent(original: SyncMealDraft, proposed: SyncMealDraft): SyncMealDraft? {
    val sizes = listOf(items.size, proposed.items.size)
    val changedGroup = groupId != original.groupId || proposed.groupId != original.groupId
    val incompatible = sizes.min() != original.items.size || changedGroup
    if (incompatible || original.items.indices.any { items[it].foodKey != original.items[it].foodKey }) return null
    val merged =
        original.items.mapIndexed { i, item ->
            mergeField(item, items[i], proposed.items[i]) ?: return null
        }
    val (newDate, newTime, newTitle) =
        listOf(SyncMealDraft::date, SyncMealDraft::time, SyncMealDraft::title).map { field ->
            mergeField(field(original), field(this), field(proposed)) ?: return null
        }
    return copy(
        date = newDate,
        time = newTime,
        title = newTitle,
        items = merged + items.drop(original.items.size) + proposed.items.drop(original.items.size),
    )
}

private fun <T> mergeField(base: T, current: T, proposed: T): T? =
    when {
        proposed == base -> current
        current == base -> proposed
        else -> null
    }
