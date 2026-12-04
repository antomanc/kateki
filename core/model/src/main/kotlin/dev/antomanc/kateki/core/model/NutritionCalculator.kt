package dev.antomanc.kateki.core.model

/**
 * The only place totals are computed. Rule (SPEC §5.2): a meal shows `round(sum of its items)`,
 * the day consumes the sum of those rounded meal totals, and remaining is target minus consumed,
 * so the numbers on screen always add up.
 */
object NutritionCalculator {
    fun exactTotals(items: List<MealItem>): Nutrients = items.fold(Nutrients.ZERO) { acc, item -> acc + item.nutrients }

    fun mealTotals(items: List<MealItem>): RoundedNutrients = exactTotals(items).rounded()

    /** Consumed today: only meals whose estimate is ready count. */
    fun consumed(meals: List<Meal>): RoundedNutrients =
        meals
            .filter { it.status == MealStatus.READY }
            .fold(RoundedNutrients.ZERO) { acc, meal -> acc + meal.totals }

    fun summary(
        meals: List<Meal>,
        targets: Targets,
    ): DaySummary {
        val consumed = consumed(meals)
        return DaySummary(consumed = consumed, targets = targets, remainingKcal = targets.kcal - consumed.kcal)
    }
}

data class DaySummary(
    val consumed: RoundedNutrients,
    val targets: Targets,
    val remainingKcal: Int,
)
