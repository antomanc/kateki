package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.Clarification
import dev.antomanc.kateki.core.model.NutritionCalculator

/**
 * Keeps a clarification only when the answer matters (SPEC §5.2): 2–3 options whose totals
 * differ by at least 120 kcal or 5 g of protein. Anything smaller is not worth a tap.
 */
object ClarificationGate {
    const val MIN_KCAL_SPREAD = 120.0
    const val MIN_PROTEIN_SPREAD = 5.0
    private val OPTION_COUNT = 2..3

    fun filter(clarification: Clarification?): Clarification? {
        if (clarification == null || clarification.options.size !in OPTION_COUNT) return null
        val totals = clarification.options.map { NutritionCalculator.exactTotals(it.items) }
        val kcalSpread = totals.maxOf { it.kcal } - totals.minOf { it.kcal }
        val proteinSpread = totals.maxOf { it.protein } - totals.minOf { it.protein }
        val matters = kcalSpread >= MIN_KCAL_SPREAD || proteinSpread >= MIN_PROTEIN_SPREAD - EPSILON
        return clarification.takeIf { matters }
    }

    private const val EPSILON = 1e-9
}
