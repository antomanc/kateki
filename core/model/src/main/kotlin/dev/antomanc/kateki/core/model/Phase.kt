package dev.antomanc.kateki.core.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Which way the phase moves body weight. */
enum class PhaseKind { CUT, MAINTAIN, BULK }

/** How a phase gets there (SPEC §3.4). */
enum class PhaseStrategy(
    val kind: PhaseKind,
) {
    /** Front-loaded cut: the weekly rate tapers from [Phase.startRatePct] to [Phase.endRatePct]. */
    INVERSE_CUT(PhaseKind.CUT),
    LINEAR_CUT(PhaseKind.CUT),
    MINI_CUT(PhaseKind.CUT),

    /** Expenditure inside a tolerance band around an anchor weight, micro-corrections outside it. */
    DYNAMIC_MAINTENANCE(PhaseKind.MAINTAIN),
    LEAN_BULK(PhaseKind.BULK),
    MODERATE_BULK(PhaseKind.BULK),
}

/** Why a phase was archived. */
enum class PhaseCloseReason { TARGET_REACHED, DURATION_ENDED, USER_CHANGED, GUARDRAIL_EXIT }

/**
 * One to two weeks at expenditure inside a cut, without resetting the cut's start weight or
 * progress. The break covers the days from [startDate] up to, not including, [endDate]; while
 * [endDate] is null it is still running, past [plannedEndDate] too until it is ended.
 */
data class DietBreak(
    val startDate: LocalDate,
    val plannedDays: Int,
    val endDate: LocalDate? = null,
    /** The cut's average-day kcal before the break, which the break's carbs are added on top of. */
    val preBreakKcal: Int,
    val reason: String? = null,
) {
    /** The day the cut is planned to resume. */
    val plannedEndDate: LocalDate get() = startDate.plusDays(plannedDays.toLong())

    val isOngoing: Boolean get() = endDate == null

    fun isActiveOn(date: LocalDate): Boolean = !date.isBefore(startDate) && (endDate == null || date.isBefore(endDate))

    /** Break days so far, [today] included while it runs (day 1 is the start date). */
    fun actualDays(today: LocalDate): Int {
        val end = endDate ?: today.plusDays(1)
        return ChronoUnit.DAYS
            .between(startDate, end)
            .toInt()
            .coerceAtLeast(0)
    }

    /** Planned days still ahead after [today]; zero once ended. */
    fun remainingDays(today: LocalDate): Int = if (endDate != null) 0 else (plannedDays - actualDays(today)).coerceAtLeast(0)

    /** Break days that fall before [asOf]. */
    internal fun daysBefore(asOf: LocalDate): Int {
        val end = endDate?.takeIf { it.isBefore(asOf) } ?: asOf
        return ChronoUnit.DAYS
            .between(startDate, end)
            .toInt()
            .coerceAtLeast(0)
    }

    companion object {
        /** Stored in [reason] when the user records an unplanned maintenance week as a break. */
        const val REASON_INFORMAL = "informal"
    }
}

/**
 * A phase of the plan (SPEC §3.4, table `phases`). The active one has no [endDate]; closed ones
 * form the archive. Rates are % of body weight per week, always positive: [kind] gives the
 * direction. [maxProgressRatio] is the inverse cut's high-water mark, so a water bump never
 * steepens the taper again.
 */
