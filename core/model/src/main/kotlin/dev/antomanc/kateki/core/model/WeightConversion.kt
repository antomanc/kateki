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
    ): Nutrients? = densityFactor(from, to, yieldFactor)?.let { per100g * it }

    /**
     * What per-100 g values in [from] state are multiplied by to restate them for [to]: 100 g in
     * the target state come from this many hundred grams in the source state. Water moves, so
     * every nutrient scales alike.
     */
    fun densityFactor(
        from: WeightState,
        to: WeightState,
        yieldFactor: Double?,
    ): Double? = grams(HUNDRED, to, from, yieldFactor)?.let { it / HUNDRED }

    private const val HUNDRED = 100.0
}
