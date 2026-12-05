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
 * - **Adaptive TDEE:** energy-balance solver over a 14–28 day window using `7700 kcal/kg`, automatically excluding
 *   clearly incomplete intake days (`< 40%` of target or `< 500 kcal`).
 * - **Weekly Check-in:** computes a conservative target proposal (max ±250 kcal step) only when a goal
 *   mode is set and the change is meaningful (`>= 30 kcal`).
 *
 * Intake counts only finished days: today is still being logged, so it would drag the average down.
 * Today's weigh-in does count.
 */
object MetabolicEngine {
    private const val EWMA_HALF_LIFE_DAYS = 6.0
    private const val KCAL_PER_KG = 7700.0
    private const val WINDOW_DAYS = 28L
    private const val RECENT_DAYS = 14L
    private const val RECENT_WEIGHT = 1.0
    private const val OLDER_WEIGHT = 0.65
    private const val WEEK_DAYS = 7
    private const val MIN_SPAN_PRELIMINARY = 7L
    private const val MIN_SPAN_CONFIDENT = 10L
    private const val MIN_WEIGHINS_PRELIMINARY = 3
    private const val MIN_WEIGHINS_CONFIDENT = 4
    private const val MIN_INTAKE_PRELIMINARY = 5
    private const val MIN_INTAKE_CONFIDENT = 7
    private const val INCOMPLETE_DAY_RATIO = 0.40
    private const val INCOMPLETE_DAY_FLOOR_KCAL = 500
    private const val MIN_TDEE = 1000.0
    private const val MAX_TDEE = 6000.0
    private const val PRELIMINARY_BLEND = 0.55
    private const val MAX_WEEKLY_STEP_KCAL = 250
    private const val MIN_PROPOSAL_DELTA_KCAL = 30
    private const val MIN_TARGET_KCAL = 1200
    private const val MAX_TARGET_KCAL = 5500
    private const val KCAL_ROUND_STEP = 10
    private const val MIN_PROTEIN_G = 60
    private const val MAX_PROTEIN_G = 300
    private const val MIN_FAT_G_PER_KG = 0.6
    private const val MIN_FAT_G = 40
    private const val DEFAULT_CARB_SHARE = 0.65
    private const val KCAL_PER_G_PROTEIN = 4.0
    private const val KCAL_PER_G_CARB = 4.0
    private const val KCAL_PER_G_FAT = 9.0
    private const val PERCENT_SCALE = 100.0
    private const val HUBER_DELTA_KG = 0.4
    private const val HUBER_ITERATIONS = 3
    private const val MIN_VARIANCE = 1e-6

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

