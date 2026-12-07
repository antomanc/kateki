package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.ai.ClarificationGate
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.ai.PresetShortcut
import dev.antomanc.kateki.core.ai.llm.Effort
import dev.antomanc.kateki.core.ai.llm.ImageInput
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmException
import dev.antomanc.kateki.core.ai.llm.LlmMessage
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.ai.llm.LlmTurn
import dev.antomanc.kateki.core.ai.llm.StopReason
import dev.antomanc.kateki.core.ai.reasonFor
import dev.antomanc.kateki.core.model.BrandedFoodSearch
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.PersonalFoods
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Reads a meal photo for the model; null when it is gone. */
fun interface PhotoReader {
    suspend fun read(uri: String): ImageInput?
}

/**
 * The two-call estimate of SPEC §5.1. A preset named exactly costs no call. Otherwise the first
 * call reads the meal (words, photo or both) into items with their state, grams and a database
 * query; the engine looks every item up itself, in parallel; the second call, text only and on
 * the fast model when there is one, picks each item's row among those candidates. Items the first call already tied to a personal food
 * or a current item skip the lookup, and with nothing to match the second call is skipped too.
 * Both calls answer in a JSON schema and neither uses provider tools, so every provider behaves
 * the same. Values are grounded in Kotlin, then checked by [AtwaterValidator] and
 * [ClarificationGate].
 */
