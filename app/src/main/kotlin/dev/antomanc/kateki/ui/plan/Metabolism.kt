package dev.antomanc.kateki.ui.plan

import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.WeightRepository
import dev.antomanc.kateki.core.data.plan.PlanRepository
import dev.antomanc.kateki.core.data.plan.targetKcalIn
import dev.antomanc.kateki.core.model.EnergyMath
import dev.antomanc.kateki.core.model.MetabolicEngine
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.NutrientPanel
import dev.antomanc.kateki.core.model.NutrientReport
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** How far back the trend and the expenditure estimate look. */
private const val WINDOW_DAYS = 28L

/**
 * The weight trend, the expenditure estimate and the last week for [day], each day measured
 * against its own target. A preliminary estimate leans on the profile's, else on the plan's kcal.
 * In the days after the active phase starts or a diet break begins or ends, the estimate leans on
 * the expenditure from before the change, so the water that follows does not move it.
 */
fun metabolicSnapshots(
    day: LocalDate,
    weights: WeightRepository,
    diary: DiaryRepository,
    plan: PlanRepository,
    settings: SettingsRepository,
): Flow<MetabolicSnapshot> {
    val from = day.minusDays(WINDOW_DAYS)
    val anchor = combine(plan.observeActivePhase(), plan.observeCheckInLogs()) { phase, logs -> phase?.let { graceAnchor(it, logs, day) } }
    return combine(
        weights.weights,
        diary.mealsInRange(from, day),
        plan.targetKcalIn(from, day),
        plan.budgets,
        combine(settings.settings, anchor, ::Pair),
    ) { entries, meals, targetKcalOn, budgets, (current, grace) ->
        val intakes = meals.mapValues { (_, dayMeals) -> NutritionCalculator.consumed(dayMeals) }
        val reference =
            EnergyMath.estimatedTdee(current.plan.profile, entries.lastOrNull()?.weightKg, day.year)
                ?: PlanBudget.on(budgets, day).average.kcal
        MetabolicEngine.analyze(day, entries, intakes, targetKcalOn, reference, grace?.date, grace?.tdeeKcal)
    }
}

/** The latest change of intake inside the active phase, and the expenditure known before it. */
internal data class GraceAnchor(
    val date: LocalDate,
    val tdeeKcal: Int?,
)

/**
 * The phase's last transition on or before [day] and the expenditure before it: the phase's own
 * starting expenditure for its start, else the latest check-in's estimate up to that day. When a
 * short break (at most [MetabolicEngine.GRACE_WINDOW_DAYS] days, including an informal week)
 * just ended, prefer the expenditure logged before the break started so its water bump does not
 * pollute the anchor.
 */
internal fun graceAnchor(
    phase: Phase,
    logs: List<WeeklyCheckInLog>,
    day: LocalDate,
): GraceAnchor? {
    val date = phase.lastTransitionDate(day).takeUnless { it.isAfter(day) } ?: return null
    val endedBreak = phase.dietBreaks.firstOrNull { it.endDate == date }
    val shortBreak =
        endedBreak != null && ChronoUnit.DAYS.between(endedBreak.startDate, date) <= MetabolicEngine.GRACE_WINDOW_DAYS
    val before =
        if (date == phase.startDate) {
            phase.startTdeeKcal
        } else {
            val preBreak =
                if (shortBreak) {
                    logs.filter { !it.date.isAfter(endedBreak.startDate) }.maxByOrNull { it.date }?.estimatedTdeeKcal
                } else {
                    null
                }
            preBreak
                ?: logs.filter { !it.date.isAfter(date) }.maxByOrNull { it.date }?.estimatedTdeeKcal
                ?: phase.startTdeeKcal
        }
    return GraceAnchor(date, before)
}

/**
 * Each snapshot with the nutrient panel for its week: the same complete days as "Last 7 days",
 * with the supplements taken on them, rated for the profile in the settings.
 */
fun withNutrients(
    day: LocalDate,
    snapshots: Flow<MetabolicSnapshot>,
    diary: DiaryRepository,
    settings: SettingsRepository,
): Flow<Pair<MetabolicSnapshot, NutrientReport>> =
    // The week may end yesterday or today: read a day more, so its first day has its meals.
    combine(snapshots, diary.mealsInRange(day.minusDays(WEEK_DAYS), day), settings.settings) { snapshot, meals, current ->
        val complete = snapshot.weeklySummary.completeDays.associateWith { meals[it].orEmpty() }
        val report =
            NutrientPanel.report(
                days = complete,
                supplements = current.supplements,
                profile = current.plan.profile,
                diet = current.diet.profile,
                today = day,
                weightKg = snapshot.latestEwmaKg,
            )
        snapshot to report
    }

private const val WEEK_DAYS = 7L
