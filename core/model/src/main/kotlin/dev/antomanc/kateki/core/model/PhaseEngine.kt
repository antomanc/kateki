package dev.antomanc.kateki.core.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Dynamic maintenance's tolerance band around its anchor weight. */
data class MaintenanceBand(
    val anchorKg: Double,
    val lowKg: Double,
    val highKg: Double,
) {
    operator fun contains(weightKg: Double): Boolean = weightKg in lowKg..highKg
}

/**
 * A phase's daily kcal for one day, before any weekly cap. [rawKcal] is the phase's own number
 * and [kcal] the same never under the hard floor; [ratePct] is the weekly rate in force (zero
 * during a diet break and in maintenance), [maintenanceDeltaKcal] dynamic maintenance's correction.
 */
data class PhaseTarget(
    val kcal: Int,
    val rawKcal: Int,
    val ratePct: Double,
    val progress: Double,
    val maintenanceDeltaKcal: Int,
    val isDietBreak: Boolean,
) {
    val isAtFloor: Boolean get() = kcal > rawKcal
}

/**
 * The phase math of SPEC §3.4: the inverse cut's progress and tapering rate, dynamic
 * maintenance's band and micro-corrections, the daily kcal a phase asks for, its milestone and
 * its projected trajectory ([PhaseProjector]).
 */
object PhaseEngine {
    const val MAINTENANCE_MIN_CORRECTION_KCAL = 100
    const val MAINTENANCE_MAX_CORRECTION_KCAL = 200

    /** A target reached for this many days in a row completes the phase. */
    const val MILESTONE_DAYS = 5

    /** The bulk-rate guardrail looks at the trend over this many days. */
    const val RECENT_RATE_DAYS = 14

    /** Dynamic maintenance spreads the way back to the band over about four weeks. */
    private const val MAINTENANCE_CORRECTION_DAYS = 28.0
    private const val DAYS_IN_WEEK = 7.0
    private const val PERCENT = 100.0
    private const val KCAL_STEP = 10

    /**
     * How far along the phase is, in `[0, 1]`: by weight toward the target (never below the
     * high-water mark, so a water bump never steepens an inverse cut again), else by active
     * weeks against the planned ones, else zero.
     */
    fun progress(
        phase: Phase,
        currentWeightKg: Double?,
        today: LocalDate,
    ): Double = progressAt(phase, currentWeightKg, phase.effectiveActiveWeeks(today))

    internal fun progressAt(
        phase: Phase,
        weightKg: Double?,
        activeWeeks: Double,
    ): Double {
        val start = phase.startWeightKg
        val target = phase.targetWeightKg
        val towardTarget = phase.kind != PhaseKind.MAINTAIN && start != null && target != null && start != target
        if (towardTarget) {
            val weight = weightKg ?: return phase.maxProgressRatio
            val raw = ((start - weight) / (start - target)).coerceIn(0.0, 1.0)
            return max(phase.maxProgressRatio, raw)
        }
        val weeks = phase.plannedWeeks?.takeIf { it > 0 } ?: return 0.0
        return (activeWeeks / weeks).coerceIn(0.0, 1.0)
    }

    /** The weekly rate at [progress]: the inverse cut tapers linearly, other strategies hold theirs. */
    fun currentRatePct(
        phase: Phase,
        progress: Double,
    ): Double =
        when (phase.strategy) {
            PhaseStrategy.INVERSE_CUT -> phase.startRatePct + (phase.endRatePct - phase.startRatePct) * progress.coerceIn(0.0, 1.0)
            PhaseStrategy.DYNAMIC_MAINTENANCE -> 0.0
            else -> phase.startRatePct
        }

    /** Signed kg per week at [ratePct]: negative on a cut (zero, never −0.0, at a zero rate). */
    fun weeklyChangeKg(
        kind: PhaseKind,
        ratePct: Double,
        weightKg: Double,
    ): Double {
        val size = weightKg * ratePct / PERCENT
        return when (kind) {
            PhaseKind.CUT -> 0.0 - size
            PhaseKind.MAINTAIN -> 0.0
            PhaseKind.BULK -> size
        }
    }

    /** The band around `targetWeightKg ?: startWeightKg`, or null outside dynamic maintenance. */
    fun maintenanceBand(phase: Phase): MaintenanceBand? {
        if (phase.strategy != PhaseStrategy.DYNAMIC_MAINTENANCE) return null
        val anchor = phase.targetWeightKg ?: phase.startWeightKg ?: return null
        val band = (phase.bandPct ?: PhasePresets.DEFAULT_MAINTENANCE_BAND_PCT) / PERCENT
        return MaintenanceBand(anchor, anchor * (1 - band), anchor * (1 + band))
    }

