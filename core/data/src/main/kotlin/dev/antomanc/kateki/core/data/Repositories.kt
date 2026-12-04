package dev.antomanc.kateki.core.data

import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.UserSettings
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Meals per day. Milestone 0 keeps them in memory; Milestone 1 backs this with Room. */
interface DiaryRepository {
    fun meals(date: LocalDate): Flow<List<Meal>>

    /** Inserts the meal, or replaces the one with the same id. Meals stay sorted by time. */
    suspend fun upsert(
        date: LocalDate,
        meal: Meal,
    )

    /** Atomically replaces one meal with `transform(meal)`; does nothing if the meal is gone. */
    suspend fun updateMeal(
        date: LocalDate,
        mealId: Long,
        transform: (Meal) -> Meal,
    )

    suspend fun delete(
        date: LocalDate,
        mealId: Long,
    )
}

interface PresetRepository {
    val presets: Flow<List<Preset>>

    suspend fun add(preset: Preset)
}

/** User preferences. Milestone 0 keeps them in memory; Milestone 1 moves them to DataStore. */
interface SettingsRepository {
    val settings: Flow<UserSettings>

    suspend fun update(transform: (UserSettings) -> UserSettings)
}
