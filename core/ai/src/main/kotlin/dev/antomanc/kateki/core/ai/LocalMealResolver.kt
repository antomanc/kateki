package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PersonalFoods

/**
 * System 0 deterministic meal resolver (0 tokens, <20 ms, works offline and without an API key).
 *
 * Resolves two unambiguous cases without calling an LLM:
 * 1. An exact saved preset name (SPEC §5.1).
 * 2. Explicit-quantity ingredient lists (e.g. `"100g pasta di semola, 10g olio evo"`, `"2 uova"`,
 *    `"200ml latte di soia"`) where every segment matches a personal food memory or a high-confidence
 *    entry in `nutrition_core.db`.
 *
 * Any vagueness, composite dish, photo, or low-confidence match returns `null` so the agentic
 * LLM engine handles it instead.
 */
class LocalMealResolver(
    private val foods: FoodSearch,
    private val personal: PersonalFoods,
    private val ids: IdSource,
    private val language: Language,
) {
    /** SPEC §5.1 fast path: typing a saved usual's exact name logs it without a model call. */
    suspend fun presetNamed(text: String): MealEstimate? {
        val name = text.trim()
        val preset = if (name.isEmpty()) null else personal.presets().firstOrNull { it.name.equals(name, ignoreCase = true) }
        return preset?.let {
            MealEstimate(
                title = it.name,
                items = it.items.map { item -> item.copy(id = ids.next()) },
                photo = it.photo,
            )
        }
    }

    /** Attempts full deterministic local resolution; returns `null` if any segment is ambiguous. */
    suspend fun resolve(
        input: MealInput,
        diet: DietPreferences,
    ): MealEstimate? {
        if (input.photoUri != null || input.audioUri != null) return null
        presetNamed(input.text)?.let { return it }
        val segments = LocalSegmentParser.parseAll(input.text) ?: return null
        val items = resolveSegments(segments, diet)
        return items?.let { buildEstimate(it) }
    }

    private suspend fun resolveSegments(
        segments: List<ParsedSegment>,
        diet: DietPreferences,
    ): List<MealItem>? {
        val memories = personal.memories(MAX_MEMORIES)
        val italian = language == Language.IT
        val resolved =
            segments.mapNotNull { segment ->
                matchMemory(segment, memories) ?: matchDatabase(segment, diet, italian)
            }
        return resolved.takeIf { it.size == segments.size }
    }

    private fun buildEstimate(items: List<MealItem>): MealEstimate? {
        val validated = AtwaterValidator.validate(items).items
        if (validated.isEmpty()) return null
        val title =
            when (validated.size) {
                1 -> validated.first().name
                2 -> "${validated[0].name}, ${validated[1].name}"
                else -> "${validated[0].name}, ${validated[1].name} +${validated.size - 2}"
            }
        return MealEstimate(title = title, items = validated, clarification = null, photo = null)
    }

    private fun matchMemory(
        segment: ParsedSegment,
        memories: List<FoodMemory>,
    ): MealItem? {
        val query = LocalSegmentParser.normalize(segment.foodQuery)
        val memory =
            memories.firstOrNull { mem ->
                val pref = LocalSegmentParser.normalize(mem.preferredName)
                pref == query ||
                    (
                        query.length >= MIN_EXACT_LEN &&
                            pref.startsWith(query) &&
                            LocalSegmentParser.words(pref).size <= LocalSegmentParser.words(query).size + 1
                    )
            } ?: return null
        return MealItem(
            id = ids.next(),
            foodKey = memory.foodDbId ?: memory.canonicalKey,
            name = memory.preferredName,
            grams = segment.grams,
            per100g = memory.per100g,
            weightState = segment.weightStateHint ?: memory.weightState,
            source = NutritionSource.PRESET,
            isAddedFat = LocalSegmentParser.isAddedFatName(memory.preferredName),
        )
    }

    private suspend fun matchDatabase(
        segment: ParsedSegment,
        diet: DietPreferences,
        italian: Boolean,
    ): MealItem? {
        val candidates =
            foods
                .search(listOf(segment.foodQuery), diet.profile, segment.weightStateHint, limit = SEARCH_LIMIT)[segment.foodQuery]
                .orEmpty()
        val best = candidates.firstOrNull { isHighConfidence(segment.foodQuery, it) } ?: return null
        return MealItem(
            id = ids.next(),
            foodKey = best.id,
            name = best.name(italian),
            grams = segment.grams,
            per100g = best.per100g,
            weightState = best.weightState,
            source = best.source,
            isAddedFat =
                best.category.contains("Oil", ignoreCase = true) ||
                    best.category.contains("Fat", ignoreCase = true) ||
                    LocalSegmentParser.isAddedFatName(best.name(italian)),
        )
    }

    private fun isHighConfidence(
        query: String,
        candidate: FoodCandidate,
    ): Boolean {
        val normalizedQuery = LocalSegmentParser.normalize(query)
        val queryWords = LocalSegmentParser.words(normalizedQuery).filterNot { it in FILLER_WORDS }
        if (queryWords.isEmpty()) return false
        val names = listOfNotNull(candidate.nameIt, candidate.nameEn).map(LocalSegmentParser::normalize)
        val exactOrConcise =
            names.any { name ->
                val nameWords = LocalSegmentParser.words(name).filterNot { it in FILLER_WORDS }
                val allMatch =
                    nameWords.isNotEmpty() &&
                        queryWords.all { q -> nameWords.any { it == q || it.startsWith(q) || q.startsWith(it) } }
                name == normalizedQuery || (allMatch && nameWords.size <= queryWords.size + MAX_EXTRA_WORDS)
            }
        return exactOrConcise && (!candidate.dietConflict || names.any { it == normalizedQuery })
    }

    private companion object {
        const val MAX_MEMORIES = 50
        const val SEARCH_LIMIT = 5
        const val MAX_EXTRA_WORDS = 3
        const val MIN_EXACT_LEN = 4
        val FILLER_WORDS = setOf("di", "da", "del", "della", "dello", "dei", "degli", "delle", "il", "lo", "la", "le", "of", "the")
    }
}
