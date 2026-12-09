package dev.antomanc.kateki.ui.plan

import dev.antomanc.kateki.core.model.CheckInStatus
import dev.antomanc.kateki.core.model.CheckIns
import dev.antomanc.kateki.core.model.EnergyMath
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.GuardrailInputs
import dev.antomanc.kateki.core.model.GuardrailReport
import dev.antomanc.kateki.core.model.Guardrails
import dev.antomanc.kateki.core.model.MacroContext
import dev.antomanc.kateki.core.model.MacroPlanner
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseCheckInContext
import dev.antomanc.kateki.core.model.PhaseCheckInPlan
import dev.antomanc.kateki.core.model.PhaseEngine
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TrajectoryStart
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import java.time.LocalDate

/** The phases as saved: the active one, the archive (most recent first) and the check-in log (newest first). */
internal data class PhaseData(
    val active: Phase?,
    val history: List<Phase>,
    val logs: List<WeeklyCheckInLog>,
)

internal fun buildState(
    day: LocalDate,
    metabolic: MetabolicSnapshot,
    budget: PlanBudget,
    settings: UserSettings,
    phases: PhaseData = PhaseData(null, emptyList(), emptyList()),
): PlanUiState {
    val plan = settings.plan
    val weight = metabolic.latestEwmaKg ?: metabolic.latestRawKg
    val floor = EnergyMath.floorKcal(plan.profile, weight, day.year)
    val profileTdee = EnergyMath.estimatedTdee(plan.profile, weight, day.year)
    val phase = phases.active
    val guided = plan.mode == PlanMode.COLLABORATIVE
    val phaseCheckIn =
        phase?.takeIf { guided }?.let {
            CheckIns.evaluatePhase(PhaseCheckInContext(day, plan, it, budget.average, metabolic, phases.logs))
        }
    val tdee = metabolic.estimatedTdee ?: profileTdee ?: budget.average.kcal
    val projection = phase?.let { PhaseEngine.projectTrajectory(it, TrajectoryStart(day, weight ?: startWeight(it), tdee, plan.profile)) }
    val legacy = CheckIns.evaluate(day, plan, budget.average, metabolic.checkInInputs(), floor)
    return PlanUiState(
        today = day,
        settings = plan,
        budget = budget,
        weightKg = weight,
        estimatedTdee = metabolic.estimatedTdee,
        confidence = metabolic.confidence,
        profileTdee = profileTdee,
        floorKcal = floor,
        guidedTargets = guidedTargets(plan, weight, metabolic.estimatedTdee, day),
        projectedDate = if (phase != null) projection?.endDate?.takeIf { phase.targetWeightKg != null } else goalDate(plan, weight, day),
        weeklyRateKg = weight?.let { weeklyRateKg(phase, plan.goal, it, day) },
        checkIn = if (phase == null) legacy else phaseStatus(legacy, phaseCheckIn),
        warnings = warnings(plan, metabolic, phase, weight, floor, profileTdee).toImmutableSet(),
        onboardingDone = settings.onboardingDone,
        isLoaded = true,
        phase = phase,
        phaseHistory = phases.history.toImmutableList(),
        checkInLogs = phases.logs.toImmutableList(),
        hero = phaseHero(phase, day, metabolic.latestEwmaKg, projection),
        timeline = phaseTimeline(phase, day, projection),
        projection = projection,
        phaseCheckIn = phaseCheckIn,
        checkInDue = guided && CheckIns.isDue(day, plan),
        guardrails = phaseCheckIn?.guardrails ?: guardrails(day, plan, phase, budget.average, metabolic, phases.logs),
        inGraceWindow = metabolic.inTransitionGraceWindow,
    )
}

private fun startWeight(phase: Phase): Double = phase.startWeightKg ?: MacroPlanner.FALLBACK_WEIGHT_KG

