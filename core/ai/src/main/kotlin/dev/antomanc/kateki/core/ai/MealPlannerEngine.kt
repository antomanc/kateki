package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealPlanRequest

/**
 * Plans a meal before it is eaten: from the person's words, a photo, scanned products and the
 * day's numbers to a grounded proposal, refined turn by turn. Totals are always computed by
 * `NutritionCalculator`; failures throw [EstimationException] with the reason the user is told.
 */
fun interface MealPlannerEngine {
    suspend fun plan(request: MealPlanRequest): MealPlanProposal
}

/** Follows the user's current provider like [ConfiguredEstimationEngine]; without one, `NOT_CONFIGURED`. */
class ConfiguredMealPlannerEngine(
    setup: suspend () -> AiSetup?,
    build: (AiSetup) -> MealPlannerEngine,
) : MealPlannerEngine {
    private val planners = PerSetup(setup, build)

    override suspend fun plan(request: MealPlanRequest): MealPlanProposal = (planners.current() ?: throw notConfigured()).plan(request)
}
