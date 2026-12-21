package dev.antomanc.kateki.core.model

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

private data class BoundProfile(
    val minFactor: Double,
    val maxFactor: Double,
    val floorGrams: Double,
    val capGrams: Double,
    val stepGrams: Double,
)

private val oilProfile = BoundProfile(minFactor = 0.5, maxFactor = 1.5, floorGrams = 2.0, capGrams = 30.0, stepGrams = 2.0)
private val nutProfile = BoundProfile(minFactor = 0.5, maxFactor = 1.5, floorGrams = 5.0, capGrams = 50.0, stepGrams = 5.0)
private val dryProteinProfile = BoundProfile(minFactor = 0.6, maxFactor = 1.4, floorGrams = 10.0, capGrams = 75.0, stepGrams = 5.0)
private val dryGrainProfile = BoundProfile(minFactor = 0.6, maxFactor = 1.5, floorGrams = 15.0, capGrams = 150.0, stepGrams = 5.0)
private val generalProfile = BoundProfile(minFactor = 0.6, maxFactor = 1.5, floorGrams = 5.0, capGrams = 500.0, stepGrams = 5.0)

private const val OIL_KCAL = 700.0
private const val OIL_FAT = 70.0
private const val NUT_KCAL = 500.0
private const val NUT_FAT = 35.0
private const val DRY_PROTEIN_KCAL = 280.0
private const val DRY_PROTEIN_G = 20.0
private const val DRY_GRAIN_KCAL = 300.0
private const val SMALL_PORTION = 15.0
private const val MEDIUM_PORTION = 30.0
private const val LARGE_PORTION = 200.0
private const val LARGE_STEP = 10.0

private fun boundProfileFor(item: MealItem): BoundProfile {
    val per100 = item.per100g
    return when {
        item.isAddedFat || per100.kcal >= OIL_KCAL || per100.fat >= OIL_FAT -> oilProfile
        per100.kcal >= NUT_KCAL && per100.fat >= NUT_FAT -> nutProfile
        item.weightState == WeightState.RAW && per100.kcal >= DRY_PROTEIN_KCAL && per100.protein >= DRY_PROTEIN_G -> dryProteinProfile
        item.weightState == WeightState.RAW && per100.kcal >= DRY_GRAIN_KCAL -> dryGrainProfile
        else -> generalProfile
    }
}

private fun stepFor(profile: BoundProfile, anchor: Double): Double =
    when {
        profile === oilProfile && anchor < SMALL_PORTION -> 1.0
        profile === generalProfile && anchor < MEDIUM_PORTION -> 1.0
        profile === generalProfile && anchor >= LARGE_PORTION -> LARGE_STEP
        else -> profile.stepGrams
    }

/** Quantities on a package or portion grid. A fixed ingredient has equal bounds. */
data class PortionRange(
    val food: MealItem,
    val min: Double,
    val max: Double,
    val step: Double,
    val explicit: Boolean = true,
) {
    init {
        require(min > 0 && max >= min && max <= MAX_GRAMS && step >= MIN_STEP && step.isFinite())
        require(min == max || ceil(min / step) <= floor(max / step))
    }

    val isPinned: Boolean get() = min == max

    fun nearest(value: Double): MealItem {
        val quantity = if (min == max) min else round(value / step).coerceIn(ceil(min / step), floor(max / step)) * step
        return food.copy(grams = quantity)
    }

    fun clampedBound(grams: Double, constrained: Boolean): String? {
        if (isPinned) return null
        val changed = abs(grams - food.grams) > EPSILON
        if (!changed && !constrained) return null
        val low = ceil(min / step) * step
        val high = floor(max / step) * step
        return when {
            grams <= low + EPSILON -> "min"
            grams >= high - EPSILON -> "max"
            else -> null
        }
    }

    companion object {
        const val MAX_GRAMS = 3000.0
        const val MIN_STEP = 0.1
        private const val EPSILON = 1e-6

        /**
         * Realistic per-food default bounds anchored on [typicalGrams] (or current grams) and
         * capped by energy density / weight state so solvers never suggest absurd portions
         * (e.g. 100 g dry soy chunks from a 50 g baseline). Explicit caller bounds override these.
         */
        fun realisticDefault(item: MealItem, typicalGrams: Double? = null): PortionRange {
            val current = item.grams.coerceIn(1.0, MAX_GRAMS)
            val anchor = typicalGrams?.takeIf { it in 1.0..MAX_GRAMS } ?: current
            val base = maxOf(anchor, current)
            val profile = boundProfileFor(item)
            val step = stepFor(profile, anchor)
            val rawMin = maxOf(profile.floorGrams, anchor * profile.minFactor)
            val rawMax = minOf(base * profile.maxFactor, maxOf(profile.capGrams, current))
            val min = minOf(rawMin, current).coerceAtLeast(1.0)
            val max = maxOf(rawMax, current).coerceAtMost(MAX_GRAMS)
            val safeStep = if (ceil(min / step) <= floor(max / step)) step else 1.0
            val gridValid = ceil(min / safeStep) <= floor(max / safeStep)
            return PortionRange(item, if (gridValid) min else current, if (gridValid) max else current, safeStep, explicit = false)
        }
    }
}

