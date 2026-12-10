package dev.antomanc.kateki.ui.plan

import dev.antomanc.kateki.core.data.plan.PhaseClosure
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInAlternative
import dev.antomanc.kateki.core.model.DietBreak
import dev.antomanc.kateki.core.model.EnergyMath
import dev.antomanc.kateki.core.model.MacroPlanner
import dev.antomanc.kateki.core.model.MacroStyle
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseCloseReason
import dev.antomanc.kateki.core.model.PhaseEngine
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhasePresets
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.Targets
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.roundToInt

private const val DAYS_IN_WEEK = 7
private const val KCAL_STEP = 10.0
private const val PERCENT = 100.0

/** A day counts toward a phase's averages from this share of its target on. */
private const val COUNTED_DAY_SHARE = 0.4

/** A phase change and the budget it brings, saved together. */
internal class PhaseChange(
    val phase: Phase,
    val budget: PlanBudget?,
)

/** [kcal] to the nearest 10, never under [floor]. */
internal fun roundedKcal(
    kcal: Int,
    floor: Int,
): Int = max(floor, ((kcal / KCAL_STEP).roundToInt() * KCAL_STEP).toInt())

/** A diet break of [weeks] from today at expenditure, the extra energy as carbs on the cut's targets. */
internal fun PlanNow.dietBreakPlan(weeks: Int): DietBreakDraft.Planning {
    val cut = budget.average
    return DietBreakDraft.Planning(weeks, day, breakMacros(roundedKcal(bestTdee, hardFloor), cut), cut)
}

/** The phase's own target today for [phase] (after a change), with its macros. */
internal fun PlanNow.phaseTargets(phase: Phase): Targets {
    val kcal = PhaseEngine.dailyTarget(phase, day, weightKg, bestTdee, hardFloor).kcal
    return phaseMacros(kcal, phase)
}

/**
 * Ends the first-launch setup by starting [draft] today from the weight logged in it. Guided when
 * there is an expenditure to start from; else manual at the default until the profile is filled.
 * Nothing is logged yet, so the first budget reaches back to any day.
 */
internal suspend fun startOnboardingPhase(
    core: PlanCore,
    now: PlanNow,
    draft: PhaseSetupDraft,
) {
    val weight = now.weightKg ?: draft.startWeightKg
    val anchored =
        if (draft.kind ==
            PhaseKind.MAINTAIN
        ) {
            draft.copy(startWeightKg = weight, targetWeightKg = weight)
        } else {
            draft.copy(startWeightKg = weight)
        }
    val tdee = now.estimatedTdee ?: EnergyMath.estimatedTdee(now.plan.profile, now.weightKg, now.day.year)
    val phase = anchored.toPhase(core.newId(), now.day, tdee)
    val targets = tdee?.let { phaseStartTargets(phase, now.day, now.weightKg, it, now.plan) }
    core.repos.settings.update { settings ->
        val mode = if (targets != null) PlanMode.COLLABORATIVE else PlanMode.MANUAL
        settings.copy(
            onboardingDone = true,
            plan = settings.plan.copy(mode = mode, goal = phase.toPlanGoal(), autoMacros = true, lastCheckIn = now.day),
        )
    }
    val budget = PlanBudget(PlanBudget.SINCE_ALWAYS, targets ?: Targets.DEFAULT, now.budget.training, BudgetOrigin.SETUP)
    core.repos.plan.startPhase(phase, initialBudget = budget)
}

/**
 * The writes behind the phase flows: starting a phase (closing the one in force), diet breaks,
 * dynamic maintenance's band, a slower bulk, more fat, and the end figures of a closing phase.
 */
