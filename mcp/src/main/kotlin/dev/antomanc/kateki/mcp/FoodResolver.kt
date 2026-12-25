package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.BrandedFoodSearch
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightConversion
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.model.allows
import dev.antomanc.kateki.core.nutrition.off.BarcodeLookup
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.core.sync.SyncFoodMemory
import dev.antomanc.kateki.core.sync.SyncMealItem
import dev.antomanc.kateki.core.sync.SyncPreset
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import dev.antomanc.kateki.core.sync.SyncValidation
import dev.antomanc.kateki.core.sync.SyncValidationResult
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Input item supplied by an MCP tool caller; values are resolved server-side for grounded refs. */
@Serializable
data class McpMealItemInput(
    val ref: String? = null,
    val name: String? = null,
    val grams: Double,
    val weightState: WeightState? = null,
    val isAddedFat: Boolean = false,
    val kcalPer100g: Double? = null,
    val proteinPer100g: Double? = null,
    val carbsPer100g: Double? = null,
    val fatPer100g: Double? = null,
)

/** Unified search hit returned by `search_foods`. */
@Serializable
data class SearchFoodHit(
    val ref: String,
    val name: String,
    val nameEn: String? = null,
    val category: String,
    val source: NutritionSource,
    val weightState: WeightState,
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val yieldFactor: Double? = null,
    val dietConflict: Boolean = false,
    val typicalGrams: Double? = null,
    val provenance: JsonObject? = null,
    val confidence: String? = null,
    val matchedAlias: String? = null,
    val requestedGrams: Double? = null,
    val nameTranslated: Boolean? = null,
    val nutrientsPer100g: Map<String, Double>? = null,
)

internal fun SearchFoodHit.withNutrients(selected: List<Nutrient>): SearchFoodHit {
    if (selected.isEmpty()) return copy(nutrientsPer100g = null)
    val allowed = selected.mapTo(mutableSetOf()) { it.key }
    val filtered = nutrientsPer100g.orEmpty().filterKeys { it in allowed }
    return copy(nutrientsPer100g = filtered.takeIf { it.isNotEmpty() })
}

/**
 * Grounds MCP food queries and meal item inputs against Kateki's real `nutrition_core.db`,
 * Open Food Facts, personal `food_memory`, and saved `presets`. Prevents callers from injecting
 * unverified macros under verified source labels and scales micronutrients via [WeightConversion].
 */
