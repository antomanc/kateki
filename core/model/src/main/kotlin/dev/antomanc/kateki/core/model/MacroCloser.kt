package dev.antomanc.kateki.core.model

import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The macro the end-of-day closer tries to fill, with its Atwater factor and the least share of a
 * food's energy it must bring for the food to count as a source of it.
 */
enum class MacroFocus(
    val kcalPerGram: Double,
    val minEnergyShare: Double,
) {
    PROTEIN(kcalPerGram = 4.0, minEnergyShare = 0.2),
    CARBS(kcalPerGram = 4.0, minEnergyShare = 0.4),
    FAT(kcalPerGram = 9.0, minEnergyShare = 0.4),
    ;

    fun of(nutrients: Nutrients): Double =
        when (this) {
            PROTEIN -> nutrients.protein
            CARBS -> nutrients.carbs
            FAT -> nutrients.fat
        }

    fun of(targets: Targets): Int =
        when (this) {
            PROTEIN -> targets.protein
            CARBS -> targets.carbs
            FAT -> targets.fat
        }

    /** The share of [nutrients]' energy this macro brings. */
    fun energyShare(nutrients: Nutrients): Double =
        if (nutrients.kcal > 0) (of(nutrients) * kcalPerGram / nutrients.kcal).coerceAtMost(1.0) else 0.0
}

/** What is left of the day: energy may run negative, a macro already met counts as zero. */
data class MacroGap(
    val kcal: Int,
    val protein: Int,
    val carbs: Int,
    val fat: Int,
) {
    fun of(focus: MacroFocus): Int =
        when (focus) {
            MacroFocus.PROTEIN -> protein
            MacroFocus.CARBS -> carbs
            MacroFocus.FAT -> fat
        }

    companion object {
        fun of(summary: DaySummary): MacroGap =
            MacroGap(
                kcal = summary.remainingKcal,
                protein = (summary.targets.protein - summary.consumed.protein).coerceAtLeast(0),
                carbs = (summary.targets.carbs - summary.consumed.carbs).coerceAtLeast(0),
                fat = (summary.targets.fat - summary.consumed.fat).coerceAtLeast(0),
            )
    }
}

/** Where a suggestion comes from: the user's own usuals and foods, or a staple of the nutrition core. */
sealed interface CloserSource {
    data class PersonalPreset(
        val preset: Preset,
    ) : CloserSource

    data class PersonalFood(
        val memory: FoodMemory,
    ) : CloserSource

    data class DatabaseFood(
        val food: FoodCandidate,
    ) : CloserSource
}

/** How much of a suggestion to eat: a weighed portion of one food, or a share of a saved meal. */
sealed interface CloserPortion {
    data class Grams(
        val grams: Int,
    ) : CloserPortion

    /** 1.0 for the whole usual, 0.5 for half of it. */
    data class Serving(
        val share: Double,
    ) : CloserPortion
}

/**
 * One way to close the gap, ready to log: [items] are already scaled to [portion] and keep their
 * nutrients beyond the macros. Item ids are placeholders; logging gives them fresh ones.
 */
data class CloserSuggestion(
    val title: String,
    val items: List<MealItem>,
    val source: CloserSource,
    val portion: CloserPortion,
) {
    val totals: RoundedNutrients get() = NutritionCalculator.mealTotals(items)
}

/** The staples of the nutrition core worth offering to close [MacroFocus] on a [DietaryProfile]. */
fun interface MacroCatalog {
    suspend fun staples(
        diet: DietaryProfile,
        focus: MacroFocus,
    ): List<FoodCandidate>

    /** The diet class of each food key it knows; a key it does not know is left out. */
    suspend fun dietClasses(keys: Set<String>): Map<String, DietClass> = emptyMap()
}

/**
 * Closes the end-of-day macro gap without the AI: ranks the user's usuals, the foods they eat and
 * the core's staples by how much of the chosen macro a realistic portion brings for its energy,
 * never past the kcal still left. Deterministic, so the same day always offers the same list.
 */
object MacroCloser {
    /** Below this the day is done: nothing worth eating fits. */
    const val MIN_KCAL = 50

    const val DEFAULT_LIMIT = 5

    private const val MIN_GRAMS = 20
    private const val SMALL_PORTION = 50
    private const val SMALL_STEP = 5
    private const val STEP = 10

    /** A macro this close to the biggest share loses to protein, the one hardest to close. */
    private const val PROTEIN_TIE = 0.1

    /** A pure fat (oil, butter) is a condiment, not something to eat to close a gap. */
    private const val PURE_FAT_SHARE = 0.85

