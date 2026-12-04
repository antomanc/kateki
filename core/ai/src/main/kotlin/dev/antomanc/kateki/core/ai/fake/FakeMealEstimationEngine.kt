package dev.antomanc.kateki.core.ai.fake

import dev.antomanc.kateki.core.ai.ClarificationGate
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import kotlinx.coroutines.delay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Milestone 0 engine: no network, no LLM. Recognises a handful of plant-based meals by keyword,
 * applies the diet prior to ambiguous words, and simulates the latency the optimistic UI hides.
 */
class FakeMealEstimationEngine(
    private val language: Language,
    private val ids: IdSource,
    private val latency: Duration = 1200.milliseconds,
    private val refineLatency: Duration = 600.milliseconds,
) : MealEstimationEngine {
    private val recipes = FakeRecipes(language, ids)

    override suspend fun estimate(
        input: MealInput,
        diet: DietPreferences,
    ): MealEstimate {
        delay(latency)
        val estimate = recipes.match(input.text, diet) ?: recipes.fallback(input.text)
        return estimate.copy(clarification = ClarificationGate.filter(estimate.clarification))
    }

    override suspend fun refine(
        meal: Meal,
        instruction: String,
        diet: DietPreferences,
    ): MealEstimate {
        delay(refineLatency)
        val text = instruction.lowercase().trim()
        val items = applyCorrection(meal.items, text, diet)
        return MealEstimate(title = meal.title, items = items, clarification = null, photo = meal.photo)
    }

    private fun applyCorrection(
        items: List<MealItem>,
        text: String,
        diet: DietPreferences,
    ): List<MealItem> {
        val without = WITHOUT.find(text)
        val grams =
            GRAMS
                .find(text)
                ?.groupValues
                ?.get(1)
                ?.toDoubleOrNull()
        return when {
            without != null -> items.filterNot { it.matches(without.groupValues[1]) }
            DOUBLE.containsMatchIn(text) -> items.map { it.copy(grams = it.grams * 2) }
            grams != null -> setGrams(items, text, grams)
            OIL.containsMatchIn(text) && items.none { it.isAddedFat } -> items + FakeFoods.item("olive_oil", OIL_SPOON, ids, language)
            else -> items + (recipes.itemsFor(text, diet).orEmpty())
        }
    }

    private fun setGrams(
        items: List<MealItem>,
        text: String,
        grams: Double,
    ): List<MealItem> {
        val target = items.firstOrNull { item -> item.nameWords().any { it in text } } ?: items.firstOrNull()
        return items.map { if (it.id == target?.id) it.copy(grams = grams) else it }
    }

    private fun MealItem.matches(word: String): Boolean {
        val needle = word.trim()
        if (needle.isEmpty()) return false
        val oil = OIL.containsMatchIn(needle)
        return (oil && isAddedFat) || nameWords().any { it.startsWith(needle) || needle.startsWith(it) }
    }

    private fun MealItem.nameWords() = name.lowercase().split(' ', '\'').filter { it.length >= MIN_WORD }

    private companion object {
        val WITHOUT = Regex("""(?:senza|without|no)\s+(?:l'|il |la |lo |gli |le |i |the )?(\p{L}+)""")
        val GRAMS = Regex("""(\d+(?:[.,]\d+)?)\s*g\b""")
        val DOUBLE = Regex("doppi[oa]|double|twice")
        val OIL = Regex("olio|oil")
        const val OIL_SPOON = 10.0
        const val MIN_WORD = 3
    }
}
