package dev.antomanc.kateki.core.model

import kotlin.math.roundToInt

/** Energy and macros as exact values, per 100 g or for a portion. */
data class Nutrients(
    val kcal: Double,
    val protein: Double,
    val carbs: Double,
    val fat: Double,
) {
    operator fun plus(other: Nutrients) =
        Nutrients(kcal + other.kcal, protein + other.protein, carbs + other.carbs, fat + other.fat)

    operator fun times(factor: Double) = Nutrients(kcal * factor, protein * factor, carbs * factor, fat * factor)

    /** Convert a per-100 g row to the portion, before any rounding. */
    fun forGrams(grams: Double): Nutrients = this * (grams / REFERENCE_GRAMS)

    /** Rounds each value half up, the way every figure on screen is shown. */
    fun rounded() = RoundedNutrients(kcal.roundToInt(), protein.roundToInt(), carbs.roundToInt(), fat.roundToInt())

    companion object {
        private const val REFERENCE_GRAMS = 100.0
        val ZERO = Nutrients(0.0, 0.0, 0.0, 0.0)
    }
}

/** Whole numbers as displayed. Day totals are sums of these, never re-rounded raw values. */
data class RoundedNutrients(
    val kcal: Int,
    val protein: Int,
    val carbs: Int,
    val fat: Int,
) {
    operator fun plus(other: RoundedNutrients) =
        RoundedNutrients(kcal + other.kcal, protein + other.protein, carbs + other.carbs, fat + other.fat)

    operator fun minus(other: RoundedNutrients) =
        RoundedNutrients(kcal - other.kcal, protein - other.protein, carbs - other.carbs, fat - other.fat)

    companion object {
        val ZERO = RoundedNutrients(0, 0, 0, 0)
    }
}

/** One day's targets; macros add up to the kcal (see [MacroPlanner]). */
data class Targets(
    val kcal: Int,
    val protein: Int,
    val carbs: Int,
    val fat: Int,
) {
    companion object {
        /** A fresh install: 2,000 kcal, balanced, at the fallback weight. */
        val DEFAULT = Targets(kcal = 2000, protein = 126, carbs = 223, fat = 67)
    }
}
