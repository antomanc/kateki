package dev.antomanc.kateki.core.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The latest change of intake inside the active phase, and the expenditure known before it. */
data class PhaseGraceAnchor(
    val date: LocalDate,
    val tdeeKcal: Int?,
)

/** Raw inputs required to compute a metabolic snapshot and full coach context. */
data class CoachContextSource(
    val today: LocalDate,
    val daysWindow: Int = CoachSummary.DAYS,
    val mealsByDate: Map<LocalDate, List<Meal>>,
    val weights: List<WeightEntry>,
    val budgets: List<PlanBudget>,
    val dayKinds: Map<LocalDate, DayKind>,
    val plan: PlanSettings,
    val diet: DietPreferences,
    val supplements: List<Supplement>,
    val activePhase: Phase?,
    val pastPhases: List<Phase>,
    val checkInLogs: List<WeeklyCheckInLog>,
)

/**
 * Pure domain builder for metabolic snapshots, nutrient reports, guardrails, and [CoachInput].
 * Shared between the Android app (`TrendViewModel`, `Metabolism.kt`) and the JVM MCP server so
 * both use the same filter. Device-only step data can change the Android estimate.
 */
object CoachContextBuilder {
    const val METABOLIC_WINDOW_DAYS = 84L
    private const val WEEK_DAYS = 7L

    /**
     * The phase's last transition on or before [day] and the expenditure known before it: the
     * phase's starting expenditure for its start, else the latest check-in's estimate up to that
     * day. After a short break (at most [MetabolicEngine.GRACE_WINDOW_DAYS] days), prefers the
     * expenditure logged before the break started so transient water shifts do not skew the anchor.
     */
    fun graceAnchor(
        phase: Phase,
        logs: List<WeeklyCheckInLog>,
        day: LocalDate,
    ): PhaseGraceAnchor? {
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
        return PhaseGraceAnchor(date, before)
    }

    /** Computes [MetabolicSnapshot] with up to 84 days of history ending on [source.today] (excluding future pre-logged days). */
    fun metabolicSnapshot(source: CoachContextSource): MetabolicSnapshot {
        val day = source.today
        val from = day.minusDays(METABOLIC_WINDOW_DAYS)
        val pastWeights = source.weights.filter { !it.date.isAfter(day) }.sortedBy { it.date }
        val intakes = mutableMapOf<LocalDate, RoundedNutrients>()
        val targetKcalOn = mutableMapOf<LocalDate, Int>()
        var cursor = from
        while (!cursor.isAfter(day)) {
            val dayMeals = source.mealsByDate[cursor].orEmpty()
            val target = PlanBudget.on(source.budgets, cursor).on(cursor, source.dayKinds[cursor]).targets
            targetKcalOn[cursor] = target.kcal
            if (dayMeals.any { it.status == MealStatus.READY }) {
                intakes[cursor] = NutritionCalculator.summary(dayMeals, target).consumed
            }
            cursor = cursor.plusDays(1)
        }
        val grace = source.activePhase?.let { graceAnchor(it, source.checkInLogs, day) }
        val reference =
            EnergyMath.estimatedTdee(source.plan.profile, pastWeights.lastOrNull()?.weightKg, day.year)
                ?: PlanBudget.on(source.budgets, day).average.kcal
        return MetabolicEngine.analyze(
            day,
            pastWeights,
            intakes,
            { d ->
                targetKcalOn[d] ?: PlanBudget
                    .on(source.budgets, d)
                    .on(d, source.dayKinds[d])
                    .targets.kcal
            },
            reference,
            grace?.date,
            grace?.tdeeKcal,
            source.plan.intakeReviews,
            MetabolicSignals(source.plan.profile.bodyFatPct),
        )
    }

    /** Builds the complete [CoachInput] (daily window up to [source.today], adaptive expenditure, nutrients, guardrails). */
    fun build(source: CoachContextSource): CoachInput {
        val day = source.today
        val window = source.daysWindow.coerceAtLeast(1)
        val from = day.minusDays(window - 1L)
        val weightByDate = source.weights.filter { !it.date.isAfter(day) }.associate { it.date to it.weightKg }
        val days =
            generateSequence(from) { it.plusDays(1) }
                .takeWhile { !it.isAfter(day) }
                .map { date ->
                    val targets = PlanBudget.on(source.budgets, date).on(date, source.dayKinds[date])
                    CoachDay(date, source.mealsByDate[date].orEmpty(), targets.targets, targets.kind, weightByDate[date])
                }.toList()
        val snapshot = metabolicSnapshot(source)
        val weekFrom = day.minusDays(WEEK_DAYS)
        val completeMeals =
            snapshot.weeklySummary.completeDays
                .filter { !it.isBefore(weekFrom) && !it.isAfter(day) }
                .associateWith { source.mealsByDate[it].orEmpty() }
        val nutrients =
            NutrientPanel.report(
                days = completeMeals,
                supplements = source.supplements,
                profile = source.plan.profile,
                diet = source.diet.profile,
                today = day,
                weightKg = snapshot.latestEwmaKg,
            )
        val guardrails =
            Guardrails.evaluate(
                GuardrailInputs(
                    today = day,
                    phase = source.activePhase,
                    profile = source.plan.profile,
                    targets = PlanBudget.on(source.budgets, day).average,
                    trendWeightKg = snapshot.latestEwmaKg,
                    estimatedTdeeKcal = snapshot.estimatedTdee,
                    recentRatePct = PhaseEngine.recentRatePct(snapshot.trendPoints),
                    checkInLogs = source.checkInLogs,
                    dismissed = source.plan.dismissedGuardrails,
                ),
            )
        return CoachInput(
            days = days,
            plan = source.plan,
            diet = source.diet,
            snapshot = snapshot,
            nutrients = nutrients,
            supplements = source.supplements,
            activePhase = source.activePhase,
            pastPhases = source.pastPhases,
            checkInLogs = source.checkInLogs,
            guardrails = guardrails,
        )
    }
}
