package dev.antomanc.kateki.core.model

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Energy arithmetic behind the plan: Mifflin-St Jeor resting energy, the starting expenditure,
 * the daily deficit or surplus for a weekly rate, the safety floor and the projected goal date.
 */
object EnergyMath {
    const val KCAL_PER_KG = 7700.0
    const val MIN_KCAL = 1200
    const val MIN_HEALTHY_BMI = 18.5
    private const val DAYS_IN_WEEK = 7.0
    private const val PERCENT = 100.0
    private const val CM_PER_M = 100.0
    private const val WEIGHT_FACTOR = 10.0
    private const val HEIGHT_FACTOR = 6.25
    private const val AGE_FACTOR = 5.0
    private const val MALE_CONSTANT = 5.0
    private const val FEMALE_CONSTANT = -161.0

    /** Resting energy (kcal/day), or null while the profile misses something. */
    fun bmr(
        profile: BodyProfile,
        weightKg: Double?,
        year: Int,
    ): Double? {
        val sex = profile.sex ?: return null
        val height = profile.heightCm ?: return null
        val birthYear = profile.birthYear ?: return null
        val weight = weightKg ?: return null
        val constant =
            when (sex) {
                Sex.MALE -> MALE_CONSTANT
                Sex.FEMALE -> FEMALE_CONSTANT
                Sex.UNSPECIFIED -> (MALE_CONSTANT + FEMALE_CONSTANT) / 2
            }
        return WEIGHT_FACTOR * weight + HEIGHT_FACTOR * height - AGE_FACTOR * (year - birthYear) + constant
    }

    /** The starting estimate of daily expenditure from the profile, before any data. */
    fun estimatedTdee(
        profile: BodyProfile,
        weightKg: Double?,
        year: Int,
    ): Int? {
        val activity = profile.activity ?: return null
        return bmr(profile, weightKg, year)?.let { (it * activity.factor).roundToInt() }
    }

    /** No plan goes below resting energy, nor below [MIN_KCAL]. */
    fun floorKcal(
        profile: BodyProfile,
        weightKg: Double?,
        year: Int,
    ): Int = max(MIN_KCAL, bmr(profile, weightKg, year)?.roundToInt() ?: 0)

    /** Signed kg per week: negative to lose. */
    fun weeklyRateKg(
        goal: PlanGoal,
        weightKg: Double,
    ): Double {
        val size = weightKg * goal.weeklyRatePct / PERCENT
        return when (goal.direction) {
            GoalDirection.LOSE -> -size
            GoalDirection.MAINTAIN -> 0.0
            GoalDirection.GAIN -> size
        }
    }

    /** Signed kcal per day to add to expenditure for the goal's rate. */
    fun dailyAdjustmentKcal(
        goal: PlanGoal,
        weightKg: Double,
    ): Double = weeklyRateKg(goal, weightKg) * KCAL_PER_KG / DAYS_IN_WEEK

    /** True once the trend weight has reached the target weight in the goal's direction. */
    fun goalReached(
        goal: PlanGoal,
        weightKg: Double?,
    ): Boolean {
        val target = goal.targetWeightKg ?: return false
        val weight = weightKg ?: return false
        return when (goal.direction) {
            GoalDirection.LOSE -> weight <= target
            GoalDirection.GAIN -> weight >= target
            GoalDirection.MAINTAIN -> false
        }
    }

    /** When the target weight is reached at the goal's rate, or null without a target or rate. */
    fun projectedDate(
        goal: PlanGoal,
        weightKg: Double?,
        today: LocalDate,
    ): LocalDate? {
        val target = goal.targetWeightKg ?: return null
        val weight = weightKg ?: return null
        if (goal.direction == GoalDirection.MAINTAIN || goalReached(goal, weight)) return null
        val rate = abs(weeklyRateKg(goal, weight))
        if (rate <= 0.0) return null
        val weeks = abs(target - weight) / rate
        val wrongWay = (goal.direction == GoalDirection.LOSE) != (target < weight)
        if (wrongWay) return null
        return today.plusDays(ceil(weeks * DAYS_IN_WEEK).toLong())
    }

    fun bmi(
        weightKg: Double,
        heightCm: Int,
    ): Double {
        val meters = heightCm / CM_PER_M
        return weightKg / (meters * meters)
    }
}

/** Macros from kcal: protein by body weight, fat by style with a floor, carbs for the rest. */
object MacroPlanner {
    /** Used until the weight log has a weigh-in. */
    const val FALLBACK_WEIGHT_KG = 70.0
    private const val MIN_FAT_G_PER_KG = 0.6
    private const val KCAL_PER_G_PROTEIN = 4.0
    private const val KCAL_PER_G_CARB = 4.0
    private const val KCAL_PER_G_FAT = 9.0

    fun protein(
        weightKg: Double?,
        perKg: Double,
    ): Int = ((weightKg ?: FALLBACK_WEIGHT_KG) * perKg).roundToInt()

    /** The style's fat grams for [kcal], never under 0.6 g per kg. */
    fun styleFat(
        kcal: Int,
        style: MacroStyle,
        weightKg: Double?,
    ): Int = max(kcal * style.fatShare / KCAL_PER_G_FAT, MIN_FAT_G_PER_KG * (weightKg ?: FALLBACK_WEIGHT_KG)).roundToInt()

    /**
     * Targets that add up to [kcal]: [protein] as given (capped at the whole budget), [fat] or the
     * style's, then carbs for what is left.
     */
    fun split(
        kcal: Int,
        protein: Int,
        style: MacroStyle,
        weightKg: Double?,
        fat: Int? = null,
    ): Targets {
        val cappedProtein = protein.coerceIn(0, (kcal / KCAL_PER_G_PROTEIN).toInt())
        val maxFat = ((kcal - cappedProtein * KCAL_PER_G_PROTEIN) / KCAL_PER_G_FAT).toInt().coerceAtLeast(0)
        val fatG = (fat ?: styleFat(kcal, style, weightKg)).coerceIn(0, maxFat)
        val carbs = ((kcal - cappedProtein * KCAL_PER_G_PROTEIN - fatG * KCAL_PER_G_FAT) / KCAL_PER_G_CARB).roundToInt()
        return Targets(kcal = kcal, protein = cappedProtein, carbs = carbs.coerceAtLeast(0), fat = fatG)
    }
}

/** The collaborative plan's numbers for a given expenditure. */
object PlanCalculator {
    private const val KCAL_STEP = 10

    /** Daily kcal for [goal] on top of [tdee], rounded to 10 and never under [floorKcal]. */
    fun goalKcal(
        tdee: Int,
        goal: PlanGoal,
        weightKg: Double?,
        floorKcal: Int,
    ): Int {
        val adjustment = weightKg?.let { EnergyMath.dailyAdjustmentKcal(goal, it) } ?: 0.0
        return max(floorKcal, roundTo(tdee + adjustment, KCAL_STEP))
    }

    /** The plan's macros for [kcal], at the current [weightKg]. */
    fun targets(
        plan: PlanSettings,
        kcal: Int,
        weightKg: Double?,
    ): Targets = MacroPlanner.split(kcal, MacroPlanner.protein(weightKg, plan.proteinPerKg), plan.macroStyle, weightKg)
}
