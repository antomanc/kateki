package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.llm.ToolCall
import dev.antomanc.kateki.core.ai.llm.ToolResult
import dev.antomanc.kateki.core.ai.llm.ToolSpec
import dev.antomanc.kateki.core.model.BrandedFoodSearch
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.roundToInt

/**
 * The local tools of SPEC §5.1. Each result lists candidates under a ref the model copies into
 * its answer; the values behind a ref are registered here and read back by grounding.
 */
internal class MealTools(
    private val foods: FoodSearch,
    private val personal: PersonalFoods,
    private val branded: BrandedFoodSearch?,
    private val diet: DietaryProfile,
    private val language: Language,
    private val registry: FoodRegistry,
) {
    val specs: List<ToolSpec> =
        buildList {
            add(
                ToolSpec(
                    name = SEARCH_DB,
                    description =
                        "Search the verified nutrition database (USDA, curated plant-based staples). " +
                            "One short query per ingredient, in English or Italian. Returns up to 5 candidates per query, best first.",
                    parameters =
                        Schema.obj(
                            "queries" to Schema.array(Schema.string()),
                            "weight_state_hint" to
                                Schema.enum(
                                    listOf("RAW", "COOKED", "AS_SERVED", "ANY"),
                                    "The state the grams will be in, to rank matching rows first.",
                                ),
                        ),
                ),
            )
            add(
                ToolSpec(
                    name = SEARCH_MEMORY,
                    description = "Search the foods and saved meals this person logs, with their usual portions.",
                    parameters = Schema.obj("queries" to Schema.array(Schema.string())),
                ),
            )
            if (branded != null) {
                add(
                    ToolSpec(
                        name = SEARCH_BRANDED,
                        description = "Search packaged products by brand and name (Open Food Facts). Only for a named brand or product.",
                        parameters = Schema.obj("query" to Schema.string()),
                    ),
                )
            }
        }

    /** Runs one turn's calls in parallel; a failing call becomes an error result, not a failed meal. */
    suspend fun run(calls: List<ToolCall>): List<ToolResult> = coroutineScope { calls.map { call -> async { run(call) } }.awaitAll() }

    private suspend fun run(call: ToolCall): ToolResult {
        val content =
            when (call.name) {
                SEARCH_DB -> searchDb(call.arguments)
                SEARCH_MEMORY -> searchMemory(call.arguments)
                SEARCH_BRANDED -> branded?.let { searchBranded(it, call.arguments) }
                else -> null
            }
        return if (content != null) {
            ToolResult(call.id, call.name, content.toString())
        } else {
            ToolResult(call.id, call.name, "Unknown tool or invalid arguments", isError = true)
        }
    }

    private suspend fun searchDb(arguments: JsonObject): JsonObject? {
        val queries =
            arguments["queries"]
                .asStringList()
                .filter(String::isNotEmpty)
                .distinct()
                .take(MAX_QUERIES)
        if (queries.isEmpty()) return null
        val hint =
            (arguments["weight_state_hint"] as? JsonPrimitive)
                ?.content
                ?.let { value -> WeightState.entries.firstOrNull { it.name == value } }
        val found = foods.search(queries, diet, hint)
        return buildJsonObject {
            putJsonArray("results") {
                queries.forEach { query ->
                    add(
                        buildJsonObject {
                            put("query", query)
                            put("candidates", buildJsonArray { found[query].orEmpty().forEach { add(candidate(it)) } })
                        },
                    )
                }
            }
        }
    }

    private suspend fun searchMemory(arguments: JsonObject): JsonObject? {
        val terms =
            arguments["queries"]
                .asStringList()
                .flatMap { it.lowercase().split(' ') }
                .filter { it.length >= MIN_TERM }
                .toSet()
        if (terms.isEmpty()) return null

        fun matches(text: String) = text.lowercase().let { lower -> terms.any { it in lower } }
        val memories = personal.memories(MEMORY_SCAN).filter { matches(it.preferredName) }.take(MAX_RESULTS)
        val presets =
            personal
                .presets()
                .filter { preset ->
                    matches(preset.name) || preset.items.any { matches(it.name) }
                }.take(MAX_RESULTS)
        return buildJsonObject {
            put("foods", buildJsonArray { memories.forEach { add(memory(it)) } })
            putJsonArray("saved_meals") {
                presets.forEach { preset ->
                    add(
                        buildJsonObject {
                            put("name", preset.name)
                            putJsonArray("items") {
                                preset.items.forEachIndexed { index, item ->
                                    val ref = registry.register("${Refs.PRESET}${preset.id}:$index", Refs.known(item))
                                    add(food(ref, item.name, item.weightState, item.per100g) { put("grams", item.grams.roundToInt()) })
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    private suspend fun searchBranded(
        search: BrandedFoodSearch,
        arguments: JsonObject,
    ): JsonObject? {
        val query = (arguments["query"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (query.isEmpty()) return null
        val products = search.search(query).take(MAX_RESULTS)
        return buildJsonObject { put("candidates", buildJsonArray { products.forEach { add(candidate(it, Refs.BRANDED)) } }) }
    }

    /** Personal foods listed in the prompt, registered so their refs ground without a search. */
    fun memory(memory: FoodMemory): JsonObject {
        val ref = registry.register(Refs.MEMORY + memory.canonicalKey, Refs.known(memory))
        return food(ref, memory.preferredName, memory.weightState, memory.per100g) { put("usual_grams", memory.typicalGrams.roundToInt()) }
    }

    private fun candidate(
        candidate: FoodCandidate,
        prefix: String = Refs.DB,
    ): JsonObject {
        val ref = registry.register(prefix + candidate.id, Refs.known(candidate))
        return food(ref, candidate.name(language == Language.IT), candidate.weightState, candidate.per100g) {
            if (language == Language.IT && candidate.nameIt != null) put("name_en", candidate.nameEn)
            candidate.yieldFactor?.let { put("cooked_grams_per_raw_gram", round(it)) }
            if (candidate.dietConflict) put("diet_conflict", true)
        }
    }

    private fun food(
        ref: String,
        name: String,
        state: WeightState,
        per100g: Nutrients,
        extra: JsonObjectBuilder.() -> Unit = {},
    ): JsonObject =
        buildJsonObject {
            put("ref", ref)
            put("name", name)
            put("state", state.name)
            put(
                "per_100g",
                buildJsonObject {
                    put("kcal", round(per100g.kcal))
                    put("protein", round(per100g.protein))
                    put("carbs", round(per100g.carbs))
                    put("fat", round(per100g.fat))
                },
            )
            extra()
        }

    private fun round(value: Double): Double = (value * TENTHS).roundToInt() / TENTHS

    companion object {
        const val SEARCH_DB = "search_nutrition_db"
        const val SEARCH_MEMORY = "search_user_memory"
        const val SEARCH_BRANDED = "search_branded_off"
        private const val MAX_QUERIES = 12
        private const val MAX_RESULTS = 5
        private const val MEMORY_SCAN = 200
        private const val MIN_TERM = 3
        private const val TENTHS = 10.0
    }
}
