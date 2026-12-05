package dev.antomanc.kateki.ui.day

import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.data.FoodMemoryRepository
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.NutritionSource
import kotlin.math.roundToInt

/**
 * Offline ingredient lookup combining the user's learned portions (`user_food_memory`) with
 * the bundled `nutrition_core.db` (FTS5). Zero network, zero tokens.
 */
internal class DayFoodSearch(
    private val memory: FoodMemoryRepository,
    private val foods: FoodSearch,
    private val language: Language,
) {
    suspend fun search(
        query: String,
        diet: DietaryProfile,
    ): List<FoodSearchCandidate> {
        val trimmed = query.trim()
        val memories =
            memory
                .top(MEMORY_LIMIT)
                .filter { it.typicalGrams > 0.0 }
                .filter { trimmed.isEmpty() || it.preferredName.contains(trimmed, ignoreCase = true) }
                .map { it.toCandidate() }
        if (trimmed.isEmpty()) return memories

        val dbMatches =
            foods
                .search(listOf(trimmed), diet, limit = DB_LIMIT)[trimmed]
                .orEmpty()
                .map { it.toCandidate(italian = language == Language.IT) }
        val seenKeys = memories.mapTo(HashSet()) { it.foodKey }
        return memories + dbMatches.filter { seenKeys.add(it.foodKey) }
    }

    private fun FoodMemory.toCandidate(): FoodSearchCandidate =
        FoodSearchCandidate(
            foodKey = foodDbId ?: canonicalKey,
            name = preferredName,
            defaultGrams = typicalGrams.roundToInt().coerceAtLeast(1),
            per100g = per100g,
            weightState = weightState,
            source = NutritionSource.CURATED,
            isAddedFat = typicalGrams <= FAT_GRAMS_HINT && per100g.fat >= FAT_PER_100G_HINT,
            fromMemory = true,
        )

    private fun FoodCandidate.toCandidate(italian: Boolean): FoodSearchCandidate {
        val addedFat = isOilOrFat(category, nameEn)
        return FoodSearchCandidate(
            foodKey = id,
            name = name(italian),
            defaultGrams = if (addedFat) ADDED_FAT_DEFAULT_GRAMS else STANDARD_DEFAULT_GRAMS,
            per100g = per100g,
            weightState = weightState,
            source = source,
            isAddedFat = addedFat,
            fromMemory = false,
        )
    }

    private fun isOilOrFat(
        category: String,
        nameEn: String,
    ): Boolean {
        val lower = "$category $nameEn".lowercase()
        return lower.contains("oil") || lower.contains("butter") || lower.contains("dressing")
    }

    companion object {
        private const val MEMORY_LIMIT = 20
        private const val DB_LIMIT = 15
        private const val STANDARD_DEFAULT_GRAMS = 100
        private const val ADDED_FAT_DEFAULT_GRAMS = 10
        private const val FAT_GRAMS_HINT = 20.0
        private const val FAT_PER_100G_HINT = 70.0
    }
}

internal fun FoodSearchCandidate.toMealItem(id: Long): MealItem =
    MealItem(
        id = id,
        foodKey = foodKey,
        name = name,
        grams = defaultGrams.toDouble(),
        per100g = per100g,
        weightState = weightState,
        source = source,
        isAddedFat = isAddedFat,
    )
