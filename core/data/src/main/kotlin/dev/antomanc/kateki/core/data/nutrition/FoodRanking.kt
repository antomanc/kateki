package dev.antomanc.kateki.core.data.nutrition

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
 * and CREA rows edge out USDA's on a tie; a weight-state hint lifts rows in that state.
 */
internal object FoodRanking {
    const val DIET_CONFLICT_FACTOR = 0.5
    const val CURATED_FACTOR = 1.15
    const val CREA_FACTOR = 1.1
    const val STATE_HINT_FACTOR = 1.1

    fun rank(
        matches: List<FoodMatch>,
        diet: DietaryProfile,
        weightStateHint: WeightState?,
        limit: Int,
    ): List<FoodCandidate> =
        matches
            .map { match ->
                val allowed = diet.allows(match.candidate.dietClass)
                val score = match.relevance * factor(match.candidate, allowed, weightStateHint)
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
    ): Double {
        val diet = if (allowed) 1.0 else DIET_CONFLICT_FACTOR
        val source =
            when (candidate.source) {
                NutritionSource.CURATED -> CURATED_FACTOR
                NutritionSource.CREA -> CREA_FACTOR
                else -> 1.0
            }
        val state = if (hint != null && candidate.weightState == hint) STATE_HINT_FACTOR else 1.0
        return diet * source * state
    }
}
