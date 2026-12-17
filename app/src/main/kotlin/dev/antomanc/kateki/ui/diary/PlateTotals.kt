package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.RoundedNutrients
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/** Round at the same boundaries as the diary. A reviewed estimate keeps its ingredients together. */
internal fun List<PlateEntry>.mealBatches() = groupBy { it.estimate?.id ?: it.id }.values

internal fun List<PlateEntry>.plateTotals(): RoundedNutrients =
    mealBatches().fold(RoundedNutrients.ZERO) { total, batch ->
        total + NutritionCalculator.mealTotals(batch.map { it.item })
    }

/** A manually edited or removed target supersedes its question. Unrelated edits survive. */
internal fun List<PlateEntry>.canAnswer(): Boolean {
    val estimate = first().estimate ?: return false
    val question = estimate.clarification ?: return false
    val baseline = first().answer?.let { question.options[it].items } ?: estimate.items
    val unchanged = baseline.filter { item -> question.options.all { item in it.items } }
    return (baseline - unchanged.toSet()).all { item -> any { it.item == item } }
}

internal fun List<PlateEntry>.answerEstimate(
    estimateId: Long,
    index: Int,
    ids: IdSource,
): ImmutableList<PlateEntry> {
    val batch = filter { it.estimate?.id == estimateId }
    val estimate = batch.firstOrNull()?.estimate ?: return toImmutableList()
    val options = estimate.clarification?.options ?: return toImmutableList()
    val choice = options.getOrNull(index) ?: return toImmutableList()
    if (!batch.canAnswer()) return toImmutableList()
    val baseline = batch.first().answer?.let { options[it].items } ?: estimate.items
    val byId = batch.associateBy { it.item.id }
    val next =
        choice.items.filter { it.grams > 0 }.mapNotNull { item ->
            if (item in baseline) {
                byId[item.id]?.copy(answer = index)
            } else {
                PlateEntry(ids.next(), item, estimate, index)
            }
        }
    if (next.isEmpty()) return toImmutableList()
    return flatMap { entry ->
        when {
            entry == batch.first() -> next
            entry.estimate?.id == estimateId -> emptyList()
            else -> listOf(entry)
        }
    }.toImmutableList()
}
