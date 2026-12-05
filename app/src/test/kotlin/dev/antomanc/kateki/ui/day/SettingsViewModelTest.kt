package dev.antomanc.kateki.ui.day

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalMode
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightGoal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val initial = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN), Targets.DEFAULT)
    private lateinit var viewModel: SettingsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = SettingsViewModel(InMemorySettingsRepository(initial), initial)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `diet notes stay on one line`() =
        runTest(dispatcher) {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
            viewModel.onDietNotesChange("no glutine\npoco sale")
            advanceUntilIdle()
            assertThat(viewModel.state.value.diet.notes).isEqualTo("no glutine poco sale")
        }

    @Test
    fun `the goal and the weight switch persist`() =
        runTest(dispatcher) {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
            viewModel.onWeightGoalChange(WeightGoal(mode = GoalMode.CUT, weeklyRateKg = -0.4))
            viewModel.onHealthWeightChange(true)
            advanceUntilIdle()
            assertThat(viewModel.state.value.goal.mode).isEqualTo(GoalMode.CUT)
            assertThat(viewModel.state.value.healthWeight).isTrue()
        }
}
