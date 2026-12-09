package dev.antomanc.kateki.ui.plan

import dev.antomanc.kateki.core.model.MetabolicEngine
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseEngine
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseProjection
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PhaseTrajectoryPoint
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.WeightEntry
import kotlinx.collections.immutable.toImmutableSet
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private const val DAYS_IN_WEEK = 7

/** The active phase on [day] as the heroes show it, with [projection] for how long it has left. */
internal fun phaseHero(
    phase: Phase?,
    day: LocalDate,
    trendKg: Double?,
    projection: PhaseProjection?,
): PhaseHeroState {
    if (phase == null) return PhaseHeroState.NoPhase
    val week = phase.effectiveActiveDays(day) / DAYS_IN_WEEK + 1
    val totalWeeks =
        phase.plannedWeeks ?: projection?.takeIf { it.reachesEnd }?.let { (week - 1) + it.totalWeeks - it.dietBreakWeeks }
    val change = trendKg?.let { weight -> phase.startWeightKg?.let { weight - it } }
    val progress = PhaseEngine.progress(phase, trendKg, day)
    val rate = PhaseEngine.currentRatePct(phase, progress)
    val dietBreak = phase.activeDietBreakOn(day)
    return when {
        dietBreak != null -> {
            PhaseHeroState.OnBreak(phase, dietBreak, day = dietBreak.actualDays(day), totalDays = dietBreak.plannedDays)
        }

        phase.kind == PhaseKind.CUT -> {
            val goal = phase.targetWeightKg?.let { target -> phase.startWeightKg?.let { target - it } }
            PhaseHeroState.Cutting(phase, week, totalWeeks, change, goal, rate)
        }

        phase.kind == PhaseKind.MAINTAIN -> {
            PhaseHeroState.Maintaining(phase, week, PhaseEngine.maintenanceBand(phase), trendKg)
        }

        else -> {
            PhaseHeroState.Bulking(phase, week, totalWeeks, change, phase.targetWeightKg, rate)
        }
    }
}

/** The phase's calendar weeks so far and ahead, with its breaks, past and scheduled. */
internal fun phaseTimeline(
    phase: Phase?,
    day: LocalDate,
    projection: PhaseProjection?,
): PhaseTimelineModel? {
    if (phase == null) return null
    val current = (ChronoUnit.DAYS.between(phase.startDate, day).toInt() / DAYS_IN_WEEK).coerceAtLeast(0)
    val past =
        phase.dietBreaks.flatMap { dietBreak ->
            val end = dietBreak.endDate ?: dietBreak.plannedEndDate
            val first = ChronoUnit.DAYS.between(phase.startDate, dietBreak.startDate).toInt() / DAYS_IN_WEEK
            val last = (ChronoUnit.DAYS.between(phase.startDate, end).toInt() - 1) / DAYS_IN_WEEK
            (first..maxOf(first, last)).toList()
        }
    val ahead =
        projection
            ?.points
            .orEmpty()
            .filter { it.isDietBreak && !it.isMaintenanceTail }
            .map { current + it.weekIndex }
    val remaining = projection?.takeIf { it.reachesEnd }?.totalWeeks
    val total = remaining?.let { current + it } ?: phase.plannedWeeks ?: (current + 1)
    val next = if (phase.kind == PhaseKind.CUT && phase.targetWeightKg != null) PhaseStrategy.DYNAMIC_MAINTENANCE else null
    return PhaseTimelineModel(maxOf(total, current + 1), current, (past + ahead).toImmutableSet(), next)
}

/**
 * The phase as it went, week by week from its start to [end]: the trend weight on each week's
 * first day (the whole weight log, not only the last four weeks) and the kcal of the budget then.
 */
internal fun phaseRecap(
    phase: Phase,
    end: LocalDate,
    weights: List<WeightEntry>,
    budgets: List<PlanBudget>,
): PhaseProjection {
    val trend = MetabolicEngine.computeEwma(weights).filter { !it.date.isAfter(end) }
    val weeks = (ChronoUnit.DAYS.between(phase.startDate, end).toInt() / DAYS_IN_WEEK).coerceAtLeast(0)
    val points =
        (0..weeks).mapNotNull { index ->
            val date = phase.startDate.plusWeeks(index.toLong()).let { if (it.isAfter(end)) end else it }
            val weight = trend.lastOrNull { !it.date.isAfter(date) }?.ewmaKg ?: phase.startWeightKg ?: return@mapNotNull null
            PhaseTrajectoryPoint(
                weekIndex = index,
                date = date,
                projectedWeightKg = weight,
                lowWeightKg = weight,
                highWeightKg = weight,
                targetKcal = PlanBudget.on(budgets, date).average.kcal,
                ratePct = 0.0,
                isDietBreak = phase.isOnDietBreak(date),
                isUnderBmr = false,
                isMaintenanceTail = false,
            )
        }
    return PhaseProjection(points, end, weeks, points.count { it.isDietBreak })
}