class FoodResolver(
    private val foodSearch: FoodSearch,
    private val barcodeLookup: BarcodeLookup,
    private val brandedSearch: BrandedFoodSearch,
) {
    internal suspend fun byId(id: String, diet: DietaryProfile): SearchFoodHit? =
        foodSearch.find(id)?.let {
            it.toSearchHit("db:$id").copy(confidence = "high", dietConflict = hasDietConflict(it, diet))
        }

    internal suspend fun search(
        queries: List<String>,
        snapshot: SyncSnapshotV1?,
        saved: List<CustomFood>,
        weightStateHint: WeightState?,
        limit: Int,
    ): Map<String, List<SearchFoodHit>> {
        val diet = snapshot?.settings?.dietProfile ?: DietaryProfile.OMNIVORE
        val rows = foodSearch.search(queries, diet = diet, weightStateHint = weightStateHint, limit = limit)
        return queries.associateWith { query ->
            val tokens = searchTokens(query)
            val savedBarcodes = saved.mapNotNullTo(mutableSetOf()) { it.provenance["barcode"]?.jsonPrimitive?.content }
            val personal =
                saved
                    .asSequence()
                    .filter {
                        it.provenance["barcode"]?.jsonPrimitive?.content == query || matchesTokens(it.item.name, tokens)
                    }.take(MAX_PERSONAL_HITS)
                    .map { it.hit() }
            val memory =
                snapshot
                    ?.foodMemory
                    .orEmpty()
                    .asSequence()
                    .filter { mem ->
                        val memBarcode = mem.canonicalKey.removePrefix("off_").takeIf { mem.canonicalKey.startsWith("off_") }
                        (memBarcode == null || memBarcode !in savedBarcodes) &&
                            (mem.canonicalKey == "off_$query" || matchesTokens(mem.preferredName, tokens))
                    }.take(MAX_PERSONAL_HITS)
                    .map { it.toSearchHit() }
            val presets =
                snapshot
                    ?.presets
                    .orEmpty()
                    .asSequence()
                    .filter { it.items.size == 1 && matchesTokens(it.name, tokens) }
                    .take(MAX_PRESET_HITS)
                    .map { it.toSearchHit() }
            val db =
                rows[query].orEmpty().map { food ->
                    val hit = food.toSearchHit(ref = "db:${food.id}").scored(tokens)
                    val alias = food.aliasesIt.firstOrNull { searchTokens(it) == tokens && tokens.isNotEmpty() }
                    if (hit.confidence == "low" && alias != null) hit.copy(matchedAlias = alias, confidence = "high") else hit
                }
            val exact = (personal + memory + presets).take(limit).map { it.copy(confidence = "high") }.toList()
            (exact + db.sortedBy { it.confidence == "low" }).take(limit)
        }
    }

    internal suspend fun lookupOff(
        barcode: String?,
        query: String?,
        snapshot: SyncSnapshotV1?,
        saved: List<CustomFood> = emptyList(),
    ): List<SearchFoodHit> {
        val code = barcode?.filter(Char::isDigit)?.takeIf { it.isNotEmpty() }
        val cleanQuery = query?.trim()?.takeIf { it.isNotEmpty() }
        val savedByBarcode =
            saved
                .mapNotNull { food ->
                    food.provenance["barcode"]
                        ?.jsonPrimitive
                        ?.content
                        ?.let { it to food }
                }.toMap()
        return when {
            code != null -> {
                lookupOffByBarcode(code, snapshot, savedByBarcode)
            }

            cleanQuery != null -> {
                brandedSearch
                    .search(cleanQuery)
                    .map { food ->
                        val offCode = food.id.removePrefix("off_")
                        savedByBarcode[offCode]?.let { return@map it.hit().copy(confidence = "high") }
                        val ref = if (food.id.startsWith("off_")) "off:$offCode" else "off:${food.id}"
                        val diet = snapshot?.settings?.dietProfile ?: DietaryProfile.OMNIVORE
                        food.toSearchHit(ref = ref).copy(dietConflict = hasDietConflict(food, diet))
                    }.distinctBy { it.ref }
            }

            else -> {
                emptyList()
            }
        }
    }

    private suspend fun lookupOffByBarcode(
        code: String,
        snapshot: SyncSnapshotV1?,
        savedByBarcode: Map<String, CustomFood>,
    ): List<SearchFoodHit> {
        savedByBarcode[code]?.let { return listOf(it.hit().copy(confidence = "high")) }
        val privateMem = snapshot?.foodMemory?.firstOrNull { it.canonicalKey == "off_$code" }
        if (privateMem != null) return listOf(privateMem.toSearchHit().copy(confidence = "high"))
        return when (val result = barcodeLookup.product(code)) {
            is ProductLookup.Found -> {
                listOf(
                    result.product.food
                        .toSearchHit(ref = "off:$code", servingGrams = result.product.servingGrams)
                        .copy(confidence = "high"),
                )
            }

            else -> {
                emptyList()
            }
        }
    }

    suspend fun resolveItem(
        input: McpMealItemInput,
        snapshot: SyncSnapshotV1?,
    ): SyncValidationResult<SyncMealItem> {
        val rawRef = input.ref?.trim()?.takeIf { it.isNotEmpty() }
        val unresolved =
            when {
                rawRef == null || rawRef == "ai" -> resolveAiItem(input)
                rawRef.startsWith("db:") -> resolveDbItem(rawRef.removePrefix("db:"), input)
                rawRef.startsWith("mem:") -> resolveMemoryItem(rawRef.removePrefix("mem:"), input, snapshot)
                rawRef.startsWith("preset:") -> resolvePresetItem(rawRef.removePrefix("preset:"), input, snapshot)
                rawRef.startsWith("off:") -> resolveOffItem(rawRef.removePrefix("off:"), input, snapshot)
                else -> SyncValidationResult.Invalid("Unknown ref prefix '$rawRef'. Use db:, mem:, preset:, off:, or ai.")
            }
        return when (unresolved) {
            is SyncValidationResult.Invalid -> unresolved
            is SyncValidationResult.Valid -> SyncValidation.validateItem(unresolved.value)
        }
    }

    private suspend fun resolveDbItem(
        id: String,
        input: McpMealItemInput,
    ): SyncValidationResult<SyncMealItem> {
        val food = foodSearch.find(id) ?: return SyncValidationResult.Invalid("Food id '$id' not found in nutrition_core.db.")
        return candidateToSyncItem(food, input)
    }

    private fun resolveMemoryItem(
        key: String,
        input: McpMealItemInput,
        snapshot: SyncSnapshotV1?,
    ): SyncValidationResult<SyncMealItem> {
        val mem =
            snapshot?.foodMemory?.firstOrNull { it.canonicalKey == key }
                ?: return SyncValidationResult.Invalid("Personal food memory '$key' not found in snapshot.")
        val targetState = input.weightState ?: mem.weightState
        if (targetState != mem.weightState) {
            return SyncValidationResult.Invalid(
                "Personal food '${mem.preferredName}' is stored as ${mem.weightState}; cannot convert to $targetState.",
            )
        }
        return SyncValidationResult.Valid(
            SyncMealItem(
                foodKey = mem.foodDbId ?: mem.canonicalKey,
                name = input.name?.trim()?.takeIf { it.isNotEmpty() } ?: mem.preferredName,
                grams = input.grams,
                weightState = mem.weightState,
                kcalPer100g = mem.kcalPer100g,
                proteinPer100g = mem.proteinPer100g,
                carbsPer100g = mem.carbsPer100g,
                fatPer100g = mem.fatPer100g,
                isAddedFat = input.isAddedFat,
                source = NutritionSource.OFF,
                nutrientsPer100g = mem.nutrientsPer100g,
            ),
        )
    }

    private fun resolvePresetItem(
        id: String,
        input: McpMealItemInput,
        snapshot: SyncSnapshotV1?,
    ): SyncValidationResult<SyncMealItem> {
        val preset =
            snapshot?.presets?.firstOrNull { it.id == id }
                ?: return SyncValidationResult.Invalid("Preset '$id' not found in snapshot.")
        if (preset.items.size != 1) {
            return SyncValidationResult.Invalid(
                "Preset '${preset.name}' has ${preset.items.size} items; use individual items from get_pantry_and_presets.",
            )
        }
        val base = preset.items.single()
        val state = input.weightState ?: base.weightState
        if (state != base.weightState) {
            return SyncValidationResult.Invalid("Preset '${preset.name}' is ${base.weightState}; cannot convert to $state.")
        }
        return SyncValidationResult.Valid(
            base.copy(
                name = input.name?.trim()?.takeIf { it.isNotEmpty() } ?: preset.name,
                grams = input.grams,
                isAddedFat = input.isAddedFat,
            ),
        )
    }

    private suspend fun resolveOffItem(
        barcode: String,
        input: McpMealItemInput,
        snapshot: SyncSnapshotV1?,
    ): SyncValidationResult<SyncMealItem> {
        val code = barcode.filter(Char::isDigit)
        val privateMem = snapshot?.foodMemory?.firstOrNull { it.canonicalKey == "off_$code" }
        if (privateMem != null) {
            return resolveMemoryItem(privateMem.canonicalKey, input, snapshot)
        }
        val found =
            when (val res = barcodeLookup.product(code)) {
                is ProductLookup.Found -> res.product.food
                ProductLookup.NotFound -> return SyncValidationResult.Invalid("Open Food Facts barcode '$code' not found.")
                ProductLookup.Unavailable -> return SyncValidationResult.Invalid("Open Food Facts temporarily unavailable.")
            }
        return candidateToSyncItem(found, input)
    }

    private fun resolveAiItem(input: McpMealItemInput): SyncValidationResult<SyncMealItem> {
        val name =
            input.name?.trim()?.takeIf { it.isNotEmpty() }
                ?: return SyncValidationResult.Invalid("AI_ESTIMATE item requires a non-blank name.")
        val kcal = input.kcalPer100g ?: return SyncValidationResult.Invalid("AI_ESTIMATE '$name' requires kcalPer100g.")
        val protein = input.proteinPer100g ?: return SyncValidationResult.Invalid("AI_ESTIMATE '$name' requires proteinPer100g.")
        val carbs = input.carbsPer100g ?: return SyncValidationResult.Invalid("AI_ESTIMATE '$name' requires carbsPer100g.")
        val fat = input.fatPer100g ?: return SyncValidationResult.Invalid("AI_ESTIMATE '$name' requires fatPer100g.")
        return SyncValidationResult.Valid(
            SyncMealItem(
                foodKey = "ai:${name.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
                name = name,
                grams = input.grams,
                weightState = input.weightState ?: WeightState.AS_SERVED,
                kcalPer100g = kcal,
                proteinPer100g = protein,
                carbsPer100g = carbs,
                fatPer100g = fat,
                isAddedFat = input.isAddedFat,
                source = NutritionSource.AI_ESTIMATE,
                nutrientsPer100g = emptyMap(),
            ),
        )
    }

    private fun candidateToSyncItem(
        food: FoodCandidate,
        input: McpMealItemInput,
    ): SyncValidationResult<SyncMealItem> {
        val targetState = input.weightState ?: food.weightState
        val factor =
            if (targetState == food.weightState) {
                1.0
            } else {
                WeightConversion.densityFactor(food.weightState, targetState, food.yieldFactor)
                    ?: return SyncValidationResult.Invalid(
                        "Cannot convert '${food.nameEn}' from ${food.weightState} to $targetState (no yield_factor).",
                    )
            }
        val scaledMacros = food.per100g * factor
        val scaledMicros = (food.micronutrientsPer100g * factor).amounts.entries.associate { (k, v) -> k.key to v }
        val displayName = input.name?.trim()?.takeIf { it.isNotEmpty() } ?: food.nameIt ?: food.nameEn
        return SyncValidationResult.Valid(
            SyncMealItem(
                foodKey = food.id,
                name = displayName,
                grams = input.grams,
                weightState = targetState,
                kcalPer100g = scaledMacros.kcal,
                proteinPer100g = scaledMacros.protein,
                carbsPer100g = scaledMacros.carbs,
                fatPer100g = scaledMacros.fat,
                isAddedFat = input.isAddedFat,
                source = food.source,
                nutrientsPer100g = scaledMicros,
            ),
        )
    }

    companion object {
        private const val MAX_PERSONAL_HITS = 4
        private const val MAX_PRESET_HITS = 3
    }
}

