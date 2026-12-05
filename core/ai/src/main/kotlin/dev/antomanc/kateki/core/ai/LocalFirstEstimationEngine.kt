package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput

/**
 * Wraps an AI [MealEstimationEngine] with System 0 local resolution.
 *
 * Exact saved presets always resolve locally without touching the network or API key.
 * When [isFastPathEnabled] is true, unambiguous explicit-gram inputs also resolve in <20 ms
 * against `user_food_memory` and `nutrition_core.db` before falling through to [delegate].
 */
class LocalFirstEstimationEngine(
    private val resolver: LocalMealResolver,
    private val delegate: MealEstimationEngine,
    private val isFastPathEnabled: suspend () -> Boolean = { true },
) : MealEstimationEngine {
    override suspend fun estimate(
        input: MealInput,
        diet: DietPreferences,
    ): MealEstimate {
        if (input.photoUri == null && input.audioUri == null) {
            resolver.presetNamed(input.text)?.let { return it }
            if (isFastPathEnabled()) {
                resolver.resolve(input, diet)?.let { return it }
            }
        }
        return delegate.estimate(input, diet)
    }

    override suspend fun refine(
        meal: Meal,
        instruction: String,
        diet: DietPreferences,
    ): MealEstimate = delegate.refine(meal, instruction, diet)
}
