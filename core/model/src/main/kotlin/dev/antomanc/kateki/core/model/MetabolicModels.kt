package dev.antomanc.kateki.core.model

import java.time.LocalDate

/** One body-weight measurement for a calendar day. */
data class WeightEntry(
    val date: LocalDate,
    val weightKg: Double,
    val timestampMs: Long = 0L,
)

/** One point along the weight chart: raw scale reading and gap-aware EWMA trend. */
data class WeightTrendPoint(
    val date: LocalDate,
    val rawKg: Double,
    val ewmaKg: Double,
)

/** One day's estimated daily expenditure from the adaptive solver. */
data class ExpenditurePoint(
    val date: LocalDate,
    val kcal: Int,
)

/** Explicit diary correction. Absence means automatic classification. */
enum class IntakeReview { COMPLETE, INCOMPLETE, ESTIMATED, FAST }

enum class TdeeConfidence { INSUFFICIENT, PRELIMINARY, CONFIDENT }

/** Logged nutrition totals for a single day, and that day's kcal target. */
data class DayIntake(
    val date: LocalDate,
    val nutrients: RoundedNutrients,
    val targetKcal: Int = 0,
    val complete: Boolean = false,
    val review: IntakeReview? = null,
)

/** Rolling 7-day intake summary; [adherencePct] is the average intake against the days' own targets. */
data class WeeklyIntakeSummary(
    val daysLogged: Int,
    val avgKcal: Int,
    val avgProtein: Int,
    val avgCarbs: Int,
    val avgFat: Int,
    val adherencePct: Int,
    val dailyBars: List<DayIntake>,
) {
    /** The days that count: logged enough to be complete. The nutrient panel averages the same ones. */
    val completeDays: List<LocalDate> get() = dailyBars.filter { it.complete }.map { it.date }
}

/** The check-in's proposal for the average day (never applied without a tap). */
data class TargetProposal(
    val targets: Targets,
    val deltaKcal: Int,
    val estimatedTdee: Int,
)

/** Complete metabolic snapshot computed deterministically from local diary + weight logs. */
data class MetabolicSnapshot(
    val trendPoints: List<WeightTrendPoint>,
    val latestRawKg: Double?,
    val latestEwmaKg: Double?,
    val weeklyWeightDeltaKg: Double?,
    val estimatedTdee: Int?,
    val confidence: TdeeConfidence,
    val validIntakeDays: Int,
    val weighInCount: Int,
    /** Days between the first and the last weigh-in of the window. */
    val weighInSpanDays: Int,
    val weeklySummary: WeeklyIntakeSummary,
    /** The estimate is anchored to the expenditure before a recent phase or diet-break change (`assestamento`). */
    val inTransitionGraceWindow: Boolean = false,
    val diaryWindow: List<DayIntake> = emptyList(),
    val heldTdee: Int? = null,
    val expenditureState: ExpenditureState? = null,
) {
    /** What the check-in needs from this snapshot. */
    fun checkInInputs(): CheckInInputs =
        CheckInInputs(
            estimatedTdee = estimatedTdee,
            trendWeightKg = latestEwmaKg,
            weighInsNeeded = (MetabolicEngine.MIN_WEIGHINS - weighInCount).coerceAtLeast(0),
            daysNeeded =
                maxOf(MetabolicEngine.MIN_INTAKE_DAYS - validIntakeDays, MetabolicEngine.MIN_SPAN_DAYS - weighInSpanDays, 0),
        )
}
