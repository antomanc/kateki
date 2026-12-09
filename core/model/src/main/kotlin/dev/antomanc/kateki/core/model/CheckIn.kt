package dev.antomanc.kateki.core.model

import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs

/** Where the weekly check-in stands today. */
sealed interface CheckInStatus {
    /** Manual plan: no check-in. */
    data object Off : CheckInStatus

    /**
     * Nothing to review yet: the next check-in is on [date], and the expenditure estimate still
     * needs [weighInsNeeded] weigh-ins and [daysNeeded] logged days (both zero once it has them).
     */
    data class Upcoming(
        val date: LocalDate,
        val weighInsNeeded: Int,
        val daysNeeded: Int,
    ) : CheckInStatus

    /**
     * This week's review: [proposal] for the average day ([TargetProposal.deltaKcal] may be zero
     * when the plan is on track). With [goalReached] the proposal is for maintenance.
     */
    data class Due(
        val proposal: TargetProposal,
        val goalReached: Boolean,
    ) : CheckInStatus
}

/** What the adaptive estimate has to go on, and what the check-in needs from it. */
data class CheckInInputs(
    val estimatedTdee: Int?,
    val trendWeightKg: Double?,
    val weighInsNeeded: Int,
    val daysNeeded: Int,
)

/**
 * The weekly check-in: once per week, on the plan's day, a collaborative plan gets one proposal
 * from the adaptive expenditure, at most [MAX_STEP_KCAL] away from the current average day and
 * never under the floor. It waits until applied or kept, however many days later.
 */
object CheckIns {
    const val MAX_STEP_KCAL = 250
    private const val KCAL_STEP = 10
    private const val DAYS_IN_WEEK = 7L

    /** The latest check-in day on or before [today]. */
    fun lastDueDate(
        today: LocalDate,
        plan: PlanSettings,
    ): LocalDate = today.with(TemporalAdjusters.previousOrSame(plan.checkInDay))

    fun isDue(
        today: LocalDate,
        plan: PlanSettings,
    ): Boolean = plan.lastCheckIn?.isBefore(lastDueDate(today, plan)) ?: true

    fun evaluate(
        today: LocalDate,
        plan: PlanSettings,
        current: Targets,
        inputs: CheckInInputs,
        floorKcal: Int,
    ): CheckInStatus {
        if (plan.mode == PlanMode.MANUAL) return CheckInStatus.Off
        val due = isDue(today, plan)
        val tdee = inputs.estimatedTdee
        if (!due || tdee == null) {
            val date = if (due) today else lastDueDate(today, plan).plusDays(DAYS_IN_WEEK)
            return CheckInStatus.Upcoming(date, inputs.weighInsNeeded, inputs.daysNeeded)
        }
        val reached = EnergyMath.goalReached(plan.goal, inputs.trendWeightKg)
        val goal = if (reached) plan.goal.copy(direction = GoalDirection.MAINTAIN) else plan.goal
        val goalKcal = PlanCalculator.goalKcal(tdee, goal, inputs.trendWeightKg, floorKcal)
        val stepped =
            goalKcal
                .coerceIn(current.kcal - MAX_STEP_KCAL, current.kcal + MAX_STEP_KCAL)
                .let { roundTo(it.toDouble(), KCAL_STEP) }
                .coerceAtLeast(floorKcal)
        val kcal = if (abs(stepped - current.kcal) < KCAL_STEP) current.kcal else stepped
        val targets = PlanCalculator.targets(plan.copy(goal = goal), kcal, inputs.trendWeightKg)
        return CheckInStatus.Due(TargetProposal(targets, kcal - current.kcal, tdee), reached)
    }

    /**
     * The check-in of an active phase: ledger, proposal, alternatives and guardrails; null until
     * the snapshot has an expenditure estimate. It does not decide whether a check-in is due.
     */
    fun evaluatePhase(context: PhaseCheckInContext): PhaseCheckInPlan? = PhaseCheckIns.evaluate(context)
}
