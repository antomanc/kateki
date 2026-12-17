package dev.antomanc.kateki.core.model

import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/** Frozen f0fad14 solver for paired comparisons on already eligible 28-day windows. */
internal object HuberBaseline {
    private const val CONFIDENT_COVERAGE = 0.75
    private const val MAX_MEDIAN_ERROR_KG = 0.5
    private const val FULL_SPAN = 12.0
    private const val FULL_WEIGHTS = 7.0
    private const val ESTIMATE_WEIGHT = 0.5
    private const val MISSING_TO_PRIOR_SD = 2.5
    private const val NOISE_SCALE = 100.0
    private const val MIN_SPAN_CONFIDENT = 10L
    private const val MIN_WEIGHINS_CONFIDENT = 4
    private const val MIN_INTAKE_CONFIDENT = 7
    private const val MIN_TDEE = 1000.0
    private const val MAX_TDEE = 6000.0
    private const val HUBER_DELTA_KG = 0.4
    private const val HUBER_ITERATIONS = 3

    fun solve(
        sample: List<WeightTrendPoint>,
        interval: List<DayIntake>,
        valid: List<DayIntake>,
        referenceKcal: Int,
    ): Pair<Int, TdeeConfidence> {
        val span = interval.size
        val coverage = valid.size.toDouble() / span
        val estimated = valid.count { it.review == IntakeReview.ESTIMATED }
        val mean = valid.map { it.nutrients.kcal }.average()
        // Remove cumulative deviations from mean intake before fitting slope. Unknown days
        // add no deviation. Morning weights include the previous day's energy balance.
        val density = EnergyMath.kcalPerKg(robustFit(sample).first)
        var deviation = 0.0
        val offsets =
            interval.associate { day ->
                val offset = deviation
                if (day.complete) deviation += (day.nutrients.kcal - mean) / density
                day.date to offset
            }
        val (slope, noise) = robustFit(sample.map { it.copy(rawKg = it.rawKg - (offsets[it.date] ?: deviation)) })
        val observed = mean - slope * density
        val reliable =
            span >= MIN_SPAN_CONFIDENT && sample.size >= MIN_WEIGHINS_CONFIDENT &&
                valid.size >= MIN_INTAKE_CONFIDENT && coverage >= CONFIDENT_COVERAGE && estimated * 2 < valid.size &&
                noise < MAX_MEDIAN_ERROR_KG
        val maturity = (span / FULL_SPAN).coerceAtMost(1.0) * (sample.size / FULL_WEIGHTS).coerceAtMost(1.0)
        // Independent gaps add variance to the sum. Divide by span squared for the mean.
        // Clustered gaps are handled separately by the continuity and coverage gates.
        val missingVariance = (span - valid.size) * MISSING_TO_PRIOR_SD * MISSING_TO_PRIOR_SD / (span * span)
        val quality = 1.0 - estimated * ESTIMATE_WEIGHT / valid.size
        val signal = maturity * quality / (1.0 + missingVariance + noise * noise * NOISE_SCALE / span)
        val prior = referenceKcal.coerceIn(MIN_TDEE.toInt(), MAX_TDEE.toInt())
        val estimate = prior + signal * (observed.coerceIn(MIN_TDEE, MAX_TDEE) - prior)
        return estimate.roundToInt() to if (reliable) TdeeConfidence.CONFIDENT else TdeeConfidence.PRELIMINARY
    }

    /**
     * Huber iteratively reweighted least-squares slope (kg/day). Unbiased on steady linear trends
     * (no EWMA warmup lag) while down-weighting single-day water/glycogen spikes (>0.4 kg residual).
     */
    private fun robustFit(points: List<WeightTrendPoint>): Pair<Double, Double> {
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

            val meanX = sumWX / sumW
            val meanY = sumWY / sumW

            var cov = 0.0
            var varX = 0.0
            for (i in xs.indices) {
                val dx = xs[i] - meanX
                cov += weights[i] * dx * (ys[i] - meanY)
                varX += weights[i] * dx * dx
            }

            slope = cov / varX
            intercept = meanY - slope * meanX

            for (i in xs.indices) {
                val residual = abs(ys[i] - (intercept + slope * xs[i]))
                weights[i] = if (residual <= HUBER_DELTA_KG) 1.0 else HUBER_DELTA_KG / residual
            }
        }
        return slope to xs.indices.map { abs(ys[it] - intercept - slope * xs[it]) }.sorted()[xs.size / 2]
    }
}