    /** Produces the full metabolic snapshot for [today] from weight logs and daily intakes. */
    fun analyze(
        today: LocalDate,
        weights: List<WeightEntry>,
        intakes: Map<LocalDate, RoundedNutrients>,
        settings: UserSettings,
    ): MetabolicSnapshot {
        val trend = computeEwma(weights)
        val windowStart = today.minusDays(WINDOW_DAYS)
        val windowTrend = trend.filter { !it.date.isBefore(windowStart) && !it.date.isAfter(today) }
        val minValidKcal = max(INCOMPLETE_DAY_FLOOR_KCAL, (settings.targets.kcal * INCOMPLETE_DAY_RATIO).roundToInt())

        val lastFullDay = today.minusDays(1)
        val validIntakes =
            intakes
                .filter { (date, nutrients) ->
                    !date.isBefore(windowStart) && !date.isAfter(lastFullDay) && nutrients.kcal >= minValidKcal
                }
        val weekly = computeWeeklySummary(lastFullDay, intakes, settings.targets.kcal, minValidKcal)
        val latest = trend.lastOrNull()
        val weeklyDelta = computeWeeklyWeightDelta(trend)
        val (tdee, confidence) = estimateTdee(today, windowTrend, validIntakes, settings.targets.kcal)
        val proposal =
            if (settings.goal.mode != null && tdee != null && latest != null) {
                proposeTargets(tdee, latest.ewmaKg, settings.targets, settings.goal)
            } else {
                null
            }

        return MetabolicSnapshot(
            trendPoints = windowTrend,
            latestRawKg = latest?.rawKg,
            latestEwmaKg = latest?.ewmaKg,
            weeklyWeightDeltaKg = weeklyDelta,
            estimatedTdee = tdee,
            confidence = confidence,
            validIntakeDays = validIntakes.size,
            weighInCount = windowTrend.size,
            weeklySummary = weekly,
            proposal = proposal,
        )
    }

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
        if (windowTrend.size < MIN_WEIGHINS_PRELIMINARY || validIntakes.size < MIN_INTAKE_PRELIMINARY) {
            return null to TdeeConfidence.INSUFFICIENT
        }
        val first = windowTrend.first()
        val last = windowTrend.last()
        val spanDays = ChronoUnit.DAYS.between(first.date, last.date)
        if (spanDays < MIN_SPAN_PRELIMINARY) return null to TdeeConfidence.INSUFFICIENT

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
        val dailyEnergyDelta = dailySlopeKg * KCAL_PER_KG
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
        targetKcal: Int,
        minValidKcal: Int,
    ): WeeklyIntakeSummary {
        val bars =
            (WEEK_DAYS - 1 downTo 0).map { offset ->
                val day = lastDay.minusDays(offset.toLong())
                DayIntake(day, intakes[day] ?: RoundedNutrients.ZERO)
            }
        val valid = bars.filter { it.nutrients.kcal >= minValidKcal }
        if (valid.isEmpty()) {
            return WeeklyIntakeSummary(0, 0, 0, 0, 0, 0, bars)
        }
        val avgKcal = valid.map { it.nutrients.kcal }.average().roundToInt()
        val avgProtein = valid.map { it.nutrients.protein }.average().roundToInt()
        val avgCarbs = valid.map { it.nutrients.carbs }.average().roundToInt()
        val avgFat = valid.map { it.nutrients.fat }.average().roundToInt()
        val adherence =
            if (targetKcal > 0) {
                ((avgKcal.toDouble() / targetKcal.toDouble()) * PERCENT_SCALE).roundToInt()
            } else {
                0
            }
        return WeeklyIntakeSummary(valid.size, avgKcal, avgProtein, avgCarbs, avgFat, adherence, bars)
    }

    private fun proposeTargets(
        estimatedTdee: Int,
        latestEwmaKg: Double,
        current: Targets,
        goal: WeightGoal,
    ): TargetProposal? {
        val signedRate =
            when (goal.mode) {
                null -> return null
                GoalMode.CUT -> -abs(goal.weeklyRateKg.takeIf { it != 0.0 } ?: WeightGoal.DEFAULT_CUT_RATE_KG)
                GoalMode.MAINTAIN -> 0.0
                GoalMode.BULK -> abs(goal.weeklyRateKg.takeIf { it != 0.0 } ?: WeightGoal.DEFAULT_BULK_RATE_KG)
            }
        val dailyAdjustment = (signedRate * KCAL_PER_KG) / WEEK_DAYS.toDouble()
        val rawGoalKcal = (estimatedTdee + dailyAdjustment).roundToInt().coerceIn(MIN_TARGET_KCAL, MAX_TARGET_KCAL)
        val steppedKcal =
            rawGoalKcal.coerceIn(
                (current.kcal - MAX_WEEKLY_STEP_KCAL).coerceAtLeast(MIN_TARGET_KCAL),
                (current.kcal + MAX_WEEKLY_STEP_KCAL).coerceAtMost(MAX_TARGET_KCAL),
            )
        val roundedKcal = ((steppedKcal + KCAL_ROUND_STEP / 2) / KCAL_ROUND_STEP) * KCAL_ROUND_STEP
        val delta = roundedKcal - current.kcal
        if (abs(delta) < MIN_PROPOSAL_DELTA_KCAL) return null

        val protein = (latestEwmaKg * goal.proteinPerKg).roundToInt().coerceIn(MIN_PROTEIN_G, MAX_PROTEIN_G)
        val nonProteinKcal = (roundedKcal - protein * KCAL_PER_G_PROTEIN).coerceAtLeast(0.0)
        val currentCarbKcal = current.carbs * KCAL_PER_G_CARB
        val currentFatKcal = current.fat * KCAL_PER_G_FAT
        val currentNonProtein = currentCarbKcal + currentFatKcal
        val carbShare = if (currentNonProtein > 0.0) currentCarbKcal / currentNonProtein else DEFAULT_CARB_SHARE

        val minFat = max(MIN_FAT_G, (latestEwmaKg * MIN_FAT_G_PER_KG).roundToInt())
        val rawFat = ((nonProteinKcal * (1.0 - carbShare)) / KCAL_PER_G_FAT).roundToInt()
        val fat = rawFat.coerceAtLeast(minFat)
        val remainingForCarbs = (nonProteinKcal - fat * KCAL_PER_G_FAT).coerceAtLeast(0.0)
        val carbs = (remainingForCarbs / KCAL_PER_G_CARB).roundToInt()

        return TargetProposal(
            targets = Targets(kcal = roundedKcal, protein = protein, carbs = carbs, fat = fat),
            deltaKcal = delta,
            estimatedTdee = estimatedTdee,
        )
    }
}
