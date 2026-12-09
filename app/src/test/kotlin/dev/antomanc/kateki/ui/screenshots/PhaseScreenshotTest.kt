package dev.antomanc.kateki.ui.screenshots

import dev.antomanc.kateki.core.data.plan.PhaseClosure
import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.CheckInDecision
import dev.antomanc.kateki.core.model.DietBreak
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseCloseReason
import dev.antomanc.kateki.core.model.PhaseEngine
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.SignalLevel
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TrajectoryStart
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import dev.antomanc.kateki.ui.app.KatekiTab
import dev.antomanc.kateki.ui.components.KcalTargetStep
import dev.antomanc.kateki.ui.plan.CheckInRitualState
import dev.antomanc.kateki.ui.plan.DietBreakDraft
import dev.antomanc.kateki.ui.plan.MilestoneState
import dev.antomanc.kateki.ui.plan.PhaseData
import dev.antomanc.kateki.ui.plan.PhaseSetupDraft
import dev.antomanc.kateki.ui.plan.PhaseSetupState
import dev.antomanc.kateki.ui.plan.PlanFlowOverlay
import dev.antomanc.kateki.ui.plan.SetupContext
import dev.antomanc.kateki.ui.plan.buildState
import dev.antomanc.kateki.ui.plan.project
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
import dev.antomanc.kateki.ui.components.DayIntake as ChartDayIntake

private const val COMPACT = "it-w360dp-h800dp-xxhdpi"
private const val UNFOLDED = "it-w720dp-h840dp-xhdpi"