class AgentMealEstimationEngine(
    private val llm: LlmClient,
    private val foods: FoodSearch,
    private val personal: PersonalFoods,
    private val ids: IdSource,
    private val language: Language,
    private val photos: PhotoReader,
    private val branded: BrandedFoodSearch? = null,
    private val fastLlm: LlmClient? = null,
) : MealEstimationEngine {
    private val presets = PresetShortcut(personal, ids)

    /** The client for text-only steps: the provider's fast model when it has one. */
    private val fast = fastLlm ?: llm

    override suspend fun estimate(
        input: MealInput,
        diet: DietPreferences,
    ): MealEstimate {
        presets.match(input)?.let { return it }
        val image = input.photoUri?.let { photos.read(it) }
        if (input.photoUri != null && image == null && input.text.isBlank()) {
            throw EstimationException("Photo could not be read", EstimationErrorReason.UNREADABLE)
        }
        val text = input.text.ifBlank { PHOTO_ONLY }
        val client = if (image == null && input.audioUri == null) fast else llm
        return run(LlmMessage.User(text, image), diet, photo = input.photoUri, current = emptyList(), client = client)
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
        return run(
            message = message,
            diet = diet,
            photo = meal.photo,
            current = meal.items,
            registry = registry,
            title = meal.title,
            client = fast,
        )
    }

    private suspend fun run(
        message: LlmMessage.User,
        diet: DietPreferences,
        photo: String?,
        current: List<MealItem>,
        registry: FoodRegistry = FoodRegistry(),
        title: String? = null,
        client: LlmClient = llm,
    ): MealEstimate {
        val lookup = FoodLookup(foods, personal, branded, diet.profile, language, registry)
        val personalFoods = personal.memories(PROMPT_MEMORIES).map(lookup::memory)
        val system = Prompts.read(diet, language, personalFoods)
        val readEffort = if (message.image == null) Effort.LOW else Effort.DEFAULT
        val readRequest = LlmRequest(system, listOf(message), outputSchema = PlanSchema.schema, effort = readEffort)
        val plan = read(client, readRequest, recheck = message.text.takeIf { message.image == null && current.isEmpty() })
        // Matching is text only, whatever the read saw: the fast model is enough.
        val draft = match(fast, plan, lookup, registry)
        val grounder = Grounder(registry, foods, ids)
        val checked = checked(grounder.items(draft))
        // A refine that leaves nothing would empty the meal: removing it is the user's own gesture.
        if (checked.isEmpty()) throw EstimationException("No food recognised")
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

    /**
     * The second call: every item (and clarification option) without a ref that grounds gets
     * candidates, and the model picks one per distinct food. A ref the model did not get from a
     * candidate list or the prompt is dropped, so the item stays the model's own estimate.
     */
    private suspend fun match(
        client: LlmClient,
        plan: Draft,
        lookup: FoodLookup,
        registry: FoodRegistry,
    ): Draft {
        val targets = plan.items + plan.options.map { it.item }
        val open = targets.filter { registry[it.ref] == null }.distinctBy(::matchKey)
        val refs = targets.associateWith { it.ref.takeIf { ref -> registry[ref] != null }.orEmpty() }.toMutableMap()
        if (open.isNotEmpty()) {
            val candidates = lookup.candidates(open)
            if (candidates.any { it.isNotEmpty() }) {
                // Picking among a few named rows is a simple step: little reasoning, much less latency.
                val request =
                    LlmRequest(
                        system = Prompts.match(),
                        conversation = listOf(LlmMessage.User(matchInput(open, candidates))),
                        outputSchema = MatchSchema.schema,
                        effort = Effort.LOW,
                    )
                val chosen = MatchParser.parse(complete(client, request).text)
                val byKey =
                    open.indices.associate { index ->
                        val choice = chosen[index] ?: -1
                        val ref = (candidates[index].getOrNull(choice)?.get("ref") as? JsonPrimitive)?.content.orEmpty()
                        matchKey(open[index]) to ref
                    }
                targets.filter { registry[it.ref] == null }.forEach { refs[it] = byKey[matchKey(it)].orEmpty() }
            } else {
                targets.filter { registry[it.ref] == null }.forEach { refs[it] = "" }
            }
        }
        return plan.copy(
            items = plan.items.map { it.copy(ref = refs[it].orEmpty()) },
            options = plan.options.map { it.copy(item = it.item.copy(ref = refs[it.item].orEmpty())) },
        )
    }

    /** Atwater-checked items. Dropping one would leave the meal short without a word, so impossible values fail it. */
    private fun checked(items: List<MealItem>): List<MealItem> {
        val validated = AtwaterValidator.validate(items)
        if (validated.rejected.isNotEmpty()) throw EstimationException("An item came with impossible values")
        return validated.items
    }

    /** Items asking for the same food in the same state share one match. */
    private fun matchKey(item: DraftItem): String = "${item.search.lowercase()}|${item.name.lowercase()}|${item.weightState}"

    private suspend fun complete(
        client: LlmClient,
        request: LlmRequest,
    ): LlmTurn {
        val turn =
            try {
                client.complete(request)
            } catch (e: LlmException) {
                throw EstimationException(e.message ?: "Provider error", reasonFor(e.kind), e)
            }
        val problem =
            when (turn.stop) {
                StopReason.REFUSED -> "The provider declined the request"
                StopReason.TRUNCATED -> "The answer was cut short"
                StopReason.DONE, StopReason.TOOL_CALLS -> null
            }
        if (problem != null) throw EstimationException(problem, EstimationErrorReason.PROVIDER)
        return turn
    }

    /**
     * Call 1. A fresh text read ([recheck] holds its text) that looks wrong is read once more; the second answer replaces
     * the first only when it is no worse, and a meal that still looks misread fails rather than
     * being saved with foods missing.
     */
    private suspend fun read(
        client: LlmClient,
        request: LlmRequest,
        recheck: String?,
    ): Draft {
        val first = DraftParser.parse(complete(client, request).text) ?: throw EstimationException("The answer was not a meal")
        val input = recheck ?: return first
        if (!misread(input, first)) return first
        val again = DraftParser.parse(complete(client, request).text)
        val plan = if (again != null && (looksUnrelated(input, first) || again.items.size > first.items.size)) again else first
        if (misread(input, plan)) throw EstimationException("The answer left out foods the text names")
        return plan
    }

    /** A text read worth one retry: a meal unrelated to the text, or one that stopped early. */
    private fun misread(
        input: String,
        plan: Draft,
    ): Boolean = looksUnrelated(input, plan) || looksIncomplete(input, plan)

    /**
     * Guards against a read that stopped early: a text stating at least three weights ("160 g of
     * wine, 90 g of bread, …") that came back with fewer than half as many items, as when a
     * seven-food meal returned its first food alone.
     */
    private fun looksIncomplete(
        input: String,
        plan: Draft,
    ): Boolean {
        val weights = STATED_WEIGHT.findAll(input).count()
        return weights >= MIN_STATED_WEIGHTS && plan.items.size * 2 < weights
    }

    /**
     * Guards against a model ignoring the user's text and hallucinating an unrelated meal.
     * Only fires on long text inputs (>= 4 food words) when almost none of the user's words
     * share a 4-letter prefix with any returned item name, search query, or title.
     */
    private fun looksUnrelated(
        input: String,
        plan: Draft,
    ): Boolean {
        if (plan.items.isEmpty()) return false
        val userPrefixes =
            WORD
                .findAll(input.lowercase())
                .map { it.value }
                .filter { it.length >= PREFIX_LEN && it !in MEAL_FILLER }
                .map { it.take(PREFIX_LEN) }
                .toSet()
        if (userPrefixes.size < MIN_CHECK_WORDS) return false
        val planPrefixes =
            buildString {
                append(plan.title).append(' ')
                plan.items.forEach { append(it.name).append(' ').append(it.search).append(' ') }
            }.let { text ->
                WORD
                    .findAll(text.lowercase())
                    .map { it.value }
                    .filter { it.length >= PREFIX_LEN }
                    .map { it.take(PREFIX_LEN) }
                    .toSet()
            }
        val overlap = userPrefixes.count { it in planPrefixes }
        return overlap == 0 || (userPrefixes.size >= LONG_INPUT_WORDS && overlap <= 1)
    }

    private companion object {
        /** SPEC §5.1: the top 15 personal foods go into the prompt. */
        const val PROMPT_MEMORIES = 15
        const val PHOTO_ONLY = "(photo only)"
        const val PREFIX_LEN = 4
        const val MIN_CHECK_WORDS = 4
        const val LONG_INPUT_WORDS = 8
        val WORD = Regex("""\p{L}+""")
        val STATED_WEIGHT =
            Regex("""\d+(?:[.,]\d+)?[\s\u00A0\u202F]?(?:kg|g|gr|grams?|grammi|grammes?|gramos?|gramm|ml|cl|l)\b""", RegexOption.IGNORE_CASE)
        const val MIN_STATED_WEIGHTS = 3
        val MEAL_FILLER =
            setOf(
                "breakfast",
                "lunch",
                "dinner",
                "snack",
                "meal",
                "eating",
                "having",
                "with",
                "along",
                "some",
                "also",
                "about",
                "grams",
                "gram",
                "from",
                "into",
                "plus",
                "fresh",
                "cooked",
                "boiled",
                "slice",
                "piece",
                "bowl",
                "glass",
                "splash",
                "scoop",
                "portion",
                "drizzle",
                "included",
                "additionally",
                "there",
                "were",
                "that",
                "this",
                "morning",
                "evening",
                "pranzo",
                "cena",
                "colazione",
                "spuntino",
                "grammi",
                "circa",
                "anche",
                "senza",
            )
    }
}