    /**
     * Zero inside the band; outside it a correction toward the band proportional to the distance,
     * between 100 and 200 kcal a day and rounded to 10: negative above the band, positive below.
     */
    fun maintenanceAdjustmentKcal(
        phase: Phase,
        trendWeightKg: Double?,
    ): Int {
        val band = maintenanceBand(phase) ?: return 0
        val weight = trendWeightKg ?: return 0
        val excessKg =
            when {
                weight > band.highKg -> weight - band.highKg
                weight < band.lowKg -> weight - band.lowKg
                else -> return 0
            }
        val size =
            (abs(excessKg) * EnergyMath.kcalPerKg(-excessKg) / MAINTENANCE_CORRECTION_DAYS)
                .coerceIn(MAINTENANCE_MIN_CORRECTION_KCAL.toDouble(), MAINTENANCE_MAX_CORRECTION_KCAL.toDouble())
        val rounded = roundTo(size, KCAL_STEP)
        return if (excessKg > 0) -rounded else rounded
    }

    /** The phase's daily kcal on [date] for expenditure [tdeeKcal], never under [floorKcal]. */
    fun dailyTarget(
        phase: Phase,
        date: LocalDate,
        weightKg: Double?,
        tdeeKcal: Int,
        floorKcal: Int,
    ): PhaseTarget {
        val progress = progress(phase, weightKg, date)
        val weight = weightKg ?: phase.startWeightKg ?: MacroPlanner.FALLBACK_WEIGHT_KG
        val onBreak = phase.kind == PhaseKind.CUT && phase.isOnDietBreak(date)
        val maintenanceDelta = if (phase.kind == PhaseKind.MAINTAIN) maintenanceAdjustmentKcal(phase, weightKg) else 0
        val rate = if (onBreak) 0.0 else currentRatePct(phase, progress)
        val raw = roundTo(tdeeKcal + dailyEnergyKcal(phase.kind, rate, weight) + maintenanceDelta, KCAL_STEP)
        return PhaseTarget(max(floorKcal, raw), raw, rate, progress, maintenanceDelta, onBreak)
    }

    /** Signed kcal per day a weekly [ratePct] asks for: 7,700 kcal per kg lost, 5,500 per kg gained. */
    fun dailyEnergyKcal(
        kind: PhaseKind,
        ratePct: Double,
        weightKg: Double,
    ): Double {
        val weekly = weeklyChangeKg(kind, ratePct, weightKg)
        return weekly * EnergyMath.kcalPerKg(weekly) / DAYS_IN_WEEK
    }

    /**
     * True when the phase is complete on [today]: a cut or bulk whose trend weight has sat at or
     * past the target for [MILESTONE_DAYS] days in a row, or a phase without a target weight
     * whose planned active weeks are over.
     */
    fun isMilestoneReached(
        phase: Phase,
        trendPoints: List<WeightTrendPoint>,
        today: LocalDate,
    ): Boolean {
        val target = phase.targetWeightKg
        if (phase.kind != PhaseKind.MAINTAIN && target != null) {
            val passed = { point: WeightTrendPoint ->
                if (phase.kind == PhaseKind.CUT) point.ewmaKg <= target else point.ewmaKg >= target
            }
            val inPhase = trendPoints.filter { !it.date.isBefore(phase.startDate) && !it.date.isAfter(today) }.sortedBy { it.date }
            val streak = inPhase.takeLastWhile(passed)
            val since = streak.firstOrNull()?.date ?: return false
            return ChronoUnit.DAYS.between(since, today) + 1 >= MILESTONE_DAYS
        }
        val weeks = phase.plannedWeeks ?: return false
        return phase.effectiveActiveWeeks(today) >= weeks
    }

    /**
     * The trend's weekly change over about the last [days] days, as % of body weight (positive
     * when gaining), or null with less than a week between the points.
     */
    fun recentRatePct(
        trendPoints: List<WeightTrendPoint>,
        days: Int = RECENT_RATE_DAYS,
    ): Double? {
        val sorted = trendPoints.sortedBy { it.date }
        val latest = sorted.lastOrNull() ?: return null
        val wanted = latest.date.minusDays(days.toLong())
        val anchor = sorted.filter { it.date.isBefore(latest.date) }.minByOrNull { abs(ChronoUnit.DAYS.between(it.date, wanted)) }
        val span = anchor?.let { ChronoUnit.DAYS.between(it.date, latest.date) } ?: return null
        if (span < DAYS_IN_WEEK || anchor.ewmaKg <= 0.0) return null
        return (latest.ewmaKg - anchor.ewmaKg) / anchor.ewmaKg * PERCENT * DAYS_IN_WEEK / span
    }

    /** The phase week by week from [start] to its end, for `PhaseTrajectoryChart`. */
    fun projectTrajectory(
        phase: Phase,
        start: TrajectoryStart,
    ): PhaseProjection = PhaseProjector.project(phase, start)
}
