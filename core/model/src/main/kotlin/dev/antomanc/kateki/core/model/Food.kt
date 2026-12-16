package dev.antomanc.kateki.core.model

/** The narrowest diet that allows a food (SPEC §4.2): plants suit everyone, meat only omnivores. */
enum class DietClass { PLANT, VEGETARIAN, PESCATARIAN, OMNIVORE }

/** Whether a profile eats foods of this class. Pescatarians eat what vegetarians eat, plus fish. */
fun DietaryProfile.allows(dietClass: DietClass): Boolean =
    when (this) {
        DietaryProfile.OMNIVORE -> true
        DietaryProfile.PESCATARIAN -> dietClass != DietClass.OMNIVORE
        DietaryProfile.VEGETARIAN -> dietClass == DietClass.PLANT || dietClass == DietClass.VEGETARIAN
        DietaryProfile.VEGAN -> dietClass == DietClass.PLANT
    }

/**
 * A verified row of the nutrition core: per-100 g values for the food in [weightState].
 * [yieldFactor] is cooked grams per raw gram, when the food has a raw/cooked pair.
 * [dietConflict] marks a candidate the active profile does not allow: still returned, so a food
 * the user names explicitly grounds, but ranked below the ones that fit.
 */
data class FoodCandidate(
    val id: String,
    val nameEn: String,
    val nameIt: String?,
    val category: String,
    val weightState: WeightState,
    val per100g: Nutrients,
    val yieldFactor: Double?,
    val dietClass: DietClass,
    val source: NutritionSource,
    val dietConflict: Boolean = false,
    val micronutrientsPer100g: Micronutrients = Micronutrients.UNKNOWN,
    val icon: String? = null,
    /** Local search synonyms. Never substitute one for the full label when logging. */
    val aliasesIt: List<String> = emptyList(),
    val translated: Boolean = false,
) {
    fun name(italian: Boolean): String = if (italian) nameIt ?: nameEn else nameEn
}

/** Local lookup over the verified nutrition core (SPEC §5.1 `search_nutrition_db`). */
interface FoodSearch {
    /**
     * Up to [limit] candidates per query, best first. Foods [diet] allows rank above the others,
     * and a [weightStateHint] lifts candidates already in that state.
     */
    suspend fun search(
        queries: List<String>,
        diet: DietaryProfile,
        weightStateHint: WeightState? = null,
        limit: Int = DEFAULT_LIMIT,
    ): Map<String, List<FoodCandidate>>

    /** Optional single-word correction for interactive lookup after a miss. Never applied to grounding. */
    suspend fun spellingSuggestion(word: String): String? = null

    /** One row by id, to ground an item the model picked. */
    suspend fun find(id: String): FoodCandidate?

    companion object {
        const val DEFAULT_LIMIT = 5
    }
}

/** What the user has taught the app: corrected portions and saved meals (SPEC §5.1). */
interface PersonalFoods {
    /** The most corrected foods first. */
    suspend fun memories(limit: Int): List<FoodMemory>

    suspend fun presets(): List<Preset>
}

/** Packaged products by brand (Open Food Facts), for meals that name one. */
fun interface BrandedFoodSearch {
    suspend fun search(query: String): List<FoodCandidate>
}
