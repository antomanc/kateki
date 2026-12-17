package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.Clarification
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.allows

/**
 * Keeps a clarification only when the answer matters (SPEC §5.2):
 * - options the diet profile rules out are dropped first, and if that drops the current one, the
 *   question goes with it;
 * - a meal built only from presets is never questioned: the user already answered once;
 * - 2–3 options must remain, and their totals must differ by at least 120 kcal or 5 g protein.
 */
object ClarificationGate {
    const val MIN_KCAL_SPREAD = 120.0
    const val MIN_PROTEIN_SPREAD = 5.0
    private val OPTION_COUNT = 2..3

    /**
     * [dietClassOf] tells the class of an option's item when the engine knows it (from the
     * grounded candidate); items it returns null for are assumed allowed.
     */
    fun filter(
        clarification: Clarification?,
        mealItems: List<MealItem> = emptyList(),
        diet: DietaryProfile = DietaryProfile.OMNIVORE,
        dietClassOf: (MealItem) -> DietClass? = { null },
    ): Clarification? {
        if (clarification == null) return null
        if (mealItems.isNotEmpty() && mealItems.all { it.source == NutritionSource.PRESET }) return null
        val options =
            clarification.options.filter { option ->
                option.items.all { item -> dietClassOf(item)?.let(diet::allows) ?: true }
            }
        if (options.size !in OPTION_COUNT) return null
        // The meal's items are the current option: without it, any answer would change the meal unasked.
        if (clarification.options.any { it.isCurrent } && options.none { it.isCurrent }) return null
        val totals = options.map { NutritionCalculator.exactTotals(it.items) }
        val kcalSpread = totals.maxOf { it.kcal } - totals.minOf { it.kcal }
        val proteinSpread = totals.maxOf { it.protein } - totals.minOf { it.protein }
        val cookingFat = options.any { option -> option.items.filter { it.isAddedFat } != options.first().items.filter { it.isAddedFat } }
        val matters =
            (cookingFat && kcalSpread >= MIN_FAT_KCAL) || kcalSpread >= MIN_KCAL_SPREAD || proteinSpread >= MIN_PROTEIN_SPREAD - EPSILON
        return if (matters) clarification.copy(options = options) else null
    }

    private const val MIN_FAT_KCAL = 40.0
    private const val EPSILON = 1e-9
}
