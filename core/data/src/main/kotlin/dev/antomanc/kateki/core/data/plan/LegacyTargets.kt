package dev.antomanc.kateki.core.data.plan

import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TrainingSplit
import java.time.DayOfWeek
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The targets before the plan existed (DataStore keys up to Room schema 2, backups up to
 * version 2): rest targets, an optional second set for [trainingDays] (ISO numbers), and the
 * weight goal as `CUT`/`MAINTAIN`/`BULK` with a weekly rate in kg. An upgrade and an old backup
 * both convert through here.
 */
data class LegacyTargets(
    val rest: Targets = DEFAULT_REST,
    val trainingEnabled: Boolean = false,
    val training: Targets = DEFAULT_TRAINING,
    val trainingDays: Set<Int> = DEFAULT_TRAINING_DAYS,
    val goalMode: String? = null,
    val goalRateKg: Double = 0.0,
) {
    /**
     * One budget since always: with training targets on, the average day of the old week and the
     * training bonus closest to the old difference; the macros stay the user's own numbers.
     */
    fun budget(): PlanBudget {
        val days = trainingDays.mapNotNull { day -> DayOfWeek.entries.getOrNull(day - 1) }.toSet()
        if (!trainingEnabled || rest.kcal <= 0) {
            return PlanBudget(PlanBudget.SINCE_ALWAYS, rest, TrainingSplit(days = days), BudgetOrigin.MANUAL)
        }
        val n = days.size.toDouble()

        fun mix(
            restValue: Int,
            trainingValue: Int,
        ) = ((restValue * (DAYS_IN_WEEK - n) + trainingValue * n) / DAYS_IN_WEEK).roundToInt()
        val average =
            Targets(
                kcal = mix(rest.kcal, training.kcal),
                protein = mix(rest.protein, training.protein),
                carbs = mix(rest.carbs, training.carbs),
                fat = mix(rest.fat, training.fat),
            )
        val difference = (training.kcal.toDouble() / rest.kcal - 1) * PERCENT
        val bonus = TrainingSplit.BONUS_PRESETS_PCT.minBy { abs(it - difference) }
        return PlanBudget(PlanBudget.SINCE_ALWAYS, average, TrainingSplit(true, days, bonus), BudgetOrigin.MANUAL)
    }

    /** What an old per-day override meant: the training set, or the rest one. */
    fun kindOf(overrideKcal: Int): DayKind = if (overrideKcal >= training.kcal) DayKind.TRAINING else DayKind.REST

    /** An old goal becomes a collaborative plan with the nearest rate preset. */
    fun applyTo(plan: PlanSettings): PlanSettings {
        val direction =
            when (goalMode) {
                "CUT" -> GoalDirection.LOSE
                "BULK" -> GoalDirection.GAIN
                "MAINTAIN" -> GoalDirection.MAINTAIN
                else -> return plan
            }
        val pct = abs(goalRateKg) / REFERENCE_WEIGHT_KG * PERCENT
        val rate = PlanGoal.RATE_PRESETS_PCT.minBy { abs(it - pct) }
        return plan.copy(mode = PlanMode.COLLABORATIVE, goal = PlanGoal(direction, rate))
    }

    companion object {
        private const val DAYS_IN_WEEK = 7.0
        private const val PERCENT = 100.0

        /** Old goals were in kg per week; the plan's are a share of body weight. */
        private const val REFERENCE_WEIGHT_KG = 75.0

        /** What the app showed before a user ever edited their targets. */
        val DEFAULT_REST = Targets(kcal = 2300, protein = 140, carbs = 260, fat = 75)
        val DEFAULT_TRAINING = Targets(kcal = 2600, protein = 150, carbs = 320, fat = 75)

        /** Monday, Wednesday and Friday, as ISO day numbers. */
        val DEFAULT_TRAINING_DAYS = setOf(1, 3, 5)
    }
}
