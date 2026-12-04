package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.NutritionSource
import kotlin.math.abs
import kotlin.math.max

/**
 * Sanity check on per-100 g values before an estimate is saved (SPEC §5.2).
 *
 * - An item whose macros add up to more than 102 g per 100 g is corrupt and rejected,
 *   whatever its source.
 * - An [NutritionSource.AI_ESTIMATE] or [NutritionSource.OFF] item whose kcal strays more than
 *   15 % from `4 P + 4 C + 9 F` gets its kcal normalized to that value. Verified tables
 *   (CREA, USDA, curated) keep their own figures: alcohol, polyols and fibre make them
 *   legitimately differ from the general factors.
 */
object AtwaterValidator {
    const val MAX_MACRO_GRAMS = 102.0
    const val MAX_KCAL_DEVIATION = 0.15

    private val normalized = setOf(NutritionSource.AI_ESTIMATE, NutritionSource.OFF)

    fun expectedKcal(
        protein: Double,
        carbs: Double,
        fat: Double,
    ): Double = PROTEIN_KCAL * protein + CARBS_KCAL * carbs + FAT_KCAL * fat

    fun validate(items: List<MealItem>): AtwaterResult {
        val (kept, rejected) = items.partition { it.isPlausible() }
        return AtwaterResult(items = kept.map { it.normalized() }, rejected = rejected)
    }

    private fun MealItem.isPlausible(): Boolean {
        val n = per100g
        val nonNegative = n.kcal >= 0 && n.protein >= 0 && n.carbs >= 0 && n.fat >= 0
        return nonNegative && n.protein + n.carbs + n.fat <= MAX_MACRO_GRAMS
    }

    private fun MealItem.normalized(): MealItem {
        if (source !in normalized) return this
        val expected = expectedKcal(per100g.protein, per100g.carbs, per100g.fat)
        val deviation = abs(per100g.kcal - expected) / max(per100g.kcal, 1.0)
        return if (deviation > MAX_KCAL_DEVIATION) copy(per100g = per100g.copy(kcal = expected)) else this
    }

    private const val PROTEIN_KCAL = 4.0
    private const val CARBS_KCAL = 4.0
    private const val FAT_KCAL = 9.0
}

/** Items that passed, kcal normalized where needed, and items rejected as corrupt. */
data class AtwaterResult(
    val items: List<MealItem>,
    val rejected: List<MealItem>,
)
