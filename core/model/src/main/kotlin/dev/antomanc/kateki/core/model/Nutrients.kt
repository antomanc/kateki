package dev.antomanc.kateki.core.model

import java.time.DayOfWeek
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

    /** Rounds each value half up, the way every figure on screen is shown. */
    fun rounded() = RoundedNutrients(kcal.roundToInt(), protein.roundToInt(), carbs.roundToInt(), fat.roundToInt())

    companion object {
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
        val DEFAULT_TRAINING = Targets(kcal = 2600, protein = 150, carbs = 320, fat = 75)
    }
}

/** How a per-day target override was produced. */
enum class TargetOrigin { MANUAL, ADAPTIVE_TDEE }

/**
 * Opt-in Training vs Rest day cycling (Issue #7).
 * [trainingDays] stores ISO day-of-week values (`1` = Monday .. `7` = Sunday).
 */
data class TrainingTargets(
    val enabled: Boolean = false,
    val training: Targets = Targets.DEFAULT_TRAINING,
    val trainingDays: Set<Int> = DEFAULT_DAYS,
) {
    companion object {
        val DEFAULT_DAYS: Set<Int> =
            setOf(DayOfWeek.MONDAY.value, DayOfWeek.WEDNESDAY.value, DayOfWeek.FRIDAY.value)
    }
}
