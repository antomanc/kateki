package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.AtwaterCheck
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource

/**
 * Sanity check on per-100 g values before an estimate is saved (SPEC §5.2).
 * Delegates to [AtwaterCheck] in `:core:model` so AI, sync, and server layers share one rule set.
 */
object AtwaterValidator {
    const val MAX_MACRO_GRAMS = AtwaterCheck.MAX_MACRO_GRAMS
    const val MAX_KCAL_DEVIATION = AtwaterCheck.MAX_KCAL_DEVIATION

    fun expectedKcal(
        protein: Double,
        carbs: Double,
        fat: Double,
    ): Double = AtwaterCheck.expectedKcal(protein, carbs, fat)

    fun validate(items: List<MealItem>): AtwaterResult {
        val result = AtwaterCheck.validate(items)
        return AtwaterResult(items = result.items, rejected = result.rejected)
    }

    fun checked(
        per100g: Nutrients,
        source: NutritionSource,
        micronutrients: Micronutrients = Micronutrients.UNKNOWN,
    ): Nutrients? = AtwaterCheck.checked(per100g, source, micronutrients)
}

/** Items that passed, kcal normalized where needed, and items rejected as corrupt. */
data class AtwaterResult(
    val items: List<MealItem>,
    val rejected: List<MealItem>,
)
