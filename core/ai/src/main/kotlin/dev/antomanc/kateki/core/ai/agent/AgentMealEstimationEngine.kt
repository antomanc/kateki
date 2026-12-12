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
import dev.antomanc.kateki.core.ai.llm.LlmMessage
import dev.antomanc.kateki.core.ai.llm.LlmRequest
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
import dev.antomanc.kateki.core.model.WeighedFood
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
        // Zero is a valid alternative (e.g. no added oil), never the weight of a logged food.
        if (plan.items.any { it.grams <= 0.0 }) throw EstimationException("An item has no portion")
        // Matching is text only, whatever the read saw: the fast model is enough.
        val draft = matchDraft(fast, plan, lookup, registry)
        val grounder = Grounder(registry, foods, ids)
        val checked = atwaterChecked(grounder.items(draft))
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
        if (!misread(input, first)) return first.withStatedGrams(input)
        val again = DraftParser.parse(complete(client, request).text)
        val plan = if (again != null && (looksUnrelated(input, first) || again.items.size > first.items.size)) again else first
        if (misread(input, plan)) throw EstimationException("The answer left out foods the text names")
        return plan.withStatedGrams(input)
    }

    /** The scale wins over a model's portion guess. Never assign by position or convert a state. */
    private fun Draft.withStatedGrams(input: String): Draft {
        val portions = WeighedFood.parse(input) ?: return this
        if (items.size != portions.size) return this
        val byName = portions.associateBy { it.name.lowercase() }
        if (byName.size != items.size || items.map { it.name.trim().lowercase() }.toSet() != byName.keys) return this
        return copy(items = items.map { it.copy(grams = byName.getValue(it.name.trim().lowercase()).grams) })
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
        // Unlike free prose, a list of explicitly weighed distinct foods gives a firm lower bound.
        val entries = WeighedFood.parse(input)
        if (entries != null && entries.distinctBy { it.name.lowercase() }.size > plan.items.size) return true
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
