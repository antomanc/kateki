package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.MealPlannerEngine
import dev.antomanc.kateki.core.ai.llm.ImageInput
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmMessage
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.model.BrandedFoodSearch
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealPlanRequest
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.aim

/**
 * Plans a meal with the estimate's machinery (SPEC §5.1). The first call, on the main model,
 * plans the items and grams from the person's words, an optional photo, scanned products, the
 * day's numbers and the session so far; the current plan's items, the scanned products and the
 * top personal foods are registered up front, so the model doses against their exact values and
 * they ground with no lookup. Every other item is looked up and matched by the second call, on
 * the fast model. A third call, also fast, moves only grams when the grounded totals miss a
 * number the person asked for ([Recalibration]). Pinned items keep their grams throughout, and
 * every item passes [dev.antomanc.kateki.core.ai.AtwaterValidator].
 */
class AgentMealPlannerEngine(
    private val llm: LlmClient,
    private val foods: FoodSearch,
    private val personal: PersonalFoods,
    private val ids: IdSource,
    private val language: Language,
    private val photos: PhotoReader,
    private val branded: BrandedFoodSearch? = null,
    private val fastLlm: LlmClient? = null,
) : MealPlannerEngine {
    /** The client for text-only steps: the provider's fast model when it has one. */
    private val fast = fastLlm ?: llm

    override suspend fun plan(request: MealPlanRequest): MealPlanProposal {
        val image = image(request)
        val registry = FoodRegistry()
        val session = PlanSession(request, registry)
        val lookup = FoodLookup(foods, personal, branded, request.diet.profile, language, registry)
        val personalFoods = personal.memories(PROMPT_MEMORIES).map(lookup::memory)
        val savedMeals = personal.presets().take(PROMPT_PRESETS).map(PlanSession::savedMeal)
        val instruction = request.instruction.trim().ifBlank { if (image != null) PHOTO_ONLY else NO_WORDS }
        val planRequest =
            LlmRequest(
                system = Prompts.plan(request.diet, language, personalFoods, savedMeals),
                conversation = listOf(LlmMessage.User(Prompts.planRequest(session.text(instruction)), image)),
                outputSchema = MealPlanSchema.schema,
            )
        val answer = complete(llm, planRequest).text
        val draft = DraftParser.parse(answer) ?: throw EstimationException("The answer was not a meal plan")
        val note = outermostObject(answer)?.text("note").orEmpty()
        // Matching is text only, whatever the plan saw: the fast model is enough.
        val matched = matchDraft(fast, draft, lookup, registry)
        val planned = session.pinned(matched.items, atwaterChecked(Grounder(registry, foods, ids).items(matched)))
        val first = planned.firstOrNull() ?: throw EstimationException("No food planned")
        val final = Recalibration(fast).apply(NotedPlan(planned, note), request.target.aim(request.summary).required)
        val title = draft.title.ifBlank { request.currentProposal?.title ?: first.item.name }
        return MealPlanProposal(title = title, items = final.items, note = final.note)
    }

    /** This turn's photo; one that cannot be read fails the plan only when nothing else says what to plan. */
    private suspend fun image(request: MealPlanRequest): ImageInput? {
        val uri = request.photoUri ?: return null
        val image = photos.read(uri)
        val nothingElse = request.instruction.isBlank() && request.scannedProducts.isEmpty() && request.currentProposal == null
        if (image == null && nothingElse) throw EstimationException("Photo could not be read", EstimationErrorReason.UNREADABLE)
        return image
    }

    private companion object {
        /** SPEC §5.1: the top 15 personal foods go into the prompt. */
        const val PROMPT_MEMORIES = 15

        /** Saved meals shown as ideas of what the person likes. */
        const val PROMPT_PRESETS = 10
        const val PHOTO_ONLY = "(photo only)"
        const val NO_WORDS = "(no words: plan from the target and what is above)"
    }
}
