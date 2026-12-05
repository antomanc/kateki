package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class PlanTest {
    private val average = Targets(kcal = 2100, protein = 140, carbs = 250, fat = 70)
    private val monday = LocalDate.of(2026, 12, 7)
    private val tuesday = LocalDate.of(2026, 12, 8)
    private val split = PlanBudget(PlanBudget.SINCE_ALWAYS, average, TrainingSplit(enabled = true))

    @Test
    fun `without the training split every day is the average day and has no kind`() {
        val budget = split.copy(training = split.training.copy(enabled = false))

        assertThat(budget.on(monday)).isEqualTo(DayTargets(average, null))
        assertThat(budget.on(monday, override = DayKind.TRAINING)).isEqualTo(DayTargets(average, null))
    }

    @Test
    fun `training days get the bonus as carbs and the week keeps its total`() {
        val training = split.targetsFor(DayKind.TRAINING)
        val rest = split.targetsFor(DayKind.REST)

        assertThat(rest).isEqualTo(Targets(kcal = 1970, protein = 140, carbs = 218, fat = 70))
        assertThat(training).isEqualTo(Targets(kcal = 2270, protein = 140, carbs = 293, fat = 70))
        val week = 3 * training.kcal + 4 * rest.kcal
        assertThat(week).isWithin(20).of(7 * average.kcal)
    }

    @Test
    fun `the schedule picks the kind and a per-day pick overrides it`() {
        assertThat(split.on(monday).kind).isEqualTo(DayKind.TRAINING)
        assertThat(split.on(tuesday).kind).isEqualTo(DayKind.REST)
        assertThat(split.on(monday, override = DayKind.REST)).isEqualTo(DayTargets(split.targetsFor(DayKind.REST), DayKind.REST))
    }

    @Test
    fun `each day uses the version in force on that day`() {
        val first = PlanBudget(LocalDate.of(2026, 1, 1), average)
        val second = PlanBudget(LocalDate.of(2026, 2, 1), average.copy(kcal = 1800))
        val budgets = listOf(second, first)

        assertThat(PlanBudget.on(budgets, LocalDate.of(2026, 1, 15))).isEqualTo(first)
        assertThat(PlanBudget.on(budgets, LocalDate.of(2026, 2, 1))).isEqualTo(second)
        assertThat(PlanBudget.on(budgets, LocalDate.of(2026, 3, 1))).isEqualTo(second)
        assertThat(PlanBudget.on(budgets, LocalDate.of(2025, 12, 1))).isEqualTo(first)
        assertThat(PlanBudget.on(emptyList(), monday)).isEqualTo(PlanBudget.DEFAULT)
    }

    @Test
    fun `a rest day weekday set excludes the training ones`() {
        val friday = monday.with(DayOfWeek.FRIDAY)
        assertThat(split.scheduledKind(friday)).isEqualTo(DayKind.TRAINING)
        assertThat(split.scheduledKind(friday.plusDays(1))).isEqualTo(DayKind.REST)
    }
}
