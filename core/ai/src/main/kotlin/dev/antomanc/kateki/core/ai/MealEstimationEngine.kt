package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput

/**
 * The UI's only door to estimation. Implementations return grounded items; totals are always
 * computed by `NutritionCalculator`, never taken from the engine.
 */
interface MealEstimationEngine {
    suspend fun estimate(
        input: MealInput,
        diet: DietPreferences,
    ): MealEstimate

    /** Applies a correction in words ("without oil", "200 g of pasta") to an existing meal. */
    suspend fun refine(
        meal: Meal,
        instruction: String,
        diet: DietPreferences,
    ): MealEstimate
}

/** Language of user-facing names the engine produces. */
enum class Language { IT, EN }

/** An estimate could not be produced (network, provider, parsing). The meal moves to `ERROR`. */
class EstimationException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
