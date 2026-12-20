package dev.antomanc.kateki.core.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure deterministic EWMA weight trend and Adaptive TDEE solver (Issue #1).
 *
 * - **EWMA Trend:** gap-aware exponential moving average with a 6-day half-life (`alpha = 1 - exp(-ln(2) * dt / 6)`),
 *   filtering water/glycogen fluctuations while staying responsive when weigh-ins are missed.
 * - **Adaptive TDEE:** three-state extended Kalman filter over paired daily intake and weigh-ins.
 * - **Transition grace window:** for 10 days after a phase change or a diet break starting or ending, the estimate
 *   stays anchored to the expenditure before it, so the glycogen and water shift is not read as metabolism.
 * The weekly check-in that turns the estimate into a proposal lives in [CheckIns].
 *
 * Intake counts only finished days: today is still being logged, so it would drag the average down.
 * Today's weigh-in does count.
 */
object MetabolicEngine {
    private const val EWMA_HALF_LIFE_DAYS = 6.0
    private const val WINDOW_DAYS = 28L
    private const val WEEK_DAYS = 7
    private const val MAX_WEIGHT_AGE = 3L
    private const val MIN_WEEK_LOGS = 4
    private const val MIN_COVERAGE = 0.60
    private const val CONFIDENT_COVERAGE = 0.75
    private const val CONFIDENT_SD = 250.0

    /** The least data for a first (preliminary) estimate. */
    const val MIN_SPAN_DAYS = 7
    const val MIN_WEIGHINS = 3
    const val MIN_INTAKE_DAYS = 5
    private const val MIN_SPAN_CONFIDENT = 10L
    private const val MIN_WEIGHINS_CONFIDENT = 4
    private const val MIN_INTAKE_CONFIDENT = 7
    private const val INCOMPLETE_DAY_RATIO = 0.60
    private const val INCOMPLETE_DAY_FLOOR_KCAL = 500
    private const val PERCENT_SCALE = 100.0

    /** Days after a transition during which the estimate leans on the expenditure before it. */
    const val GRACE_WINDOW_DAYS = 10

    /** The solved estimate's share at the window's last day; it grows linearly from zero. */
    private const val GRACE_MAX_SHARE = 0.35

    /** Computes the gap-aware EWMA weight trend series ordered by date ascending. */
    fun computeEwma(weights: List<WeightEntry>): List<WeightTrendPoint> {
        if (weights.isEmpty()) return emptyList()
        val deduped =
            weights
                .filter { it.weightKg > 0.0 && it.weightKg.isFinite() }
                .groupBy { it.date }
                .values
                .map { sameDay -> sameDay.maxBy { it.timestampMs } }
                .sortedBy { it.date }
        if (deduped.isEmpty()) return emptyList()

        val lambda = ln(2.0) / EWMA_HALF_LIFE_DAYS
        val out = ArrayList<WeightTrendPoint>(deduped.size)
        var ewma = deduped.first().weightKg
        var prevDate = deduped.first().date
        out += WeightTrendPoint(prevDate, deduped.first().weightKg, ewma)

        for (index in 1 until deduped.size) {
            val entry = deduped[index]
            val dt =
                ChronoUnit.DAYS
                    .between(prevDate, entry.date)
                    .coerceAtLeast(1L)
                    .toDouble()
            val alpha = 1.0 - exp(-lambda * dt)
            ewma += alpha * (entry.weightKg - ewma)
            out += WeightTrendPoint(entry.date, entry.weightKg, ewma)
            prevDate = entry.date
        }
        return out
    }

    /**
     * Produces the full metabolic snapshot for [today] from weight logs and daily intakes.
     * [targetKcalOn] is each day's own target (it decides which days are too incomplete to count);
     * [referenceKcal] anchors a preliminary estimate (the profile's estimate, or the plan's kcal).
     * With [lastPhaseTransition] less than [GRACE_WINDOW_DAYS] days ago and [preTransitionTdee]
     * known, the estimate is blended toward [preTransitionTdee] ([graceShare]).
     */
    fun analyze(
        today: LocalDate,
        weights: List<WeightEntry>,
        intakes: Map<LocalDate, RoundedNutrients>,
        targetKcalOn: (LocalDate) -> Int,
        referenceKcal: Int,
        lastPhaseTransition: LocalDate? = null,
        preTransitionTdee: Int? = null,
        reviews: Map<String, IntakeReview> = emptyMap(),
        signals: MetabolicSignals = MetabolicSignals(),
    ): MetabolicSnapshot {
        val trend = computeEwma(weights.filter { it.date <= today })
        val windowStart = today.minusDays(WINDOW_DAYS)
        val windowTrend = trend.filter { it.date >= windowStart }
        val history = intakeHistory(today, intakes, targetKcalOn, reviews)
        val days = history.takeLast(WINDOW_DAYS.toInt())
        val weekly = computeWeeklySummary(days.takeLast(WEEK_DAYS))
        val latest = trend.lastOrNull()
        val readings = trend.filter { it.date >= history.first().date }
        val segment = uninterruptedWeights(readings, history)
        val restart = segment.firstOrNull()?.date?.takeIf { segment.size < readings.size && it > windowStart }
        val prior = restart?.let { lastEstimate(it, readings, history, referenceKcal, signals) } ?: referenceKcal
        val (state, confidence) = estimateTdee(today, segment, history, prior, signals)
        val solved = state?.expenditureKcal
        val held = if (solved == null) lastEstimate(today, readings, history, referenceKcal, signals) else null
        val share = lastPhaseTransition?.let { graceShare(ChronoUnit.DAYS.between(it, today)) }
        val anchor = preTransitionTdee.takeIf { share != null }
        val tdee =
            if (solved != null && share != null && anchor != null) {
                (anchor * (1.0 - share) + solved * share).roundToInt()
            } else {
                solved
            }
        val span = windowTrend.firstOrNull()?.let { ChronoUnit.DAYS.between(it.date, windowTrend.last().date).toInt() } ?: 0

        return MetabolicSnapshot(
            trendPoints = windowTrend,
            latestRawKg = latest?.rawKg,
            latestEwmaKg = latest?.ewmaKg,
            weeklyWeightDeltaKg = computeWeeklyWeightDelta(trend),
            estimatedTdee = tdee,
            confidence = confidence,
            validIntakeDays = days.count { it.complete },
            diaryWindow = days,
            heldTdee = held,
            expenditureState = state,
            weighInCount = windowTrend.size,
            weighInSpanDays = span,
            weeklySummary = weekly,
            inTransitionGraceWindow = anchor != null,
        )
    }

    /**
     * The solved estimate's weight [daysSinceTransition] days into the grace window: zero on the
     * day of the transition, 0.35 on its last day; null outside the window.
     */
    fun graceShare(daysSinceTransition: Long): Double? =
        if (daysSinceTransition in 0 until GRACE_WINDOW_DAYS) daysSinceTransition / GRACE_WINDOW_DAYS.toDouble() * GRACE_MAX_SHARE else null

    private fun computeWeeklyWeightDelta(trend: List<WeightTrendPoint>): Double? {
        if (trend.size < 2) return null
        val latest = trend.last()
        val targetDate = latest.date.minusDays(WEEK_DAYS.toLong())
        val anchor =
            trend
                .minByOrNull { abs(ChronoUnit.DAYS.between(it.date, targetDate)) }
                ?.takeIf { it.date.isBefore(latest.date) }
                ?: return null
        val span = ChronoUnit.DAYS.between(anchor.date, latest.date).coerceAtLeast(1L)
        return (latest.ewmaKg - anchor.ewmaKg) * (WEEK_DAYS.toDouble() / span.toDouble())
    }

    // Replay weigh-in dates for the paused display or the prior after a logging gap.
    private fun lastEstimate(
        today: LocalDate,
        trend: List<WeightTrendPoint>,
        history: List<DayIntake>,
        reference: Int,
        signals: MetabolicSignals,
    ): Int? =
        trend
            .asReversed()
            .asSequence()
            .filter { it.date < today && it.date >= history.first().date.plusDays(WINDOW_DAYS) }
            .mapNotNull { point ->
                val from = history.first().date
                val earlier = history.filter { it.date < point.date }
                estimateTdee(
                    point.date,
                    uninterruptedWeights(trend.filter { it.date in from..point.date }, earlier),
                    earlier,
                    reference,
                    signals,
                ).first?.expenditureKcal
            }.firstOrNull()

    private fun uninterruptedWeights(points: List<WeightTrendPoint>, days: List<DayIntake>): List<WeightTrendPoint> {
        // Never fit across an extended interruption in either diary or scale data.
        val gap =
            days
                .windowed(WEEK_DAYS)
                .lastOrNull { week -> week.none { it.complete } }
                ?.last()
                ?.date
        val weightGap =
            points
                .zipWithNext()
                .lastOrNull { (a, b) -> b.date > a.date.plusDays(WEEK_DAYS.toLong()) }
                ?.first
                ?.date
        val start = listOfNotNull(gap, weightGap).maxOrNull()
        return points.filter { start == null || it.date > start }
    }

    private fun estimateTdee(
        today: LocalDate,
        points: List<WeightTrendPoint>,
        days: List<DayIntake>,
        referenceKcal: Int,
        signals: MetabolicSignals,
    ): Pair<ExpenditureState?, TdeeConfidence> {
        val missing = null to TdeeConfidence.INSUFFICIENT
        val last = points.lastOrNull()?.date ?: return missing
        if (last < today.minusDays(MAX_WEIGHT_AGE) || days.takeLast(WEEK_DAYS).count { it.complete } < MIN_WEEK_LOGS) return missing
        val cutoff = today.minusDays(WINDOW_DAYS)
        val recent = points.filter { it.date >= cutoff }
        val first = recent.firstOrNull()?.date ?: last
        val interval = days.filter { it.date >= first && it.date < last }
        val valid = interval.filter { it.complete }
        val coverage = valid.size.toDouble() / interval.size.coerceAtLeast(1)
        val enoughWeights = recent.size >= MIN_WEIGHINS && interval.size >= MIN_SPAN_DAYS
        if (!enoughWeights || valid.size < MIN_INTAKE_DAYS || coverage < MIN_COVERAGE) return missing

        val paired = days.filter { it.date >= points.first().date && it.date < last }
        val state = ExpenditureFilter.fit(paired, points, referenceKcal, signals)
        return state to confidence(state, interval.size, recent.size, valid, coverage)
    }

    private fun confidence(
        state: ExpenditureState,
        span: Int,
        readings: Int,
        valid: List<DayIntake>,
        coverage: Double,
    ): TdeeConfidence {
        val dense = span >= MIN_SPAN_CONFIDENT && readings >= MIN_WEIGHINS_CONFIDENT && valid.size >= MIN_INTAKE_CONFIDENT
        val measured = valid.count { it.review == IntakeReview.ESTIMATED } * 2 < valid.size
        val reliable = dense && measured && coverage >= CONFIDENT_COVERAGE && state.modelSdKcal < CONFIDENT_SD
        return if (reliable) TdeeConfidence.CONFIDENT else TdeeConfidence.PRELIMINARY
    }

    fun completeDay(kcal: Int, target: Int, decision: IntakeReview?): Boolean {
        val review = decision?.takeIf { (it == IntakeReview.FAST) == (kcal == 0) }
        return when (review) {
            IntakeReview.FAST, IntakeReview.COMPLETE, IntakeReview.ESTIMATED -> true
            IntakeReview.INCOMPLETE -> false
            null -> kcal >= max(INCOMPLETE_DAY_FLOOR_KCAL, (target * INCOMPLETE_DAY_RATIO).roundToInt())
        }
    }

    private fun intakeHistory(
        today: LocalDate,
        intakes: Map<LocalDate, RoundedNutrients>,
        targetKcalOn: (LocalDate) -> Int,
        reviews: Map<String, IntakeReview>,
    ): List<DayIntake> =
        (CoachContextBuilder.METABOLIC_WINDOW_DAYS downTo 1L).map { offset ->
            val date = today.minusDays(offset)
            val nutrients = intakes[date] ?: RoundedNutrients.ZERO
            val target = targetKcalOn(date)
            val review = reviews[date.toString()]?.takeIf { (it == IntakeReview.FAST) == (nutrients.kcal == 0) }
            val complete = completeDay(nutrients.kcal, target, review)
            DayIntake(date, nutrients, target, complete, review)
        }

    private fun computeWeeklySummary(bars: List<DayIntake>): WeeklyIntakeSummary {
        val valid = bars.filter { it.complete }
        if (valid.isEmpty()) {
            return WeeklyIntakeSummary(0, 0, 0, 0, 0, 0, bars)
        }
        val avgKcal = valid.map { it.nutrients.kcal }.average().roundToInt()
        val avgProtein = valid.map { it.nutrients.protein }.average().roundToInt()
        val avgCarbs = valid.map { it.nutrients.carbs }.average().roundToInt()
        val avgFat = valid.map { it.nutrients.fat }.average().roundToInt()
        val avgTarget = valid.map { it.targetKcal }.average()
        val adherence = if (avgTarget > 0) ((avgKcal / avgTarget) * PERCENT_SCALE).roundToInt() else 0
        return WeeklyIntakeSummary(valid.size, avgKcal, avgProtein, avgCarbs, avgFat, adherence, bars)
    }
}
