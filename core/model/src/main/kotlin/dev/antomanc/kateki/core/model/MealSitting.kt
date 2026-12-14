package dev.antomanc.kateki.core.model

import java.time.Duration
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * One sitting on a day's timeline: either a single standalone [Meal] or two or more peer entries
 * sharing the same [groupId]. All entries have equal rank; there is no meal-slot label and no
 * parent-child title hierarchy.
 *
 * Totals are the sum of each ready meal's rounded totals, matching [NutritionCalculator.consumed]
 * so the sitting total always equals the sum of its peer rows and the list always adds up to the hero.
 */
data class MealSitting(
    /** Stable key within a day (`g:<groupId>` when grouped, `m:<id>` when standalone). */
    val key: String,
    val groupId: String?,
    val meals: List<Meal>,
) {
    init {
        require(meals.isNotEmpty()) { "A sitting needs at least one meal" }
    }

    /** True when two or more peer entries belong to this sitting. */
    val isGroup: Boolean get() = meals.size > 1

    /** Earliest entry id in this sitting; stable identifier for bar segments. */
    val primaryId: Long get() = meals.first().id

    val startTime: LocalTime get() = meals.minOf { it.time }

    val endTime: LocalTime get() = meals.maxOf { it.time }

    val readyMeals: List<Meal> get() = meals.filter { it.status == MealStatus.READY }

    val totals: RoundedNutrients get() = NutritionCalculator.consumed(readyMeals)

    val totalKcalRounded: Int get() = totals.kcal

    val allItems: List<MealItem> get() = readyMeals.flatMap { it.items }

    /** First entry's photo, if any, used when saving the sitting as a single usual. */
    val firstPhoto: String? get() = meals.firstNotNullOfOrNull { it.photo }
}

/** Grouping, proximity auto-join rules, and adjacency helpers for [MealSitting]. */
object MealSittings {
    /** Maximum gap from the latest sitting's last entry to auto-join a new submission on today. */
    const val AUTO_JOIN_GAP_MINUTES = 30L

    /** Maximum span from the latest sitting's first entry so a sitting cannot stretch all afternoon. */
    const val AUTO_JOIN_MAX_SPAN_MINUTES = 75L

    private const val MAX_PRESET_TITLES = 2
    private const val MINUTES_PER_HOUR = 60L
    private const val MAX_MINUTE_OF_DAY = 24L * MINUTES_PER_HOUR - 1L

    /**
     * Groups [meals] into chronological [MealSitting] blocks. Entries sharing a non-null
     * [Meal.groupId] are clustered at the position of their first occurrence; standalone entries
     * (or a group with only one entry left) remain 1-meal sittings.
     */
    fun group(meals: List<Meal>): List<MealSitting> {
        if (meals.isEmpty()) return emptyList()
        val buckets = LinkedHashMap<String, MutableList<Meal>>()
        for (meal in meals) {
            val key = meal.groupId?.takeIf { it.isNotBlank() }?.let { "g:$it" } ?: "m:${meal.id}"
            buckets.getOrPut(key) { mutableListOf() }.add(meal)
        }
        return buckets.entries
            .map { (key, groupMeals) ->
                val ordered = groupMeals.sortedBy { it.time }
                val sharedGroup = ordered.first().groupId?.takeIf { it.isNotBlank() && ordered.size > 1 }
                val stableKey = if (sharedGroup != null) key else "m:${ordered.first().id}"
                MealSitting(
                    key = stableKey,
                    groupId = sharedGroup,
                    meals = ordered,
                )
            }.sortedBy { it.startTime }
    }

    /**
     * Returns the sitting a new submission at [now] on today should join by default, or null when
     * it should start a new sitting. Looks at the latest sitting whose entries are not in the future
     * relative to [now], within [AUTO_JOIN_GAP_MINUTES] of its last entry and
     * [AUTO_JOIN_MAX_SPAN_MINUTES] of its start.
     */
    fun autoJoinTarget(
        meals: List<Meal>,
        now: LocalTime,
    ): MealSitting? {
        val candidate =
            group(meals)
                .filter { !it.endTime.isAfter(now) }
                .maxByOrNull { it.endTime } ?: return null
        val sinceLast = Duration.between(candidate.endTime, now).toMinutes()
        val sinceStart = Duration.between(candidate.startTime, now).toMinutes()
        return candidate.takeIf { sinceLast in 0..AUTO_JOIN_GAP_MINUTES && sinceStart in 0..AUTO_JOIN_MAX_SPAN_MINUTES }
    }

    /**
     * Returns the sitting immediately preceding [mealId] when [mealId] is standalone and within
     * [AUTO_JOIN_MAX_SPAN_MINUTES] of the previous sitting's end (so unrelated meals hours apart
     * stay uncluttered), or null otherwise.
     */
    fun previousSittingFor(
        sittings: List<MealSitting>,
        mealId: Long,
    ): MealSitting? {
        val index = sittings.indexOfFirst { sitting -> sitting.meals.any { it.id == mealId } }
        if (index <= 0) return null
        val current = sittings[index]
        if (current.isGroup) return null
        val previous = sittings[index - 1]
        val gap = Duration.between(previous.endTime, current.startTime).toMinutes()
        return previous.takeIf { gap in 0..AUTO_JOIN_MAX_SPAN_MINUTES }
    }

    /** Concise name for saving a multi-entry sitting as a single preset. */
    fun presetName(sitting: MealSitting): String {
        val titles =
            sitting.meals
                .map { it.title.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        return when {
            titles.isEmpty() -> sitting.startTime.toString()
            titles.size <= MAX_PRESET_TITLES -> titles.joinToString(", ")
            else -> titles.take(MAX_PRESET_TITLES).joinToString(", ") + "…"
        }
    }

    /**
     * Shifts [meals] so the earliest entry lands at [targetStart], preserving each entry's offset
     * from the start and clamping trailing entries to 23:59 so none wrap past midnight.
     */
    fun shiftTimes(
        meals: List<Meal>,
        targetStart: LocalTime,
    ): List<Meal> {
        if (meals.isEmpty()) return emptyList()
        val baseStart = meals.minOf { it.time.truncatedTo(ChronoUnit.MINUTES) }
        val normalizedTarget = targetStart.truncatedTo(ChronoUnit.MINUTES)
        val targetMinutes = normalizedTarget.hour * MINUTES_PER_HOUR + normalizedTarget.minute
        return meals
            .map { meal ->
                val mealTime = meal.time.truncatedTo(ChronoUnit.MINUTES)
                val offset = Duration.between(baseStart, mealTime).toMinutes().coerceAtLeast(0L)
                val shifted = (targetMinutes + offset).coerceIn(0L, MAX_MINUTE_OF_DAY)
                meal.copy(time = LocalTime.of((shifted / MINUTES_PER_HOUR).toInt(), (shifted % MINUTES_PER_HOUR).toInt()))
            }.sortedBy { it.time }
    }

    /** Returns the `(start, end)` time range [sitting] would have if shifted to [targetStart]. */
    fun shiftedRange(
        sitting: MealSitting,
        targetStart: LocalTime,
    ): Pair<LocalTime, LocalTime> {
        val shifted = shiftTimes(sitting.meals, targetStart)
        return shifted.minOf { it.time } to shifted.maxOf { it.time }
    }
}
