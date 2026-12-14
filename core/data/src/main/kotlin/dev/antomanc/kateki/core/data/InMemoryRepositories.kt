package dev.antomanc.kateki.core.data

import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanDraft
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.LocalDate

class InMemoryDiaryRepository(
    initial: Map<LocalDate, List<Meal>> = emptyMap(),
) : DiaryRepository {
    private val days = MutableStateFlow(initial.mapValues { (_, meals) -> meals.sortedBy { it.time } })

    override fun meals(date: LocalDate): Flow<List<Meal>> = days.map { it[date].orEmpty() }.distinctUntilChanged()

    override fun mealsInRange(
        from: LocalDate,
        to: LocalDate,
    ): Flow<Map<LocalDate, List<Meal>>> =
        days
            .map { all -> all.filterKeys { !it.isBefore(from) && !it.isAfter(to) } }
            .distinctUntilChanged()

    override suspend fun replaceMeals(
        deleteIds: List<Long>,
        upsertMeals: List<DatedMeal>,
    ) {
        val removeIds = (deleteIds + upsertMeals.map { it.meal.id }).toSet()
        days.update { all ->
            val next =
                all
                    .mapValues { (_, list) -> list.filterNot { it.id in removeIds } }
                    .filterValues { it.isNotEmpty() }
                    .toMutableMap()
            upsertMeals.groupBy({ it.date }, { it.meal }).forEach { (day, additions) ->
                val combined = next[day].orEmpty() + additions
                next[day] = combined.sortedBy { it.time }
            }
            next
        }
    }

    override suspend fun upsert(
        date: LocalDate,
        meal: Meal,
    ) {
        days.update { all ->
            val stripped = all.mapValues { (_, list) -> list.filterNot { it.id == meal.id } }.filterValues { it.isNotEmpty() }
            val meals = stripped[date].orEmpty() + meal
            stripped + (date to meals.sortedBy { it.time })
        }
    }

    override suspend fun updateMeal(
        date: LocalDate,
        mealId: Long,
        transform: (Meal) -> Meal,
    ) {
        // Like Room, the meal stays on the day it is saved on, whatever day the caller had in view.
        days.update { all ->
            val day = all.entries.firstOrNull { (_, meals) -> meals.any { it.id == mealId } }?.key ?: return@update all
            all + (day to all.getValue(day).map { if (it.id == mealId) transform(it) else it }.sortedBy { it.time })
        }
    }

    override suspend fun delete(
        date: LocalDate,
        mealId: Long,
    ) {
        days.update { all -> all + (date to all[date].orEmpty().filterNot { it.id == mealId }) }
    }

    override suspend fun withStatus(status: MealStatus): List<DatedMeal> =
        days.value
            .toSortedMap()
            .flatMap { (date, meals) -> meals.filter { it.status == status }.map { DatedMeal(date, it) } }

    override suspend fun find(mealId: Long): DatedMeal? =
        days.value.firstNotNullOfOrNull { (date, meals) -> meals.firstOrNull { it.id == mealId }?.let { DatedMeal(date, it) } }
}

class InMemoryPresetRepository(
    initial: List<Preset> = emptyList(),
) : PresetRepository {
    private val state = MutableStateFlow(initial)

    override val presets: StateFlow<List<Preset>> = state.asStateFlow()

    private val uses = mutableMapOf<Long, Int>()

    override suspend fun add(preset: Preset) {
        state.update { current -> current.filterNot { it.name.equals(preset.name, ignoreCase = true) } + preset }
    }

    override suspend fun recordUse(presetId: Long) {
        uses[presetId] = (uses[presetId] ?: 0) + 1
        state.update { current -> current.sortedByDescending { uses[it.id] ?: 0 } }
    }

    override suspend fun remove(presetId: Long) {
        state.update { current -> current.filterNot { it.id == presetId } }
    }

    override suspend fun rename(
        presetId: Long,
        name: String,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        state.update { current -> current.map { if (it.id == presetId) it.copy(name = trimmed) else it } }
    }
}

class InMemoryFoodMemoryRepository(
    initial: List<FoodMemory> = emptyList(),
) : FoodMemoryRepository {
    private val state = MutableStateFlow(initial.associateBy { it.canonicalKey })

    /** Every memory by its canonical key, for tests. */
    val byKey: StateFlow<Map<String, FoodMemory>> = state.asStateFlow()

    override val memories: Flow<List<FoodMemory>> =
        state
            .map { all -> all.values.sortedByDescending { it.updatedMs } }
            .distinctUntilChanged()

    override suspend fun rememberProduct(item: MealItem) {
        state.update { all -> if (item.foodKey in all) all else all + (item.foodKey to FoodMemory.fromProduct(item, nowMs = 0)) }
    }

    override suspend fun top(limit: Int): List<FoodMemory> = memories.first().take(limit)

    override suspend fun remove(canonicalKey: String): FoodMemory? = state.getAndUpdate { it - canonicalKey }[canonicalKey]

    override suspend fun restore(memory: FoodMemory) =
        state.update { if (memory.canonicalKey in it) it else it + (memory.canonicalKey to memory) }
}

class InMemorySettingsRepository(
    initial: UserSettings,
) : SettingsRepository {
    private val state = MutableStateFlow(initial)

    override val settings: StateFlow<UserSettings> = state.asStateFlow()

    override suspend fun update(transform: (UserSettings) -> UserSettings) {
        state.update(transform)
    }
}

class InMemoryWeightRepository(
    initial: List<WeightEntry> = emptyList(),
) : WeightRepository {
    private val state = MutableStateFlow(initial.associateBy { it.date })

    override val weights: Flow<List<WeightEntry>> =
        state.map { map -> map.values.sortedBy { it.date } }.distinctUntilChanged()

    override suspend fun log(
        date: LocalDate,
        weightKg: Double,
    ) {
        state.update { all -> all + (date to WeightEntry(date, weightKg, timestampMs = System.currentTimeMillis())) }
    }

    override suspend fun put(entry: WeightEntry) {
        state.update { all -> all + (entry.date to entry) }
    }

    override suspend fun delete(date: LocalDate) {
        state.update { all -> all - date }
    }
}

class InMemoryMealPlanDraftRepository(
    initial: MealPlanDraft? = null,
) : MealPlanDraftRepository {
    private val state = MutableStateFlow(initial?.let { mapOf(it.dateKey to it) } ?: emptyMap())

    override fun observe(dateKey: String): Flow<MealPlanDraft?> =
        state
            .map { drafts -> drafts[dateKey] }
            .distinctUntilChanged()

    override suspend fun save(draft: MealPlanDraft) {
        state.update { it + (draft.dateKey to draft) }
    }

    override suspend fun clear(dateKey: String) {
        state.update { it - dateKey }
    }
}