data class PortionGoal(
    val target: MealPlanNumbers,
    val minFiber: Double? = null,
    val maxKcal: Int? = null,
    val minProtein: Int? = null,
    val maxCarbs: Int? = null,
    val maxFat: Int? = null,
    val minKcal: Int? = null,
    val maxFiber: Double? = null,
)

data class PortionOption(
    val foods: List<MealItem>,
    val drift: Double,
    val unmet: List<String>,
    val clamped: Map<Int, String> = emptyMap(),
)

private const val REFINEMENTS = 6
private const val GRID = 12
private const val HARD_PENALTY = 10000.0
private const val CONSTRAINT_WEIGHT = 10.0
private const val MINIMAL_CHANGE_WEIGHT = 0.05
private const val PAIRWISE_STEPS = 4

/** Bounded coordinate + pairwise trade-off search. A miss is evidence about the tested options only. */
fun PortionGoal.optimize(
    ranges: List<PortionRange>,
    fixedItems: List<MealItem> = emptyList(),
    preferMinimalChange: Boolean = false,
): PortionOption {
    require(ranges.isNotEmpty())
    val fixedTotals = NutritionCalculator.mealTotals(fixedItems)
    val base = NutritionCalculator.mealTotals(ranges.map { it.food })
    val ratio =
        if (preferMinimalChange) {
            1.0
        } else {
            target.kcal?.let { (it - fixedTotals.kcal).coerceAtLeast(1).toDouble() / base.kcal.coerceAtLeast(1) } ?: 1.0
        }
    val current = ranges.map { it.nearest(it.food.grams * ratio) }.toMutableList()
    repeat(REFINEMENTS) {
        coordinatePass(ranges, current, fixedItems, preferMinimalChange)
        pairwisePass(ranges, current, fixedItems, preferMinimalChange)
    }
    val allItems = fixedItems + current
    val totals = NutritionCalculator.mealTotals(allItems)
    val drift = target.drift(totals)
    val unmet = violations(allItems, totals)
    val constrained = unmet.isNotEmpty() || drift > 1.0
    val clamped =
        buildMap {
            ranges.forEachIndexed { index, range ->
                range.clampedBound(current[index].grams, constrained)?.let { put(index, it) }
            }
        }
    return PortionOption(current, drift, unmet, clamped)
}

private fun PortionGoal.coordinatePass(
    ranges: List<PortionRange>,
    current: MutableList<MealItem>,
    fixedItems: List<MealItem>,
    preferMinimalChange: Boolean,
) {
    for ((i, range) in ranges.withIndex()) {
        if (range.isPinned) continue
        val original = current[i]
        val points = (0..GRID).map { range.min + (range.max - range.min) * it / GRID }
        val candidates = points + listOf(original.grams, original.grams - range.step, original.grams + range.step, range.food.grams)
        current[i] =
            candidates.map(range::nearest).distinctBy { it.grams }.minBy { candidate ->
                current[i] = candidate
                score(current, fixedItems, ranges, preferMinimalChange)
            }
    }
}

private fun PortionGoal.pairwisePass(
    ranges: List<PortionRange>,
    current: MutableList<MealItem>,
    fixedItems: List<MealItem>,
    preferMinimalChange: Boolean,
) {
    val free = ranges.indices.filter { !ranges[it].isPinned }
    if (free.size < 2) return
    var bestScore = score(current, fixedItems, ranges, preferMinimalChange)
    for (aIdx in free.indices) {
        val i = free[aIdx]
        for (bIdx in (aIdx + 1) until free.size) {
            val j = free[bIdx]
            bestScore = tryPairSwap(i, j, ranges, current, fixedItems, preferMinimalChange, bestScore)
        }
    }
}

