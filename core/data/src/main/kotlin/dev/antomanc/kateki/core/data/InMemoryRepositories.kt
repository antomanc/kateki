package dev.antomanc.kateki.core.data

import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.PortionLearning
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.TargetOrigin
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightEntry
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

    override fun mealsInRange(
        from: LocalDate,
        to: LocalDate,
    ): Flow<Map<LocalDate, List<Meal>>> =
        days
            .map { all -> all.filterKeys { !it.isBefore(from) && !it.isAfter(to) } }
            .distinctUntilChanged()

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

    override suspend fun rename(
        presetId: Long,
        name: String,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        state.update { current -> current.map { if (it.id == presetId) it.copy(name = trimmed) else it } }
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

class InMemoryDailyTargetRepository(
    initial: Map<LocalDate, DatedTarget> = emptyMap(),
) : DailyTargetRepository {
    private val state = MutableStateFlow(initial)

    override fun observe(date: LocalDate): Flow<Targets?> =
        state.map { it[date]?.targets }.distinctUntilChanged()

    override suspend fun set(
        date: LocalDate,
        targets: Targets,
        origin: TargetOrigin,
    ) {
        state.update { all -> all + (date to DatedTarget(date, targets, origin)) }
    }

    override suspend fun clear(date: LocalDate) {
        state.update { all -> all - date }
    }

    override suspend fun all(): List<DatedTarget> = state.value.values.sortedBy { it.date }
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
