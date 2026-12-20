package dev.antomanc.kateki.core.model

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

/** Quantities on a package or portion grid. A fixed ingredient has equal bounds. */
data class PortionRange(val food: MealItem, val min: Double, val max: Double, val step: Double) {
    init {
        require(min > 0 && max >= min && max <= MAX_GRAMS && step >= MIN_STEP && step.isFinite())
        require(min == max || ceil(min / step) <= floor(max / step))
    }

    fun nearest(value: Double): MealItem {
        val quantity = if (min == max) min else round(value / step).coerceIn(ceil(min / step), floor(max / step)) * step
        return food.copy(grams = quantity)
    }

    private companion object {
        const val MAX_GRAMS = 3000.0
        const val MIN_STEP = 0.1
    }
}

data class PortionGoal(
    val target: MealPlanNumbers,
    val minFiber: Double? = null,
    val maxKcal: Int? = null,
    val minProtein: Int? = null,
    val maxCarbs: Int? = null,
    val maxFat: Int? = null,
)

data class PortionOption(val foods: List<MealItem>, val drift: Double, val unmet: List<String>)

private const val REFINEMENTS = 4
private const val GRID = 12
private const val HARD_PENALTY = 10000.0

/** Bounded coordinate search. A miss is evidence about the tested options only. */
fun PortionGoal.optimize(ranges: List<PortionRange>): PortionOption {
    require(ranges.isNotEmpty())
    val base = NutritionCalculator.mealTotals(ranges.map { it.food })
    val ratio = target.kcal?.let { it.toDouble() / base.kcal.coerceAtLeast(1) } ?: 1.0
    val current = ranges.map { it.nearest(it.food.grams * ratio) }.toMutableList()
    repeat(REFINEMENTS) {
        for ((i, range) in ranges.withIndex()) {
            val original = current[i]
            val points = (0..GRID).map { range.min + (range.max - range.min) * it / GRID }
            val candidates = points + listOf(original.grams, original.grams - range.step, original.grams + range.step, range.food.grams)
            current[i] =
                candidates.map(range::nearest).distinctBy { it.grams }.minBy { candidate ->
                    current[i] = candidate
                    score(current)
                }
        }
    }
    val totals = NutritionCalculator.mealTotals(current)
    return PortionOption(current, target.drift(totals), violations(current, totals))
}

private fun PortionGoal.score(items: List<MealItem>): Double {
    val total = NutritionCalculator.mealTotals(items)
    val penalty = violations(items, total).size * HARD_PENALTY
    val fiber = if (minFiber != null) items.sumOf { it.micronutrients[Nutrient.FIBER] ?: 0.0 } else 0.0
    return penalty + target.drift(total) +
        listOf(
            (minProtein ?: 0) - total.protein,
            total.kcal - (maxKcal ?: total.kcal),
            total.fat - (maxFat ?: total.fat),
            total.carbs - (maxCarbs ?: total.carbs),
        ).sumOf { it.coerceAtLeast(0) } + ((minFiber ?: 0.0) - fiber).coerceAtLeast(0.0)
}

private fun PortionGoal.violations(items: List<MealItem>, total: RoundedNutrients) =
    buildList {
        if (maxKcal != null && total.kcal > maxKcal) add("max_kcal")
        if (minProtein != null && total.protein < minProtein) add("min_protein")
        if (maxCarbs != null && total.carbs > maxCarbs) add("max_carbs")
        if (maxFat != null && total.fat > maxFat) add("max_fat")
        if (minFiber != null) {
            val known = items.mapNotNull { it.micronutrients[Nutrient.FIBER] }
            if (known.sum() < minFiber) add(if (known.size == items.size) "min_fiber" else "fiber_unknown")
        }
    }