private fun goalDate(
    plan: PlanSettings,
    weight: Double?,
    day: LocalDate,
): LocalDate? = EnergyMath.projectedDate(plan.goal, weight, day)

/** Signed kg a week: the phase's rate in force, or the older goal's. */
private fun weeklyRateKg(
    phase: Phase?,
    goal: PlanGoal,
    weightKg: Double,
    day: LocalDate,
): Double {
    if (phase == null) return EnergyMath.weeklyRateKg(goal, weightKg)
    if (phase.isOnDietBreak(day)) return 0.0
    val rate = PhaseEngine.currentRatePct(phase, PhaseEngine.progress(phase, weightKg, day))
    return PhaseEngine.weeklyChangeKg(phase.kind, rate, weightKg)
}

/** A phase's check-in replaces the goal's proposal; until it has an estimate it waits like the goal's. */
private fun phaseStatus(
    legacy: CheckInStatus,
    plan: PhaseCheckInPlan?,
): CheckInStatus =
    when {
        legacy !is CheckInStatus.Due -> legacy
        plan != null -> CheckInStatus.Due(plan.primaryProposal, goalReached = plan.isMilestone)
        else -> legacy
    }

/** The guardrails without a check-in plan (manual mode, or no estimate yet): energy and fat still count. */
private fun guardrails(
    day: LocalDate,
    plan: PlanSettings,
    phase: Phase?,
    targets: Targets,
    metabolic: MetabolicSnapshot,
    logs: List<WeeklyCheckInLog>,
): GuardrailReport =
    Guardrails.evaluate(
        GuardrailInputs(
            today = day,
            phase = phase,
            profile = plan.profile,
            targets = targets,
            trendWeightKg = metabolic.latestEwmaKg,
            estimatedTdeeKcal = metabolic.estimatedTdee,
            recentRatePct = PhaseEngine.recentRatePct(metabolic.trendPoints),
            checkInLogs = logs,
            dismissed = plan.dismissedGuardrails,
        ),
    )

/** The older goal's warnings; with a phase the guardrails say these things, so only the profile's remains. */
private fun warnings(
    plan: PlanSettings,
    metabolic: MetabolicSnapshot,
    phase: Phase?,
    weight: Double?,
    floor: Int,
    profileTdee: Int?,
): Set<PlanWarning> =
    buildSet {
        if (!plan.profile.isComplete) add(PlanWarning.PROFILE_INCOMPLETE)
        if (phase != null) return@buildSet
        val target = plan.goal.targetWeightKg
        val height = plan.profile.heightCm
        if (target != null && height != null && EnergyMath.bmi(target, height) < EnergyMath.MIN_HEALTHY_BMI) {
            add(PlanWarning.GOAL_BMI_LOW)
        }
        if (plan.goal.direction == GoalDirection.GAIN && plan.goal.weeklyRatePct > PlanGoal.GAIN_WARNING_RATE_PCT) {
            add(PlanWarning.FAST_GAIN)
        }
        val tdee = metabolic.estimatedTdee ?: profileTdee
        if (plan.mode == PlanMode.COLLABORATIVE && tdee != null && weight != null) {
            val wanted = tdee + EnergyMath.dailyAdjustmentKcal(plan.goal, weight)
            if (wanted < floor) add(PlanWarning.AT_FLOOR)
        }
    }

/** The day a new phase starts on: its kcal from expenditure, its macros phase-aware. */
internal fun phaseStartTargets(
    phase: Phase,
    day: LocalDate,
    weightKg: Double?,
    tdeeKcal: Int,
    plan: PlanSettings,
): Targets {
    val floor = EnergyMath.hardFloorKcal(plan.profile, weightKg)
    val kcal = PhaseEngine.dailyTarget(phase, day, weightKg ?: phase.startWeightKg, tdeeKcal, floor).kcal
    return MacroPlanner.recommendedMacros(kcal, MacroContext(phase.kind, weightKg ?: phase.startWeightKg, plan.profile, plan.macroStyle))
}
