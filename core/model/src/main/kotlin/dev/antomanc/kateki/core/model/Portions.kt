package dev.antomanc.kateki.core.model

import kotlin.math.roundToInt

/** Batch cooking: one serving out of a whole pot or tray. */
object Portions {
    const val MIN_SERVINGS = 2
    const val MAX_SERVINGS = 20

    /** The share of a batch that one of [servings] equal servings is. */
    fun ofServings(servings: Int): Double {
        require(servings in MIN_SERVINGS..MAX_SERVINGS) { "Servings out of range: $servings" }
        return 1.0 / servings
    }

    /** The share of a batch weighing [totalGrams] that a portion of [portionGrams] is; null if that makes no sense. */
    fun ofWeights(
        portionGrams: Double,
        totalGrams: Double,
    ): Double? = (portionGrams / totalGrams).takeIf { totalGrams > 0 && portionGrams > 0 && portionGrams <= totalGrams }

    /** Every item scaled to [share], in whole grams; an item never drops below 1 g. */
    fun scale(
        items: List<MealItem>,
        share: Double,
    ): List<MealItem> {
        require(share > 0 && share <= 1) { "Share out of range: $share" }
        return items.map { it.copy(grams = (it.grams * share).roundToInt().coerceAtLeast(1).toDouble()) }
    }
}
