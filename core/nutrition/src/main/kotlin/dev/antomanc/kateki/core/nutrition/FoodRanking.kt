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
 * Orders text matches into the candidates the engine sees (SPEC §5.3). Text relevance leads;
 * foods the diet allows are boosted and the rest demoted and flagged, never removed; curated
 * and CREA rows edge out USDA's on a tie; a weight-state hint lifts rows in that state; and
 * concise whole-food names that closely cover the query terms edge out long composite entries.
 */
internal object FoodRanking {
    const val DIET_CONFLICT_FACTOR = 0.5
    const val CURATED_FACTOR = 1.15
    const val CREA_FACTOR = 1.1
    const val STATE_HINT_FACTOR = 1.1
    private const val MAX_COVERAGE_BONUS = 0.2
    private val TOKEN = Regex("""[\p{L}\p{N}]+""")

    fun rank(
        matches: List<FoodMatch>,
        diet: DietaryProfile,
        weightStateHint: WeightState?,
        limit: Int,
        queryTerms: List<String> = emptyList(),
    ): List<FoodCandidate> =
        matches
            .map { match ->
                val allowed = diet.allows(match.candidate.dietClass)
                val score = match.relevance * factor(match.candidate, allowed, weightStateHint, queryTerms)
                match.candidate.copy(dietConflict = !allowed) to score
            }.sortedWith(
                compareByDescending<Pair<FoodCandidate, Double>> { it.second }
                    .thenBy { it.first.nameEn.length }
                    .thenBy { it.first.id },
            ).take(limit)
            .map { it.first }

    private fun factor(
        candidate: FoodCandidate,
        allowed: Boolean,
        hint: WeightState?,
        queryTerms: List<String>,
    ): Double {
        val diet = if (allowed) 1.0 else DIET_CONFLICT_FACTOR
        val source =
            when (candidate.source) {
                NutritionSource.CURATED -> CURATED_FACTOR
                NutritionSource.CREA -> CREA_FACTOR
                else -> 1.0
            }
        val state = if (hint != null && candidate.weightState == hint) STATE_HINT_FACTOR else 1.0
        val coverage = coverageFactor(candidate, queryTerms)
        return diet * source * state * coverage
    }

    /**
     * Lifts concise matches where most words of the food name are the query itself (e.g.
     * "Olio extravergine d'oliva" for "olio extravergine" over a 10-word prepared dish).
     */
    private fun coverageFactor(
        candidate: FoodCandidate,
        queryTerms: List<String>,
    ): Double {
        if (queryTerms.isEmpty()) return 1.0
        val bestRatio =
            listOfNotNull(candidate.nameIt, candidate.nameEn).maxOfOrNull { name ->
                val words = TOKEN.findAll(name.lowercase()).map { it.value }.toList()
                if (words.isEmpty()) {
                    0.0
                } else {
                    val hits = queryTerms.count { q -> words.any { it.startsWith(q) } }
                    if (hits == 0) 0.0 else (hits.toDouble() / queryTerms.size) * (hits.toDouble() / words.size).coerceAtMost(1.0)
                }
            } ?: 0.0
        return 1.0 + bestRatio * MAX_COVERAGE_BONUS
    }
}
