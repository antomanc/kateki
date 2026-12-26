package dev.antomanc.kateki.ui.plan

import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.WeightRepository
import dev.antomanc.kateki.core.data.plan.PlanRepository
import dev.antomanc.kateki.core.data.plan.targetKcalIn
import dev.antomanc.kateki.core.model.CoachContextBuilder
import dev.antomanc.kateki.core.model.EnergyMath
import dev.antomanc.kateki.core.model.MetabolicEngine
import dev.antomanc.kateki.core.model.MetabolicSignals
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.NutrientPanel
import dev.antomanc.kateki.core.model.NutrientReport
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseGraceAnchor
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.time.LocalDate
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** How far back the trend and the expenditure estimate look. */
private const val WINDOW_DAYS = CoachContextBuilder.METABOLIC_WINDOW_DAYS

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
    steps: Flow<Map<LocalDate, Long>> = kotlinx.coroutines.flow.flowOf(emptyMap()),
    background: CoroutineContext = EmptyCoroutineContext,
): Flow<MetabolicSnapshot> {
    val from = day.minusDays(WINDOW_DAYS)
    val anchor = combine(plan.observeActivePhase(), plan.observeCheckInLogs()) { phase, logs -> phase?.let { graceAnchor(it, logs, day) } }
    return combine(
        weights.weights,
        diary.dailyTotals(from, day),
        plan.targetKcalIn(from, day),
        plan.budgets,
        combine(settings.settings, anchor, steps, ::Triple),
    ) { entries, intakes, targetKcalOn, budgets, (current, grace, counts) ->
        val reference =
            EnergyMath.estimatedTdee(current.plan.profile, entries.lastOrNull { it.date <= day }?.weightKg, day.year)
                ?: PlanBudget.on(budgets, day).average.kcal
        val signals = MetabolicSignals(current.plan.profile.bodyFatPct, if (current.healthSteps) counts else emptyMap())
        MetabolicEngine.analyze(
            day,
            entries,
            intakes,
            targetKcalOn,
            reference,
            grace?.date,
            grace?.tdeeKcal,
            current.plan.intakeReviews,
            signals,
        )
    }.flowOn(background)
}

/** The latest change of intake inside the active phase, and the expenditure known before it. */
internal typealias GraceAnchor = PhaseGraceAnchor

internal fun graceAnchor(
    phase: Phase,
    logs: List<WeeklyCheckInLog>,
    day: LocalDate,
): GraceAnchor? = CoachContextBuilder.graceAnchor(phase, logs, day)

/**
 * Each snapshot with the nutrient panel for its week: the same complete days as "Last 7 days",
 * with the supplements taken on them, rated for the profile in the settings.
 */
fun withNutrients(
    day: LocalDate,
    snapshots: Flow<MetabolicSnapshot>,
    diary: DiaryRepository,
    settings: SettingsRepository,
    background: CoroutineContext = EmptyCoroutineContext,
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
    }.flowOn(background)

private const val WEEK_DAYS = 7L
