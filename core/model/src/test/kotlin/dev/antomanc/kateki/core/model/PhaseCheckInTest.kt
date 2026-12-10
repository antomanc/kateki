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
        weeklySummary: WeeklyIntakeSummary = WeeklyIntakeSummary(7, 2000, 180, 180, 60, 98, emptyList()),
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
        weeklySummary = weeklySummary,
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

    @Test
    fun `a high-intake week on a cut holds downward cuts steady without blocking a taper raise`() {
        val highWeek = WeeklyIntakeSummary(7, 2320, 180, 250, 66, adherencePct = 116, emptyList())
        // Lower TDEE (2500) would normally cut from 2000 → 1800, but high intake holds at 2000.
        val held = evaluate(snapshot = snapshot(tdee = 2500, weeklySummary = highWeek))
        assertThat(held.ledger.holdReason).isEqualTo(CheckInHoldReason.HIGH_INTAKE_WEEK)
        assertThat(held.ledger.isHighIntakeWeek).isTrue()
        assertThat(held.ledger.isCapped).isFalse()
        assertThat(held.primaryProposal.targets).isEqualTo(current)
        assertThat(held.primaryProposal.deltaKcal).isEqualTo(0)

        // When TDEE + taper wants to raise kcal (2000 → 2100), the raise is never blocked.
        val raised = evaluate(snapshot = snapshot(tdee = 2800, weeklySummary = highWeek))
        assertThat(raised.ledger.holdReason).isNull()
        assertThat(raised.ledger.isHighIntakeWeek).isTrue()
        assertThat(raised.primaryProposal.targets.kcal).isEqualTo(2100)
    }

    @Test
    fun `two recent over-target days before check-in also hold a downward cut`() {
        val bars =
            (7 downTo 1).map { offset ->
                val kcal = if (offset <= 2) 2400 else 1900
                DayIntake(today.minusDays(offset.toLong()), RoundedNutrients(kcal, 170, 210, 65), targetKcal = 2000, complete = true)
            }
        val summary = WeeklyIntakeSummary(7, 2043, 170, 210, 65, adherencePct = 102, dailyBars = bars)

        val held = evaluate(snapshot = snapshot(tdee = 2500, weeklySummary = summary))
        assertThat(held.ledger.holdReason).isEqualTo(CheckInHoldReason.HIGH_INTAKE_WEEK)
        assertThat(held.primaryProposal.targets).isEqualTo(current)
        assertThat(held.alternatives.filterIsInstance<CheckInAlternative.RecordInformalBreak>()).isEmpty()
    }

    @Test
    fun `an incomplete logging week holds downward cuts steady`() {
        val sparse = WeeklyIntakeSummary(daysLogged = 4, avgKcal = 1950, 175, 175, 60, adherencePct = 98, emptyList())

        val held = evaluate(snapshot = snapshot(tdee = 2500, weeklySummary = sparse))
        assertThat(held.ledger.holdReason).isEqualTo(CheckInHoldReason.INCOMPLETE_WEEK)
        assertThat(held.ledger.completeDays).isEqualTo(4)
        assertThat(held.primaryProposal.targets).isEqualTo(current)
    }

    @Test
    fun `five or more maintenance days on a cut offer recording an informal diet break`() {
        // Mon cut, Tue–Sat maintenance (5 days), Sun back on cut: detected break is Tue..Sun (5 days).
        val bars =
            (7 downTo 1).map { offset ->
                val date = today.minusDays(offset.toLong())
                val kcal = if (offset in 2..6) 2700 else 1950
                DayIntake(date, RoundedNutrients(kcal, 170, 300, 75), targetKcal = 2000, complete = true)
            }
        val summary = WeeklyIntakeSummary(7, 2486, 170, 270, 72, adherencePct = 124, dailyBars = bars)

        val result = evaluate(snapshot = snapshot(tdee = 2600, weeklySummary = summary))
        assertThat(result.ledger.holdReason).isEqualTo(CheckInHoldReason.HIGH_INTAKE_WEEK)
        val informal = result.alternatives.filterIsInstance<CheckInAlternative.RecordInformalBreak>().single()
        assertThat(informal.startDate).isEqualTo(today.minusDays(6))
        assertThat(informal.endDate).isEqualTo(today.minusDays(1))
        assertThat(informal.days).isEqualTo(5)
        assertThat(informal.targets).isEqualTo(current)
    }

    @Test
    fun `a gentle late-stage cut slightly above target does not falsely trigger an informal break`() {
        // Late inverse cut at 0.35 %/wk on 80 kg ≈ 308 kcal deficit: target 2490 vs TDEE 2800.
        // Eating 2600 (+4.4 % over target) is still not an informal maintenance break.
        val lateCut = cut.copy(maxProgressRatio = 0.95)
        val bars =
            (7 downTo 1).map { offset ->
                DayIntake(today.minusDays(offset.toLong()), RoundedNutrients(2600, 175, 290, 75), targetKcal = 2490, complete = true)
            }
        val summary = WeeklyIntakeSummary(7, 2600, 175, 290, 75, adherencePct = 104, dailyBars = bars)

        val result =
            evaluate(
                phase = lateCut,
                current = current.copy(kcal = 2490),
                snapshot = snapshot(trendKg = 80.5, tdee = 2800, weeklySummary = summary),
            )
        assertThat(result.alternatives.filterIsInstance<CheckInAlternative.RecordInformalBreak>()).isEmpty()
    }
}
