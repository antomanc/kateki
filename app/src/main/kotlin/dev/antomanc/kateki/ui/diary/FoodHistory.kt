package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import java.time.LocalDate

private const val RECENT_DAYS = 14L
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

internal data class HistoryResults(val draft: String = "", val items: ImmutableList<MealItem> = persistentListOf())

/** Subscribe to the full projection once per search session, independent of keystrokes. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun DiaryRepository.quickAddHistory(day: LocalDate, ui: Flow<Transient>): Flow<HistoryResults> {
    val drafts = ui.map { if (it.quickAdd != null && it.draftPhoto == null) it.draft else "" }.distinctUntilChanged()
    return drafts
        .map { it.isNotBlank() }
        .distinctUntilChanged()
        .flatMapLatest { searching ->
            if (searching) {
                foodHistory(day)
                    .map { FoodNameIndex(it, MealItem::name) }
                    .combine(drafts) { index, text ->
                        val parsed = LocalFoodQuery.parse(text)
                        val items = index.search(parsed?.name ?: text, HISTORY_LIMIT)
                        val portions = if (parsed?.explicitGrams == true) items.map { it.copy(grams = parsed.grams) } else items
                        HistoryResults(text, portions.toImmutableList())
                    }.flowOn(Dispatchers.Default)
            } else {
                mealsInRange(day.minusDays(RECENT_DAYS - 1), day).map { HistoryResults(items = historySuggestions(it)) }
            }
        }.onStart { emit(HistoryResults()) }
}
