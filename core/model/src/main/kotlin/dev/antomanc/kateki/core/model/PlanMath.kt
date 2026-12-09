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
    /** Energy in a kilo of body weight lost; kept for callers that predate the gain density. */
    const val KCAL_PER_KG = 7700.0

    /** A kilo lost is mostly fat (Hall 2008). */
    const val LOSS_KCAL_PER_KG = 7700.0

    /** A kilo gained while training carries hydrated lean tissue, so it costs less (Forbes; Hall). */
    const val GAIN_KCAL_PER_KG = 5500.0
    const val MIN_KCAL = 1200

    /** Energy availability floor per kg of fat-free mass (IOC REDs 2023). */
    const val MALE_EA_KCAL_PER_KG_FFM = 25.0
    const val FEMALE_EA_KCAL_PER_KG_FFM = 30.0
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

    /**
     * The phase plan's hard floor: [MIN_KCAL], or the energy availability floor on fat-free mass
     * when the body fat is known, whichever is higher. Going under resting energy is allowed above
     * it and flagged by [Guardrails] instead.
     */
    fun hardFloorKcal(
        profile: BodyProfile,
        weightKg: Double?,
    ): Int {
        val lean = profile.leanMassKg(weightKg) ?: return MIN_KCAL
        val perKg = if (profile.sex == Sex.FEMALE) FEMALE_EA_KCAL_PER_KG_FFM else MALE_EA_KCAL_PER_KG_FFM
        return max(MIN_KCAL, (lean * perKg).roundToInt())
    }

    /** Energy per kilo of body weight in the direction of [signedKg]. */
    fun kcalPerKg(signedKg: Double): Double = if (signedKg > 0.0) GAIN_KCAL_PER_KG else LOSS_KCAL_PER_KG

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
    ): Double {
        val weekly = weeklyRateKg(goal, weightKg)
        return weekly * kcalPerKg(weekly) / DAYS_IN_WEEK
    }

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

/**
 * What the phase-aware macros depend on besides the kcal. During a diet break, [preBreakTargets]
 * are the cut's targets: the break keeps their protein and fat and adds carbs.
 */
data class MacroContext(
    val kind: PhaseKind,
    val weightKg: Double?,
    val profile: BodyProfile = BodyProfile(),
    val style: MacroStyle = MacroStyle.BALANCED,
    val isDietBreak: Boolean = false,
    val preBreakTargets: Targets? = null,
)

/** Macros from kcal: protein by body weight, fat by style with a floor, carbs for the rest. */
object MacroPlanner {
    /** Used until the weight log has a weigh-in. */
    const val FALLBACK_WEIGHT_KG = 70.0

    /** Protein on a cut (Helms et al. 2014), and in bulk or maintenance (Morton et al. 2018). */
    const val CUT_PROTEIN_PER_KG = 2.2
    const val DEFAULT_PROTEIN_PER_KG = 1.8

    /** With body fat known, a cut's protein follows fat-free mass, within these totals per kg. */
    const val CUT_PROTEIN_PER_KG_FFM = 2.5
    val CUT_PROTEIN_RANGE_PER_KG = 1.8..2.6

    /** Fat protected for hormones (Whittaker & Wu 2021), and the guided absolute floor. */
    const val FAT_FLOOR_G_PER_KG = 0.65
    const val FAT_MIN_SHARE = 0.20
    const val FAT_HARD_FLOOR_G_PER_KG = 0.5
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

    /** The phase's default protein per kg of body weight (SPEC §3.4). */
    fun recommendedProteinPerKg(
        kind: PhaseKind,
        profile: BodyProfile,
        weightKg: Double?,
    ): Double {
        if (kind != PhaseKind.CUT) return DEFAULT_PROTEIN_PER_KG
        val weight = weightKg ?: FALLBACK_WEIGHT_KG
        val lean = profile.leanMassKg(weight) ?: return CUT_PROTEIN_PER_KG
        return (lean * CUT_PROTEIN_PER_KG_FFM / weight).coerceIn(CUT_PROTEIN_RANGE_PER_KG)
    }

    /**
     * Phase-aware targets for [kcal] (`AUTO · <PHASE>`): a cut keeps protein high and fat at
     * least 0.65 g/kg and 20 % of the energy; bulk and maintenance put the rest into carbs; a diet
     * break with the cut's targets keeps protein and fat and adds the extra energy as carbs.
     */
    fun recommendedMacros(
        kcal: Int,
        context: MacroContext,
    ): Targets {
        val pre = context.preBreakTargets
        if (context.isDietBreak && pre != null) return dietBreak(kcal, pre)
        val kind = if (context.isDietBreak) PhaseKind.CUT else context.kind
        val weight = context.weightKg ?: FALLBACK_WEIGHT_KG
        val protein = (weight * recommendedProteinPerKg(kind, context.profile, weight)).roundToInt()
        val styleFat = kcal * context.style.fatShare / KCAL_PER_G_FAT
        val floor = FAT_FLOOR_G_PER_KG * weight
        val fat =
            if (kind == PhaseKind.CUT) {
                maxOf(styleFat, floor, kcal * FAT_MIN_SHARE / KCAL_PER_G_FAT)
            } else {
                max(styleFat, floor)
            }
        return split(kcal, protein, context.style, weight, fat.roundToInt())
    }

    /** The cut's protein and fat, the energy on top of them all as carbs. */
    private fun dietBreak(
        kcal: Int,
        pre: Targets,
    ): Targets {
        val protein = pre.protein.coerceIn(0, (kcal / KCAL_PER_G_PROTEIN).toInt())
        val fat = pre.fat.coerceIn(0, ((kcal - protein * KCAL_PER_G_PROTEIN) / KCAL_PER_G_FAT).toInt().coerceAtLeast(0))
        val carbs = ((kcal - protein * KCAL_PER_G_PROTEIN - fat * KCAL_PER_G_FAT) / KCAL_PER_G_CARB).roundToInt()
        return Targets(kcal = kcal, protein = protein, carbs = carbs.coerceAtLeast(0), fat = fat)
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
