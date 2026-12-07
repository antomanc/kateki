package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.ai.llm.LlmException
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.EstimationErrorReason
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

/**
 * Language of user-facing names the engine produces; [promptName] is what the prompt asks for
 * when the user's words do not settle it. Database names come in Italian or English only.
 */
enum class Language(
    val promptName: String,
) {
    EN("English"),
    IT("Italian"),
    ES("Spanish"),
    FR("French"),
    DE("German"),
    PT_BR("Brazilian Portuguese"),
}

/** What a provider failure means for the user. */
fun reasonFor(kind: LlmException.Kind): EstimationErrorReason =
    when (kind) {
        LlmException.Kind.AUTH -> EstimationErrorReason.AUTH
        LlmException.Kind.RATE_LIMIT -> EstimationErrorReason.RATE_LIMIT
        LlmException.Kind.NETWORK -> EstimationErrorReason.OFFLINE
        LlmException.Kind.TIMEOUT -> EstimationErrorReason.TIMEOUT
        LlmException.Kind.BAD_REQUEST, LlmException.Kind.SERVER, LlmException.Kind.MALFORMED -> EstimationErrorReason.PROVIDER
    }

/** An estimate could not be produced. The meal moves to `ERROR` and [reason] tells the user why. */
class EstimationException(
    message: String,
    val reason: EstimationErrorReason = EstimationErrorReason.UNREADABLE,
    cause: Throwable? = null,
) : Exception(message, cause)
