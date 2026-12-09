package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class PhaseProjectorTest {
    private val start = LocalDate.of(2026, 1, 5)
    private val cut = PhaseSetup(PhaseStrategy.INVERSE_CUT, startWeightKg = 90.0, targetWeightKg = 80.0).toPhase("cut", start)
    private val from = TrajectoryStart(start, weightKg = 90.0, tdeeKcal = 2800)

    private fun PhaseProjection.phaseWeeks() = points.filterNot { it.isMaintenanceTail }

    @Test
    fun `an inverse cut lands on its target with kcal climbing week by week, then two maintenance weeks`() {
        val projection = PhaseEngine.projectTrajectory(cut, from)
        val weeks = projection.phaseWeeks()

        assertThat(projection.reachesEnd).isTrue()
        assertThat(projection.totalWeeks).isEqualTo(weeks.size)
        assertThat(projection.totalWeeks).isIn(10..20)
        assertThat(projection.endDate).isEqualTo(start.plusWeeks(projection.totalWeeks.toLong()))
        assertThat(weeks.first().projectedWeightKg).isEqualTo(90.0)
        assertThat(weeks.first().targetKcal).isEqualTo(1910)
        assertThat(weeks.zipWithNext().all { (a, b) -> b.targetKcal >= a.targetKcal }).isTrue()
        assertThat(weeks.zipWithNext().all { (a, b) -> b.ratePct < a.ratePct }).isTrue()
        assertThat(weeks.last().ratePct).isAtLeast(0.35)

        val tail = projection.points.takeLast(2)
        assertThat(tail.all { it.isMaintenanceTail }).isTrue()
        assertThat(tail.map { it.weekIndex }).containsExactly(projection.totalWeeks, projection.totalWeeks + 1).inOrder()
        assertThat(tail.map { it.projectedWeightKg }).containsExactly(80.0, 80.0)
        // Expenditure follows the weight down: 2800 − 15 × 10 kg.
        assertThat(tail.map { it.targetKcal }).containsExactly(2650, 2650)
    }

    @Test
    fun `the uncertainty cone widens with time`() {
        val points = PhaseEngine.projectTrajectory(cut, from).points

        assertThat(points.first().lowWeightKg).isEqualTo(points.first().highWeightKg)
        points.drop(1).forEach { point ->
            assertThat(point.lowWeightKg).isLessThan(point.projectedWeightKg)
            assertThat(point.highWeightKg).isGreaterThan(point.projectedWeightKg)
        }
        val spreads = points.map { it.highWeightKg - it.lowWeightKg }
        assertThat(spreads.zipWithNext().all { (a, b) -> b >= a }).isTrue()
    }

    @Test
    fun `scheduled diet breaks pause the cut at expenditure and push the end date out`() {
        val plain = PhaseEngine.projectTrajectory(cut, from)
        val scheduled = PhaseEngine.projectTrajectory(cut.copy(scheduledBreakEveryWeeks = 6, scheduledBreakWeeks = 1), from)

        val breaks = scheduled.points.filter { it.isDietBreak }
        assertThat(breaks).isNotEmpty()
        assertThat(breaks.first().weekIndex).isEqualTo(6)
        assertThat(scheduled.dietBreakWeeks).isEqualTo(breaks.size)
        assertThat(scheduled.totalWeeks).isEqualTo(plain.totalWeeks + scheduled.dietBreakWeeks)
        assertThat(scheduled.endDate).isEqualTo(plain.endDate!!.plusWeeks(scheduled.dietBreakWeeks.toLong()))
        val breakWeek = breaks.first()
        val after = scheduled.points[breakWeek.weekIndex + 1]
        assertThat(after.projectedWeightKg).isEqualTo(breakWeek.projectedWeightKg)
        assertThat(breakWeek.ratePct).isEqualTo(0.0)
        assertThat(breakWeek.targetKcal).isGreaterThan(scheduled.points[breakWeek.weekIndex - 1].targetKcal)
    }

    @Test
    fun `an ongoing diet break fills the first weeks`() {
        val onBreak = cut.copy(dietBreaks = listOf(DietBreak(start.minusDays(3), plannedDays = 14, preBreakKcal = 1910)))
        val points = PhaseEngine.projectTrajectory(onBreak, from).points

        // Ten planned days left: two weeks at expenditure.
        assertThat(points.take(3).map { it.isDietBreak }).containsExactly(true, true, false).inOrder()
        assertThat(points.first().targetKcal).isEqualTo(2800)
    }

    @Test
    fun `weeks under resting energy are flagged`() {
        val profile = BodyProfile(Sex.MALE, 1990, 180, ActivityLevel.MODERATE)
        val points = PhaseEngine.projectTrajectory(cut, from.copy(tdeeKcal = 2400, profile = profile)).points

        // Resting energy at 90 kg: 900 + 1125 − 180 + 5 = 1850; the first week eats 1510.
        assertThat(points.first().bmrKcal).isEqualTo(1850)
        assertThat(points.first().isUnderBmr).isTrue()
        assertThat(points.last().isUnderBmr).isFalse()
    }

    @Test
    fun `maintenance and bulks project too, and an impossible cut never ends`() {
        val maintenance = PhaseSetup(PhaseStrategy.DYNAMIC_MAINTENANCE, 75.0).toPhase("m", start)
        val flat = PhaseEngine.projectTrajectory(maintenance, TrajectoryStart(start, 75.0, 2400))
        assertThat(flat.totalWeeks).isEqualTo(8)
        assertThat(flat.points.map { it.targetKcal }.toSet()).containsExactly(2400)

        val bulk = PhaseSetup(PhaseStrategy.LEAN_BULK, 80.0, targetWeightKg = 82.0).toPhase("b", start)
        val gaining = PhaseEngine.projectTrajectory(bulk, TrajectoryStart(start, 80.0, 2600))
        assertThat(gaining.reachesEnd).isTrue()
        assertThat(gaining.phaseWeeks().all { it.targetKcal > 2600 }).isTrue()
        assertThat(gaining.points.last().projectedWeightKg).isEqualTo(82.0)

        val stuck = PhaseEngine.projectTrajectory(cut, from.copy(tdeeKcal = 1200))
        assertThat(stuck.reachesEnd).isFalse()
        assertThat(stuck.points).hasSize(40)
        assertThat(stuck.points.none { it.isMaintenanceTail }).isTrue()
    }
}
