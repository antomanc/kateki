package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.model.BrandedFoodSearch
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/**
 * The lookups of SPEC §5.1, run by the engine for every item instead of left to the model:
 * the nutrition database (by the item's English query and by its name), this person's foods
 * and saved meals, and Open Food Facts when the item names a brand. Each candidate is
 * registered under the ref the model sees, and grounding reads its values back from there.
 */
internal class FoodLookup(
    private val foods: FoodSearch,
    private val personal: PersonalFoods,
    private val branded: BrandedFoodSearch?,
    private val diet: DietaryProfile,
    private val language: Language,
    private val registry: FoodRegistry,
) {
    /** The candidates of every item, in parallel; an item nothing matches gets an empty list. */
    suspend fun candidates(items: List<DraftItem>): List<List<JsonObject>> =
        coroutineScope {
            val presets = async { personal.presets() }
            val memories = async { personal.memories(MEMORY_SCAN) }
            items
                .map { item ->
                    async {
                        val database = async { database(item) }
                        val brandedFoods = async { brandedFoods(item) }
                        mine(item, memories.await(), presets.await()) + brandedFoods.await() + database.await()
                    }
                }.awaitAll()
        }

    private suspend fun database(item: DraftItem): List<JsonObject> {
        val queries = listOf(item.search, item.name).map(String::trim).filter(String::isNotEmpty).distinct()
        val found = foods.search(queries, diet, item.weightState, POOL)
        // The English query leads; the name adds the staples it finds under their Italian name.
        val pool = found[queries.first()].orEmpty()
        val byQuery = pool.take(DB_RESULTS)
        val byEnergy = closeInEnergy(pool.drop(DB_RESULTS), item).take(ENERGY_RESULTS)
        val byName = queries.drop(1).flatMap { found[it].orEmpty().take(NAME_RESULTS) }
        return (byQuery + byEnergy + byName).distinctBy { it.id }.map { candidate(it) }
    }

    /**
     * Rows further down the query's pool whose energy is close to the model's own estimate, in
     * the item's state: words alone confuse "milk chocolate" with chocolate milk, while 535
     * kcal/100 g tells them apart. The match call still decides.
     */
    private fun closeInEnergy(
        pool: List<FoodCandidate>,
        item: DraftItem,
    ): List<FoodCandidate> {
        val estimate = item.per100g?.kcal ?: return emptyList()
        if (estimate <= 0.0) return emptyList()
        return pool.filter { row ->
            val kcal = row.per100g.kcal
            row.weightState == item.weightState && kcal > 0.0 && maxOf(kcal, estimate) / minOf(kcal, estimate) <= MAX_ENERGY_RATIO
        }
    }

    private suspend fun brandedFoods(item: DraftItem): List<JsonObject> {
        val search = branded ?: return emptyList()
        if (item.brand.isBlank()) return emptyList()
        val hits =
            withTimeoutOrNull(BRANDED_TIMEOUT_MS) {
                search.search("${item.brand} ${item.name}".trim())
            }.orEmpty()
        return hits.take(BRANDED_RESULTS).map { candidate(it, Refs.BRANDED) }
    }

    /** This person's foods and saved-meal items whose names share a word with the item's. */
    private fun mine(
        item: DraftItem,
        memories: List<FoodMemory>,
        presets: List<Preset>,
    ): List<JsonObject> {
        val terms =
            "${item.name} ${item.search}"
                .lowercase()
                .split(' ')
                .filter { it.length >= MIN_TERM }
                .toSet()

        fun matches(text: String) = text.lowercase().let { lower -> terms.any { it in lower } }
        val remembered =
            memories
                .asSequence()
                .filter { matches(it.preferredName) }
                .take(MINE_RESULTS)
                .map(::memory)
                .toList()
        val saved =
            presets.asSequence().flatMap { preset ->
                preset.items.asSequence().mapIndexedNotNull { index, presetItem ->
                    if (!matches(presetItem.name)) return@mapIndexedNotNull null
                    val ref = registry.register("${Refs.PRESET}${preset.id}:$index", Refs.known(presetItem))
                    food(ref, presetItem.name, presetItem.weightState, presetItem.per100g) {
                        put("saved_meal", preset.name)
                        put("grams", presetItem.grams.roundToInt())
                    }
                }
            }
        return remembered + saved.take(MINE_RESULTS)
    }

    /** A saved product, registered so its ref grounds; listed in the first prompt and among candidates without imposing grams. */
    fun memory(memory: FoodMemory): JsonObject {
        val ref = registry.register(Refs.MEMORY + memory.canonicalKey, Refs.known(memory))
        return food(ref, memory.preferredName, memory.weightState, memory.per100g)
    }

    private fun candidate(
        candidate: FoodCandidate,
        prefix: String = Refs.DB,
    ): JsonObject {
        val ref = registry.register(prefix + candidate.id, Refs.known(candidate))
        return food(ref, candidate.name(language == Language.IT), candidate.weightState, candidate.per100g) {
            if (language == Language.IT && candidate.nameIt != null) put("name_en", candidate.nameEn)
            if (candidate.yieldFactor != null) put("convertible", true)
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
            put("per_100g", per100g.toJson())
            extra()
        }

    companion object {
        private const val DB_RESULTS = 6
        private const val POOL = 30
        private const val ENERGY_RESULTS = 2
        private const val MAX_ENERGY_RATIO = 1.25
        private const val NAME_RESULTS = 2
        private const val BRANDED_RESULTS = 3
        private const val BRANDED_TIMEOUT_MS = 3_000L
        private const val MINE_RESULTS = 3
        private const val MEMORY_SCAN = 200
        private const val MIN_TERM = 3
    }
}

/** Values the model reads, to one decimal. */
internal fun Nutrients.toJson(): JsonObject =
    buildJsonObject {
        put("kcal", tenths(kcal))
        put("protein", tenths(protein))
        put("carbs", tenths(carbs))
        put("fat", tenths(fat))
    }

private const val TENTHS = 10.0

private fun tenths(value: Double): Double = (value * TENTHS).roundToInt() / TENTHS

/** Candidate lists for the match prompt, one entry per item, with 0-based integer choices instead of opaque refs. */
internal fun matchInput(
    items: List<DraftItem>,
    candidates: List<List<JsonObject>>,
): String =
    buildJsonObject {
        put(
            "items",
            buildJsonArray {
                items.forEachIndexed { index, item ->
                    add(
                        buildJsonObject {
                            put("index", index)
                            put("name", item.name)
                            put("search", item.search)
                            if (item.brand.isNotBlank()) put("brand", item.brand)
                            put("weight_state", item.weightState.name)
                            item.per100g?.let { put("estimate_per_100g", it.toJson()) }
                            put(
                                "candidates",
                                buildJsonArray {
                                    candidates[index].forEachIndexed { choice, candidate ->
                                        add(candidateForMatch(choice, candidate))
                                    }
                                },
                            )
                        },
                    )
                }
            },
        )
    }.toString()

private fun candidateForMatch(
    choice: Int,
    candidate: JsonObject,
): JsonObject =
    buildJsonObject {
        put("choice", choice)
        val ref = (candidate["ref"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        if (ref.startsWith(Refs.MEMORY) || ref.startsWith(Refs.PRESET)) put("personal", true)
        candidate.forEach { (key, value) -> if (key != "ref") put(key, value) }
    }