/**
 * Goldens for Kateki's science-based phase & journey UX: Trend travel journal (cut, diet break,
 * dynamic maintenance at 360dp & 720dp), Phase Setup (choose, 720dp side-by-side, preview chart),
 * Weekly Check-in 3-step ritual, Diet Break planning, Milestone recap with HankoSeal, and Diary
 * with the phase header chip and compact check-in pill.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhaseScreenshotTest : ScreenshotHarness() {
    private val cutPhase =
        Phase(
            id = "cut-1",
            kind = PhaseKind.CUT,
            strategy = PhaseStrategy.INVERSE_CUT,
            startDate = today.minusWeeks(5),
            startWeightKg = 78.4,
            targetWeightKg = 71.4,
            startRatePct = 0.90,
            endRatePct = 0.35,
            startTdeeKcal = 2560,
            maxProgressRatio = 0.45,
        )

    private val breakPhase =
        cutPhase.copy(
            dietBreaks = listOf(DietBreak(startDate = today.minusDays(4), plannedDays = 14, preBreakKcal = 2020)),
        )

    private val maintenancePhase =
        Phase(
            id = "maint-1",
            kind = PhaseKind.MAINTAIN,
            strategy = PhaseStrategy.DYNAMIC_MAINTENANCE,
            startDate = today.minusWeeks(3),
            startWeightKg = 75.0,
            targetWeightKg = 75.0,
            bandPct = 1.0,
            startTdeeKcal = 2480,
        )

    private val sampleLogs =
        listOf(
            WeeklyCheckInLog(
                id = "log-3",
                date = today.minusWeeks(1),
                phaseId = cutPhase.id,
                trendWeightKg = 75.4,
                estimatedTdeeKcal = 2490,
                previousKcal = 1960,
                proposedKcal = 2010,
                appliedKcal = 2010,
                appliedProteinG = 165,
                appliedCarbsG = 200,
                appliedFatG = 61,
                decision = CheckInDecision.APPLIED,
                biofeedback = Biofeedback(SignalLevel.GOOD, SignalLevel.MODERATE, SignalLevel.MODERATE, SignalLevel.GOOD),
            ),
            WeeklyCheckInLog(
                id = "log-2",
                date = today.minusWeeks(2),
                phaseId = cutPhase.id,
                trendWeightKg = 76.0,
                estimatedTdeeKcal = 2510,
                previousKcal = 1920,
                proposedKcal = 1960,
                appliedKcal = 1960,
                appliedProteinG = 165,
                appliedCarbsG = 188,
                appliedFatG = 61,
                decision = CheckInDecision.APPLIED,
                biofeedback = Biofeedback(SignalLevel.GOOD, SignalLevel.GOOD, SignalLevel.MODERATE, SignalLevel.GOOD),
            ),
        )

    private val archivedBulk =
        Phase(
            id = "bulk-0",
            kind = PhaseKind.BULK,
            strategy = PhaseStrategy.LEAN_BULK,
            startDate = today.minusWeeks(22),
            endDate = today.minusWeeks(6),
            startWeightKg = 75.2,
            endWeightKg = 78.4,
            startRatePct = 0.25,
            endRatePct = 0.25,
            avgAdherencePct = 92,
            avgKcal = 2740,
            closeReason = PhaseCloseReason.TARGET_REACHED,
        )

    private val enrichedTrend
        get() =
            trend.copy(
                allTrendPoints = demoSnapshot.trendPoints.toImmutableList(),
                allPhases = persistentListOf(archivedBulk, cutPhase),
                dailyIntakes =
                    demoSnapshot.weeklySummary.dailyBars
                        .map { ChartDayIntake(it.date, it.nutrients.kcal) }
                        .toImmutableList(),
                kcalSteps = persistentListOf(KcalTargetStep(today.minusWeeks(5), 2050)),
            )

    private fun phasePlan(
        active: Phase,
        due: Boolean = false,
        flow: PlanFlowOverlay = PlanFlowOverlay.None,
    ) = buildState(
        day = today,
        metabolic = demoSnapshot,
        budget = demoBudget,
        settings = settings.copy(plan = demoPlanSettings.copy(lastCheckIn = if (due) today.minusWeeks(1) else today.minusDays(2))),
        phases = PhaseData(active, listOf(archivedBulk), sampleLogs),
    ).copy(todayTargets = demoBudget.on(today, null), flow = flow)

    private val setupContext
        get() =
            SetupContext(
                start = TrajectoryStart(today, 78.0, 2500, demoPlanSettings.profile),
                recommended = PhaseStrategy.INVERSE_CUT,
                checkInDay = DayOfWeek.MONDAY,
            )

    private val inverseDraft
        get() = PhaseSetupDraft.defaults(PhaseStrategy.INVERSE_CUT, 78.0, demoPlanSettings.profile).copy(targetWeightKg = 72.0)

    @Test
    @Config(qualifiers = COMPACT)
    fun trendPhaseCut360Washi() =
        capture("trend_phase_cut_360", dark = false, state(), tab = KatekiTab.TREND, trend = enrichedTrend, plan = phasePlan(cutPhase))

    @Test
    @Config(qualifiers = COMPACT)
    fun trendPhaseCut360Sumi() =
        capture("trend_phase_cut_360", dark = true, state(), tab = KatekiTab.TREND, trend = enrichedTrend, plan = phasePlan(cutPhase))

    @Test
    @Config(qualifiers = UNFOLDED)
    fun trendPhaseCut720Washi() =
        capture("trend_phase_cut_720", dark = false, state(), tab = KatekiTab.TREND, trend = enrichedTrend, plan = phasePlan(cutPhase))

    @Test
    @Config(qualifiers = UNFOLDED)
    fun trendPhaseCut720Sumi() =
        capture("trend_phase_cut_720", dark = true, state(), tab = KatekiTab.TREND, trend = enrichedTrend, plan = phasePlan(cutPhase))

    @Test
    @Config(qualifiers = COMPACT)
    fun trendPhaseBreak360Washi() =
        capture(
            "trend_phase_break_360",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = enrichedTrend.copy(allPhases = persistentListOf(breakPhase)),
            plan = phasePlan(breakPhase),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun trendPhaseMaint360Washi() =
        capture(
            "trend_phase_maint_360",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = enrichedTrend.copy(allPhases = persistentListOf(maintenancePhase)),
            plan = phasePlan(maintenancePhase),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun dayPhaseCheckIn360Washi() =
        capture("day_phase_360", dark = false, state(), plan = phasePlan(cutPhase, due = true))

    @Test
    @Config(qualifiers = COMPACT)
    fun dayPhaseCheckIn360Sumi() =
        capture("day_phase_360", dark = true, state(), plan = phasePlan(cutPhase, due = true))

    @Test
    @Config(qualifiers = COMPACT)
    fun phaseSetupChoose360Washi() =
        capture(
            "phase_setup_choose_360",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = enrichedTrend,
            plan = phasePlan(cutPhase, flow = PlanFlowOverlay.Setup(PhaseSetupState.Choosing(), setupContext)),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun phaseSetupPreview360Washi() {
        val proj = inverseDraft.project(setupContext.start)
        val flow = PlanFlowOverlay.Setup(PhaseSetupState.Previewing(inverseDraft, proj, selectedWeek = 2), setupContext)
        capture(
            "phase_setup_preview_360",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = enrichedTrend,
            plan = phasePlan(cutPhase, flow = flow),
        )
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun phaseSetupPreview360Sumi() {
        val proj = inverseDraft.project(setupContext.start)
        val flow = PlanFlowOverlay.Setup(PhaseSetupState.Previewing(inverseDraft, proj, selectedWeek = 2), setupContext)
        capture(
            "phase_setup_preview_360",
            dark = true,
            state(),
            tab = KatekiTab.TREND,
            trend = enrichedTrend,
            plan = phasePlan(cutPhase, flow = flow),
        )
    }

    @Test
    @Config(qualifiers = UNFOLDED)
    fun phaseSetupConfigure720Washi() {
        val proj = inverseDraft.project(setupContext.start)
        val flow = PlanFlowOverlay.Setup(PhaseSetupState.Configuring(inverseDraft, proj, selectedWeek = 3), setupContext)
        capture(
            "phase_setup_configure_720",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = enrichedTrend,
            plan = phasePlan(cutPhase, flow = flow),
        )
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun checkInLedger360Washi() {
        val built = phasePlan(cutPhase, due = true)
        val checkInPlan = built.phaseCheckIn!!
        val flow = PlanFlowOverlay.CheckIn(CheckInRitualState.Ledger(Biofeedback(), checkInPlan))
        capture("checkin_ledger_360", dark = false, state(), plan = built.copy(flow = flow))
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun checkInProposal360Sumi() {
        val built = phasePlan(cutPhase, due = true)
        val checkInPlan = built.phaseCheckIn!!
        val flow = PlanFlowOverlay.CheckIn(CheckInRitualState.Proposal(Biofeedback(), checkInPlan))
        capture("checkin_proposal_360", dark = true, state(), plan = built.copy(flow = flow))
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun dietBreakPlan360Washi() {
        val draft =
            DietBreakDraft.Planning(
                weeks = 2,
                startDate = today,
                targets = Targets(2480, 165, 326, 61),
                cutTargets = Targets(1960, 165, 196, 61),
            )
        capture("diet_break_plan_360", dark = false, state(), plan = phasePlan(cutPhase, flow = PlanFlowOverlay.Break(draft)))
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun milestoneRecap360Washi() {
        val closure =
            PhaseClosure(
                endDate = today,
                reason = PhaseCloseReason.TARGET_REACHED,
                endWeightKg = 71.4,
                endTdeeKcal = 2470,
                avgAdherencePct = 91,
                avgKcal = 2080,
            )
        val proj = PhaseEngine.projectTrajectory(cutPhase, TrajectoryStart(cutPhase.startDate, 78.4, 2560, demoPlanSettings.profile))
        val flow = PlanFlowOverlay.Milestone(MilestoneState.Recap(cutPhase, closure, proj))
        capture("milestone_recap_360", dark = false, state(), plan = phasePlan(cutPhase, flow = flow))
    }
}