data class Phase(
    val id: String,
    val kind: PhaseKind,
    val strategy: PhaseStrategy,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    val startWeightKg: Double?,
    val endWeightKg: Double? = null,
    val targetWeightKg: Double? = null,
    val plannedWeeks: Int? = null,
    val startRatePct: Double = 0.0,
    val endRatePct: Double = 0.0,
    val bandPct: Double? = null,
    val startTdeeKcal: Int? = null,
    val endTdeeKcal: Int? = null,
    val maxProgressRatio: Double = 0.0,
    val scheduledBreakEveryWeeks: Int? = null,
    val scheduledBreakWeeks: Int? = null,
    val dietBreaks: List<DietBreak> = emptyList(),
    val avgAdherencePct: Int? = null,
    val avgKcal: Int? = null,
    val closeReason: PhaseCloseReason? = null,
) {
    val isActive: Boolean get() = endDate == null

    fun activeDietBreakOn(date: LocalDate): DietBreak? = dietBreaks.firstOrNull { it.isActiveOn(date) }

    fun isOnDietBreak(date: LocalDate): Boolean = activeDietBreakOn(date) != null

    /** Diet break days elapsed before [asOf]. */
    fun totalDietBreakDays(asOf: LocalDate): Int = dietBreaks.sumOf { it.daysBefore(asOf) }

    /** Days of the phase proper before [asOf]: calendar days since the start minus diet breaks. */
    fun effectiveActiveDays(asOf: LocalDate): Int =
        (ChronoUnit.DAYS.between(startDate, asOf).toInt() - totalDietBreakDays(asOf)).coerceAtLeast(0)

    fun effectiveActiveWeeks(asOf: LocalDate): Double = effectiveActiveDays(asOf) / DAYS_IN_WEEK

    /** Days in a row without a break: since the last break ended, or the start; zero during a break. */
    fun continuousCutDaysSinceLastBreak(asOf: LocalDate): Int {
        if (isOnDietBreak(asOf)) return 0
        val since =
            dietBreaks
                .mapNotNull { it.endDate }
                .filter { !it.isAfter(asOf) }
                .plus(startDate)
                .max()
        return ChronoUnit.DAYS
            .between(since, asOf)
            .toInt()
            .coerceAtLeast(0)
    }

    fun continuousCutWeeks(asOf: LocalDate): Double = continuousCutDaysSinceLastBreak(asOf) / DAYS_IN_WEEK

    /**
     * The latest change of energy intake on or before [asOf]: the phase start, or a diet break
     * starting or ending. The adaptive expenditure ignores the water shift that follows it.
     */
    fun lastTransitionDate(asOf: LocalDate): LocalDate =
        dietBreaks
            .flatMap { listOfNotNull(it.startDate, it.endDate) }
            .filter { !it.isAfter(asOf) }
            .plus(startDate)
            .max()

    /** The phase as the older goal model sees it, at [progress] along an inverse cut. */
    fun toPlanGoal(progress: Double = maxProgressRatio): PlanGoal {
        val direction =
            when (kind) {
                PhaseKind.CUT -> GoalDirection.LOSE
                PhaseKind.MAINTAIN -> GoalDirection.MAINTAIN
                PhaseKind.BULK -> GoalDirection.GAIN
            }
        val rate = if (kind == PhaseKind.MAINTAIN) PlanGoal.DEFAULT_RATE_PCT else PhaseEngine.currentRatePct(this, progress)
        return PlanGoal(direction, rate, targetWeightKg)
    }

    private companion object {
        const val DAYS_IN_WEEK = 7.0
    }
}

/** The inverse cut's named starting points. */
enum class InverseCutPreset(
    val startRatePct: Double,
    val endRatePct: Double,
) {
    GENTLE(startRatePct = 0.75, endRatePct = 0.30),
    BALANCED(startRatePct = 0.90, endRatePct = 0.35),
    DECISIVE(startRatePct = 1.0, endRatePct = 0.40),
}

/** The ranges and defaults each strategy offers in Phase Setup. */
object PhasePresets {
    val DEFAULT_INVERSE_CUT = InverseCutPreset.BALANCED
    val INVERSE_START_RATE_RANGE_PCT = 0.5..1.2
    val INVERSE_END_RATE_RANGE_PCT = 0.25..0.50

    val LINEAR_CUT_RATE_RANGE_PCT = 0.25..1.0
    const val DEFAULT_LINEAR_CUT_RATE_PCT = 0.50

    val MINI_CUT_WEEKS_RANGE = 3..6
    const val DEFAULT_MINI_CUT_WEEKS = 4
    val MINI_CUT_RATE_RANGE_PCT = 0.75..1.0
    const val DEFAULT_MINI_CUT_RATE_PCT = 0.85

    val MAINTENANCE_BAND_PRESETS_PCT = listOf(0.75, 1.0, 1.5)
    const val DEFAULT_MAINTENANCE_BAND_PCT = 1.0

    const val MODERATE_BULK_RATE_PCT = 0.50
    val BULK_RATE_RANGE_PCT = 0.10..0.50

    val DIET_BREAK_WEEKS = listOf(1, 2)
    const val DEFAULT_DIET_BREAK_WEEKS = 2

    /** About a 5 % surplus by experience (Helms et al. 2023). */
    val LEAN_BULK_RATE_PCT: Map<TrainingExperience, Double> =
        mapOf(TrainingExperience.BEGINNER to 0.35, TrainingExperience.INTERMEDIATE to 0.25, TrainingExperience.ADVANCED to 0.15)

    /** Gaining faster than this for two weeks adds mostly fat: the bulk-rate guardrail's line. */
    val BULK_WARNING_RATE_PCT: Map<TrainingExperience, Double> =
        mapOf(TrainingExperience.BEGINNER to 0.55, TrainingExperience.INTERMEDIATE to 0.40, TrainingExperience.ADVANCED to 0.30)
    const val BULK_WARNING_UNKNOWN_RATE_PCT = 0.45

