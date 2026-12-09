package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class PhaseEngineTest {
    private val start = LocalDate.of(2026, 1, 5)
    private val cut = PhaseSetup(PhaseStrategy.INVERSE_CUT, startWeightKg = 90.0, targetWeightKg = 80.0).toPhase("cut", start)
    private val today = start.plusWeeks(4)

    @Test
    fun `the inverse cut tapers linearly with weight progress toward the target`() {
        assertThat(PhaseEngine.progress(cut, 90.0, today)).isEqualTo(0.0)
        assertThat(PhaseEngine.progress(cut, 85.0, today)).isWithin(1e-9).of(0.5)
        assertThat(PhaseEngine.progress(cut, 78.0, today)).isEqualTo(1.0)

        assertThat(PhaseEngine.currentRatePct(cut, 0.0)).isWithin(1e-9).of(0.90)
        assertThat(PhaseEngine.currentRatePct(cut, 0.5)).isWithin(1e-9).of(0.625)
        assertThat(PhaseEngine.currentRatePct(cut, 1.0)).isWithin(1e-9).of(0.35)
    }

    @Test
    fun `progress keeps its high-water mark, so a water bump never steepens the cut again`() {
        val advanced = cut.copy(maxProgressRatio = 0.6)

        assertThat(PhaseEngine.progress(advanced, 85.0, today)).isWithin(1e-9).of(0.6)
        assertThat(PhaseEngine.progress(advanced, 92.0, today)).isWithin(1e-9).of(0.6)
        assertThat(PhaseEngine.progress(advanced, null, today)).isWithin(1e-9).of(0.6)
        assertThat(PhaseEngine.progress(advanced, 83.0, today)).isWithin(1e-9).of(0.7)
    }

    @Test
    fun `without a target weight progress counts active weeks, diet breaks left out`() {
        val byWeeks = cut.copy(targetWeightKg = null, plannedWeeks = 10)
        assertThat(PhaseEngine.progress(byWeeks, 85.0, start.plusWeeks(5))).isWithin(1e-9).of(0.5)

        val withBreak = byWeeks.copy(dietBreaks = listOf(DietBreak(start.plusWeeks(2), 7, start.plusWeeks(3), 1900)))
        assertThat(PhaseEngine.progress(withBreak, 85.0, start.plusWeeks(5))).isWithin(1e-9).of(0.4)
        assertThat(PhaseEngine.progress(byWeeks.copy(plannedWeeks = null), 85.0, today)).isEqualTo(0.0)
    }

    @Test
    fun `linear and mini cuts hold their rate whatever the progress`() {
        val linear = PhaseSetup(PhaseStrategy.LINEAR_CUT, 90.0, 80.0, startRatePct = 0.7).toPhase("l", start)
        assertThat(PhaseEngine.currentRatePct(linear, 0.0)).isEqualTo(0.7)
        assertThat(PhaseEngine.currentRatePct(linear, 0.9)).isEqualTo(0.7)
    }

    @Test
    fun `the cut's kcal climb as the rate tapers and weight drops`() {
        // 0.9 % of 90 kg = 0.81 kg a week, × 7700 / 7 = 891 kcal a day under 2800.
        val first = PhaseEngine.dailyTarget(cut, today, 90.0, tdeeKcal = 2800, floorKcal = 1200)
        assertThat(first.kcal).isEqualTo(1910)
        assertThat(first.ratePct).isWithin(1e-9).of(0.9)
        assertThat(first.isDietBreak).isFalse()

        // Halfway: 0.625 % of 85 kg = 0.531 kg, 584 kcal a day.
        val half = PhaseEngine.dailyTarget(cut, today, 85.0, tdeeKcal = 2800, floorKcal = 1200)
        assertThat(half.kcal).isEqualTo(2220)
        assertThat(half.progress).isWithin(1e-9).of(0.5)
    }

    @Test
    fun `the hard floor holds the kcal and says so`() {
        val floored = PhaseEngine.dailyTarget(cut, today, 90.0, tdeeKcal = 1500, floorKcal = 1200)
        assertThat(floored.rawKcal).isEqualTo(610)
        assertThat(floored.kcal).isEqualTo(1200)
        assertThat(floored.isAtFloor).isTrue()
    }

    @Test
    fun `a diet break eats at expenditure`() {
        val onBreak = cut.copy(dietBreaks = listOf(DietBreak(today.minusDays(2), 14, preBreakKcal = 1910)))
        val target = PhaseEngine.dailyTarget(onBreak, today, 88.0, tdeeKcal = 2795, floorKcal = 1200)

        assertThat(target.isDietBreak).isTrue()
        assertThat(target.kcal).isEqualTo(2800)
        assertThat(target.ratePct).isEqualTo(0.0)
    }

    @Test
    fun `gaining is costed at 5500 kcal per kg, losing at 7700`() {
        // A beginner's lean bulk at 80 kg: 0.35 % = 0.28 kg a week, × 5500 / 7 = 220 kcal a day.
        assertThat(PhaseEngine.dailyEnergyKcal(PhaseKind.BULK, 0.35, 80.0)).isWithin(1e-9).of(220.0)
        assertThat(PhaseEngine.dailyEnergyKcal(PhaseKind.CUT, 0.35, 80.0)).isWithin(1e-9).of(-308.0)
        assertThat(EnergyMath.dailyAdjustmentKcal(PlanGoal(GoalDirection.GAIN, 0.5), 80.0)).isWithin(1e-9).of(0.4 * 5500 / 7)
        assertThat(EnergyMath.dailyAdjustmentKcal(PlanGoal(GoalDirection.LOSE, 0.5), 80.0)).isWithin(1e-9).of(-440.0)

        val bulk = PhaseSetup(PhaseStrategy.LEAN_BULK, 80.0, experience = TrainingExperience.BEGINNER).toPhase("b", start)
        assertThat(PhaseEngine.dailyTarget(bulk, today, 80.0, tdeeKcal = 2600, floorKcal = 1200).kcal).isEqualTo(2820)
    }

    @Test
    fun `dynamic maintenance holds expenditure inside the band and corrects gently outside it`() {
        // Anchor 75 kg (the target wins over the start), ±1 %: 74.25 to 75.75 kg.
        val maintenance = PhaseSetup(PhaseStrategy.DYNAMIC_MAINTENANCE, 78.0, targetWeightKg = 75.0).toPhase("m", start)
        val band = PhaseEngine.maintenanceBand(maintenance)!!
        assertThat(band.anchorKg).isEqualTo(75.0)
        assertThat(band.lowKg).isWithin(1e-9).of(74.25)
        assertThat(band.highKg).isWithin(1e-9).of(75.75)

        assertThat(PhaseEngine.maintenanceAdjustmentKcal(maintenance, 75.5)).isEqualTo(0)
        assertThat(PhaseEngine.maintenanceAdjustmentKcal(maintenance, 74.3)).isEqualTo(0)
        // 0.25 kg over: proportional 69 kcal, raised to the 100 minimum.
        assertThat(PhaseEngine.maintenanceAdjustmentKcal(maintenance, 76.0)).isEqualTo(-100)
        // 0.5 kg over: 0.5 × 7700 / 28 = 137.5, rounded to 140.
        assertThat(PhaseEngine.maintenanceAdjustmentKcal(maintenance, 76.25)).isEqualTo(-140)
        assertThat(PhaseEngine.maintenanceAdjustmentKcal(maintenance, 78.0)).isEqualTo(-200)
        // 0.75 kg under: 0.75 × 5500 / 28 = 147, rounded to 150.
        assertThat(PhaseEngine.maintenanceAdjustmentKcal(maintenance, 73.5)).isEqualTo(150)
        assertThat(PhaseEngine.maintenanceAdjustmentKcal(maintenance, 70.0)).isEqualTo(200)
        assertThat(PhaseEngine.maintenanceAdjustmentKcal(cut, 95.0)).isEqualTo(0)

        val target = PhaseEngine.dailyTarget(maintenance, today, 76.25, tdeeKcal = 2400, floorKcal = 1200)
        assertThat(target.kcal).isEqualTo(2260)
        assertThat(target.maintenanceDeltaKcal).isEqualTo(-140)
        assertThat(PhaseEngine.dailyTarget(maintenance, today, 75.0, tdeeKcal = 2400, floorKcal = 1200).kcal).isEqualTo(2400)
    }

    @Test
    fun `a target held for five days in a row is a milestone`() {
        val target = cut.copy(startDate = LocalDate.of(2026, 3, 1))
        val points =
            (0..8).map { day ->
                val date = LocalDate.of(2026, 3, 1).plusDays(day.toLong())
                WeightTrendPoint(date, 80.0, if (day < 4) 80.5 else 79.9)
            }

        assertThat(PhaseEngine.isMilestoneReached(target, points, LocalDate.of(2026, 3, 9))).isTrue()
        assertThat(PhaseEngine.isMilestoneReached(target, points.dropLast(1), LocalDate.of(2026, 3, 8))).isFalse()
        val bounced = points.map { if (it.date == LocalDate.of(2026, 3, 7)) it.copy(ewmaKg = 80.1) else it }
        assertThat(PhaseEngine.isMilestoneReached(target, bounced, LocalDate.of(2026, 3, 9))).isFalse()
    }

    @Test
    fun `a phase without a target completes when its planned active weeks are over`() {
        val mini = PhaseSetup(PhaseStrategy.MINI_CUT, 80.0, plannedWeeks = 4).toPhase("mini", start)

        assertThat(PhaseEngine.isMilestoneReached(mini, emptyList(), start.plusDays(27))).isFalse()
        assertThat(PhaseEngine.isMilestoneReached(mini, emptyList(), start.plusDays(28))).isTrue()
        val paused = mini.copy(dietBreaks = listOf(DietBreak(start.plusDays(7), 7, start.plusDays(14), 1800)))
        assertThat(PhaseEngine.isMilestoneReached(paused, emptyList(), start.plusDays(28))).isFalse()
    }

    @Test
    fun `the recent rate reads the trend's weekly change over two weeks`() {
        val points = listOf(WeightTrendPoint(today.minusDays(14), 80.0, 80.0), WeightTrendPoint(today, 80.6, 80.56))

        assertThat(PhaseEngine.recentRatePct(points)).isWithin(1e-9).of(0.35)
        assertThat(PhaseEngine.recentRatePct(points.takeLast(1))).isNull()
    }
}
