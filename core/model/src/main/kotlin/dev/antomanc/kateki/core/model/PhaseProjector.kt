package dev.antomanc.kateki.core.model

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Where a projection starts: the day, the trend weight and the expenditure then. */
data class TrajectoryStart(
    val date: LocalDate,
    val weightKg: Double,
    val tdeeKcal: Int,
    val profile: BodyProfile = BodyProfile(),
)

/**
 * One week of a projected phase, at its first day: the projected weight with its uncertainty
 * cone, the week's daily kcal and rate, and resting energy at that weight when the profile has it.
 */
data class PhaseTrajectoryPoint(
    val weekIndex: Int,
    val date: LocalDate,
    val projectedWeightKg: Double,
    val lowWeightKg: Double,
    val highWeightKg: Double,
    val targetKcal: Int,
    val ratePct: Double,
    val isDietBreak: Boolean,
    val isUnderBmr: Boolean,
    val isMaintenanceTail: Boolean,
    val bmrKcal: Int? = null,
)

/**
 * A projected phase. [totalWeeks] counts the phase's weeks with diet breaks, [dietBreakWeeks]
 * those breaks; [endDate] is null when the phase does not end within the projection's horizon.
 */
data class PhaseProjection(
    val points: List<PhaseTrajectoryPoint>,
    val endDate: LocalDate?,
    val totalWeeks: Int,
    val dietBreakWeeks: Int,
) {
    val reachesEnd: Boolean get() = endDate != null
}

/**
 * Simulates a phase week by week: expenditure follows the projected weight (about 15 kcal per kg),
 * the inverse cut tapers as weight drops (its kcal climb), scheduled diet breaks pause it at
 * expenditure, and two maintenance weeks close the chart once the phase ends.
 */
internal object PhaseProjector {
    /** Expenditure moves with body weight: about 10 kcal/kg of resting energy times activity. */
    const val TDEE_KCAL_PER_KG = 15.0
    const val MAX_WEEKS = 40
    private const val TAIL_WEEKS = 2
    private const val MAINTENANCE_DEFAULT_WEEKS = 8
    private const val CONE_BASE_KG = 0.2
    private const val CONE_SHARE = 0.1
    private const val DAYS_IN_WEEK = 7.0
    private const val KCAL_STEP = 10

    private class State(
        var week: Int,
        var weightKg: Double,
        var activeWeeks: Double,
        var cutWeeksSinceBreak: Double,
        var breakWeeksLeft: Int,
        var maxProgress: Double,
        var breakWeeks: Int = 0,
    )

    fun project(
        phase: Phase,
        start: TrajectoryStart,
    ): PhaseProjection {
        val ongoingBreak = phase.activeDietBreakOn(start.date)
        val state =
            State(
                week = 0,
                weightKg = start.weightKg,
                activeWeeks = phase.effectiveActiveWeeks(start.date),
                cutWeeksSinceBreak = phase.continuousCutWeeks(start.date),
                breakWeeksLeft = ongoingBreak?.let { ceil(it.remainingDays(start.date) / DAYS_IN_WEEK).toInt() } ?: 0,
                maxProgress = phase.maxProgressRatio,
            )
        val points = mutableListOf<PhaseTrajectoryPoint>()
        while (state.week < MAX_WEEKS && !isFinished(phase, state)) {
            points += week(phase, start, state)
        }
        if (!isFinished(phase, state)) return PhaseProjection(points, null, state.week, state.breakWeeks)
        val end = start.date.plusWeeks(state.week.toLong())
        val tdee = tdeeAt(start, state.weightKg)
        repeat(TAIL_WEEKS) { offset ->
            val index = state.week + offset
            points += point(start, index, state.weightKg, tdee, Flags(rate = 0.0, isDietBreak = false, isTail = true))
        }
        return PhaseProjection(points, end, state.week, state.breakWeeks)
    }

    private data class Flags(
        val rate: Double,
        val isDietBreak: Boolean,
        val isTail: Boolean = false,
    )

    /** Simulates one week and returns its point; [state] moves to the next week. */
    private fun week(
        phase: Phase,
        start: TrajectoryStart,
        state: State,
    ): PhaseTrajectoryPoint {
        scheduledBreak(phase, state)?.let { state.breakWeeksLeft = it }
        val tdee = tdeeAt(start, state.weightKg)
        val floor = EnergyMath.hardFloorKcal(start.profile, state.weightKg)
        val point =
            if (state.breakWeeksLeft > 0) {
                state.breakWeeksLeft--
                state.breakWeeks++
                state.cutWeeksSinceBreak = 0.0
                point(start, state.week, state.weightKg, tdee, Flags(rate = 0.0, isDietBreak = true))
            } else {
                activeWeek(phase, start, state, tdee, floor)
            }
        state.week++
        return point
    }

