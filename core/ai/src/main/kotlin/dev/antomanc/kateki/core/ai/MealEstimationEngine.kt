package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.ai.llm.LlmException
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

/** What a provider failure means for the user. */
fun reasonFor(kind: LlmException.Kind): EstimationException.Reason =
    when (kind) {
        LlmException.Kind.AUTH -> EstimationException.Reason.AUTH
        LlmException.Kind.RATE_LIMIT -> EstimationException.Reason.RATE_LIMIT
        LlmException.Kind.NETWORK -> EstimationException.Reason.OFFLINE
        LlmException.Kind.TIMEOUT -> EstimationException.Reason.TIMEOUT
        LlmException.Kind.BAD_REQUEST, LlmException.Kind.SERVER, LlmException.Kind.MALFORMED -> EstimationException.Reason.PROVIDER
    }

/** An estimate could not be produced. The meal moves to `ERROR` and [reason] tells the user why. */
class EstimationException(
    message: String,
    val reason: Reason = Reason.UNREADABLE,
    cause: Throwable? = null,
) : Exception(message, cause) {
    enum class Reason {
        /** No provider chosen, or no key for it. */
        NOT_CONFIGURED,

        /** The provider rejected the key. */
        AUTH,
        RATE_LIMIT,
        OFFLINE,

        /** The provider was reached but took too long: retrying from the offline queue would not help. */
        TIMEOUT,

        /** The provider failed, declined, or cut the answer short. */
        PROVIDER,

        /** The answer was not a meal. */
        UNREADABLE,
    }
}
