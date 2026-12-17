package dev.antomanc.kateki.appfunctions

import androidx.appfunctions.AppFunctionSerializable

/** Calorie and macronutrient totals in kcal and grams. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class MacroTotals(
    /** Calories in kcal. */
    val kcal: Int,
    /** Protein in grams. */
    val proteinGrams: Int,
    /** Carbohydrates in grams. */
    val carbsGrams: Int,
    /** Fat in grams. */
    val fatGrams: Int,
)

/**
 * Today's remaining calorie and macronutrient budget in Kateki.
 * Negative remaining values indicate intake above today's target.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class RemainingMacrosResult(
    /** Local date of the budget in ISO-8601 format (YYYY-MM-DD). */
    val date: String,
    /** Remaining calories and macros (target minus consumed). Negative when over target. */
    val remaining: MacroTotals,
    /** Consumed calories and macros from today's ready meals. */
    val consumed: MacroTotals,
    /** Today's calorie and macro targets. */
    val target: MacroTotals,
    /** Active day type ("training" or "rest") when training-day cycling is on, or null otherwise. */
    val dayKind: String? = null,
    /** Number of meals still being estimated or waiting in the offline queue. */
    val pendingMealCount: Int = 0,
)

/** One meal entry logged in today's food diary. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class LoggedMealSummary(
    /** Unique identifier of the meal in Kateki. */
    val id: Long,
    /** Local time the meal was logged, in HH:MM format. */
    val time: String,
    /** Meal title or description. */
    val title: String,
    /** Current estimation status: "ready", "review", "pending", "queued", or "error". */
    val status: String,
    /** Rounded calories and macros for this meal; all zeros until status is "ready". */
    val macros: MacroTotals,
)

/** Today's full nutrition summary and logged meals from Kateki. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class TodaySummaryResult(
    /** Local date of the summary in ISO-8601 format (YYYY-MM-DD). */
    val date: String,
    /** Consumed calories and macros from today's ready meals. */
    val consumed: MacroTotals,
    /** Today's calorie and macro targets. */
    val target: MacroTotals,
    /** Remaining calories and macros (target minus consumed). Negative when over target. */
    val remaining: MacroTotals,
    /** Active day type ("training" or "rest") when training-day cycling is on, or null otherwise. */
    val dayKind: String? = null,
    /** Active diet phase strategy (e.g. "inverse_cut", "dynamic_maintenance", "lean_bulk"), or null if none. */
    val activePhase: String? = null,
    /** Meals logged today in chronological order. */
    val meals: List<LoggedMealSummary>,
)

/** Result of logging a meal in Kateki from a natural-language description. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class QuickLogMealResult(
    /** Unique identifier of the logged meal in Kateki. */
    val mealId: Long,
    /** Local date the meal was logged on, in ISO-8601 format (YYYY-MM-DD). */
    val date: String,
    /** Local time the meal was logged at, in HH:MM format. */
    val time: String,
    /** Estimated meal title when ready, or the submitted description while queued or failed. */
    val title: String,
    /** Outcome status: "review" until confirmed in the diary, "queued" when saved offline, or "error" if estimation failed. */
    val status: String,
    /** Estimated calories and macros for the meal when status is "ready", or null otherwise. */
    val macros: MacroTotals? = null,
    /** Today's remaining calories (kcal) after logging this meal. Negative when over target. */
    val remainingKcal: Int,
    /** Explanation when queued offline or when estimation failed. */
    val message: String? = null,
)
