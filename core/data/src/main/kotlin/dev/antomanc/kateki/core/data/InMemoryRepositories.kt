package dev.antomanc.kateki.core.data

import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.PortionLearning
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.LocalDate

class InMemoryDiaryRepository(
    initial: Map<LocalDate, List<Meal>> = emptyMap(),
) : DiaryRepository {
    private val days = MutableStateFlow(initial.mapValues { (_, meals) -> meals.sortedBy { it.time } })

    override fun meals(date: LocalDate): Flow<List<Meal>> = days.map { it[date].orEmpty() }.distinctUntilChanged()

    override suspend fun upsert(
        date: LocalDate,
        meal: Meal,
    ) {
        days.update { all ->
            val meals = all[date].orEmpty().filterNot { it.id == meal.id } + meal
            all + (date to meals.sortedBy { it.time })
        }
    }

    override suspend fun updateMeal(
        date: LocalDate,
        mealId: Long,
        transform: (Meal) -> Meal,
    ) {
        days.update { all ->
            val meals = all[date] ?: return@update all
            all + (date to meals.map { if (it.id == mealId) transform(it) else it }.sortedBy { it.time })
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
}

class InMemoryFoodMemoryRepository : FoodMemoryRepository {
    private val state = MutableStateFlow(emptyMap<String, FoodMemory>())

    val memories: StateFlow<Map<String, FoodMemory>> = state.asStateFlow()

    override suspend fun recordPortion(
        item: MealItem,
        grams: Double,
    ) {
        state.update { all -> all + (item.foodKey to PortionLearning.learn(all[item.foodKey], item, grams, nowMs = 0)) }
    }

    override suspend fun top(limit: Int): List<FoodMemory> =
        state.value.values
            .sortedByDescending { it.correctionCount }
            .take(limit)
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
