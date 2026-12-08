package dev.antomanc.kateki.ui.plan

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.InMemoryWeightRepository
import dev.antomanc.kateki.core.data.plan.InMemoryPlanRepository
import dev.antomanc.kateki.core.model.ActivityLevel
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInStatus
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.shared.AppMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class PlanViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    // 2026-12-07 is a Monday, the default check-in day.
    private val clock = Clock.fixed(Instant.parse("2026-12-07T07:30:00Z"), ZoneId.of("Europe/Rome"))
    private val today = LocalDate.of(2026, 12, 7)
    private val settings = InMemorySettingsRepository(UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN)))
    private val plan = InMemoryPlanRepository()
    private val ids = SequentialIds(start = 1_000)
    private val diary = InMemoryDiaryRepository()
    private val weights = InMemoryWeightRepository()
    private lateinit var viewModel: PlanViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = PlanViewModel(PlanRepositories(settings, plan, weights, diary), ids, clock)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.subscribe() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
    }

    private val state get() = viewModel.state.value

    /** Two weeks at 2,200 kcal a day and a flat 75 kg: expenditure about 2,200. */
    private suspend fun seedFlatFortnight() {
        for (d in 14 downTo 1) {
            val date = today.minusDays(d.toLong())
            val item =
                MealItem(ids.next(), "base", "Meal", 100.0, Nutrients(2200.0, 140.0, 260.0, 65.0), WeightState.COOKED, NutritionSource.CREA)
            diary.upsert(date, Meal(ids.next(), LocalTime.of(13, 0), "Meal", MealState.Ready(listOf(item))))
            weights.log(date, 75.0)
        }
    }

    private suspend fun guided(goal: PlanGoal) =
        settings.update { it.copy(plan = it.plan.copy(mode = PlanMode.COLLABORATIVE, goal = goal, lastCheckIn = today.minusDays(7))) }

    @Test
    fun `the check-in proposes a step toward the goal and applying it starts a new version today`() =
        runTest(dispatcher) {
            subscribe()
            seedFlatFortnight()
            guided(PlanGoal(GoalDirection.LOSE, weeklyRatePct = 0.5))
            advanceUntilIdle()

            val due = state.checkIn as CheckInStatus.Due
            // Wanted: 2,200 minus 0.375 kg a week; one check-in moves at most 250 from 2,000.
            assertThat(due.proposal.targets.kcal).isEqualTo(1790)

            viewModel.onApplyCheckIn()
            advanceUntilIdle()
            val budgets = plan.budgets.first()
            assertThat(budgets.last().effectiveFrom).isEqualTo(today)
            assertThat(budgets.last().origin).isEqualTo(BudgetOrigin.CHECK_IN)
            assertThat(budgets.last().average).isEqualTo(due.proposal.targets)
            // The days already logged keep the plan they had.
            assertThat(PlanBudget.on(budgets, today.minusDays(1)).average).isEqualTo(Targets.DEFAULT)
            assertThat(state.checkIn).isInstanceOf(CheckInStatus.Upcoming::class.java)
            assertThat(state.toast?.message).isEqualTo(AppMessage.AdaptiveTargetsApplied(1790))
        }

    @Test
    fun `keeping the plan closes the check-in without a new version`() =
        runTest(dispatcher) {
            subscribe()
            seedFlatFortnight()
            guided(PlanGoal(GoalDirection.LOSE, weeklyRatePct = 0.5))
            advanceUntilIdle()
            assertThat(state.checkIn).isInstanceOf(CheckInStatus.Due::class.java)

            viewModel.onKeepCheckIn()
            advanceUntilIdle()
            assertThat(plan.budgets.first()).isEmpty()
            assertThat(
                settings.settings
                    .first()
                    .plan.lastCheckIn,
            ).isEqualTo(today)
            assertThat(state.checkIn).isInstanceOf(CheckInStatus.Upcoming::class.java)
        }

    @Test
    fun `a manual kcal change keeps protein and fat and gives the difference to carbs`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()

            viewModel.onManualKcalChange(1800)
            advanceUntilIdle()
            val average = state.budget.average
            assertThat(average.kcal).isEqualTo(1800)
            assertThat(average.protein).isEqualTo(Targets.DEFAULT.protein)
            assertThat(average.carbs).isLessThan(Targets.DEFAULT.carbs)
            assertThat(PlanBudget.on(plan.budgets.first(), today.minusDays(1)).average).isEqualTo(Targets.DEFAULT)
        }

    @Test
    fun `the setup saves nothing until it ends, then a guided plan from the profile`() =
        runTest(dispatcher) {
            settings.update { it.copy(onboardingDone = false) }
            subscribe()
            advanceUntilIdle()

            viewModel.onWeightChange(80.0)
            viewModel.onProfileChange(BodyProfile(Sex.MALE, 1990, 180, ActivityLevel.LIGHT))
            viewModel.onGoalChange(PlanGoal(GoalDirection.LOSE, weeklyRatePct = 0.5))
            advanceUntilIdle()
            assertThat(plan.budgets.first()).isEmpty()
            val guided = state.guidedTargets!!

            viewModel.onFinishOnboarding()
            advanceUntilIdle()
            val saved = plan.budgets.first().single()
            assertThat(saved.effectiveFrom).isEqualTo(PlanBudget.SINCE_ALWAYS)
            assertThat(saved.origin).isEqualTo(BudgetOrigin.SETUP)
            assertThat(saved.average).isEqualTo(guided)
            val after = settings.settings.first()
            assertThat(after.onboardingDone).isTrue()
            assertThat(after.plan.mode).isEqualTo(PlanMode.COLLABORATIVE)
        }

    @Test
    fun `skipping the profile leaves a manual plan at the default`() =
        runTest(dispatcher) {
            settings.update { it.copy(onboardingDone = false, plan = PlanSettings()) }
            subscribe()
            advanceUntilIdle()

            viewModel.onFinishOnboarding()
            advanceUntilIdle()
            assertThat(
                plan.budgets
                    .first()
                    .single()
                    .average,
            ).isEqualTo(Targets.DEFAULT)
            assertThat(
                settings.settings
                    .first()
                    .plan.mode,
            ).isEqualTo(PlanMode.MANUAL)
        }

    @Test
    fun `rapid manual changes each build on the one before`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()

            viewModel.onManualKcalChange(1800)
            viewModel.onManualProteinChange(150)
            // From the default Monday, Wednesday and Friday; two taps before either lands.
            viewModel.onTrainingChange(TrainingChange.Enabled(true))
            viewModel.onTrainingChange(TrainingChange.ToggleDay(DayOfWeek.WEDNESDAY))
            viewModel.onTrainingChange(TrainingChange.ToggleDay(DayOfWeek.FRIDAY))
            advanceUntilIdle()

            val saved = PlanBudget.on(plan.budgets.first(), today)
            assertThat(saved.average.kcal).isEqualTo(1800)
            assertThat(saved.average.protein).isEqualTo(150)
            assertThat(saved.training.days).containsExactly(DayOfWeek.MONDAY)
        }

    @Test
    fun `finishing the setup right after the last choices uses them`() =
        runTest(dispatcher) {
            settings.update { it.copy(onboardingDone = false) }
            subscribe()
            advanceUntilIdle()

            viewModel.onWeightChange(80.0)
            viewModel.onProfileChange(BodyProfile(Sex.MALE, 1990, 180, ActivityLevel.LIGHT))
            viewModel.onGoalChange(PlanGoal(GoalDirection.LOSE, weeklyRatePct = 0.5))
            viewModel.onFinishOnboarding()
            advanceUntilIdle()

            val saved = plan.budgets.first().single()
            assertThat(saved.average).isEqualTo(state.guidedTargets)
            assertThat(saved.average).isNotEqualTo(Targets.DEFAULT)
            assertThat(
                settings.settings
                    .first()
                    .plan.mode,
            ).isEqualTo(PlanMode.COLLABORATIVE)
        }
}
