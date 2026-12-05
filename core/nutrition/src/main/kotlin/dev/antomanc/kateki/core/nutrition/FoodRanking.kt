package dev.antomanc.kateki.core.nutrition

import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.model.allows

/** A text match from FTS5 with its relevance: the negated bm25 score, higher is better. */
internal data class FoodMatch(
    val candidate: FoodCandidate,
    val relevance: Double,
)

/**
 * Orders text matches into the candidates the engine sees (SPEC §5.3). FTS5 only finds the
 * rows; bm25 favours short names ("Strudel, apple" over "Apples, raw"), so the order comes from
 * how a name reads instead:
 * - every query word matched as a whole word, singular or plural, in English or Italian;
 * - the food named first: USDA names read "Head, qualifier, qualifier", so a query word in the
 *   head beats the same word deep in a composite dish;
 * - few words the query did not ask for, and fewer still that mean a processed form (canned,
 *   powder, mix) or a brand in capitals;
 * - the everyday staples that carry an Italian name, then curated rows, then the state hint.
 * Foods the diet rules out are flagged and ranked after the rest, never removed. Rows with the
 * same name (USDA lists some twice) appear once.
 */
internal object FoodRanking {
    private const val COVERAGE_WEIGHT = 2.0
    private const val PREFIX_ONLY = 0.35
    private const val HEAD_BONUS = 0.6
    private const val SECOND_SEGMENT_BONUS = 0.36
    private const val LATER_SEGMENT_BONUS = 0.18
    private const val EXTRA_WORD_PENALTY = 0.07
    private const val MAX_EXTRA_WORDS = 8
    private const val PROCESSED_PENALTY = 0.35
    private const val BRAND_PENALTY = 0.8
    private const val STAPLE_BONUS = 0.5
    private const val ITALIAN_NAME_BONUS = 0.05
    private const val CURATED_BONUS = 0.1
    private const val STATE_HINT_BONUS = 0.25
    private const val DIET_CONFLICT_PENALTY = 10.0
    private const val MIN_STEM = 4

    private val TOKEN = Regex("""[\p{L}\p{N}]+""")
    private val BRAND = Regex("""\b\p{Lu}{3,}\b""")

    /** A note on some USDA staples that says nothing about the food. */
    private val USDA_PROGRAM = Regex("""\(Includes foods for USDA's Food Distribution Program\)""")

    /** Words that change what the food is when the query did not ask for them. */
    private val PROCESSED =
        setOf(
            "frozen",
            "canned",
            "dehydrated",
            "dried",
            "powder",
            "powdered",
            "mix",
            "babyfood",
            "baby",
            "infant",
            "restaurant",
            "fast",
            "substitute",
            "meatless",
            "imitation",
            "souffle",
            "concentrate",
            "sweetened",
            "unprepared",
            "prepared",
            "flavored",
            "instant",
            "salami",
            "bits",
            "chips",
            "cracker",
            "crackers",
            "snack",
            "snacks",
            "pie",
            "cake",
            "cookies",
            "candy",
            "candies",
            "dessert",
            "supplement",
            "formula",
            "cereal",
            "cereals",
            "sauce",
            "juice",
            "oil",
            "flour",
            "stuffed",
            "breaded",
            "fried",
            "variety",
            "liver",
            "lungs",
            "thymus",
            "heart",
            "kidney",
            "tongue",
            "tripe",
            "brain",
            "spleen",
            "giblets",
            "seam",
            "external",
            "rendered",
            "drippings",
            "shakes",
            "shake",
            "coating",
            "beverage",
            "beverages",
        )

    /** Words that describe the plain food and cost nothing when the query left them out. */
    private val NEUTRAL =
        setOf(
            "raw",
            "cooked",
            "boiled",
            "whole",
            "fresh",
            "regular",
            "plain",
            "fluid",
            "ns",
            "drained",
            "without",
            "salt",
            "as",
            "to",
            "enriched",
            "unenriched",
            "crudo",
            "cruda",
            "cotto",
            "cotta",
        )

