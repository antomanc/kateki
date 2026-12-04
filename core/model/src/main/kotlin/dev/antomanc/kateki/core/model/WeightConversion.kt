package dev.antomanc.kateki.core.model

/**
 * Raw ↔ cooked conversion through a yield factor, cooked grams per raw gram (SPEC §5.2).
 * Cooking moves water, not energy or macros, so the portion's totals stay the same.
 */
object WeightConversion {
    /** Grams of the same portion in [to] state; null when the states cannot be converted. */
    fun grams(
        grams: Double,
        from: WeightState,
        to: WeightState,
        yieldFactor: Double?,
    ): Double? =
        when {
            from == to -> grams
            yieldFactor == null || yieldFactor <= 0.0 -> null
            from == WeightState.RAW && to == WeightState.COOKED -> grams * yieldFactor
            from == WeightState.COOKED && to == WeightState.RAW -> grams / yieldFactor
            else -> null
        }

    /** Per-100 g values of a food in [from] state, restated for the [to] state. */
    fun per100g(
        per100g: Nutrients,
        from: WeightState,
        to: WeightState,
        yieldFactor: Double?,
    ): Nutrients? {
        // 100 g in the target state come from this many grams in the source state.
        val sourceGrams = grams(HUNDRED, to, from, yieldFactor) ?: return null
        return per100g * (sourceGrams / HUNDRED)
    }

    private const val HUNDRED = 100.0
}
