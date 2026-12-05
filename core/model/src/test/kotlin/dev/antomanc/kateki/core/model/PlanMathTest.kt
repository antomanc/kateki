package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class PlanMathTest {
    private val year = 2026
    private val profile = BodyProfile(Sex.MALE, birthYear = 1996, heightCm = 180, activity = ActivityLevel.MODERATE)
    private val today = LocalDate.of(2026, 12, 9)

    @Test
    fun `resting energy follows Mifflin-St Jeor, with the midpoint when sex is not given`() {
        assertThat(EnergyMath.bmr(profile, 80.0, year)).isWithin(1e-9).of(1780.0)
        assertThat(EnergyMath.bmr(profile.copy(sex = Sex.FEMALE), 80.0, year)).isWithin(1e-9).of(1614.0)
        assertThat(EnergyMath.bmr(profile.copy(sex = Sex.UNSPECIFIED), 80.0, year)).isWithin(1e-9).of(1697.0)
        assertThat(EnergyMath.estimatedTdee(profile, 80.0, year)).isEqualTo(2759)
    }

    @Test
    fun `an incomplete profile or no weight gives no estimate and the plain floor`() {
        assertThat(EnergyMath.estimatedTdee(profile.copy(heightCm = null), 80.0, year)).isNull()
        assertThat(EnergyMath.estimatedTdee(profile, null, year)).isNull()
        assertThat(EnergyMath.floorKcal(BodyProfile(), 80.0, year)).isEqualTo(EnergyMath.MIN_KCAL)
        assertThat(EnergyMath.floorKcal(profile, 80.0, year)).isEqualTo(1780)
    }

    @Test
    fun `the weekly rate is a share of body weight`() {
        val lose = PlanGoal(GoalDirection.LOSE, weeklyRatePct = 0.5)

        assertThat(EnergyMath.weeklyRateKg(lose, 80.0)).isWithin(1e-9).of(-0.4)
        assertThat(EnergyMath.dailyAdjustmentKcal(lose, 80.0)).isWithin(1e-9).of(-440.0)
        assertThat(EnergyMath.weeklyRateKg(lose.copy(direction = GoalDirection.MAINTAIN), 80.0)).isEqualTo(0.0)
    }

    @Test
    fun `the goal kcal is expenditure plus the adjustment, never under the floor`() {
        val lose = PlanGoal(GoalDirection.LOSE, weeklyRatePct = 0.5)

        assertThat(PlanCalculator.goalKcal(2759, lose, 80.0, floorKcal = 1780)).isEqualTo(2320)
        assertThat(PlanCalculator.goalKcal(2000, lose, 80.0, floorKcal = 1780)).isEqualTo(1780)
    }

    @Test
    fun `the projected date follows the rate, and none without a target or past it`() {
        val lose = PlanGoal(GoalDirection.LOSE, weeklyRatePct = 0.5, targetWeightKg = 76.0)

        assertThat(EnergyMath.projectedDate(lose, 80.0, today)).isEqualTo(today.plusDays(70))
        assertThat(EnergyMath.projectedDate(lose.copy(targetWeightKg = null), 80.0, today)).isNull()
        assertThat(EnergyMath.projectedDate(lose, 75.0, today)).isNull()
        assertThat(EnergyMath.goalReached(lose, 75.9)).isTrue()
        assertThat(EnergyMath.projectedDate(lose.copy(direction = GoalDirection.GAIN), 80.0, today)).isNull()
    }

    @Test
    fun `macros always add up to the kcal`() {
        val balanced = MacroPlanner.split(2000, protein = 126, style = MacroStyle.BALANCED, weightKg = 70.0)

        assertThat(balanced).isEqualTo(Targets(2000, 126, 223, 67))
        assertThat(Targets.DEFAULT).isEqualTo(balanced)
        listOf(MacroStyle.BALANCED, MacroStyle.LOWER_CARB, MacroStyle.LOWER_FAT).forEach { style ->
            val targets = MacroPlanner.split(2350, protein = 150, style = style, weightKg = 80.0)
            val kcal = targets.protein * 4 + targets.carbs * 4 + targets.fat * 9
            assertThat(kcal).isWithin(4).of(2350)
        }
    }

    @Test
    fun `fat has a floor per kg, typed fat is kept, and nothing goes negative`() {
        assertThat(MacroPlanner.split(1400, 150, MacroStyle.LOWER_FAT, 100.0).fat).isEqualTo(60)
        assertThat(MacroPlanner.split(2000, 150, MacroStyle.BALANCED, 80.0, fat = 50).fat).isEqualTo(50)
        val tight = MacroPlanner.split(1200, 400, MacroStyle.BALANCED, 80.0)
        assertThat(tight).isEqualTo(Targets(1200, 300, 0, 0))
    }

    @Test
    fun `body mass index`() {
        assertThat(EnergyMath.bmi(60.0, 180)).isWithin(0.01).of(18.52)
    }
}
