package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.ai.ClarificationGate
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.ai.llm.ImageInput
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmException
import dev.antomanc.kateki.core.ai.llm.LlmMessage
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.ai.llm.LlmTurn
import dev.antomanc.kateki.core.ai.llm.StopReason
import dev.antomanc.kateki.core.model.BrandedFoodSearch
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.PersonalFoods
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Reads a meal photo for the model; null when it is gone. */
fun interface PhotoReader {
    suspend fun read(uri: String): ImageInput?
}

/**
 * The bounded agentic loop of SPEC §5.1. A preset named exactly costs no call. Otherwise the
 * first turn decomposes the meal and asks for every lookup in one parallel batch; the second
 * turn sees the results and answers in the meal schema with tools off. Two turns at most: a
 * first turn that already answers ends there. Values are grounded in Kotlin, then checked by
 * [AtwaterValidator] and [ClarificationGate].
 */
class AgentMealEstimationEngine(
    private val llm: LlmClient,
    private val foods: FoodSearch,
    private val personal: PersonalFoods,
    private val ids: IdSource,
    private val language: Language,
    private val photos: PhotoReader,
    private val branded: BrandedFoodSearch? = null,
) : MealEstimationEngine {
    override suspend fun estimate(
        input: MealInput,
        diet: DietPreferences,
    ): MealEstimate {
        if (input.photoUri == null) presetNamed(input.text)?.let { return it }
        val image = input.photoUri?.let { photos.read(it) }
        val text = input.text.ifBlank { PHOTO_ONLY }
        return run(LlmMessage.User(text, image), diet, photo = input.photoUri, current = emptyList())
    }

    override suspend fun refine(
        meal: Meal,
        instruction: String,
        diet: DietPreferences,
    ): MealEstimate {
        val registry = FoodRegistry()
        val current =
            buildJsonArray {
                meal.items.forEachIndexed { index, item ->
                    val ref = registry.register("${Refs.CURRENT}$index", Refs.known(item))
                    add(
                        buildJsonObject {
                            put("ref", ref)
                            put("name", item.name)
                            put("weight_state", item.weightState.name)
                            put("grams", item.grams)
                            put("is_added_fat", item.isAddedFat)
                        },
                    )
                }
            }
        val message = LlmMessage.User(Prompts.refine(current.toString(), instruction))
        return run(message, diet, photo = meal.photo, current = meal.items, registry = registry, title = meal.title)
    }

    private suspend fun run(
        message: LlmMessage.User,
        diet: DietPreferences,
        photo: String?,
        current: List<MealItem>,
        registry: FoodRegistry = FoodRegistry(),
        title: String? = null,
    ): MealEstimate {
        val tools = MealTools(foods, personal, branded, diet.profile, language, registry)
        val personalFoods = personal.memories(PROMPT_MEMORIES).map(tools::memory)
        val system = Prompts.system(diet, language, personalFoods, hasBrandedSearch = branded != null)
        val first = complete(LlmRequest(system, listOf(message), tools.specs, outputSchema = MealSchema.schema))
        val final =
            if (first.toolCalls.isEmpty()) {
                first
            } else {
                val results = LlmMessage.ToolResults(tools.run(first.toolCalls))
                val conversation = listOf(message, LlmMessage.Model(first), results)
                complete(LlmRequest(system, conversation, tools.specs, toolsEnabled = false, outputSchema = MealSchema.schema))
            }
        val draft = DraftParser.parse(final.text) ?: throw EstimationException("The answer was not a meal")
        val grounder = Grounder(registry, foods, ids)
        val checked = AtwaterValidator.validate(grounder.items(draft)).items
        if (checked.isEmpty() && current.isEmpty()) throw EstimationException("No food recognised")
        val clarification =
            ClarificationGate.filter(
                clarification = grounder.clarification(draft, checked),
                mealItems = checked,
                diet = diet.profile,
                dietClassOf = { registry.dietClassOf(it.foodKey) },
            )
        return MealEstimate(
            title = draft.title.ifBlank { title ?: checked.first().name },
            items = checked,
            clarification = clarification,
            photo = photo,
        )
    }

    private suspend fun complete(request: LlmRequest): LlmTurn {
        val turn =
            try {
                llm.complete(request)
            } catch (e: LlmException) {
                throw EstimationException(e.message ?: "Provider error", reasonOf(e.kind), e)
            }
        val problem =
            when (turn.stop) {
                StopReason.REFUSED -> "The provider declined the request"
                StopReason.TRUNCATED -> "The answer was cut short"
                StopReason.DONE, StopReason.TOOL_CALLS -> null
            }
        if (problem != null) throw EstimationException(problem, EstimationException.Reason.PROVIDER)
        return turn
    }

    private fun reasonOf(kind: LlmException.Kind): EstimationException.Reason =
        when (kind) {
            LlmException.Kind.AUTH -> EstimationException.Reason.AUTH
            LlmException.Kind.RATE_LIMIT -> EstimationException.Reason.RATE_LIMIT
            LlmException.Kind.NETWORK -> EstimationException.Reason.OFFLINE
            LlmException.Kind.BAD_REQUEST, LlmException.Kind.SERVER, LlmException.Kind.MALFORMED -> EstimationException.Reason.PROVIDER
        }

    /** SPEC §5.1 fast path: typing a saved meal's exact name logs it without a call. */
    private suspend fun presetNamed(text: String): MealEstimate? {
        val name = text.trim()
        if (name.isEmpty()) return null
        val preset = personal.presets().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return null
        return MealEstimate(
            title = preset.name,
            items = preset.items.map { it.copy(id = ids.next()) },
            photo = preset.photo,
        )
    }

    private companion object {
        /** SPEC §5.1: the top 15 personal foods go into the prompt. */
        const val PROMPT_MEMORIES = 15
        const val PHOTO_ONLY = "(photo only)"
    }
}
