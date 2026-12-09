package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class PhaseTest {
    private val start = LocalDate.of(2026, 1, 5)
    private val cut = PhaseSetup(PhaseStrategy.INVERSE_CUT, startWeightKg = 90.0, targetWeightKg = 80.0).toPhase("p1", start)

    @Test
    fun `an inverse cut starts from the balanced preset and clamps custom rates to their rulers`() {
        assertThat(cut.kind).isEqualTo(PhaseKind.CUT)
        assertThat(cut.startRatePct).isEqualTo(0.90)
        assertThat(cut.endRatePct).isEqualTo(0.35)
        assertThat(cut.bandPct).isNull()

        val gentle = PhaseSetup.inverseCut(InverseCutPreset.GENTLE, 90.0, 80.0).toPhase("p", start)
        assertThat(gentle.startRatePct to gentle.endRatePct).isEqualTo(0.75 to 0.30)
        val decisive = PhaseSetup.inverseCut(InverseCutPreset.DECISIVE, 90.0, 80.0).toPhase("p", start)
        assertThat(decisive.startRatePct to decisive.endRatePct).isEqualTo(1.0 to 0.40)

        val custom = PhaseSetup(PhaseStrategy.INVERSE_CUT, 90.0, 80.0, startRatePct = 1.5, endRatePct = 0.1).toPhase("p", start)
        assertThat(custom.startRatePct).isEqualTo(1.2)
        assertThat(custom.endRatePct).isEqualTo(0.25)
    }

    @Test
    fun `linear and mini cuts hold their rate within range, a mini cut lasts three to six weeks`() {
        assertThat(PhaseSetup(PhaseStrategy.LINEAR_CUT, 80.0).toPhase("p", start).startRatePct).isEqualTo(0.5)
        val steep = PhaseSetup(PhaseStrategy.LINEAR_CUT, 80.0, startRatePct = 2.0).toPhase("p", start)
        assertThat(steep.startRatePct to steep.endRatePct).isEqualTo(1.0 to 1.0)

        val mini = PhaseSetup(PhaseStrategy.MINI_CUT, 80.0).toPhase("p", start)
        assertThat(mini.plannedWeeks).isEqualTo(4)
        assertThat(mini.startRatePct).isEqualTo(0.85)
        assertThat(PhaseSetup(PhaseStrategy.MINI_CUT, 80.0, plannedWeeks = 10).toPhase("p", start).plannedWeeks).isEqualTo(6)
    }

    @Test
    fun `maintenance gets its band, bulks their rate by training experience`() {
        val maintenance = PhaseSetup(PhaseStrategy.DYNAMIC_MAINTENANCE, 75.0).toPhase("p", start)
        assertThat(maintenance.kind).isEqualTo(PhaseKind.MAINTAIN)
        assertThat(maintenance.bandPct).isEqualTo(1.0)
        assertThat(maintenance.startRatePct).isEqualTo(0.0)
        assertThat(PhasePresets.MAINTENANCE_BAND_PRESETS_PCT).containsExactly(0.75, 1.0, 1.5).inOrder()

        fun lean(experience: TrainingExperience?) =
            PhaseSetup(PhaseStrategy.LEAN_BULK, 70.0, experience = experience).toPhase("p", start).startRatePct
        assertThat(lean(TrainingExperience.BEGINNER)).isEqualTo(0.35)
        assertThat(lean(TrainingExperience.INTERMEDIATE)).isEqualTo(0.25)
        assertThat(lean(TrainingExperience.ADVANCED)).isEqualTo(0.15)
        assertThat(lean(null)).isEqualTo(0.25)
        assertThat(PhaseSetup(PhaseStrategy.MODERATE_BULK, 70.0).toPhase("p", start).startRatePct).isEqualTo(0.5)
        assertThat(PhaseSetup(PhaseStrategy.LEAN_BULK, 70.0).toPhase("p", start).kind).isEqualTo(PhaseKind.BULK)
    }

    @Test
    fun `scheduled breaks belong to cuts only`() {
        val scheduled =
            PhaseSetup(
                PhaseStrategy.LINEAR_CUT,
                80.0,
                scheduledBreakEveryWeeks = 6,
                scheduledBreakWeeks = 1,
            ).toPhase("p", start)
        assertThat(scheduled.scheduledBreakEveryWeeks to scheduled.scheduledBreakWeeks).isEqualTo(6 to 1)
        val bulk = PhaseSetup(PhaseStrategy.LEAN_BULK, 80.0, scheduledBreakEveryWeeks = 6, scheduledBreakWeeks = 1).toPhase("p", start)
        assertThat(bulk.scheduledBreakEveryWeeks).isNull()
        assertThat(bulk.scheduledBreakWeeks).isNull()
    }

    @Test
    fun `a diet break counts its days, today included while it runs`() {
        val breakStart = LocalDate.of(2026, 3, 2)
        val ongoing = DietBreak(breakStart, plannedDays = 14, preBreakKcal = 2000)
        assertThat(ongoing.plannedEndDate).isEqualTo(LocalDate.of(2026, 3, 16))
        assertThat(ongoing.actualDays(LocalDate.of(2026, 3, 6))).isEqualTo(5)
        assertThat(ongoing.remainingDays(LocalDate.of(2026, 3, 6))).isEqualTo(9)
        assertThat(ongoing.isActiveOn(LocalDate.of(2026, 4, 1))).isTrue()

        val ended = ongoing.copy(endDate = LocalDate.of(2026, 3, 16))
        assertThat(ended.actualDays(LocalDate.of(2026, 5, 1))).isEqualTo(14)
        assertThat(ended.remainingDays(LocalDate.of(2026, 3, 10))).isEqualTo(0)
        assertThat(ended.isActiveOn(LocalDate.of(2026, 3, 15))).isTrue()
        assertThat(ended.isActiveOn(LocalDate.of(2026, 3, 16))).isFalse()
        assertThat(ended.isActiveOn(LocalDate.of(2026, 3, 1))).isFalse()
    }

    @Test
    fun `a diet break pauses the cut's weeks and restarts its continuous count`() {
        val phase = cut.copy(dietBreaks = listOf(DietBreak(LocalDate.of(2026, 3, 2), 14, LocalDate.of(2026, 3, 16), 1900)))
        val after = LocalDate.of(2026, 3, 30)

        // 84 calendar days, 14 of them on the break.
        assertThat(phase.totalDietBreakDays(after)).isEqualTo(14)
        assertThat(phase.effectiveActiveDays(after)).isEqualTo(70)
        assertThat(phase.effectiveActiveWeeks(after)).isEqualTo(10.0)
        assertThat(phase.continuousCutDaysSinceLastBreak(after)).isEqualTo(14)
        assertThat(phase.continuousCutWeeks(after)).isEqualTo(2.0)

        val during = LocalDate.of(2026, 3, 10)
        assertThat(phase.isOnDietBreak(during)).isTrue()
        assertThat(phase.activeDietBreakOn(during)?.preBreakKcal).isEqualTo(1900)
        assertThat(phase.totalDietBreakDays(during)).isEqualTo(8)
        assertThat(phase.continuousCutDaysSinceLastBreak(during)).isEqualTo(0)

        assertThat(phase.continuousCutWeeks(LocalDate.of(2026, 2, 2))).isEqualTo(4.0)
        assertThat(phase.effectiveActiveDays(start.minusDays(3))).isEqualTo(0)
    }

    @Test
    fun `the last transition is the latest start or end of the phase or a break`() {
        val phase = cut.copy(dietBreaks = listOf(DietBreak(LocalDate.of(2026, 3, 2), 14, LocalDate.of(2026, 3, 16), 1900)))

        assertThat(phase.lastTransitionDate(LocalDate.of(2026, 2, 1))).isEqualTo(start)
        assertThat(phase.lastTransitionDate(LocalDate.of(2026, 3, 10))).isEqualTo(LocalDate.of(2026, 3, 2))
        assertThat(phase.lastTransitionDate(LocalDate.of(2026, 3, 30))).isEqualTo(LocalDate.of(2026, 3, 16))
    }

    @Test
    fun `a phase bridges to the older goal model`() {
        assertThat(cut.toPlanGoal()).isEqualTo(PlanGoal(GoalDirection.LOSE, 0.90, 80.0))
        assertThat(cut.toPlanGoal(progress = 1.0).weeklyRatePct).isWithin(1e-9).of(0.35)
        val bulk = PhaseSetup(PhaseStrategy.LEAN_BULK, 70.0, 74.0).toPhase("b", start)
        assertThat(bulk.toPlanGoal()).isEqualTo(PlanGoal(GoalDirection.GAIN, 0.25, 74.0))
        val maintenance = PhaseSetup(PhaseStrategy.DYNAMIC_MAINTENANCE, 75.0).toPhase("m", start)
        assertThat(maintenance.toPlanGoal().direction).isEqualTo(GoalDirection.MAINTAIN)
    }

    @Test
    fun `lean mass needs a plausible body fat and a weight`() {
        assertThat(BodyProfile(bodyFatPct = 20.0).leanMassKg(80.0)).isWithin(1e-9).of(64.0)
        assertThat(BodyProfile(bodyFatPct = 70.0).leanMassKg(80.0)).isNull()
        assertThat(BodyProfile(bodyFatPct = 20.0).leanMassKg(null)).isNull()
        assertThat(BodyProfile().leanMassKg(80.0)).isNull()
        assertThat(BodyProfile(Sex.MALE, 1990, 180, ActivityLevel.LIGHT).isComplete).isTrue()
    }

    @Test
    fun `acknowledging a guardrail remembers its severity`() {
        val guardrail =
            Guardrail(
                GuardrailKind.CUT_DURATION,
                GuardrailLevel.ADVISORY,
                GuardrailAction.START_DIET_BREAK,
                GuardrailMetrics(12.0, 12.0, GuardrailUnit.WEEKS),
                "source",
            )

        assertThat(PlanSettings().dismiss(guardrail).dismissedGuardrails).containsExactly("CUT_DURATION", guardrail.severity)
        assertThat(PlanSettings.PROTEIN_PRESETS).containsExactly(1.6, 1.8, 2.0, 2.2, 2.4).inOrder()
        assertThat(PlanSettings().autoMacros).isTrue()
    }
}
