package dev.antomanc.kateki.core.model

import java.time.LocalDate

/** One body-weight measurement for a calendar day. */
data class WeightEntry(
    val date: LocalDate,
    val weightKg: Double,
    val timestampMs: Long = 0L,
)

/** Which way the weight should go; the weekly check-in proposes targets for it. */
enum class GoalMode { CUT, MAINTAIN, BULK }

/**
 * The weight goal behind the weekly check-in. With no [mode] the trend and TDEE still show,
 * but no target change is ever proposed. [weeklyRateKg] is signed: negative for a cut
 * (e.g. `-0.4`), `0.0` to maintain, positive for a bulk.
 */
data class WeightGoal(
    val mode: GoalMode? = null,
    val weeklyRateKg: Double = 0.0,
    val proteinPerKg: Double = DEFAULT_PROTEIN_PER_KG,
) {
    companion object {
        const val DEFAULT_PROTEIN_PER_KG = 1.8
        const val DEFAULT_CUT_RATE_KG = -0.4
        const val DEFAULT_BULK_RATE_KG = 0.25
    }
}

/** One point along the weight chart: raw scale reading and gap-aware EWMA trend. */
data class WeightTrendPoint(
    val date: LocalDate,
    val rawKg: Double,
    val ewmaKg: Double,
)

/** How much weight and intake data backs the estimated TDEE. */
enum class TdeeConfidence { INSUFFICIENT, PRELIMINARY, CONFIDENT }

/** Logged nutrition totals for a single day. */
data class DayIntake(
    val date: LocalDate,
    val nutrients: RoundedNutrients,
)

/** Rolling 7-day intake summary shown in the Trend sheet. */
data class WeeklyIntakeSummary(
    val daysLogged: Int,
    val avgKcal: Int,
    val avgProtein: Int,
    val avgCarbs: Int,
    val avgFat: Int,
    val adherencePct: Int,
    val dailyBars: List<DayIntake>,
)

/** One-tap weekly target update proposed by the Adaptive TDEE engine (never applied silently). */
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
    val weeklySummary: WeeklyIntakeSummary,
    val proposal: TargetProposal?,
)