    /** The scheduled break's length when one is due at this week, else null. */
    private fun scheduledBreak(
        phase: Phase,
        state: State,
    ): Int? {
        val every = phase.scheduledBreakEveryWeeks ?: return null
        val length = phase.scheduledBreakWeeks ?: return null
        val due = phase.kind == PhaseKind.CUT && state.breakWeeksLeft == 0 && state.cutWeeksSinceBreak >= every
        return length.takeIf { due }
    }

    private fun activeWeek(
        phase: Phase,
        start: TrajectoryStart,
        state: State,
        tdee: Int,
        floor: Int,
    ): PhaseTrajectoryPoint {
        val progress = max(state.maxProgress, PhaseEngine.progressAt(phase, state.weightKg, state.activeWeeks))
        state.maxProgress = progress
        val rate = PhaseEngine.currentRatePct(phase, progress)
        val correction = if (phase.kind == PhaseKind.MAINTAIN) PhaseEngine.maintenanceAdjustmentKcal(phase, state.weightKg) else 0
        val raw = tdee + PhaseEngine.dailyEnergyKcal(phase.kind, rate, state.weightKg) + correction
        val kcal = max(floor, roundTo(raw, KCAL_STEP))
        val point = point(start, state.week, state.weightKg, kcal, Flags(rate = rate, isDietBreak = false))
        val changeKg = (kcal - tdee) * DAYS_IN_WEEK / EnergyMath.kcalPerKg((kcal - tdee).toDouble())
        state.weightKg = landOnTarget(phase, state.weightKg, state.weightKg + changeKg)
        state.activeWeeks += 1.0
        state.cutWeeksSinceBreak += 1.0
        return point
    }

    /** A week that crosses the target ends on it, so the curve lands where the phase does. */
    private fun landOnTarget(
        phase: Phase,
        before: Double,
        after: Double,
    ): Double {
        val target = phase.targetWeightKg ?: return after
        return when (phase.kind) {
            PhaseKind.CUT -> if (before > target && after < target) target else after
            PhaseKind.BULK -> if (before < target && after > target) target else after
            PhaseKind.MAINTAIN -> after
        }
    }

    private fun isFinished(
        phase: Phase,
        state: State,
    ): Boolean {
        if (state.breakWeeksLeft > 0) return false
        val target = phase.targetWeightKg
        return when {
            phase.kind == PhaseKind.CUT && target != null -> state.weightKg <= target
            phase.kind == PhaseKind.BULK && target != null -> state.weightKg >= target
            else -> state.activeWeeks >= (phase.plannedWeeks ?: defaultWeeks(phase))
        }
    }

    /** Without a target or a length, maintenance shows two months and the other phases run to the horizon. */
    private fun defaultWeeks(phase: Phase): Int = if (phase.kind == PhaseKind.MAINTAIN) MAINTENANCE_DEFAULT_WEEKS else Int.MAX_VALUE

    private fun tdeeAt(
        start: TrajectoryStart,
        weightKg: Double,
    ): Int = (start.tdeeKcal + TDEE_KCAL_PER_KG * (weightKg - start.weightKg)).roundToInt()

    private fun point(
        start: TrajectoryStart,
        index: Int,
        weightKg: Double,
        kcal: Int,
        flags: Flags,
    ): PhaseTrajectoryPoint {
        val date = start.date.plusWeeks(index.toLong())
        val spread = CONE_BASE_KG * sqrt(index.toDouble()) + CONE_SHARE * abs(weightKg - start.weightKg)
        val bmr = EnergyMath.bmr(start.profile, weightKg, date.year)?.roundToInt()
        return PhaseTrajectoryPoint(
            weekIndex = index,
            date = date,
            projectedWeightKg = weightKg,
            lowWeightKg = weightKg - spread,
            highWeightKg = weightKg + spread,
            targetKcal = kcal,
            ratePct = flags.rate,
            isDietBreak = flags.isDietBreak,
            isUnderBmr = bmr != null && kcal < bmr,
            isMaintenanceTail = flags.isTail,
            bmrKcal = bmr,
        )
    }
}
