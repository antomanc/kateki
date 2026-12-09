package dev.antomanc.kateki.core.data

import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.GuardrailKind
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightEntry
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** A meal and the day it belongs to. */
data class DatedMeal(
    val date: LocalDate,
    val meal: Meal,
)

/** Meals per day, sorted by time. */
interface DiaryRepository {
    fun meals(date: LocalDate): Flow<List<Meal>>

    /** Meals grouped by day across the inclusive range `[from, to]`. */
    fun mealsInRange(
        from: LocalDate,
        to: LocalDate,
    ): Flow<Map<LocalDate, List<Meal>>>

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

    /** Every meal in [status], on any day, oldest first. */
    suspend fun withStatus(status: MealStatus): List<DatedMeal>

    /** The meal with [mealId] and the day it is saved on, whatever day it is; null once it is gone. */
    suspend fun find(mealId: Long): DatedMeal?
}

/** The usuals, most used first. */
interface PresetRepository {
    val presets: Flow<List<Preset>>

    /** Saves a preset, replacing one with the same name (ignoring case). */
    suspend fun add(preset: Preset)

    /** Counts one more use, which moves the preset up the list. */
    suspend fun recordUse(presetId: Long)

    suspend fun remove(presetId: Long)

    suspend fun rename(
        presetId: Long,
        name: String,
    )
}

/** What the user's corrections taught about each food (SPEC §5.2, correction learning loop). */
interface FoodMemoryRepository {
    /** The user confirmed [item] at [grams]: a ruler settle, or the option of a clarification. */
    suspend fun recordPortion(
        item: MealItem,
        grams: Double = item.grams,
    )

    /**
     * The user logged [item] from a product's barcode or label: from now on the engine finds it by
     * name, at this portion, as one of their foods. A food already learned stays as it is, and the
     * first correction replaces the portion, since logging a pack is not a choice of grams.
     */
    suspend fun rememberProduct(item: MealItem)

    /** The user removed [item]: its portion learns toward zero. */
    suspend fun recordRemoval(item: MealItem) = recordPortion(item, grams = 0.0)

    /** The most corrected foods, for the engine's prompt. */
    suspend fun top(limit: Int): List<FoodMemory>

    /** Every learned food, most corrected first, then most recent: what Settings shows. */
    val memories: Flow<List<FoodMemory>>

    /**
     * The user set the portion by hand: it counts as at least one correction, so it reaches the
     * prompt. False when no memory has [canonicalKey] (forgotten meanwhile): nothing changed.
     */
    suspend fun updateGrams(
        canonicalKey: String,
        grams: Double,
    ): Boolean

    /** Forgets [canonicalKey] and returns the memory as it was when removed, for the undo; null if there was none. */
    suspend fun remove(canonicalKey: String): FoodMemory?

    /**
     * Puts [memory] back exactly as it was, counts and time included: the undo of [remove]. When
     * the diary has learned the food again meanwhile, the newer learning stays and this does nothing.
     */
    suspend fun restore(memory: FoodMemory)
}

/** User preferences. */
interface SettingsRepository {
    val settings: Flow<UserSettings>

    suspend fun update(transform: (UserSettings) -> UserSettings)
}

/** Remembers `Ho capito` on a guardrail of [kind]: it stays quiet until its severity rises above [severity]. */
suspend fun SettingsRepository.dismissGuardrail(
    kind: GuardrailKind,
    severity: Int,
) = update { it.copy(plan = it.plan.copy(dismissedGuardrails = it.plan.dismissedGuardrails + (kind.name to severity))) }

/** Forgets every acknowledged guardrail, so all of them show again. */
suspend fun SettingsRepository.clearDismissedGuardrails() = update { it.copy(plan = it.plan.copy(dismissedGuardrails = emptyMap())) }

/** Daily body-weight measurements, ordered chronologically. */
interface WeightRepository {
    val weights: Flow<List<WeightEntry>>

    /** A weigh-in made now, in Kateki. */
    suspend fun log(
        date: LocalDate,
        weightKg: Double,
    )

    /** A weigh-in with its own time, such as one read from Health Connect; it replaces that day's. */
    suspend fun put(entry: WeightEntry)

    suspend fun delete(date: LocalDate)
}
