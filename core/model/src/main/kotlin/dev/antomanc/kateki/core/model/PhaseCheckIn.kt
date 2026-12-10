package dev.antomanc.kateki.core.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Why a routine check-in held the current kcal steady instead of lowering it.
 * Never blocks a raise (e.g. an inverse cut's taper), a milestone, or a phase/break transition.
 */
enum class CheckInHoldReason {
    /** Week averaged notably above target or ended with high-intake days: no make-up cuts or cuts on water weight. */
    HIGH_INTAKE_WEEK,

    /** Fewer than 5 of the last 7 days were completely logged: avoid cutting on partial data. */
    INCOMPLETE_WEEK,
}

/** What the phase check-in reads: the plan, its active phase, today's average day and the snapshot. */
data class PhaseCheckInContext(
    val today: LocalDate,
    val plan: PlanSettings,
    val phase: Phase,
    val current: Targets,
    val snapshot: MetabolicSnapshot,
    val checkInLogs: List<WeeklyCheckInLog> = emptyList(),
)

/**
 * Step 2 of the check-in, `Il conto`: how the proposal is built. Rates are % of body weight per
 * week; [previousRatePct] and [taperDeltaKcal] show the inverse cut's taper since the last
 * check-in; [rawTargetKcal] is the phase's number and [targetKcal] the one proposed, after the
 * weekly cap ([isCapped]), any adherence/logging hold ([holdReason]) and the floor.
 */
data class CheckInLedger(
    val estimatedTdeeKcal: Int,
    val ratePct: Double,
    val previousRatePct: Double?,
    val taperDeltaKcal: Int,
    val maintenanceDeltaKcal: Int,
    val adherencePct: Int?,
    val actualWeeklyKg: Double?,
    val expectedWeeklyKg: Double,
    val rawTargetKcal: Int,
    val targetKcal: Int,
    val deltaKcal: Int,
    val floorKcal: Int,
    val isCapped: Boolean,
    val progress: Double,
    val completeDays: Int = 7,
    val holdReason: CheckInHoldReason? = null,
    val isHighIntakeWeek: Boolean = false,
)

/** Another way out of the check-in, offered next to the proposal. */
sealed interface CheckInAlternative {
    data class StartDietBreak(
        val weeks: Int,
        val targets: Targets,
    ) : CheckInAlternative

    /** The past week was spent at maintenance or above: record it as a completed break and reset the cut timer. */
    data class RecordInformalBreak(
        val startDate: LocalDate,
        val endDate: LocalDate,
        val days: Int,
        val targets: Targets,
    ) : CheckInAlternative

    data class TransitionToMaintenance(
        val targets: Targets,
    ) : CheckInAlternative

    data class ExtendDietBreak(
        val weeks: Int,
    ) : CheckInAlternative

    data class ResumeCut(
        val targets: Targets,
    ) : CheckInAlternative

    data class SlowBulk(
        val newRatePct: Double,
        val targets: Targets,
    ) : CheckInAlternative
}

/**
 * The phase check-in's result: the ledger, the proposal, the alternatives and the guardrails.
 * [ledger]'s progress is the new high-water mark to keep in [Phase.maxProgressRatio].
 */
data class PhaseCheckInPlan(
    val ledger: CheckInLedger,
    val primaryProposal: TargetProposal,
    val alternatives: List<CheckInAlternative>,
    val guardrails: GuardrailReport,
    val isMilestone: Boolean,
    val isDietBreakEnding: Boolean,
)

/**
 * The weekly check-in of a phase (SPEC §3.4): routine adjustments move at most
 * [CheckIns.MAX_STEP_KCAL]; a milestone, a diet break ending, or a phase or break change since
 * the last check-in applies the full step at once. On an off-plan or partially logged week,
 * routine downward cuts are held steady instead of punishing or cutting on water weight.
 */
internal object PhaseCheckIns {
    /** A break with this few planned days left ends at this check-in rather than the next. */
    const val BREAK_ENDING_DAYS = 3
    const val MIN_COMPLETE_DAYS_FOR_CUT = 5
    const val HIGH_INTAKE_ADHERENCE_PCT = 110
    const val RECENT_SURGE_DAYS = 2
    const val RECENT_SURGE_WINDOW = 3
    const val RECENT_SURGE_RATIO = 1.15
    const val INFORMAL_BREAK_MIN_DAYS = 5
    const val INFORMAL_BREAK_TDEE_RATIO = 0.92
    const val INFORMAL_BREAK_OVER_TARGET_RATIO = 1.08
    private const val KCAL_STEP = 10
    private const val SLOW_BULK_STEP_PCT = 0.1

    /** The kcal a case asks for, whether it skips the weekly cap, and its macros. */
    private data class Step(
        val rawKcal: Int,
        val ratePct: Double,
        val uncapped: Boolean,
        val macros: (Int) -> Targets,
    )

    fun evaluate(context: PhaseCheckInContext): PhaseCheckInPlan? {
        val tdee = context.snapshot.estimatedTdee ?: return null
        val math = Numbers(context, tdee)
        val phase = context.phase
        val today = context.today
        val target = PhaseEngine.dailyTarget(phase, today, math.trendKg, tdee, math.floor)
        val milestone = PhaseEngine.isMilestoneReached(phase, context.snapshot.trendPoints, today)
        val dietBreak = phase.activeDietBreakOn(today)
        val ending = dietBreak != null && dietBreak.remainingDays(today) <= BREAK_ENDING_DAYS
        val transition = context.plan.lastCheckIn?.let { phase.lastTransitionDate(today).isAfter(it) } ?: true
        val step = stepFor(math, target, milestone, dietBreak, ending, transition)
        val unheldKcal = math.stepped(step)
        val routine = !milestone && dietBreak == null && !transition
        val highIntake = phase.kind == PhaseKind.CUT && dietBreak == null && !milestone && isHighIntakeWeek(context.snapshot.weeklySummary)
        val hold = holdReason(context, routine, highIntake, unheldKcal)
        val kcal = if (hold != null) context.current.kcal else unheldKcal
        val targets = if (hold != null) context.current else step.macros(kcal)
        val guardrails = Guardrails.evaluate(math.guardrailInputs())
        val ledger = math.ledger(step, kcal, target, hold, highIntake)
        val alternatives =
            alternatives(math, guardrails, AlternativeCase(milestone, dietBreak, ending, step.rawKcal, targets))
        return PhaseCheckInPlan(
            ledger = ledger,
            primaryProposal = TargetProposal(targets, kcal - context.current.kcal, tdee),
            alternatives = alternatives,
            guardrails = guardrails,
            isMilestone = milestone,
            isDietBreakEnding = ending,
        )
    }

    private fun stepFor(
        math: Numbers,
        target: PhaseTarget,
        milestone: Boolean,
        dietBreak: DietBreak?,
        ending: Boolean,
        transition: Boolean,
    ): Step {
        val phase = math.context.phase
        val resumeRate = PhaseEngine.currentRatePct(phase, target.progress)
        return when {
            milestone -> Step(math.tdee, 0.0, uncapped = true) { math.macros(it, PhaseKind.MAINTAIN) }
            ending -> Step(math.activeKcal(resumeRate), resumeRate, uncapped = true) { math.macros(it, phase.kind) }
            dietBreak != null -> Step(target.rawKcal, 0.0, uncapped = false) { math.breakMacros(it, dietBreak.preBreakKcal) }
            else -> Step(target.rawKcal, target.ratePct, uncapped = transition) { math.macros(it, phase.kind) }
        }
    }

    private fun isHighIntakeWeek(summary: WeeklyIntakeSummary): Boolean {
        if (summary.daysLogged < MIN_COMPLETE_DAYS_FOR_CUT) return false
        if (summary.adherencePct >= HIGH_INTAKE_ADHERENCE_PCT) return true
        val recentSurges =
            summary.dailyBars
                .takeLast(RECENT_SURGE_WINDOW)
                .count { it.complete && it.targetKcal > 0 && it.nutrients.kcal >= (it.targetKcal * RECENT_SURGE_RATIO).roundToInt() }
        return recentSurges >= RECENT_SURGE_DAYS
    }

    private fun holdReason(
        context: PhaseCheckInContext,
        routine: Boolean,
        highIntake: Boolean,
        proposedKcal: Int,
    ): CheckInHoldReason? {
        if (!routine || proposedKcal >= context.current.kcal) return null
        val summary = context.snapshot.weeklySummary
        return when {
            summary.daysLogged < MIN_COMPLETE_DAYS_FOR_CUT -> CheckInHoldReason.INCOMPLETE_WEEK
            highIntake -> CheckInHoldReason.HIGH_INTAKE_WEEK
            else -> null
        }
    }

    private data class AlternativeCase(
        val milestone: Boolean,
        val dietBreak: DietBreak?,
        val ending: Boolean,
        val cutKcal: Int,
        val resumeTargets: Targets,
    )

    private fun alternatives(
        math: Numbers,
        guardrails: GuardrailReport,
        case: AlternativeCase,
    ): List<CheckInAlternative> {
        val phase = math.context.phase
        val actions = guardrails.active.mapNotNull { it.primaryAction }.toSet()
        val signals = guardrails.active.any { it.kind == GuardrailKind.CYCLE_SIGNAL || it.kind == GuardrailKind.BIOFEEDBACK_FATIGUE }
        return buildList {
            informalBreak(math, case)?.let(::add)
            breakAlternative(math, actions, case)?.let(::add)
            val exit = GuardrailAction.TRANSITION_MAINTENANCE in actions || (phase.kind == PhaseKind.CUT && signals)
            if (!case.milestone && phase.kind != PhaseKind.MAINTAIN && exit) {
                add(CheckInAlternative.TransitionToMaintenance(math.macros(math.maintenanceKcal(), PhaseKind.MAINTAIN)))
            }
            if (phase.kind == PhaseKind.BULK && GuardrailAction.SLOW_BULK_RATE in actions) {
                val lean = PhasePresets.leanBulkRatePct(math.context.plan.profile.experience)
                val rate = minOf(lean, phase.startRatePct - SLOW_BULK_STEP_PCT).coerceAtLeast(PhasePresets.BULK_RATE_RANGE_PCT.start)
                add(CheckInAlternative.SlowBulk(rate, math.macros(math.activeKcal(rate), PhaseKind.BULK)))
            }
        }
    }

    /** Detects a past week spent near maintenance or above on a cut, so the user can record it as a break. */
    private fun informalBreak(
        math: Numbers,
        case: AlternativeCase,
    ): CheckInAlternative.RecordInformalBreak? {
        val phase = math.context.phase
        if (phase.kind != PhaseKind.CUT || case.milestone || case.dietBreak != null) return null
        val summary = math.context.snapshot.weeklySummary
        val tdeeFloor = (math.tdee * INFORMAL_BREAK_TDEE_RATIO).roundToInt()
        if (summary.daysLogged < INFORMAL_BREAK_MIN_DAYS || summary.avgKcal < tdeeFloor) return null
        val qualifying =
            summary.dailyBars.filter { day ->
                day.complete &&
                    !day.date.isBefore(phase.startDate) &&
                    !phase.isOnDietBreak(day.date) &&
                    day.targetKcal > 0 &&
                    day.nutrients.kcal >= tdeeFloor &&
                    day.nutrients.kcal >= (day.targetKcal * INFORMAL_BREAK_OVER_TARGET_RATIO).roundToInt()
            }
        if (qualifying.size < INFORMAL_BREAK_MIN_DAYS) return null
        val startDate = qualifying.minOf { it.date }
        val endDate = qualifying.maxOf { it.date }.plusDays(1)
        val days = ChronoUnit.DAYS.between(startDate, endDate).toInt()
        return CheckInAlternative.RecordInformalBreak(startDate, endDate, days, case.resumeTargets)
    }

    /** Extend or end a running break, or start one when a guardrail asks for it on a cut. */
    private fun breakAlternative(
        math: Numbers,
        actions: Set<GuardrailAction>,
        case: AlternativeCase,
    ): CheckInAlternative? {
        val phase = math.context.phase
        val dietBreak = case.dietBreak
        return when {
            dietBreak != null && case.ending -> {
                CheckInAlternative.ExtendDietBreak(weeks = 1)
            }

            dietBreak != null -> {
                val rate = PhaseEngine.currentRatePct(phase, PhaseEngine.progress(phase, math.trendKg, math.context.today))
                CheckInAlternative.ResumeCut(math.macros(math.activeKcal(rate), PhaseKind.CUT))
            }

            phase.kind == PhaseKind.CUT && !case.milestone && GuardrailAction.START_DIET_BREAK in actions -> {
                val weeks = phase.scheduledBreakWeeks ?: PhasePresets.DEFAULT_DIET_BREAK_WEEKS
                val kcal = max(math.floor, roundTo(math.tdee.toDouble(), KCAL_STEP))
                CheckInAlternative.StartDietBreak(weeks, math.breakMacros(kcal, max(math.floor, case.cutKcal)))
            }

            else -> {
                null
            }
        }
    }

    /** The numbers one check-in shares between its proposal, ledger and alternatives. */
    private class Numbers(
        val context: PhaseCheckInContext,
        val tdee: Int,
    ) {
        val trendKg: Double? = context.snapshot.latestEwmaKg
        val weightKg: Double = trendKg ?: context.phase.startWeightKg ?: MacroPlanner.FALLBACK_WEIGHT_KG
        val floor: Int = EnergyMath.hardFloorKcal(context.plan.profile, trendKg)

        fun activeKcal(ratePct: Double): Int =
            roundTo(tdee + PhaseEngine.dailyEnergyKcal(context.phase.kind, ratePct, weightKg), KCAL_STEP)

        fun maintenanceKcal(): Int = max(floor, roundTo(tdee.toDouble(), KCAL_STEP))

        /** The routine cap around today's average day unless [step] skips it, rounded and floored. */
        fun stepped(step: Step): Int {
            val current = context.current.kcal
            val wanted = max(floor, step.rawKcal)
            if (step.uncapped) return roundTo(wanted.toDouble(), KCAL_STEP).coerceAtLeast(floor)
            val capped =
                roundTo(wanted.coerceIn(current - CheckIns.MAX_STEP_KCAL, current + CheckIns.MAX_STEP_KCAL).toDouble(), KCAL_STEP)
                    .coerceAtLeast(floor)
            return if (abs(capped - current) < KCAL_STEP) current else capped
        }

        fun macros(
            kcal: Int,
            kind: PhaseKind,
        ): Targets =
            if (context.plan.autoMacros) {
                MacroPlanner.recommendedMacros(kcal, MacroContext(kind, weightKg, context.plan.profile, context.plan.macroStyle))
            } else {
                PlanCalculator.targets(context.plan, kcal, weightKg)
            }

        /** The cut's macros at [preBreakKcal], with the break's extra energy as carbs. */
        fun breakMacros(
            kcal: Int,
            preBreakKcal: Int,
        ): Targets {
            val pre = macros(preBreakKcal, PhaseKind.CUT)
            val breakContext =
                MacroContext(
                    PhaseKind.CUT,
                    weightKg,
                    context.plan.profile,
                    context.plan.macroStyle,
                    isDietBreak = true,
                    preBreakTargets = pre,
                )
            return MacroPlanner.recommendedMacros(kcal, breakContext)
        }

        fun guardrailInputs(): GuardrailInputs =
            GuardrailInputs(
                today = context.today,
                phase = context.phase,
                profile = context.plan.profile,
                targets = context.current,
                trendWeightKg = trendKg,
                estimatedTdeeKcal = tdee,
                recentRatePct = PhaseEngine.recentRatePct(context.snapshot.trendPoints),
                checkInLogs = context.checkInLogs,
                dismissed = context.plan.dismissedGuardrails,
            )

        fun ledger(
            step: Step,
            kcal: Int,
            target: PhaseTarget,
            hold: CheckInHoldReason?,
            highIntake: Boolean,
        ): CheckInLedger {
            val phase = context.phase
            val previousRate =
                if (phase.strategy == PhaseStrategy.INVERSE_CUT) PhaseEngine.currentRatePct(phase, phase.maxProgressRatio) else null
            val taper =
                previousRate?.let {
                    PhaseEngine.dailyEnergyKcal(phase.kind, step.ratePct, weightKg) - PhaseEngine.dailyEnergyKcal(phase.kind, it, weightKg)
                } ?: 0.0
            val summary = context.snapshot.weeklySummary
            val capped = hold == null && !step.uncapped && abs(max(floor, step.rawKcal) - context.current.kcal) > CheckIns.MAX_STEP_KCAL
            return CheckInLedger(
                estimatedTdeeKcal = tdee,
                ratePct = step.ratePct,
                previousRatePct = previousRate,
                taperDeltaKcal = if (step.ratePct > 0.0) taper.roundToInt() else 0,
                maintenanceDeltaKcal = target.maintenanceDeltaKcal,
                adherencePct = summary.adherencePct.takeIf { summary.daysLogged > 0 },
                actualWeeklyKg = context.snapshot.weeklyWeightDeltaKg,
                expectedWeeklyKg = PhaseEngine.weeklyChangeKg(phase.kind, step.ratePct, weightKg),
                rawTargetKcal = step.rawKcal,
                targetKcal = kcal,
                deltaKcal = kcal - context.current.kcal,
                floorKcal = floor,
                isCapped = capped,
                progress = target.progress,
                completeDays = summary.daysLogged,
                holdReason = hold,
                isHighIntakeWeek = highIntake,
            )
        }
    }
}
