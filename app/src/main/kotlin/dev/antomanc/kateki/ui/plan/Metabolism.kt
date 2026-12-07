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
import dev.antomanc.kateki.core.model.PlanBudget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate

/** How far back the trend and the expenditure estimate look. */
private const val WINDOW_DAYS = 28L

/**
 * The weight trend, the expenditure estimate and the last week for [day], each day measured
 * against its own target. A preliminary estimate leans on the profile's, else on the plan's kcal.
 */
fun metabolicSnapshots(
    day: LocalDate,
    weights: WeightRepository,
    diary: DiaryRepository,
    plan: PlanRepository,
    settings: SettingsRepository,
): Flow<MetabolicSnapshot> {
    val from = day.minusDays(WINDOW_DAYS)
    return combine(
        weights.weights,
        diary.mealsInRange(from, day),
        plan.targetKcalIn(from, day),
        plan.budgets,
        settings.settings,
    ) { entries, meals, targetKcalOn, budgets, current ->
        val intakes = meals.mapValues { (_, dayMeals) -> NutritionCalculator.consumed(dayMeals) }
        val reference =
            EnergyMath.estimatedTdee(current.plan.profile, entries.lastOrNull()?.weightKg, day.year)
                ?: PlanBudget.on(budgets, day).average.kcal
        MetabolicEngine.analyze(day, entries, intakes, targetKcalOn, reference)
    }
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
