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
 * - **Adaptive TDEE:** energy-balance solver over a 14–28 day window using `7700 kcal/kg` when losing and
 *   `5500 kcal/kg` when gaining, automatically excluding clearly incomplete intake days (`< 40%` of target or `< 500 kcal`).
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
    private const val RECENT_DAYS = 14L
    private const val RECENT_WEIGHT = 1.0
    private const val OLDER_WEIGHT = 0.65
    private const val WEEK_DAYS = 7

    /** The least data for a first (preliminary) estimate. */
    const val MIN_SPAN_DAYS = 7
    const val MIN_WEIGHINS = 3
    const val MIN_INTAKE_DAYS = 5
    private const val MIN_SPAN_CONFIDENT = 10L
    private const val MIN_WEIGHINS_CONFIDENT = 4
    private const val MIN_INTAKE_CONFIDENT = 7
    private const val INCOMPLETE_DAY_RATIO = 0.40
    private const val INCOMPLETE_DAY_FLOOR_KCAL = 500
    private const val MIN_TDEE = 1000.0
    private const val MAX_TDEE = 6000.0
    private const val PRELIMINARY_BLEND = 0.55
    private const val PERCENT_SCALE = 100.0
    private const val HUBER_DELTA_KG = 0.4
    private const val HUBER_ITERATIONS = 3
    private const val MIN_VARIANCE = 1e-6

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
    ): MetabolicSnapshot {
        val trend = computeEwma(weights)
        val windowStart = today.minusDays(WINDOW_DAYS)
        val windowTrend = trend.filter { !it.date.isBefore(windowStart) && !it.date.isAfter(today) }
        val minValidKcal = { date: LocalDate ->
            max(INCOMPLETE_DAY_FLOOR_KCAL, (targetKcalOn(date) * INCOMPLETE_DAY_RATIO).roundToInt())
        }

        val lastFullDay = today.minusDays(1)
        val validIntakes =
            intakes
                .filter { (date, nutrients) ->
                    !date.isBefore(windowStart) && !date.isAfter(lastFullDay) && nutrients.kcal >= minValidKcal(date)
                }
        val weekly = computeWeeklySummary(lastFullDay, intakes, targetKcalOn, minValidKcal)
        val latest = trend.lastOrNull()
        val (solved, confidence) = estimateTdee(today, windowTrend, validIntakes, referenceKcal)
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
            validIntakeDays = validIntakes.size,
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

    private fun estimateTdee(
        today: LocalDate,
        windowTrend: List<WeightTrendPoint>,
        validIntakes: Map<LocalDate, RoundedNutrients>,
        referenceKcal: Int,
    ): Pair<Int?, TdeeConfidence> {
        if (windowTrend.size < MIN_WEIGHINS || validIntakes.size < MIN_INTAKE_DAYS) {
            return null to TdeeConfidence.INSUFFICIENT
        }
        val first = windowTrend.first()
        val last = windowTrend.last()
        val spanDays = ChronoUnit.DAYS.between(first.date, last.date)
        if (spanDays < MIN_SPAN_DAYS) return null to TdeeConfidence.INSUFFICIENT

        val confidence =
            if (spanDays >= MIN_SPAN_CONFIDENT &&
                windowTrend.size >= MIN_WEIGHINS_CONFIDENT &&
                validIntakes.size >= MIN_INTAKE_CONFIDENT
            ) {
                TdeeConfidence.CONFIDENT
            } else {
                TdeeConfidence.PRELIMINARY
            }

        val recentCutoff = today.minusDays(RECENT_DAYS)
        var weightedSum = 0.0
        var weightTotal = 0.0
        validIntakes.forEach { (date, nutrients) ->
            val w = if (!date.isBefore(recentCutoff)) RECENT_WEIGHT else OLDER_WEIGHT
            weightedSum += nutrients.kcal * w
            weightTotal += w
        }
        if (weightTotal <= 0.0) return null to TdeeConfidence.INSUFFICIENT

        val avgIntake = weightedSum / weightTotal
        val dailySlopeKg = robustDailySlopeKg(windowTrend)
        val dailyEnergyDelta = dailySlopeKg * EnergyMath.kcalPerKg(dailySlopeKg)
        val observed = (avgIntake - dailyEnergyDelta).coerceIn(MIN_TDEE, MAX_TDEE)
        val smoothed =
            if (confidence == TdeeConfidence.PRELIMINARY) {
                PRELIMINARY_BLEND * observed + (1.0 - PRELIMINARY_BLEND) * referenceKcal
            } else {
                observed
            }
        return smoothed.roundToInt() to confidence
    }

    /**
     * Huber iteratively reweighted least-squares slope (kg/day). Unbiased on steady linear trends
     * (no EWMA warmup lag) while down-weighting single-day water/glycogen spikes (>0.4 kg residual).
     */
    private fun robustDailySlopeKg(points: List<WeightTrendPoint>): Double {
        val origin = points.first().date
        val xs = DoubleArray(points.size) { ChronoUnit.DAYS.between(origin, points[it].date).toDouble() }
        val ys = DoubleArray(points.size) { points[it].rawKg }
        val weights = DoubleArray(points.size) { 1.0 }
        var slope = 0.0
        var intercept = ys[0]

        repeat(HUBER_ITERATIONS) {
            var sumW = 0.0
            var sumWX = 0.0
            var sumWY = 0.0
            for (i in xs.indices) {
                sumW += weights[i]
                sumWX += weights[i] * xs[i]
                sumWY += weights[i] * ys[i]
            }
            if (sumW <= MIN_VARIANCE) return slope
            val meanX = sumWX / sumW
            val meanY = sumWY / sumW

            var cov = 0.0
            var varX = 0.0
            for (i in xs.indices) {
                val dx = xs[i] - meanX
                cov += weights[i] * dx * (ys[i] - meanY)
                varX += weights[i] * dx * dx
            }
            if (varX <= MIN_VARIANCE) return 0.0
            slope = cov / varX
            intercept = meanY - slope * meanX

            for (i in xs.indices) {
                val residual = abs(ys[i] - (intercept + slope * xs[i]))
                weights[i] = if (residual <= HUBER_DELTA_KG) 1.0 else HUBER_DELTA_KG / residual
            }
        }
        return slope
    }

    private fun computeWeeklySummary(
        lastDay: LocalDate,
        intakes: Map<LocalDate, RoundedNutrients>,
        targetKcalOn: (LocalDate) -> Int,
        minValidKcal: (LocalDate) -> Int,
    ): WeeklyIntakeSummary {
        val bars =
            (WEEK_DAYS - 1 downTo 0).map { offset ->
                val day = lastDay.minusDays(offset.toLong())
                val nutrients = intakes[day] ?: RoundedNutrients.ZERO
                DayIntake(day, nutrients, targetKcalOn(day), complete = nutrients.kcal >= minValidKcal(day))
            }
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
