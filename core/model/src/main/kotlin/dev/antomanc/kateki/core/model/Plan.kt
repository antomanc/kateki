package dev.antomanc.kateki.core.model

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.roundToInt

/** Sex for the resting-energy formula; [UNSPECIFIED] uses the midpoint of the two constants. */
enum class Sex { MALE, FEMALE, UNSPECIFIED }

/** Everyday activity, as the multiplier on resting energy. Averaged over the week, training included. */
enum class ActivityLevel(
    val factor: Double,
) {
    SEDENTARY(factor = 1.2),
    LIGHT(factor = 1.375),
    MODERATE(factor = 1.55),
    HIGH(factor = 1.725),
}

/** How long the person has trained consistently; it calibrates the lean bulk's rate. */
enum class TrainingExperience { BEGINNER, INTERMEDIATE, ADVANCED }

/**
 * What the starting estimate of expenditure needs besides the weight, which comes from the weight
 * log. Every field is optional: without them the plan simply waits for the adaptive estimate.
 * [experience] and [bodyFatPct] are extras that refine bulk rates, protein and the energy floor;
 * [isComplete] does not ask for them.
 */
data class BodyProfile(
    val sex: Sex? = null,
    val birthYear: Int? = null,
    val heightCm: Int? = null,
    val activity: ActivityLevel? = null,
    val experience: TrainingExperience? = null,
    val bodyFatPct: Double? = null,
) {
    val isComplete: Boolean get() = sex != null && birthYear != null && heightCm != null && activity != null

    companion object {
        /** Body fat estimates outside this range are treated as unknown. */
        val BODY_FAT_RANGE_PCT = 3.0..65.0
    }
}

/** Fat-free mass at [weightKg], or null without a plausible body fat estimate or a weight. */
fun BodyProfile.leanMassKg(weightKg: Double?): Double? {
    val fat = bodyFatPct?.takeIf { it in BodyProfile.BODY_FAT_RANGE_PCT } ?: return null
    val weight = weightKg ?: return null
    return weight * (1.0 - fat / PERCENT_SCALE)
}

private const val PERCENT_SCALE = 100.0

/** Collaborative: the weekly check-in proposes new targets. Manual: the user writes them. */
enum class PlanMode { COLLABORATIVE, MANUAL }

enum class GoalDirection { LOSE, MAINTAIN, GAIN }

/** How the energy left after protein is shared: [fatShare] of the day's kcal goes to fat. */
enum class MacroStyle(
    val fatShare: Double,
) {
    BALANCED(fatShare = 0.30),
    LOWER_CARB(fatShare = 0.40),
    LOWER_FAT(fatShare = 0.20),
}

/**
 * Where the weight should go. [weeklyRatePct] is the size of the weekly change as a percentage of
 * body weight (ignored for [GoalDirection.MAINTAIN]); [targetWeightKg] is optional.
 */
data class PlanGoal(
    val direction: GoalDirection = GoalDirection.MAINTAIN,
    val weeklyRatePct: Double = DEFAULT_RATE_PCT,
    val targetWeightKg: Double? = null,
) {
    companion object {
        const val DEFAULT_RATE_PCT = 0.5
        val RATE_PRESETS_PCT = listOf(0.25, 0.5, 0.75)

        /** Losing faster than this is never offered. */
        const val MAX_LOSS_RATE_PCT = 1.0

        /** Gaining faster than this adds mostly fat: the plan says so. */
        const val GAIN_WARNING_RATE_PCT = 0.5
    }
}

/**
 * The choices behind the plan, kept with the preferences. The numbers they produce are versioned
 * as [PlanBudget]s, so changing the plan never rewrites past days.
 */
data class PlanSettings(
    val mode: PlanMode = PlanMode.MANUAL,
    val profile: BodyProfile = BodyProfile(),
    val goal: PlanGoal = PlanGoal(),
    val proteinPerKg: Double = DEFAULT_PROTEIN_PER_KG,
    val macroStyle: MacroStyle = MacroStyle.BALANCED,
    /** In manual mode the user typed the fat grams, so a kcal change keeps them. */
    val customFat: Boolean = false,
    val checkInDay: DayOfWeek = DayOfWeek.MONDAY,
    /** The day the last check-in was applied or kept; one check-in per week. */
    val lastCheckIn: LocalDate? = null,
    /** Macros follow the active phase's recommendation (`AUTO · <PHASE>`) until the user edits them. */
    val autoMacros: Boolean = true,
    /**
     * Guardrails the user acknowledged (`Ho capito`): [Guardrail.key] to the [Guardrail.severity]
     * dismissed. A dismissed guardrail stays quiet until its severity rises.
     */
    val dismissedGuardrails: Map<String, Int> = emptyMap(),
    val intakeReviews: Map<String, IntakeReview> = emptyMap(),
) {
    /** These settings with [guardrail] acknowledged at its current severity. */
    fun dismiss(
        guardrail: Guardrail,
    ): PlanSettings = copy(dismissedGuardrails = dismissedGuardrails + (guardrail.key to guardrail.severity))

    companion object {
        const val DEFAULT_PROTEIN_PER_KG = 1.8
        val PROTEIN_PRESETS = listOf(1.6, 1.8, 2.0, 2.2, 2.4)
    }
}

