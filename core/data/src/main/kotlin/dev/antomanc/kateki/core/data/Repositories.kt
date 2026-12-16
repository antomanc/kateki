package dev.antomanc.kateki.core.data

import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.GuardrailKind
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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

    /** Latest portion per distinct food and weight state, newest first. Used only while searching. */
    fun foodHistory(through: LocalDate): Flow<List<MealItem>> =
        mealsInRange(LocalDate.MIN, through).map { days ->
            days
                .toSortedMap(reverseOrder())
                .values
                .flatMap { day -> day.sortedWith(compareByDescending<Meal> { it.time }.thenByDescending { it.id }) }
                .flatMap { it.items }
                .distinctBy { Triple(it.foodKey, it.name.lowercase(), it.weightState) }
        }

    /** Daily rounded totals for dates with at least one ready ingredient. */
    fun dailyTotals(from: LocalDate, to: LocalDate): Flow<Map<LocalDate, RoundedNutrients>> =
        mealsInRange(from, to).map { days ->
            days
                .filterValues { meals -> meals.any { it.items.isNotEmpty() } }
                .mapValues { (_, meals) -> NutritionCalculator.consumed(meals) }
        }

    /** Dates with at least one ready entry, without loading the week's ingredients from Room. */
    fun loggedDates(from: LocalDate, to: LocalDate): Flow<Set<LocalDate>> =
        mealsInRange(from, to).map { days ->
            days.filterValues { meals -> meals.any { it.status == MealStatus.READY } }.keys
        }

    /** Atomically deletes [deleteIds] and upserts [upsertMeals] across any dates in one transaction. */
    suspend fun replaceMeals(
        deleteIds: List<Long>,
        upsertMeals: List<DatedMeal>,
    ) {
        deleteIds.forEach { id -> find(id)?.let { delete(it.date, id) } }
        upsertMeals.forEach { (date, meal) -> upsert(date, meal) }
    }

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

/** Scanned/labeled packaged products remembered so the engine grounds to their label values (SPEC §5.1). */
interface FoodMemoryRepository {
    /**
     * The user logged [item] from a product's barcode or label: from now on the engine finds it by
     * name using its exact label values per 100 g. A product already saved stays as it is.
     */
    suspend fun rememberProduct(item: MealItem)

    /** The most recently saved products, for the engine's prompt. */
    suspend fun top(limit: Int): List<FoodMemory>

    /** Every saved product, most recent first: what Settings shows. */
    val memories: Flow<List<FoodMemory>>

    /** Forgets [canonicalKey] and returns the product as it was when removed, for the undo; null if there was none. */
    suspend fun remove(canonicalKey: String): FoodMemory?

    /**
     * Puts [memory] back exactly as it was: the undo of [remove]. When the product was scanned
     * again meanwhile, the newer entry stays and this does nothing.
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