    private const val PERSONAL_BOOST = 0.4
    private const val DENSITY_WEIGHT = 0.6
    private const val CLOSE_WEIGHT = 0.4

    /** The memory's own portion may grow this much to close more of the gap. */
    private const val MEMORY_STRETCH = 1.5
    private const val MIN_MEMORY_GRAMS = 10.0
    private const val HALF = 0.5

    /** Grams of the macro a suggestion must bring at least, unless less than twice that is left. */
    private const val MIN_CONTRIBUTION = 5.0

    /** The macro with the largest share of its target still open, protein when nearly tied and still open. */
    fun defaultFocus(summary: DaySummary): MacroFocus {
        val gap = MacroGap.of(summary)
        val shares =
            MacroFocus.entries.associateWith { focus ->
                val target = focus.of(summary.targets)
                if (target > 0) gap.of(focus).toDouble() / target else 0.0
            }
        val best = shares.maxBy { it.value }
        val protein = shares.getValue(MacroFocus.PROTEIN)
        return if (protein > 0.0 && protein >= best.value - PROTEIN_TIE) MacroFocus.PROTEIN else best.key
    }

    /**
     * Up to [limit] ways to close [focus] within the kcal left, best first. Everything offered
     * must be something [diet] allows: catalog foods by their class, the user's usuals and foods
     * by [diets] (the class of each food key), and one whose class is unknown is left out. Empty
     * when the day has under [MIN_KCAL] left or [focus] is already met.
     */
    @Suppress("LongParameterList") // Each list is its own source; a holder type would only rename them.
    fun suggest(
        summary: DaySummary,
        focus: MacroFocus,
        diet: DietaryProfile,
        presets: List<Preset>,
        memories: List<FoodMemory>,
        catalog: List<FoodCandidate>,
        diets: Map<String, DietClass>,
        italian: Boolean,
        limit: Int = DEFAULT_LIMIT,
    ): List<CloserSuggestion> {
        val gap = MacroGap.of(summary)
        if (gap.kcal < MIN_KCAL || gap.of(focus) <= 0) return emptyList()

        fun allowed(key: String) = diets[key]?.let(diet::allows) == true
        val scored =
            presets.filter { preset -> preset.items.all { allowed(it.foodKey) } }.mapNotNull { preset(it, gap, focus) } +
                memories.filter { allowed(it.dietKey) }.mapNotNull { memory(it, gap, focus) } +
                catalog.filter { diet.allows(it.dietClass) }.mapNotNull { food(it, gap, focus, italian) }
        val seen = HashSet<String>()
        return scored
            .sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.suggestion.title })
            .filter { candidate -> candidate.keys.none { it in seen }.also { if (it) seen += candidate.keys } }
            .take(limit)
            .map { it.suggestion }
    }

    private class Scored(
        val suggestion: CloserSuggestion,
        val score: Double,
        /** Two suggestions sharing a key are the same food: only the better one stays. */
        val keys: Set<String>,
    )

    private fun preset(
        preset: Preset,
        gap: MacroGap,
        focus: MacroFocus,
    ): Scored? {
        val whole = NutritionCalculator.exactTotals(preset.items)
        val share =
            when {
                whole.kcal <= 0 -> return null
                whole.kcal <= gap.kcal -> 1.0
                whole.kcal * HALF <= gap.kcal -> HALF
                else -> return null
            }
        val items = if (share == 1.0) preset.items else Portions.scale(preset.items, share)
        val nutrients = NutritionCalculator.exactTotals(items)
        // Scaling rounds each item's grams, which can push a half just past what is left.
        if (nutrients.kcal > gap.kcal) return null
        // A usual must be a real source of the macro too: the boost only orders what closes it.
        if (focus.energyShare(nutrients) < focus.minEnergyShare || !contributes(nutrients, gap, focus)) return null
        return Scored(
            CloserSuggestion(preset.name, items, CloserSource.PersonalPreset(preset), CloserPortion.Serving(share)),
            score(nutrients, gap, focus) + PERSONAL_BOOST,
            // A usual of one food also stands for that food.
            setOf("preset:${preset.id}", nameKey(preset.name)) +
                preset.items
                    .singleOrNull()
                    ?.foodKey
                    .let(::setOfNotNull),
        )
    }

    private fun memory(
        memory: FoodMemory,
        gap: MacroGap,
        focus: MacroFocus,
    ): Scored? {
        if (memory.typicalGrams < MIN_MEMORY_GRAMS || !eatable(memory.per100g, focus)) return null
        val cap = (memory.typicalGrams * MEMORY_STRETCH).coerceIn(MIN_GRAMS.toDouble(), maxGrams(memory.per100g).toDouble())
        val grams = portion(memory.per100g, gap, focus, cap.toInt()) ?: return null
        val item =
            MealItem(
                id = 0,
                foodKey = memory.canonicalKey,
                name = memory.preferredName,
                grams = grams.toDouble(),
                per100g = memory.per100g,
                weightState = memory.weightState,
                source = NutritionSource.PRESET,
                micronutrientsPer100g = memory.micronutrientsPer100g,
            )
        if (!contributes(item.nutrients, gap, focus)) return null
        return Scored(
            CloserSuggestion(memory.preferredName, listOf(item), CloserSource.PersonalFood(memory), CloserPortion.Grams(grams)),
            score(item.nutrients, gap, focus) + PERSONAL_BOOST,
            setOfNotNull(memory.canonicalKey, memory.foodDbId, nameKey(memory.preferredName)),
        )
    }

    private fun food(
        food: FoodCandidate,
        gap: MacroGap,
        focus: MacroFocus,
        italian: Boolean,
    ): Scored? {
        if (!eatable(food.per100g, focus)) return null
        val grams = portion(food.per100g, gap, focus, maxGrams(food.per100g)) ?: return null
        val name = food.name(italian)
        val item =
            MealItem(
                id = 0,
                foodKey = food.id,
                name = name,
                grams = grams.toDouble(),
                per100g = food.per100g,
                weightState = food.weightState,
                source = food.source,
                micronutrientsPer100g = food.micronutrientsPer100g,
            )
        if (!contributes(item.nutrients, gap, focus)) return null
        return Scored(
            CloserSuggestion(name, listOf(item), CloserSource.DatabaseFood(food), CloserPortion.Grams(grams)),
            score(item.nutrients, gap, focus),
            setOf(food.id, nameKey(name)),
        )
    }

    /**
     * Grams that close as much of the gap as fit in the kcal left, in steps a scale shows (5 g up
     * to 50 g, 10 g above), within [MIN_GRAMS] and [cap]; null when not even the minimum fits.
     */
    private fun portion(
        per100g: Nutrients,
        gap: MacroGap,
        focus: MacroFocus,
        cap: Int,
    ): Int? {
        val toClose = gap.of(focus) / focus.of(per100g) * 100
        val toFit = gap.kcal / per100g.kcal * 100
        val raw = minOf(toClose, toFit, cap.toDouble())
        if (raw < MIN_GRAMS) return null
        val step = if (raw <= SMALL_PORTION) SMALL_STEP else STEP
        var grams = (raw / step).roundToInt() * step
        if (grams > toFit || grams > cap) grams = (floor(raw / step) * step).toInt()
        return grams.takeIf { it >= MIN_GRAMS }
    }

    /**
     * The most of a food anyone eats at once, by energy density: a spoon of nut butter or powder,
     * a slab of tofu or cheese, a bowl of yogurt or legumes.
     */
    @Suppress("MagicNumber") // The portion table reads best as the numbers it is.
    private fun maxGrams(per100g: Nutrients): Int =
        when {
            per100g.kcal >= 350 -> 40
            per100g.kcal >= 200 -> 150
            per100g.kcal >= 100 -> 250
            else -> 300
        }

    /** A food worth offering for [focus]: real energy, and a fair share of it from the macro. */
    private fun eatable(
        per100g: Nutrients,
        focus: MacroFocus,
    ): Boolean {
        if (per100g.kcal <= 0 || focus.of(per100g) <= 0) return false
        if (MacroFocus.FAT.energyShare(per100g) >= PURE_FAT_SHARE) return false
        return focus.energyShare(per100g) >= focus.minEnergyShare
    }

    /** At least a few grams of the macro, or all that is left of it. */
    private fun contributes(
        nutrients: Nutrients,
        gap: MacroGap,
        focus: MacroFocus,
    ): Boolean = focus.of(nutrients) >= minOf(MIN_CONTRIBUTION, gap.of(focus) * HALF)

    /** Dense in the macro, and closing much of the gap. */
    private fun score(
        nutrients: Nutrients,
        gap: MacroGap,
        focus: MacroFocus,
    ): Double {
        val closes = (focus.of(nutrients) / gap.of(focus)).coerceAtMost(1.0)
        return DENSITY_WEIGHT * focus.energyShare(nutrients) + CLOSE_WEIGHT * closes
    }
}

/** The food a name is about: its first word, so three kinds of tofu make one suggestion. */
private fun nameKey(name: String): String =
    "name:" +
        name
            .lowercase()
            .split(NonWord)
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()

private val NonWord = Regex("[^\\p{L}\\p{N}]+")
