package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class CheckInTest {
    private val monday = LocalDate.of(2026, 12, 7)
    private val wednesday = monday.plusDays(2)
    private val current = Targets(kcal = 2400, protein = 140, carbs = 280, fat = 80)
    private val plan =
        PlanSettings(
            mode = PlanMode.COLLABORATIVE,
            goal = PlanGoal(GoalDirection.LOSE, weeklyRatePct = 0.5, targetWeightKg = 75.0),
        )
    private val ready = CheckInInputs(estimatedTdee = 2500, trendWeightKg = 80.0, weighInsNeeded = 0, daysNeeded = 0)

    private fun evaluate(
        today: LocalDate = wednesday,
        settings: PlanSettings = plan,
        inputs: CheckInInputs = ready,
        floor: Int = 1200,
        targets: Targets = current,
    ) = CheckIns.evaluate(today, settings, targets, inputs, floor)

    @Test
    fun `a manual plan has no check-in`() {
        assertThat(evaluate(settings = plan.copy(mode = PlanMode.MANUAL))).isEqualTo(CheckInStatus.Off)
    }

    @Test
    fun `once handled this week the next check-in is next week's day`() {
        val status = evaluate(settings = plan.copy(lastCheckIn = monday))

        assertThat(status).isEqualTo(CheckInStatus.Upcoming(monday.plusDays(7), 0, 0))
    }

    @Test
    fun `a missed check-in day stays due until handled`() {
        val status = evaluate(settings = plan.copy(lastCheckIn = monday.minusDays(7)))

        assertThat(status).isInstanceOf(CheckInStatus.Due::class.java)
    }

    @Test
    fun `the proposal moves at most 250 kcal toward the goal`() {
        val status = evaluate() as CheckInStatus.Due

        // Goal: 2500 - 440 = 2060; one step from 2400 stops at 2150.
        assertThat(status.proposal.targets.kcal).isEqualTo(2150)
        assertThat(status.proposal.deltaKcal).isEqualTo(-250)
        assertThat(status.proposal.targets.protein).isEqualTo(144)
        assertThat(status.goalReached).isFalse()
    }

    @Test
    fun `the proposal never goes under the floor`() {
        val status = evaluate(floor = 2300) as CheckInStatus.Due

        assertThat(status.proposal.targets.kcal).isEqualTo(2300)
    }

    @Test
    fun `on track the proposal keeps the same kcal`() {
        val status = evaluate(targets = current.copy(kcal = 2060)) as CheckInStatus.Due

        assertThat(status.proposal.deltaKcal).isEqualTo(0)
    }

    @Test
    fun `reaching the target weight proposes maintenance`() {
        val status = evaluate(inputs = ready.copy(trendWeightKg = 74.9)) as CheckInStatus.Due

        assertThat(status.goalReached).isTrue()
        assertThat(status.proposal.targets.kcal).isEqualTo(2500)
    }

    @Test
    fun `without an expenditure estimate the check-in waits and says what is missing`() {
        val status = evaluate(inputs = ready.copy(estimatedTdee = null, weighInsNeeded = 2, daysNeeded = 3))

        assertThat(status).isEqualTo(CheckInStatus.Upcoming(wednesday, 2, 3))
    }
}
