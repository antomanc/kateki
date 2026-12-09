package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class GuardrailsTest {
    private val start = LocalDate.of(2026, 1, 5)
    private val man = BodyProfile(Sex.MALE, 1990, 180, ActivityLevel.MODERATE)
    private val cut = PhaseSetup(PhaseStrategy.INVERSE_CUT, startWeightKg = 90.0, targetWeightKg = 80.0).toPhase("cut", start)

    // At 85 kg: resting energy 850 + 1125 − 180 + 5 = 1800; fat 66 g is 0.78 g/kg and 30 % of 2000.
    private val inputs =
        GuardrailInputs(
            today = start.plusWeeks(6),
            phase = cut,
            profile = man,
            targets = Targets(kcal = 2000, protein = 190, carbs = 162, fat = 66),
            trendWeightKg = 85.0,
        )

    private fun active(inputs: GuardrailInputs) = Guardrails.evaluate(inputs).active

    private fun log(
        daysAgo: Long,
        biofeedback: Biofeedback,
    ) = WeeklyCheckInLog(
        id = "log$daysAgo",
        date = inputs.today.minusDays(daysAgo),
        phaseId = "cut",
        trendWeightKg = 85.0,
        estimatedTdeeKcal = 2700,
        previousKcal = 2000,
        proposedKcal = 2000,
        appliedKcal = 2000,
        appliedProteinG = 190,
        appliedCarbsG = 162,
        appliedFatG = 66,
        decision = CheckInDecision.KEPT,
        biofeedback = biofeedback,
    )

    @Test
    fun `a healthy cut passes every check`() {
        val report = Guardrails.evaluate(inputs)

        assertThat(report.allClear).isTrue()
        assertThat(report.active).isEmpty()
        // Duration, total loss, adaptation, energy, fat and the target's BMI.
        assertThat(report.checked)
            .containsExactly(
                GuardrailKind.CUT_DURATION,
                GuardrailKind.CUMULATIVE_LOSS,
                GuardrailKind.METABOLIC_ADAPTATION,
                GuardrailKind.LOW_ENERGY_BMR,
                GuardrailKind.LOW_FAT,
                GuardrailKind.GOAL_BMI_LOW,
            )
        assertThat(report.checksPassed).isEqualTo(report.totalChecks)
    }

    @Test
    fun `continuous cutting raises a note at 10 weeks, a break at 12 and an exit at 16`() {
        val ten = active(inputs.copy(today = start.plusWeeks(10))).single()
        assertThat(ten.kind).isEqualTo(GuardrailKind.CUT_DURATION)
        assertThat(ten.level).isEqualTo(GuardrailLevel.INFO)

        val twelve = active(inputs.copy(today = start.plusWeeks(12))).single()
        assertThat(twelve.level).isEqualTo(GuardrailLevel.ADVISORY)
        assertThat(twelve.primaryAction).isEqualTo(GuardrailAction.START_DIET_BREAK)
        assertThat(twelve.metrics).isEqualTo(GuardrailMetrics(12.0, 12.0, GuardrailUnit.WEEKS))

        val sixteen = active(inputs.copy(today = start.plusWeeks(16))).single()
        assertThat(sixteen.primaryAction).isEqualTo(GuardrailAction.TRANSITION_MAINTENANCE)
        assertThat(sixteen.severity).isGreaterThan(twelve.severity)

        val rested = cut.copy(dietBreaks = listOf(DietBreak(start.plusWeeks(8), 14, start.plusWeeks(10), 1900)))
        assertThat(active(inputs.copy(today = start.plusWeeks(14), phase = rested))).isEmpty()
    }

    @Test
    fun `ten percent lost from the phase start proposes consolidation`() {
        val lost = active(inputs.copy(trendWeightKg = 80.5)).single { it.kind == GuardrailKind.CUMULATIVE_LOSS }

        assertThat(lost.level).isEqualTo(GuardrailLevel.ADVISORY)
        assertThat(lost.primaryAction).isEqualTo(GuardrailAction.TRANSITION_MAINTENANCE)
        assertThat(lost.metrics.observed).isWithin(0.01).of(10.56)
    }

    @Test
    fun `expenditure falling beyond what the lost weight explains flags adaptation`() {
        val withStart = inputs.copy(phase = cut.copy(startTdeeKcal = 2800))

        // 450 kcal lower after 5 kg: 75 expected, 375 beyond, 13.4 % of 2800.
        val adapted = active(withStart.copy(estimatedTdeeKcal = 2350)).single()
        assertThat(adapted.kind).isEqualTo(GuardrailKind.METABOLIC_ADAPTATION)
        assertThat(adapted.primaryAction).isEqualTo(GuardrailAction.START_DIET_BREAK)
        assertThat(adapted.metrics.detail).isWithin(1e-9).of(375.0)
        assertThat(active(withStart.copy(estimatedTdeeKcal = 2500))).isEmpty()
    }

    @Test
    fun `the hard floor is a limit, energy availability floor included`() {
        val floor = active(inputs.copy(targets = Targets(1200, 190, 37, 66))).first()
        assertThat(floor.kind).isEqualTo(GuardrailKind.LOW_ENERGY_BMR)
        assertThat(floor.level).isEqualTo(GuardrailLevel.LIMIT)
        assertThat(floor.primaryAction).isEqualTo(GuardrailAction.SWITCH_MANUAL)

        // 15 % body fat at 85 kg: 72.25 kg lean × 25 = 1806 kcal.
        val lean = inputs.copy(profile = man.copy(bodyFatPct = 15.0), targets = Targets(1800, 180, 155, 60))
        assertThat(active(lean).single { it.kind == GuardrailKind.LOW_ENERGY_BMR }.metrics.threshold).isEqualTo(1806.0)
    }

    @Test
    fun `under resting energy is a note early in an inverse cut and advice later or on other cuts`() {
        val under = inputs.copy(targets = Targets(1700, 190, 137, 60), today = start.plusWeeks(3))
        val early = active(under).single()
        assertThat(early.kind).isEqualTo(GuardrailKind.LOW_ENERGY_BMR)
        assertThat(early.level).isEqualTo(GuardrailLevel.INFO)
        assertThat(early.metrics).isEqualTo(GuardrailMetrics(1700.0, 1800.0, GuardrailUnit.KCAL))

        assertThat(active(under.copy(today = start.plusWeeks(6))).single().level).isEqualTo(GuardrailLevel.ADVISORY)
        val linear = cut.copy(strategy = PhaseStrategy.LINEAR_CUT)
        val advice = active(under.copy(phase = linear)).single()
        assertThat(advice.level).isEqualTo(GuardrailLevel.ADVISORY)
        assertThat(advice.primaryAction).isEqualTo(GuardrailAction.START_DIET_BREAK)
    }

    @Test
    fun `fat under 0_5 g per kg is a limit, under 0_65 g per kg or 20 percent is advice`() {
        val limit = active(inputs.copy(targets = Targets(2000, 190, 211, 40))).single()
        assertThat(limit.kind).isEqualTo(GuardrailKind.LOW_FAT)
        assertThat(limit.level).isEqualTo(GuardrailLevel.LIMIT)

        val perKg = active(inputs.copy(targets = Targets(2000, 190, 183, 50))).single()
        assertThat(perKg.level).isEqualTo(GuardrailLevel.ADVISORY)
        assertThat(perKg.primaryAction).isEqualTo(GuardrailAction.RAISE_FAT)
        assertThat(perKg.metrics.unit).isEqualTo(GuardrailUnit.G_PER_KG)

        val share = active(inputs.copy(targets = Targets(3000, 190, 488, 60))).single()
        assertThat(share.metrics.unit).isEqualTo(GuardrailUnit.PERCENT)
        assertThat(share.metrics.threshold).isWithin(1e-9).of(20.0)
    }

    @Test
    fun `two weeks in a row with two critical signals suggest a diet break`() {
        val tired = Biofeedback(energy = SignalLevel.LOW, sleep = SignalLevel.LOW, hunger = SignalLevel.MODERATE)

        val fatigue = active(inputs.copy(checkInLogs = listOf(log(7, tired), log(0, tired)))).single()
        assertThat(fatigue.kind).isEqualTo(GuardrailKind.BIOFEEDBACK_FATIGUE)
        assertThat(fatigue.primaryAction).isEqualTo(GuardrailAction.START_DIET_BREAK)

        assertThat(active(inputs.copy(checkInLogs = listOf(log(7, Biofeedback()), log(0, tired))))).isEmpty()
        assertThat(active(inputs.copy(checkInLogs = listOf(log(35, tired), log(28, tired))))).isEmpty()
    }

    @Test
    fun `an irregular or absent cycle is a red flag`() {
        val woman = BodyProfile(Sex.FEMALE, 1995, 168, ActivityLevel.MODERATE)
        val her =
            inputs.copy(
                phase = cut.copy(startWeightKg = 64.0, targetWeightKg = 58.0),
                profile = woman,
                trendWeightKg = 62.0,
                targets = Targets(1800, 140, 200, 50),
                checkInLogs = listOf(log(1, Biofeedback(cycle = CycleStatus.ABSENT))),
            )
        val report = Guardrails.evaluate(her)

        val cycle = report.active.single()
        assertThat(cycle.kind).isEqualTo(GuardrailKind.CYCLE_SIGNAL)
        assertThat(cycle.level).isEqualTo(GuardrailLevel.ADVISORY)
        assertThat(report.checked).contains(GuardrailKind.CYCLE_SIGNAL)
        assertThat(report.checksPassed).isEqualTo(report.totalChecks - 1)
        assertThat(Biofeedback(cycle = CycleStatus.IRREGULAR).hasCycleFlag).isTrue()
        assertThat(Biofeedback(cycle = CycleStatus.REGULAR).hasCycleFlag).isFalse()
    }

    @Test
    fun `a scheduled break comes due after its weeks of cutting`() {
        val scheduled = cut.copy(scheduledBreakEveryWeeks = 6, scheduledBreakWeeks = 1)

        val due = active(inputs.copy(phase = scheduled, today = start.plusWeeks(7))).single()
        assertThat(due.kind).isEqualTo(GuardrailKind.SCHEDULED_DIET_BREAK)
        assertThat(due.primaryAction).isEqualTo(GuardrailAction.START_DIET_BREAK)
        assertThat(active(inputs.copy(phase = scheduled, today = start.plusWeeks(5)))).isEmpty()
    }

    @Test
    fun `a bulk gaining faster than its experience allows, or past its ceiling, is advised`() {
        val bulk = PhaseSetup(PhaseStrategy.LEAN_BULK, 80.0, targetWeightKg = 84.0).toPhase("bulk", start)
        val bulking = inputs.copy(phase = bulk, trendWeightKg = 82.0, targets = Targets(2900, 150, 390, 80), recentRatePct = 0.35)

        val fast = active(bulking.copy(profile = man.copy(experience = TrainingExperience.ADVANCED))).single()
        assertThat(fast.kind).isEqualTo(GuardrailKind.BULK_RATE_HIGH)
        assertThat(fast.primaryAction).isEqualTo(GuardrailAction.SLOW_BULK_RATE)
        assertThat(fast.metrics.threshold).isEqualTo(0.30)
        assertThat(active(bulking.copy(profile = man.copy(experience = TrainingExperience.INTERMEDIATE)))).isEmpty()

        val ceiling = active(bulking.copy(trendWeightKg = 84.1, recentRatePct = 0.2)).single()
        assertThat(ceiling.kind).isEqualTo(GuardrailKind.BULK_CEILING_REACHED)
        assertThat(ceiling.primaryAction).isEqualTo(GuardrailAction.TRANSITION_MAINTENANCE)
    }

    @Test
    fun `a target under a BMI of 18_5 is advised`() {
        val low = active(inputs.copy(phase = cut.copy(targetWeightKg = 55.0))).single()

        assertThat(low.kind).isEqualTo(GuardrailKind.GOAL_BMI_LOW)
        assertThat(low.metrics.observed).isWithin(0.01).of(16.98)
    }

    @Test
    fun `an acknowledged guardrail stays quiet until it worsens, a limit never does`() {
        val twelve = active(inputs.copy(today = start.plusWeeks(12))).single()
        val dismissed = mapOf(twelve.key to twelve.severity)

        val quiet = Guardrails.evaluate(inputs.copy(today = start.plusWeeks(13), dismissed = dismissed))
        assertThat(quiet.active).isEmpty()
        assertThat(quiet.allClear).isTrue()
        assertThat(quiet.checksPassed).isEqualTo(quiet.totalChecks - 1)
        assertThat(active(inputs.copy(today = start.plusWeeks(16), dismissed = dismissed)).single().stage).isEqualTo(1)

        val limit = active(inputs.copy(targets = Targets(1200, 190, 37, 66))).first()
        assertThat(active(inputs.copy(targets = Targets(1200, 190, 37, 66), dismissed = mapOf(limit.key to 99)))).contains(limit)
    }
}