    fun rank(
        matches: List<FoodMatch>,
        diet: DietaryProfile,
        weightStateHint: WeightState?,
        limit: Int,
        queryTerms: List<String> = emptyList(),
    ): List<FoodCandidate> {
        val stems = queryTerms.map(::stem)
        return matches
            .map { match ->
                val allowed = diet.allows(match.candidate.dietClass)
                val candidate = match.candidate.copy(dietConflict = !allowed)
                candidate to score(candidate, allowed, weightStateHint, queryTerms, stems)
            }.sortedWith(
                compareByDescending<Pair<FoodCandidate, Double>> { it.second }
                    .thenBy { it.first.nameEn.length }
                    .thenBy { it.first.id },
            ).map { it.first }
            .distinctBy { it.nameEn.lowercase() }
            .take(limit)
    }

    private fun score(
        candidate: FoodCandidate,
        allowed: Boolean,
        hint: WeightState?,
        terms: List<String>,
        stems: List<String>,
    ): Double {
        val english = nameScore(candidate.nameEn, terms, stems)
        val italian = candidate.nameIt?.let { nameScore(it, terms, stems) + ITALIAN_NAME_BONUS } ?: Double.NEGATIVE_INFINITY
        var score = maxOf(english, italian)
        if (candidate.nameIt != null) score += STAPLE_BONUS
        if (candidate.source == NutritionSource.CURATED || candidate.source == NutritionSource.CREA) score += CURATED_BONUS
        if (hint != null && candidate.weightState == hint) score += STATE_HINT_BONUS
        if (!allowed) score -= DIET_CONFLICT_PENALTY
        return score
    }

    private fun nameScore(
        name: String,
        terms: List<String>,
        stems: List<String>,
    ): Double {
        val plain = name.replace(USDA_PROGRAM, "")
        val segments = plain.split(',').map { segment -> TOKEN.findAll(segment.lowercase()).map { it.value }.toList() }
        val words = segments.flatten()
        if (words.isEmpty() || terms.isEmpty()) return 0.0
        val matches = terms.mapIndexed { index, term -> bestMatch(term, stems[index], segments) }
        val coverage = matches.sumOf { it.first } / terms.size
        val firstSegment = matches.filter { it.first >= 1.0 }.minOfOrNull { it.second }
        val extras =
            words.filter { word ->
                word !in NEUTRAL && !FtsQuery.isStopWord(word) && !word.all(Char::isDigit) && stems.none { it == stem(word) }
            }
        val processed = extras.count { it in PROCESSED }
        val brand = if (BRAND.containsMatchIn(plain)) BRAND_PENALTY else 0.0
        return coverage * COVERAGE_WEIGHT + headBonus(firstSegment) -
            EXTRA_WORD_PENALTY * minOf(extras.size, MAX_EXTRA_WORDS) - PROCESSED_PENALTY * processed - brand
    }

    /** How well [term] matches the name, and the first comma segment where it matches that well. */
    private fun bestMatch(
        term: String,
        termStem: String,
        segments: List<List<String>>,
    ): Pair<Double, Int> {
        val bySegment = segments.map { segment -> segment.maxOfOrNull { quality(term, termStem, it) } ?: 0.0 }
        val best = bySegment.max()
        return best to bySegment.indexOf(best)
    }

    private fun headBonus(firstSegment: Int?): Double =
        when (firstSegment) {
            null -> 0.0
            0 -> HEAD_BONUS
            1 -> SECOND_SEGMENT_BONUS
            else -> LATER_SEGMENT_BONUS
        }

    /** 1 for the same word in any number, a little for a word it only begins ("egg" in "eggplant"). */
    private fun quality(
        term: String,
        termStem: String,
        word: String,
    ): Double =
        when {
            word == term || stem(word) == termStem -> 1.0
            word.startsWith(term) -> PREFIX_ONLY
            else -> 0.0
        }

    /** A crude stem for English and Italian plurals: "apples" and "apple", "pomodori" and "pomodoro". */
    internal fun stem(word: String): String {
        val singular =
            when {
                word.length > MIN_STEM && word.endsWith("ies") -> word.removeSuffix("ies") + "y"
                word.length > MIN_STEM && word.endsWith("oes") -> word.removeSuffix("es")
                word.length >= MIN_STEM && word.endsWith("s") && !word.endsWith("ss") && !word.endsWith("us") -> word.removeSuffix("s")
                else -> word
            }
        return if (singular.length > MIN_STEM && singular.last() in "aeio") singular.dropLast(1) else singular
    }
}