private fun PortionGoal.tryPairSwap(
    i: Int,
    j: Int,
    ranges: List<PortionRange>,
    current: MutableList<MealItem>,
    fixedItems: List<MealItem>,
    preferMinimalChange: Boolean,
    initialBest: Double,
): Double {
    var bestScore = initialBest
    var bestI = current[i]
    var bestJ = current[j]
    val spanI = (ranges[i].max - ranges[i].min) / PAIRWISE_STEPS
    val spanJ = (ranges[j].max - ranges[j].min) / PAIRWISE_STEPS
    for (sign in listOf(1, -1)) {
        for (k in 1..PAIRWISE_STEPS) {
            val candI = ranges[i].nearest(bestI.grams + sign * maxOf(ranges[i].step, spanI * k / 2.0))
            val candJ = ranges[j].nearest(bestJ.grams - sign * maxOf(ranges[j].step, spanJ * k / 2.0))
            current[i] = candI
            current[j] = candJ
            val trial = score(current, fixedItems, ranges, preferMinimalChange)
            if (trial < bestScore) {
                bestScore = trial
                bestI = candI
                bestJ = candJ
            }
        }
    }
    current[i] = bestI
    current[j] = bestJ
    return bestScore
}

private fun PortionGoal.score(
    items: List<MealItem>,
    fixedItems: List<MealItem>,
    ranges: List<PortionRange>,
    preferMinimalChange: Boolean,
): Double {
    val allItems = if (fixedItems.isEmpty()) items else fixedItems + items
    val total = NutritionCalculator.mealTotals(allItems)
    val penalty = violations(allItems, total).size * HARD_PENALTY
    val fiber = if (minFiber != null || maxFiber != null) allItems.sumOf { it.micronutrients[Nutrient.FIBER] ?: 0.0 } else 0.0
    val changePenalty =
        if (!preferMinimalChange) {
            0.0
        } else {
            MINIMAL_CHANGE_WEIGHT *
                ranges.indices.sumOf { i ->
                    abs(items[i].grams - ranges[i].food.grams) / ranges[i].food.grams.coerceAtLeast(10.0)
                }
        }
    val macroGap =
        listOf(
            (minProtein ?: 0) - total.protein,
            (minKcal ?: 0) - total.kcal,
            total.kcal - (maxKcal ?: total.kcal),
            total.fat - (maxFat ?: total.fat),
            total.carbs - (maxCarbs ?: total.carbs),
        ).sumOf { it.coerceAtLeast(0) }
    val fiberGap = ((minFiber ?: 0.0) - fiber).coerceAtLeast(0.0) + (if (maxFiber != null) (fiber - maxFiber).coerceAtLeast(0.0) else 0.0)
    return penalty + target.drift(total) + changePenalty + CONSTRAINT_WEIGHT * (macroGap + fiberGap)
}

private fun PortionGoal.violations(items: List<MealItem>, total: RoundedNutrients) =
    buildList {
        macroViolations(total).forEach(::add)
        fiberViolations(items).forEach(::add)
    }

private fun PortionGoal.macroViolations(total: RoundedNutrients) =
    buildList {
        if (minKcal != null && total.kcal < minKcal) add("min_kcal")
        if (maxKcal != null && total.kcal > maxKcal) add("max_kcal")
        if (minProtein != null && total.protein < minProtein) add("min_protein")
        if (maxCarbs != null && total.carbs > maxCarbs) add("max_carbs")
        if (maxFat != null && total.fat > maxFat) add("max_fat")
    }

private fun PortionGoal.fiberViolations(items: List<MealItem>) =
    buildList {
        val known = if (minFiber != null || maxFiber != null) items.mapNotNull { it.micronutrients[Nutrient.FIBER] } else emptyList()
        if (minFiber != null && known.sum() < minFiber) {
            add(if (known.size == items.size) "min_fiber" else "fiber_unknown")
        }
        if (maxFiber != null && known.sum() > maxFiber) add("max_fiber")
    }
