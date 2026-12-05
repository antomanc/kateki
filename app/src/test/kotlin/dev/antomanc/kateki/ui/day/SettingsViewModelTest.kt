package dev.antomanc.kateki.ui.day

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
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
    private val initial = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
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
    fun `the weight switch persists`() =
        runTest(dispatcher) {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
            viewModel.onHealthWeightChange(true)
            advanceUntilIdle()
            assertThat(viewModel.state.value.healthWeight).isTrue()
        }
}
