package dev.antomanc.kateki.ui.plan

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OnboardingStateTest {
    private val start = OnboardingState(weightKg = 75.0)

    @Test
    fun `next saves a moved weight once, and coming back does not save it again`() {
        val (goal, saved) = start.withWeight(80.0).next()
        assertThat(saved).isEqualTo(80.0)
        assertThat(goal.step).isEqualTo(OnboardingStep.GOAL)

        val (again, savedAgain) = goal.back().next()
        assertThat(savedAgain).isNull()
        assertThat(again.step).isEqualTo(OnboardingStep.GOAL)
    }

    @Test
    fun `an untouched weight is not saved`() {
        assertThat(start.next().second).isNull()
    }

    @Test
    fun `skipping saves nothing and the steps stop at the result`() {
        val skipped = start.withWeight(80.0).skip()
        assertThat(skipped.step).isEqualTo(OnboardingStep.GOAL)
        assertThat(skipped.weightDirty).isTrue()

        val end = skipped.skip().skip().skip()
        assertThat(end.step).isEqualTo(OnboardingStep.RESULT)
        assertThat(start.back().step).isEqualTo(OnboardingStep.PROFILE)
    }

    @Test
    fun `a weight moved again after coming back is saved again`() {
        val (goal, _) = start.withWeight(80.0).next()
        val (_, saved) = goal.back().withWeight(81.0).next()
        assertThat(saved).isEqualTo(81.0)
    }
}
