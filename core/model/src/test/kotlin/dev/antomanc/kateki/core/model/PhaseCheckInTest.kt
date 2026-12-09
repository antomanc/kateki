package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class PhaseCheckInTest {
    private val start = LocalDate.of(2026, 1, 5)
    private val today = LocalDate.of(2026, 2, 2)
    private val man = BodyProfile(Sex.MALE, 1990, 180, ActivityLevel.MODERATE)
    private val plan = PlanSettings(mode = PlanMode.COLLABORATIVE, profile = man, lastCheckIn = today.minusDays(7))
    private val cut = PhaseSetup(PhaseStrategy.INVERSE_CUT, startWeightKg = 90.0, targetWeightKg = 80.0).toPhase("cut", start)
    private val current = Targets(kcal = 2000, protein = 190, carbs = 162, fat = 66)

    private fun snapshot(
        trendKg: Double = 87.0,
        tdee: Int? = 2800,
        points: List<WeightTrendPoint> =
            listOf(WeightTrendPoint(today.minusDays(14), 88.6, 88.6), WeightTrendPoint(today, trendKg, trendKg)),
    ) = MetabolicSnapshot(
        trendPoints = points,
        latestRawKg = trendKg,
        latestEwmaKg = trendKg,
        weeklyWeightDeltaKg = -0.8,
        estimatedTdee = tdee,
        confidence = TdeeConfidence.CONFIDENT,
        validIntakeDays = 14,
        weighInCount = 20,
        weighInSpanDays = 27,
        weeklySummary = WeeklyIntakeSummary(7, 2000, 180, 180, 60, 98, emptyList()),
    )

    private fun evaluate(
        phase: Phase = cut,
        current: Targets = this.current,
        plan: PlanSettings = this.plan,
        snapshot: MetabolicSnapshot = snapshot(),
    ) = CheckIns.evaluatePhase(PhaseCheckInContext(today, plan, phase, current, snapshot))!!

    @Test
    fun `a routine check-in follows the taper and breaks the numbers down`() {
        // 30 % of the way (90 → 87 of 90 → 80): rate 0.9 − 0.55 × 0.3 = 0.735 %, 0.64 kg a week, 703 kcal under 2800.
        val result = evaluate()
        val ledger = result.ledger

        assertThat(result.primaryProposal.targets.kcal).isEqualTo(2100)
        assertThat(result.primaryProposal.deltaKcal).isEqualTo(100)
        assertThat(result.primaryProposal.estimatedTdee).isEqualTo(2800)
        // AUTO · CUT: 2.2 g/kg of 87 kg, fat at the style's 30 %.
        assertThat(result.primaryProposal.targets).isEqualTo(Targets(kcal = 2100, protein = 191, carbs = 177, fat = 70))
        assertThat(ledger.estimatedTdeeKcal).isEqualTo(2800)
        assertThat(ledger.ratePct).isWithin(1e-9).of(0.735)
        assertThat(ledger.previousRatePct).isWithin(1e-9).of(0.9)
        // The taper gives back 0.165 % of 87 kg a week: 158 kcal a day.
        assertThat(ledger.taperDeltaKcal).isEqualTo(158)
        assertThat(ledger.expectedWeeklyKg).isWithin(1e-6).of(-0.63945)
        assertThat(ledger.actualWeeklyKg).isEqualTo(-0.8)
        assertThat(ledger.adherencePct).isEqualTo(98)
        assertThat(ledger.rawTargetKcal).isEqualTo(2100)
        assertThat(ledger.isCapped).isFalse()
        assertThat(ledger.progress).isWithin(1e-9).of(0.3)
        assertThat(result.guardrails.allClear).isTrue()
        assertThat(result.alternatives).isEmpty()
        assertThat(result.isMilestone).isFalse()
        assertThat(result.isDietBreakEnding).isFalse()
    }

    @Test
    fun `routine adjustments move at most 250 kcal, a phase change since the last check-in moves all the way`() {
        val routine = evaluate(current = current.copy(kcal = 1700))
        assertThat(routine.primaryProposal.targets.kcal).isEqualTo(1950)
        assertThat(routine.ledger.isCapped).isTrue()
        assertThat(routine.ledger.rawTargetKcal).isEqualTo(2100)

        val fresh = evaluate(current = current.copy(kcal = 1700), plan = plan.copy(lastCheckIn = start.minusDays(7)))
        assertThat(fresh.primaryProposal.targets.kcal).isEqualTo(2100)
        assertThat(fresh.primaryProposal.deltaKcal).isEqualTo(400)
        assertThat(fresh.ledger.isCapped).isFalse()
        assertThat(evaluate(current = current.copy(kcal = 1700), plan = plan.copy(lastCheckIn = null)).ledger.targetKcal).isEqualTo(2100)
    }

    @Test
    fun `a diet break ending resumes the cut at once and offers another week`() {
        val ending = cut.copy(dietBreaks = listOf(DietBreak(today.minusDays(12), 14, preBreakKcal = 2100)))
        val result = evaluate(phase = ending, current = current.copy(kcal = 2800))

        assertThat(result.isDietBreakEnding).isTrue()
        assertThat(result.primaryProposal.targets.kcal).isEqualTo(2100)
        assertThat(result.primaryProposal.deltaKcal).isEqualTo(-700)
        assertThat(result.ledger.ratePct).isWithin(1e-9).of(0.735)
        assertThat(result.alternatives).containsExactly(CheckInAlternative.ExtendDietBreak(weeks = 1))
    }

    @Test
    fun `during a diet break protein and fat stay at the cut's and the extra energy is carbs`() {
        val onBreak = cut.copy(dietBreaks = listOf(DietBreak(today.minusDays(2), 14, preBreakKcal = 2100)))
        val result = evaluate(phase = onBreak, current = Targets(2800, 191, 352, 70))

        assertThat(result.isDietBreakEnding).isFalse()
        assertThat(result.primaryProposal.targets).isEqualTo(Targets(kcal = 2800, protein = 191, carbs = 352, fat = 70))
        assertThat(result.primaryProposal.deltaKcal).isEqualTo(0)
        assertThat(result.ledger.ratePct).isEqualTo(0.0)
        assertThat(result.ledger.expectedWeeklyKg).isEqualTo(0.0)
        val resume = result.alternatives.single() as CheckInAlternative.ResumeCut
        assertThat(resume.targets.kcal).isEqualTo(2100)
    }

    @Test
    fun `a long cut offers a diet break, a longer one an exit to maintenance`() {
        val long = evaluate(phase = cut.copy(startDate = today.minusWeeks(13)))
        assertThat(long.guardrails.active.map { it.kind }).containsExactly(GuardrailKind.CUT_DURATION)
        assertThat(long.primaryProposal.targets.kcal).isEqualTo(2100)
        val start = long.alternatives.single() as CheckInAlternative.StartDietBreak
        assertThat(start.weeks).isEqualTo(2)
        assertThat(start.targets).isEqualTo(Targets(kcal = 2800, protein = 191, carbs = 352, fat = 70))

        val longer = evaluate(phase = cut.copy(startDate = today.minusWeeks(16)))
        val exit = longer.alternatives.single() as CheckInAlternative.TransitionToMaintenance
        // AUTO · MAINTAIN: 1.8 g/kg.
        assertThat(exit.targets.kcal).isEqualTo(2800)
        assertThat(exit.targets.protein).isEqualTo(157)
    }

    @Test
    fun `a milestone proposes maintenance at expenditure in one step`() {
        val points = (0..5).map { WeightTrendPoint(today.minusDays(it.toLong()), 79.8, 79.8) }
        val result = evaluate(snapshot = snapshot(trendKg = 79.8, points = points))

        assertThat(result.isMilestone).isTrue()
        assertThat(result.primaryProposal.targets.kcal).isEqualTo(2800)
        assertThat(result.primaryProposal.deltaKcal).isEqualTo(800)
        assertThat(result.primaryProposal.targets.protein).isEqualTo(144)
        assertThat(result.alternatives.filterIsInstance<CheckInAlternative.TransitionToMaintenance>()).isEmpty()
    }

    @Test
    fun `a bulk gaining too fast offers a slower rate`() {
        val bulk = PhaseSetup(PhaseStrategy.LEAN_BULK, 80.0, targetWeightKg = 86.0).toPhase("bulk", today.minusWeeks(4))
        val points = listOf(WeightTrendPoint(today.minusDays(14), 80.0, 80.0), WeightTrendPoint(today, 80.8, 80.8))
        val result =
            evaluate(
                phase = bulk,
                current = Targets(2950, 150, 400, 80),
                plan = plan.copy(profile = man.copy(experience = TrainingExperience.INTERMEDIATE)),
                snapshot = snapshot(trendKg = 80.8, points = points),
            )

        assertThat(result.guardrails.active.map { it.kind }).containsExactly(GuardrailKind.BULK_RATE_HIGH)
        val slower = result.alternatives.single() as CheckInAlternative.SlowBulk
        assertThat(slower.newRatePct).isWithin(1e-9).of(0.15)
        // 0.15 % of 80.8 kg = 0.12 kg a week, × 5500 / 7 = 95 kcal over 2800.
        assertThat(slower.targets.kcal).isEqualTo(2900)
    }

    @Test
    fun `nothing to propose without an expenditure estimate`() {
        val context = PhaseCheckInContext(today, plan, cut, current, snapshot(tdee = null))

        assertThat(CheckIns.evaluatePhase(context)).isNull()
    }
}