internal class PhaseMutations(
    private val core: PlanCore,
) {
    /**
     * Starts [draft] on [startDate]: the phase in force is archived with [closure] (or as changed
     * by the user), the first budget is phase-aware from expenditure, the macros follow the phase
     * again and every acknowledged guardrail speaks again.
     */
    suspend fun startPhase(
        now: PlanNow,
        draft: PhaseSetupDraft,
        startDate: LocalDate,
        closure: PhaseClosure? = null,
        reason: PhaseCloseReason = PhaseCloseReason.USER_CHANGED,
    ): Phase {
        val phase = draft.toPhase(core.newId(), startDate, now.bestTdee)
        val profile = draft.experience?.let { now.plan.profile.copy(experience = it) } ?: now.plan.profile
        val plan =
            now.plan.copy(
                mode = PlanMode.COLLABORATIVE,
                profile = profile,
                goal = phase.toPlanGoal(),
                autoMacros = true,
                dismissedGuardrails = emptyMap(),
                lastCheckIn = startDate,
            )
        val targets = phaseStartTargets(phase, startDate, now.weightKg, now.bestTdee, plan)
        val budget = core.budget(targets, now.budget.training, BudgetOrigin.PHASE_START, startDate)
        val previous = closure ?: now.phase?.let { closureOf(now, it, reason, startDate) }
        core.repos.plan.startPhase(phase, previous, budget)
        core.repos.settings.update {
            it.copy(
                plan =
                    it.plan.copy(
                        mode = plan.mode,
                        profile = plan.profile,
                        goal = plan.goal,
                        autoMacros = true,
                        dismissedGuardrails = emptyMap(),
                        lastCheckIn = startDate,
                    ),
            )
        }
        return phase
    }

    /** The active cut with a break of [weeks] from today, and the break's budget at [targets]. */
    suspend fun dietBreak(
        now: PlanNow,
        weeks: Int,
        targets: Targets,
    ): PhaseChange? {
        val phase = now.phase?.takeIf { it.kind == PhaseKind.CUT && !it.isOnDietBreak(now.day) } ?: return null
        val started = DietBreak(now.day, weeks * DAYS_IN_WEEK, preBreakKcal = now.budget.average.kcal)
        val budget = core.budget(targets, now.budget.training, BudgetOrigin.DIET_BREAK)
        return PhaseChange(phase.copy(dietBreaks = phase.dietBreaks + started), budget)
    }

    /** The running break [weeks] longer; the budget stays. */
    fun extendedBreak(
        now: PlanNow,
        weeks: Int,
    ): PhaseChange? {
        val phase = now.phase ?: return null
        val running = phase.activeDietBreakOn(now.day) ?: return null
        val longer = running.copy(plannedDays = running.plannedDays + weeks * DAYS_IN_WEEK)
        return PhaseChange(phase.copy(dietBreaks = phase.dietBreaks.map { if (it == running) longer else it }), null)
    }

    /** The running break ended today and the cut's own target back, or [targets] when the check-in proposed them. */
    suspend fun endedBreak(
        now: PlanNow,
        targets: Targets? = null,
    ): PhaseChange? {
        val phase = now.phase ?: return null
        val running = phase.activeDietBreakOn(now.day) ?: return null
        val ended = phase.copy(dietBreaks = phase.dietBreaks.map { if (it == running) it.copy(endDate = now.day) else it })
        val budget = core.budget(targets ?: now.phaseTargets(ended), now.budget.training, BudgetOrigin.DIET_BREAK)
        return PhaseChange(ended, budget)
    }

    /** Records an unplanned maintenance week as a completed break, resetting the cut timer and arming the grace window. */
    suspend fun recordedInformalBreak(
        now: PlanNow,
        recorded: CheckInAlternative.RecordInformalBreak,
    ): PhaseChange? {
        val phase = now.phase?.takeIf { it.kind == PhaseKind.CUT && !it.isOnDietBreak(now.day) } ?: return null
        val entry =
            DietBreak(
                startDate = recorded.startDate,
                plannedDays = recorded.days,
                endDate = recorded.endDate,
                preBreakKcal = now.budget.average.kcal,
                reason = DietBreak.REASON_INFORMAL,
            )
        val updated = phase.copy(dietBreaks = (phase.dietBreaks + entry).sortedBy { it.startDate })
        val budget =
            if (recorded.targets == now.budget.average) {
                null
            } else {
                core.budget(recorded.targets, now.budget.training, BudgetOrigin.CHECK_IN)
            }
        return PhaseChange(updated, budget)
    }

    /** The bulk at [ratePct] from today, with its budget. */
    suspend fun slowerBulk(
        now: PlanNow,
        ratePct: Double,
        targets: Targets? = null,
    ): PhaseChange? {
        val phase = now.phase?.takeIf { it.kind == PhaseKind.BULK } ?: return null
        val slower = phase.copy(startRatePct = ratePct, endRatePct = ratePct)
        val budget = core.budget(targets ?: now.phaseTargets(slower), now.budget.training, BudgetOrigin.CHECK_IN)
        return PhaseChange(slower, budget)
    }

    /** Saves a change outside a check-in. */
    suspend fun apply(change: PhaseChange?) {
        change ?: return
        if (core.repos.plan.updateActivePhase(change.phase)) change.budget?.let { core.repos.plan.put(it) }
    }

    /** The bulk's guardrail: down to the lean rate, at least 0.1 % slower. */
    fun slowerBulkRate(now: PlanNow): Double? {
        val phase = now.phase?.takeIf { it.kind == PhaseKind.BULK } ?: return null
        val lean = PhasePresets.leanBulkRatePct(now.plan.profile.experience)
        return minOf(lean, phase.startRatePct - SLOW_BULK_STEP_PCT).coerceAtLeast(PhasePresets.BULK_RATE_RANGE_PCT.start)
    }

    /** Dynamic maintenance anchored at [anchorKg] with a band of ±[bandPct], the phase going on. */
    suspend fun maintenance(
        now: PlanNow,
        anchorKg: Double,
        bandPct: Double,
    ) {
        val phase = now.phase?.takeIf { it.strategy.kind == PhaseKind.MAINTAIN } ?: return
        core.repos.plan.updateActivePhase(phase.copy(targetWeightKg = anchorKg, bandPct = bandPct))
    }

    /** The fat guardrail: the macros follow the phase again, never the lower-fat style, and today is split again. */
    suspend fun raiseFat(now: PlanNow) {
        core.repos.settings.update { settings ->
            val style = if (settings.plan.macroStyle == MacroStyle.LOWER_FAT) MacroStyle.BALANCED else settings.plan.macroStyle
            settings.copy(plan = settings.plan.copy(autoMacros = true, customFat = false, macroStyle = style))
        }
        val fresh = core.now()
        val average = fresh.budget.average
        val phase = fresh.phase
        val next =
            if (phase != null && fresh.plan.mode == PlanMode.COLLABORATIVE) {
                fresh.phaseMacros(average.kcal, phase)
            } else {
                MacroPlanner.split(average.kcal, average.protein, fresh.plan.macroStyle, fresh.weightKg)
            }
        if (next != average) core.save(next, fresh.budget.training, BudgetOrigin.MANUAL)
    }

    /**
     * How [phase] ends on [endDate]: the trend weight and expenditure now, and over its days with
     * enough logged the average intake and how close it came to the day's target.
     */
    suspend fun closureOf(
        now: PlanNow,
        phase: Phase,
        reason: PhaseCloseReason,
        endDate: LocalDate = now.day,
    ): PhaseClosure {
        val lastDay = endDate.minusDays(1)
        val meals =
            if (lastDay.isBefore(phase.startDate)) {
                emptyMap()
            } else {
                core.repos.diary
                    .mealsInRange(phase.startDate, lastDay)
                    .first()
            }
        val days =
            meals.mapNotNull { (date, dayMeals) ->
                val eaten = NutritionCalculator.consumed(dayMeals).kcal
                val target = PlanBudget.on(now.budgets, date).average.kcal
                (eaten to target).takeIf { target > 0 && eaten >= target * COUNTED_DAY_SHARE }
            }
        val avgKcal = days.takeIf { it.isNotEmpty() }?.map { it.first }?.average()
        val avgTarget = days.takeIf { it.isNotEmpty() }?.map { it.second }?.average()
        return PhaseClosure(
            endDate = endDate,
            reason = reason,
            endWeightKg = now.snapshot.latestEwmaKg,
            endTdeeKcal = now.estimatedTdee,
            avgAdherencePct = if (avgKcal != null && avgTarget != null) (avgKcal / avgTarget * PERCENT).roundToInt() else null,
            avgKcal = avgKcal?.roundToInt(),
        )
    }

    private companion object {
        const val SLOW_BULK_STEP_PCT = 0.1
    }
}