private fun FoodCandidate.toSearchHit(
    ref: String,
    servingGrams: Double? = null,
) = SearchFoodHit(
    ref = ref,
    name = nameIt ?: nameEn,
    nameEn = nameEn,
    nameTranslated = true.takeIf { translated },
    category = category,
    source = source,
    weightState = weightState,
    kcalPer100g = per100g.kcal,
    proteinPer100g = per100g.protein,
    carbsPer100g = per100g.carbs,
    fatPer100g = per100g.fat,
    yieldFactor = yieldFactor,
    dietConflict = dietConflict,
    typicalGrams = servingGrams,
    nutrientsPer100g = micronutrientsPer100g.amounts.mapKeys { it.key.key },
)

private fun SyncFoodMemory.toSearchHit() =
    SearchFoodHit(
        ref = "mem:$canonicalKey",
        name = preferredName,
        category = "Usual product",
        source = NutritionSource.OFF,
        weightState = weightState,
        kcalPer100g = kcalPer100g,
        proteinPer100g = proteinPer100g,
        carbsPer100g = carbsPer100g,
        fatPer100g = fatPer100g,
        typicalGrams = typicalGrams,
        nutrientsPer100g = nutrientsPer100g,
    )

private fun SyncPreset.toSearchHit(): SearchFoodHit {
    val item = items.single()
    return SearchFoodHit(
        ref = "preset:$id",
        name = name,
        category = "Preset",
        source = NutritionSource.PRESET,
        weightState = item.weightState,
        kcalPer100g = item.kcalPer100g,
        proteinPer100g = item.proteinPer100g,
        carbsPer100g = item.carbsPer100g,
        fatPer100g = item.fatPer100g,
        typicalGrams = item.grams,
        nutrientsPer100g = item.nutrientsPer100g,
    )
}

private fun matchesTokens(
    name: String,
    tokens: List<String>,
): Boolean {
    val words = searchTokens(name)
    return tokens.isNotEmpty() && words.containsAll(tokens)
}

private val WordBoundary = Regex("[^\\p{L}\\p{N}]+")

internal fun searchTokens(query: String): List<String> =
    query.lowercase().split(WordBoundary).filter { it.length >= 2 }

internal fun SearchFoodHit.scored(tokens: List<String>): SearchFoodHit {
    // A lone word in a translated label ("biscotti" in "Biscotti alla melassa") is a lead only.
    val matches =
        if (nameTranslated == true && tokens.size == 1) {
            searchTokens(name) == tokens || matchesTokens(nameEn.orEmpty(), tokens)
        } else {
            matchesTokens(name, tokens) || matchesTokens(nameEn.orEmpty(), tokens)
        }
    return copy(confidence = if (matches) "high" else "low")
}

/** Reports whether a candidate violates [diet], useful when `find(id)` bypasses FTS ranking. */
private fun hasDietConflict(
    food: FoodCandidate,
    diet: DietaryProfile,
): Boolean = !diet.allows(food.dietClass)
