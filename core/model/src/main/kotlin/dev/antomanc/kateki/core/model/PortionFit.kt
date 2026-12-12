package dev.antomanc.kateki.core.model

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Fit a grounded proposal without generating ingredients. For macros, move ingredients jointly
 * first (an oil reduction can make room for more rice). Otherwise try a proportional serving
 * first, then refine individual portions in decreasing steps. Keep the smallest worst error
 * using the same tolerances as the planner. Never replace labels, pins or weight states.
 */
fun MealPlanProposal.fitPortions(target: MealPlanNumbers): MealPlanProposal? {
    if (target.isEmpty || items.none { it.canAdjust() }) return null
    val original = totals
    val before = target.drift(original)
    if (before == 0.0) return null
    val joint =
        if (target.protein != null || target.carbs != null || target.fat != null) {
            jointFit(target).takeIf { target.drift(it.totals) < before }
        } else {
            null
        }
    if (joint != null && target.drift(joint.totals) <= CLOSE_ENOUGH) return joint
    val fallback = greedyFit(target, before)
    return when {
        fallback == null -> joint
        joint != null && target.drift(joint.totals) < target.drift(fallback.totals) -> joint
        else -> fallback
    }
}

private fun MealPlanProposal.greedyFit(target: MealPlanNumbers, before: Double): MealPlanProposal? {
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

// Less than one gram or one sixth of the energy tolerance. Further sweeps would chase rounding noise.
private const val CLOSE_ENOUGH = 1.0 / MealPlanNumbers.MACRO_TOLERANCE_G
private const val MIN_FACTOR = 0.5
private const val MAX_FACTOR = 2.0
private const val MAX_GRAMS = 3_000.0
private val STEPS = doubleArrayOf(0.5, 0.25, 0.125, 0.0625, 0.03125, 0.015625, 0.0)
private val DIRECTIONS = doubleArrayOf(-1.0, 1.0)

/**
 * Ridge regression in nutrient space: solve (A Aᵀ + λI) y = residual, then Δ = Aᵀ y.
 * Columns are each ingredient's current contribution in target-tolerance units. Solving for
 * fractional changes avoids moving a teaspoon as much as a bowl. The positive ridge makes the
 * four-row system invertible even for duplicate foods or absent targets. O(n) per bounded pass.
 */
private fun MealPlanProposal.jointFit(target: MealPlanNumbers): MealPlanProposal {
    val space = TargetSpace(target)
    val free = items.indices.filter { items[it].canAdjust() }.toMutableList()
    val columns = items.map { space.vector(it.item.nutrients) }
    val adjusted = items.toMutableList()
    // Freeze any clipped ingredients at their limits and solve again for the remainder.
    for (pass in 1..MAX_PASSES) {
        val residual = space.goal.copyOf()
        for (index in adjusted.indices) {
            val current = if (adjusted[index] === items[index]) columns[index] else space.vector(adjusted[index].item.nutrients)
            for (row in residual.indices) residual[row] -= current[row]
        }
        val step = solveAdjustment(free, columns, residual)
        val clipped = mutableListOf<Int>()
        for (index in free) {
            val base = items[index]
            val wanted = base.item.grams * (1.0 + columns[index].dot(step))
            val trial = base.adjust(wanted)
            if (abs(wanted - trial.item.grams) > HALF_GRAM) clipped += index
            adjusted[index] = trial
        }
        if (clipped.isEmpty() || clipped.size == free.size || pass == MAX_PASSES) break
        free.removeAll(clipped.toSet())
        for (index in free) adjusted[index] = items[index]
    }
    settleRounding(adjusted, target)
    return copy(items = adjusted, note = "")
}

private class TargetSpace(private val target: MealPlanNumbers) {
    private val kcalScale = target.kcal?.takeIf { it > 0 }?.let { 1.0 / (it * MealPlanNumbers.KCAL_TOLERANCE) } ?: 0.0

    fun vector(n: Nutrients): DoubleArray =
        doubleArrayOf(
            n.kcal * kcalScale,
            if (target.protein == null) 0.0 else n.protein / MealPlanNumbers.MACRO_TOLERANCE_G,
            if (target.carbs == null) 0.0 else n.carbs / MealPlanNumbers.MACRO_TOLERANCE_G,
            if (target.fat == null) 0.0 else n.fat / MealPlanNumbers.MACRO_TOLERANCE_G,
        )

    val goal =
        vector(
            Nutrients(
                target.kcal?.toDouble() ?: 0.0,
                target.protein?.toDouble() ?: 0.0,
                target.carbs?.toDouble() ?: 0.0,
                target.fat?.toDouble() ?: 0.0,
            ),
        )
}

// A gram of oil is nine kcal. After integer rounding, try absorbing that remainder into a
// less energy-dense ingredient, but only when the worst target gets strictly better.
private fun MealPlanProposal.settleRounding(adjusted: MutableList<PlannedIngredient>, target: MealPlanNumbers) {
    val energy = target.kcal ?: return
    var total = NutritionCalculator.exactTotals(adjusted.map { it.item })
    var score = target.drift(total.rounded())
    for (index in adjusted.indices) {
        if (score == 0.0) return
        val base = items[index]
        if (!base.canAdjust()) continue
        val current = adjusted[index].item
        val change = (energy - total.kcal) / current.per100g.forGrams(1.0).kcal
        val trial = base.adjust(current.grams + change)
        val candidate = total + current.nutrients * -1.0 + trial.item.nutrients
        val drift = target.drift(candidate.rounded())
        if (drift < score) {
            adjusted[index] = trial
            score = drift
            total = candidate
        }
    }
}

private fun solveAdjustment(free: List<Int>, columns: List<DoubleArray>, residual: DoubleArray): DoubleArray {
    val matrix = Array(residual.size) { DoubleArray(residual.size) }
    for (r in matrix.indices) {
        matrix[r][r] = RIDGE
        for (index in free) {
            val v = columns[index]
            for (c in matrix.indices) matrix[r][c] += v[r] * v[c]
        }
    }
    for (pivot in matrix.indices) {
        val diagonal = matrix[pivot][pivot]
        for (c in pivot..matrix.lastIndex) matrix[pivot][c] /= diagonal
        residual[pivot] /= diagonal
        for (r in matrix.indices) {
            if (r == pivot) continue
            val multiplier = matrix[r][pivot]
            for (c in pivot..matrix.lastIndex) matrix[r][c] -= multiplier * matrix[pivot][c]
            residual[r] -= multiplier * residual[pivot]
        }
    }
    return residual
}

private fun DoubleArray.dot(other: DoubleArray) = indices.sumOf { this[it] * other[it] }

private const val RIDGE = 0.01
private const val HALF_GRAM = 0.5
private const val MAX_PASSES = 4