/** Whether a day uses the training or the rest share of the weekly budget. */
enum class DayKind { REST, TRAINING }

/**
 * Training days get [bonusPct] more energy than rest days, mostly as carbs, and the week keeps the
 * same total. [days] is the default schedule; any single day can be flipped from the diary.
 */
data class TrainingSplit(
    val enabled: Boolean = false,
    val days: Set<DayOfWeek> = DEFAULT_DAYS,
    val bonusPct: Int = DEFAULT_BONUS_PCT,
) {
    companion object {
        const val DEFAULT_BONUS_PCT = 15
        val BONUS_PRESETS_PCT = listOf(10, 15, 20)
        val DEFAULT_DAYS: Set<DayOfWeek> = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
    }
}

/** Where a budget version came from. */
enum class BudgetOrigin { SETUP, MANUAL, CHECK_IN, PHASE_START, DIET_BREAK }

/** One day's targets and, with the training split on, which kind of day it is. */
data class DayTargets(
    val targets: Targets,
    val kind: DayKind?,
)

/**
 * The daily budget from [effectiveFrom] until the next version: the average day ([average], the
 * weekly total divided by seven) and how it is split between training and rest days.
 */
data class PlanBudget(
    val effectiveFrom: LocalDate,
    val average: Targets,
    val training: TrainingSplit = TrainingSplit(),
    val origin: BudgetOrigin = BudgetOrigin.SETUP,
) {
    fun scheduledKind(date: LocalDate): DayKind? =
        when {
            !training.enabled -> null
            date.dayOfWeek in training.days -> DayKind.TRAINING
            else -> DayKind.REST
        }

    /** The day's targets; [override] is the kind the user picked for that day, if any. */
    fun on(
        date: LocalDate,
        override: DayKind? = null,
    ): DayTargets {
        val kind = if (training.enabled) override ?: scheduledKind(date) else null
        return DayTargets(targetsFor(kind), kind)
    }

    /**
     * A rest day gets `7 × average / (7 + n × bonus)` kcal and a training day `bonus` more, so a
     * week with the scheduled [TrainingSplit.days] adds up to seven average days. The difference
     * from the average day is all carbs.
     */
    fun targetsFor(kind: DayKind?): Targets {
        if (kind == null) return average
        val bonus = training.bonusPct / PERCENT
        val weekly = average.kcal * DAYS_IN_WEEK.toDouble()
        val rest = weekly / (DAYS_IN_WEEK + training.days.size * bonus)
        val kcal = if (kind == DayKind.TRAINING) rest * (1 + bonus) else rest
        val rounded = roundTo(kcal, KCAL_STEP)
        val carbs = (average.carbs + (rounded - average.kcal) / KCAL_PER_G_CARB).roundToInt().coerceAtLeast(0)
        return average.copy(kcal = rounded, carbs = carbs)
    }

    companion object {
        private const val DAYS_IN_WEEK = 7
        private const val PERCENT = 100.0
        private const val KCAL_STEP = 10
        private const val KCAL_PER_G_CARB = 4.0

        /** The first version reaches back to any day logged before it. */
        val SINCE_ALWAYS: LocalDate = LocalDate.of(2000, 1, 1)

        /** A fresh install: 2,000 kcal, balanced, until the user sets a plan. */
        val DEFAULT = PlanBudget(SINCE_ALWAYS, Targets.DEFAULT)

        /** The version in force on [date]: the latest that started by then, else the earliest. */
        fun on(
            budgets: List<PlanBudget>,
            date: LocalDate,
        ): PlanBudget =
            budgets.filter { !it.effectiveFrom.isAfter(date) }.maxByOrNull { it.effectiveFrom }
                ?: budgets.minByOrNull { it.effectiveFrom }
                ?: DEFAULT
    }
}

internal fun roundTo(
    value: Double,
    step: Int,
): Int = (value / step).roundToInt() * step
