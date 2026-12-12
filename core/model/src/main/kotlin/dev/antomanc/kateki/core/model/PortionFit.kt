package dev.antomanc.kateki.core.model

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Adjust a grounded proposal without generating new ingredients. Try a proportional serving
 * first, then refine individual portions in decreasing steps. Keep the smallest worst error
 * using the same tolerances as the planner. Never replace labels, pins or weight states.
 */
fun MealPlanProposal.fitPortions(target: MealPlanNumbers): MealPlanProposal? {
    if (target.isEmpty || items.none { it.canAdjust() }) return null
    val original = totals
    val before = target.drift(original)
    if (before == 0.0) return null
    val amounts = items.toMutableList()
    var total = NutritionCalculator.exactTotals(asMealItems())
    var best = before
    val factor = servingFactor(items, total, target.kcal)
    val proportional = items.map { if (it.canAdjust()) it.adjust(it.item.grams * factor) else it }
    val scaled = NutritionCalculator.exactTotals(proportional.map { it.item })
    if (target.drift(scaled.rounded()) < best) {
        amounts.clear()
        amounts.addAll(proportional)
        total = scaled
        best = target.drift(total.rounded())
    }
    for (step in STEPS) {
        for ((index, base) in items.withIndex()) {
            if (!base.canAdjust()) continue
            val current = amounts[index].item
            val without = total + current.nutrients * -1.0
            val delta = maxOf(1.0, base.item.grams * step)
            for (sign in DIRECTIONS) {
                val trial = base.adjust(current.grams + sign * delta)
                val sum = without + trial.item.nutrients
                val error = target.drift(sum.rounded())
                if (error < best || (error == best && target.energyGap(sum) < target.energyGap(total))) {
                    amounts[index] = trial
                    total = sum
                    best = error
                }
            }
        }
    }
    // A previous note can mention gram amounts that no longer apply.
    return copy(items = amounts, note = "").takeIf { target.drift(it.totals) < before }
}

private fun MealPlanNumbers.energyGap(total: Nutrients): Double = kcal?.let { abs(total.kcal - it) } ?: 0.0

private fun servingFactor(items: List<PlannedIngredient>, total: Nutrients, kcal: Int?): Double {
    val fixed = items.filterNot { it.canAdjust() }.sumOf { it.item.nutrients.kcal }
    val adjustable = total.kcal - fixed
    return if (kcal != null && adjustable > 0) ((kcal - fixed) / adjustable).coerceIn(MIN_FACTOR, MAX_FACTOR) else 1.0
}

private fun PlannedIngredient.canAdjust() = !pinned && item.grams in 1.0..MAX_GRAMS && item.per100g.kcal > 0.0

private fun PlannedIngredient.adjust(grams: Double): PlannedIngredient {
    val lower = ceil(item.grams * MIN_FACTOR)
    val upper = floor(item.grams * MAX_FACTOR).coerceAtMost(MAX_GRAMS)
    return copy(item = item.copy(grams = grams.roundToInt().toDouble().coerceIn(lower, upper)))
}

private const val MIN_FACTOR = 0.5
private const val MAX_FACTOR = 2.0
private const val MAX_GRAMS = 3_000.0
private val STEPS = doubleArrayOf(0.5, 0.25, 0.125, 0.0625, 0.03125, 0.015625, 0.0)
private val DIRECTIONS = doubleArrayOf(-1.0, 1.0)
