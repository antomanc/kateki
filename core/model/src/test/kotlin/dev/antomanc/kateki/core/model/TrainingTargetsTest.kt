package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class TrainingTargetsTest {
    private val restTargets = Targets(kcal = 2100, protein = 140, carbs = 210, fat = 75)
    private val trainingTargets = Targets(kcal = 2700, protein = 150, carbs = 350, fat = 70)
    private val monday = LocalDate.of(2026, 12, 7)
    private val tuesday = LocalDate.of(2026, 12, 8)

    private val base =
        UserSettings(
            theme = ThemePreference.WASHI,
            diet = DietPreferences(DietaryProfile.OMNIVORE),
            targets = restTargets,
            trainingTargets = TrainingTargets(enabled = true, training = trainingTargets, trainingDays = setOf(1, 3, 5)),
        )

    @Test
    fun `disabled cycling hides day kind and honors explicit per-day override`() {
        val disabled = base.copy(trainingTargets = base.trainingTargets.copy(enabled = false))

        assertThat(disabled.resolveDayTargets(monday)).isEqualTo(restTargets to null)
        assertThat(disabled.resolveDayTargets(monday, override = trainingTargets)).isEqualTo(trainingTargets to null)
    }

    @Test
    fun `scheduled training and rest days resolve from ISO weekday`() {
        assertThat(base.resolveDayTargets(monday)).isEqualTo(trainingTargets to DayKind.TRAINING)
        assertThat(base.resolveDayTargets(tuesday)).isEqualTo(restTargets to DayKind.REST)
    }

    @Test
    fun `per-day override flips a scheduled day`() {
        assertThat(base.resolveDayTargets(monday, override = restTargets)).isEqualTo(restTargets to DayKind.REST)
        assertThat(base.resolveDayTargets(tuesday, override = trainingTargets)).isEqualTo(trainingTargets to DayKind.TRAINING)
    }
}