    /** The lean bulk's rate; intermediate when the experience is unknown. */
    fun leanBulkRatePct(experience: TrainingExperience?): Double =
        LEAN_BULK_RATE_PCT.getValue(experience ?: TrainingExperience.INTERMEDIATE)

    fun bulkWarningRatePct(experience: TrainingExperience?): Double =
        experience?.let(BULK_WARNING_RATE_PCT::getValue) ?: BULK_WARNING_UNKNOWN_RATE_PCT
}

/**
 * What Phase Setup collects before a phase starts. Null rates and band take the strategy's
 * defaults, and every value is clamped to the strategy's range by [toPhase].
 */
data class PhaseSetup(
    val strategy: PhaseStrategy,
    val startWeightKg: Double?,
    val targetWeightKg: Double? = null,
    val plannedWeeks: Int? = null,
    val startRatePct: Double? = null,
    val endRatePct: Double? = null,
    val bandPct: Double? = null,
    val experience: TrainingExperience? = null,
    val scheduledBreakEveryWeeks: Int? = null,
    val scheduledBreakWeeks: Int? = null,
    val startTdeeKcal: Int? = null,
) {
    fun toPhase(
        id: String,
        startDate: LocalDate,
    ): Phase {
        val (start, end) = rates()
        val isCut = strategy.kind == PhaseKind.CUT
        return Phase(
            id = id,
            kind = strategy.kind,
            strategy = strategy,
            startDate = startDate,
            startWeightKg = startWeightKg,
            targetWeightKg = targetWeightKg,
            plannedWeeks = weeks(),
            startRatePct = start,
            endRatePct = end,
            bandPct =
                if (strategy == PhaseStrategy.DYNAMIC_MAINTENANCE) {
                    bandPct ?: PhasePresets.DEFAULT_MAINTENANCE_BAND_PCT
                } else {
                    null
                },
            startTdeeKcal = startTdeeKcal,
            scheduledBreakEveryWeeks = scheduledBreakEveryWeeks?.takeIf { isCut && it > 0 },
            scheduledBreakWeeks = scheduledBreakWeeks?.takeIf { isCut && it > 0 && scheduledBreakEveryWeeks != null },
        )
    }

    private fun weeks(): Int? =
        when (strategy) {
            PhaseStrategy.MINI_CUT -> {
                (plannedWeeks ?: PhasePresets.DEFAULT_MINI_CUT_WEEKS).coerceIn(PhasePresets.MINI_CUT_WEEKS_RANGE)
            }

            else -> {
                plannedWeeks?.takeIf { it > 0 }
            }
        }

    private fun rates(): Pair<Double, Double> =
        when (strategy) {
            PhaseStrategy.INVERSE_CUT -> {
                val preset = PhasePresets.DEFAULT_INVERSE_CUT
                val start = (startRatePct ?: preset.startRatePct).coerceIn(PhasePresets.INVERSE_START_RATE_RANGE_PCT)
                val end = (endRatePct ?: preset.endRatePct).coerceIn(PhasePresets.INVERSE_END_RATE_RANGE_PCT).coerceAtMost(start)
                start to end
            }

            PhaseStrategy.LINEAR_CUT -> {
                constant(startRatePct ?: PhasePresets.DEFAULT_LINEAR_CUT_RATE_PCT, PhasePresets.LINEAR_CUT_RATE_RANGE_PCT)
            }

            PhaseStrategy.MINI_CUT -> {
                constant(startRatePct ?: PhasePresets.DEFAULT_MINI_CUT_RATE_PCT, PhasePresets.MINI_CUT_RATE_RANGE_PCT)
            }

            PhaseStrategy.DYNAMIC_MAINTENANCE -> {
                0.0 to 0.0
            }

            PhaseStrategy.LEAN_BULK -> {
                constant(startRatePct ?: PhasePresets.leanBulkRatePct(experience), PhasePresets.BULK_RATE_RANGE_PCT)
            }

            PhaseStrategy.MODERATE_BULK -> {
                constant(startRatePct ?: PhasePresets.MODERATE_BULK_RATE_PCT, PhasePresets.BULK_RATE_RANGE_PCT)
            }
        }

    private fun constant(
        rate: Double,
        range: ClosedFloatingPointRange<Double>,
    ): Pair<Double, Double> {
        val clamped = rate.coerceIn(range)
        return clamped to clamped
    }

    companion object {
        /** An inverse cut from one of its presets. */
        fun inverseCut(
            preset: InverseCutPreset,
            startWeightKg: Double?,
            targetWeightKg: Double?,
        ): PhaseSetup = PhaseSetup(PhaseStrategy.INVERSE_CUT, startWeightKg, targetWeightKg, null, preset.startRatePct, preset.endRatePct)
    }
}
