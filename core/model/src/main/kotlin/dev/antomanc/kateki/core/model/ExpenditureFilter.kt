package dev.antomanc.kateki.core.model

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Optional observations. Steps stay on the device and are never required for a fit. */
data class MetabolicSignals(
    val bodyFatPct: Double? = null,
    val steps: Map<LocalDate, Long> = emptyMap(),
)

data class ExpenditureState(
    val tissueKg: Double,
    val transientKg: Double,
    val expenditureKcal: Int,
    val modelSdKcal: Double,
    val stepAdjustmentKcal: Int,
    val densityKcalPerKg: Double,
    val series: List<ExpenditurePoint> = emptyList(),
)

internal object TissueEnergy {
    private const val FORBES = 10.4
    private const val LEAN = 1800.0
    private const val FAT = 9400.0
    private const val PERCENT = 100.0

    /** Local Forbes partition at the current latent mass, conditional on the supplied fat percentage. */
    fun density(kg: Double, bodyFatPct: Double?, balance: Double): Double {
        val pct = bodyFatPct?.takeIf { it in BodyProfile.BODY_FAT_RANGE_PCT } ?: return EnergyMath.kcalPerKg(balance)
        val fat = kg * pct / PERCENT
        return (FAT * fat + LEAN * FORBES) / (fat + FORBES)
    }
}

/** Daily EKF. The symmetric covariance is stored as its six distinct entries, in kg and kcal/day. */
internal class ExpenditureFilter(
    initialKg: Double,
    reference: Int,
    private val signals: MetabolicSignals,
    private val waterSd: Double,
) {
    private var tissue = initialKg
    private var burn = reference.toDouble().coerceIn(MIN_BURN, MAX_BURN)
    private var water = 0.0
    private var density = EnergyMath.kcalPerKg(0.0)
    private var tt = square(waterSd) + square(SCALE_SD)
    private var bb = square(PRIOR_SD)
    private var ww = square(waterSd)
    private var tb = 0.0
    private var tw = -ww
    private var bw = 0.0

    // Linearize tomorrow's tissue mass around today's state. Baseline expenditure is a
    // random walk. Transient mass mean-reverts and is negatively correlated with tissue.
    private fun predict(intake: Double, intakeSd: Double, activity: Double) {
        val balance = intake - burn - activity
        density = TissueEnergy.density(tissue, signals.bodyFatPct, balance)
        val nextDensity = TissueEnergy.density(tissue + EPSILON, signals.bodyFatPct, balance)
        val a = 1.0 + balance * (1.0 / nextDensity - 1.0 / density) / EPSILON
        val b = -1.0 / density
        tissue = (tissue + balance / density).coerceAtLeast(1.0)
        water *= RETENTION
        tt = a * a * tt + 2.0 * a * b * tb + b * b * bb + square(intakeSd / density)
        tb = a * tb + b * bb
        tw = RETENTION * (a * tw + b * bw)
        bw *= RETENTION
        bb += square(DRIFT_SD)
        ww = square(RETENTION) * ww + (1.0 - square(RETENTION)) * square(waterSd)
    }

    /** Observation h(x) = tissue + transient mass. Inflate scale variance for large innovations. */
    private fun observe(kg: Double) {
        val residual = kg - tissue - water
        val t = tt + tw
        val w = tw + ww
        val b = tb + bw
        val variance = t + w + square(SCALE_SD)
        val excess = (abs(residual) - OUTLIER_SIGMA * sqrt(variance)).coerceAtLeast(0.0)
        val innovation = variance + square(excess)
        tissue = (tissue + t * residual / innovation).coerceAtLeast(1.0)
        burn = (burn + b * residual / innovation).coerceIn(MIN_BURN, MAX_BURN)
        water += w * residual / innovation
        tt -= t * t / innovation
        tb -= t * b / innovation
        tw -= t * w / innovation
        bb -= b * b / innovation
        bw -= b * w / innovation
        ww -= w * w / innovation
    }

    fun run(days: List<DayIntake>, weights: List<WeightTrendPoint>): ExpenditureState {
        val scale = weights.associate { it.date to it.rawKg }
        val mean = days.filter { it.complete }.map { it.nutrients.kcal }.average()
        val movement = stepOffsets(days)
        val history = ArrayList<ExpenditurePoint>(days.size)
        for (day in days) {
            val intake = if (day.complete) day.nutrients.kcal.toDouble() else mean
            val sd =
                when {
                    !day.complete -> UNKNOWN_SD
                    day.review == IntakeReview.ESTIMATED -> maxOf(ESTIMATE_SD, intake * ESTIMATE_FRACTION)
                    day.review == IntakeReview.FAST -> 0.0
                    else -> LOGGED_SD
                }
            val move = movement[day.date] ?: 0.0
            predict(intake, sd, move)
            scale[day.date.plusDays(1)]?.let(::observe)
            val daily = (burn + move).coerceIn(MIN_BURN, MAX_BURN).roundToInt()
            history += ExpenditurePoint(day.date, daily)
        }
        val adjustment = days.takeLast(WEEK).map { movement[it.date] ?: 0.0 }.average()
        val expenditure = (burn + adjustment).coerceIn(MIN_BURN, MAX_BURN)
        return ExpenditureState(tissue, water, expenditure.roundToInt(), sqrt(bb), adjustment.roundToInt(), density, history)
    }

    private fun stepOffsets(days: List<DayIntake>): Map<LocalDate, Double> {
        val counts = days.mapNotNull { day -> signals.steps[day.date]?.takeIf { it > 0 }?.let { day.date to it } }.toMap()
        if (counts.size < MIN_STEP_DAYS || days.takeLast(WEEK).count { it.date in counts } < MIN_WEEK_STEPS) return emptyMap()
        val baseline = counts.values.sorted()[counts.size / 2]
        return counts.mapValues { (_, steps) ->
            ((steps - baseline) * tissue * STEP_COST).coerceIn(-STEP_LIMIT, STEP_LIMIT)
        }
    }

    companion object {
        private const val MIN_BURN = 1000.0
        private const val MAX_BURN = 6000.0
        private const val PRIOR_SD = 400.0
        private const val DRIFT_SD = 24.0
        private const val RETENTION = 0.7
        private const val SCALE_SD = 0.025
        private const val UNKNOWN_SD = 850.0
        private const val ESTIMATE_SD = 450.0
        private const val ESTIMATE_FRACTION = 0.3
        private const val LOGGED_SD = 60.0
        private const val OUTLIER_SIGMA = 2.5
        private const val EPSILON = 0.001
        private const val STEP_COST = 0.0004
        private const val STEP_LIMIT = 300.0
        private const val MIN_STEP_DAYS = 14
        private const val MIN_WEEK_STEPS = 4
        private const val WEEK = 7
        private const val MIN_WATER = 0.02
        private const val MAX_WATER = 1.0
        private const val WATER_SCALE = 1.4

        private fun square(x: Double) = x * x

        fun fit(days: List<DayIntake>, weights: List<WeightTrendPoint>, reference: Int, signals: MetabolicSignals): ExpenditureState {
            val changes = weights.zipWithNext { a, b -> b.rawKg - a.rawKg }
            val typical = changes.sorted()[changes.size / 2]
            val mad = changes.map { abs(it - typical) }.sorted()[changes.size / 2]
            val scatter = (mad * WATER_SCALE).coerceIn(MIN_WATER, MAX_WATER)
            return ExpenditureFilter(weights.first().rawKg, reference, signals, scatter).run(days, weights)
        }
    }
}
