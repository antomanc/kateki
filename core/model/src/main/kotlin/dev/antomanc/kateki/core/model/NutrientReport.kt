package dev.antomanc.kateki.core.model

import java.time.DayOfWeek
import java.time.LocalDate

/**
 * A supplement taken on a schedule, counted on its own: no meal, no kcal. [days] empty means
 * every day; it counts from [since], so adding one today does not rewrite last week.
 */
data class Supplement(
    val id: Long,
    val name: String,
    val doses: Map<Nutrient, Double>,
    val days: Set<DayOfWeek> = emptySet(),
    val since: LocalDate,
) {
    fun takenOn(date: LocalDate): Boolean = !date.isBefore(since) && (days.isEmpty() || date.dayOfWeek in days)
}

/** Where a nutrient's average stands against its reference. */
enum class NutrientStanding {
    /** Too little of the energy reports it to say. */
    UNKNOWN,

    /** No reference to compare with: the amount alone. */
    UNRATED,
    ENOUGH,

    /** Under two thirds of a target. */
    LOW,

    /** Over a limit (sodium, sugars, saturated fat, caffeine). */
    OVER_LIMIT,

    /** Over EFSA's tolerable upper level, usually because of a supplement. */
    OVER_UPPER_LIMIT,
}

/** One nutrient over the week: the daily average, from food and supplements, and its standing. */
data class NutrientStatus(
    val nutrient: Nutrient,
    /** Null when [standing] is [NutrientStanding.UNKNOWN]. */
    val average: Double?,
    /** Of that average, what supplements add. */
    val fromSupplements: Double,
    /** The share of the week's energy whose foods report the nutrient, 0 to 1. */
    val coverage: Double,
    val reference: NutrientReference?,
    val standing: NutrientStanding,
) {
    /** The average as a share of the reference (or of the upper level, when over it). */
    val ratio: Double?
        get() {
            val value = average ?: return null
            val limit = reference?.upperLimit
            if (standing == NutrientStanding.OVER_UPPER_LIMIT && limit != null) {
                return (if (limit.supplementsOnly) fromSupplements else value) / limit.amount
            }
            return reference?.let { value / it.amount }
        }
}

/** The nutrient panel of the trend tab (SPEC §3.4), over the week's complete days. */
data class NutrientReport(
    val days: Int,
    val statuses: List<NutrientStatus>,
) {
    /** Complete days still missing before the panel says anything. */
    val daysMissing: Int get() = (NutrientPanel.MIN_DAYS - days).coerceAtLeast(0)

    /**
     * Up to [NutrientPanel.WATCH_LIMIT] nutrients worth a look, the most pressing first: over an
     * upper level, then over a limit, then furthest under a target.
     */
    val watch: List<NutrientStatus>
        get() =
            statuses
                .filter { it.standing in WATCHED }
                .sortedWith(
                    compareBy<NutrientStatus> { WATCHED.indexOf(it.standing) }
                        .thenBy { if (it.standing == NutrientStanding.LOW) it.ratio ?: 0.0 else -(it.ratio ?: 0.0) },
                ).take(NutrientPanel.WATCH_LIMIT)

    private companion object {
        val WATCHED = listOf(NutrientStanding.OVER_UPPER_LIMIT, NutrientStanding.OVER_LIMIT, NutrientStanding.LOW)
    }
}

/**
 * Builds the [NutrientReport]: each nutrient's daily average over the complete days, food and
 * supplements together, rated against [NutrientReferences]. A nutrient whose foods cover less
 * than [NutrientIntake.MIN_COVERAGE] of the energy, and that no supplement adds, stays unknown
 * rather than looking low.
 */
object NutrientPanel {
    /** Complete days before the panel shows averages. */
    const val MIN_DAYS = 3

    const val WATCH_LIMIT = 5

    /** Under this share of a target, a nutrient is worth a look. */
    const val LOW_SHARE = 2.0 / 3.0

    fun report(
        days: Map<LocalDate, List<Meal>>,
        supplements: List<Supplement>,
        profile: BodyProfile,
        diet: DietaryProfile,
        today: LocalDate,
    ): NutrientReport {
        if (days.size < MIN_DAYS) return NutrientReport(days.size, emptyList())
        val food = days.values.fold(NutrientIntake.NONE) { acc, meals -> acc + NutrientIntake.of(meals.readyItems()) }
        val supplied =
            days.keys
                .flatMap { date -> supplements.filter { it.takenOn(date) }.flatMap { it.doses.entries } }
                .groupBy({ it.key }, { it.value })
                .mapValues { it.value.sum() / days.size }
        val averageKcal = food.kcal / days.size
        val age = profile.birthYear?.let { today.year - it }
        val references = NutrientReferences.forPerson(profile.sex, age, diet, averageKcal)
        val statuses =
            Nutrient.entries.map { nutrient ->
                status(nutrient, food, days.size, supplied[nutrient] ?: 0.0, references[nutrient])
            }
        return NutrientReport(days.size, statuses)
    }

    private fun status(
        nutrient: Nutrient,
        food: NutrientIntake,
        days: Int,
        fromSupplements: Double,
        reference: NutrientReference?,
    ): NutrientStatus {
        val coverage = food.coverage(nutrient)
        val foodAverage = (food[nutrient] ?: 0.0) / days
        val known = coverage >= NutrientIntake.MIN_COVERAGE || fromSupplements > 0.0
        val average = if (known) foodAverage + fromSupplements else null
        val standing =
            when {
                average == null -> NutrientStanding.UNKNOWN
                reference == null -> NutrientStanding.UNRATED
                else -> rate(average, fromSupplements, reference)
            }
        return NutrientStatus(nutrient, average, fromSupplements, coverage, reference, standing)
    }

    private fun rate(
        average: Double,
        fromSupplements: Double,
        reference: NutrientReference,
    ): NutrientStanding {
        val upper = reference.upperLimit
        val overUpper = upper != null && (if (upper.supplementsOnly) fromSupplements else average) > upper.amount
        return when {
            overUpper -> NutrientStanding.OVER_UPPER_LIMIT
            reference.kind == ReferenceKind.LIMIT && average > reference.amount -> NutrientStanding.OVER_LIMIT
            reference.kind == ReferenceKind.TARGET && average < reference.amount * LOW_SHARE -> NutrientStanding.LOW
            else -> NutrientStanding.ENOUGH
        }
    }

    private fun List<Meal>.readyItems(): List<MealItem> = filter { it.status == MealStatus.READY }.flatMap { it.items }
}
