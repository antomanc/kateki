package dev.antomanc.kateki.ui.settings

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.FoodMemoryRepository
import dev.antomanc.kateki.core.data.InMemoryFoodMemoryRepository
import dev.antomanc.kateki.core.data.InMemoryPresetRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val initial = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    private val clock = Clock.fixed(Instant.parse("2026-12-04T09:00:00Z"), ZoneId.of("Europe/Rome"))
    private val presets = InMemoryPresetRepository(listOf(Preset(id = 7, name = "Pane", items = emptyList())))
    private val rice =
        FoodMemory("usda_169756", "Riso basmati", 80.0, WeightState.RAW, "usda_169756", Nutrients(360.0, 7.0, 79.0, 1.0), 3, updatedMs = 42)
    private val memory = InMemoryFoodMemoryRepository(listOf(rice))
    private lateinit var viewModel: SettingsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = SettingsViewModel(InMemorySettingsRepository(initial), presets, memory, initial, SequentialIds(start = 100), clock)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `diet notes stay on one line`() =
        runTest(dispatcher) {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
            viewModel.onDietNotesChange("no glutine\npoco sale")
            advanceUntilIdle()
            assertThat(viewModel.state.value.settings.diet.notes).isEqualTo("no glutine poco sale")
        }

    @Test
    fun `the weight switch persists`() =
        runTest(dispatcher) {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
            viewModel.onHealthWeightChange(true)
            advanceUntilIdle()
            assertThat(viewModel.state.value.settings.healthWeight).isTrue()
        }

    @Test
    fun `the on-device assistant switch persists`() =
        runTest(dispatcher) {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
            assertThat(viewModel.state.value.settings.appFunctions).isFalse()
            viewModel.onAppFunctionsChange(true)
            advanceUntilIdle()
            assertThat(viewModel.state.value.settings.appFunctions).isTrue()
            viewModel.onAppFunctionsChange(false)
            advanceUntilIdle()
            assertThat(viewModel.state.value.settings.appFunctions).isFalse()
        }

    @Test
    fun `a supplement is added from today, edited in place, and removed`() =
        runTest(dispatcher) {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
            viewModel.onSaveSupplement(SupplementDraft(name = "  D3 ", doses = mapOf(Nutrient.VITAMIN_D to 25.0, Nutrient.ZINC to 0.0)))
            advanceUntilIdle()
            val added =
                viewModel.state.value.settings.supplements
                    .single()
            assertThat(added.name).isEqualTo("D3")
            assertThat(added.doses).containsExactly(Nutrient.VITAMIN_D, 25.0)
            assertThat(added.since).isEqualTo(LocalDate.of(2026, 12, 4))

            viewModel.onSaveSupplement(SupplementDraft(added.id, "D3 forte", mapOf(Nutrient.VITAMIN_D to 50.0), setOf(DayOfWeek.MONDAY)))
            advanceUntilIdle()
            assertThat(
                viewModel.state.value.settings.supplements
                    .single(),
            ).isEqualTo(
                added.copy(name = "D3 forte", doses = mapOf(Nutrient.VITAMIN_D to 50.0), days = setOf(DayOfWeek.MONDAY)),
            )

            viewModel.onDeleteSupplement(added.id)
            advanceUntilIdle()
            assertThat(viewModel.state.value.settings.supplements).isEmpty()
        }

    @Test
    fun `a supplement without a name or a dose is not saved`() =
        runTest(dispatcher) {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
            viewModel.onSaveSupplement(SupplementDraft(name = " ", doses = mapOf(Nutrient.IRON to 14.0)))
            viewModel.onSaveSupplement(SupplementDraft(name = "Iron", doses = mapOf(Nutrient.IRON to 0.0)))
            advanceUntilIdle()
            assertThat(viewModel.state.value.settings.supplements).isEmpty()
        }

    @Test
    fun `a usual is renamed, and its deletion can be undone`() =
        runTest(dispatcher) {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
            viewModel.onRenamePreset(7, " Pane integrale ")
            advanceUntilIdle()
            assertThat(
                viewModel.state.value.presets
                    .single()
                    .name,
            ).isEqualTo("Pane integrale")
            assertThat(
                viewModel.state.value.toast
                    ?.message,
            ).isEqualTo(AppMessage.PresetRenamed("Pane integrale"))

            viewModel.onDeletePreset(7)
            advanceUntilIdle()
            assertThat(viewModel.state.value.presets).isEmpty()
            assertThat(
                viewModel.state.value.toast
                    ?.action,
            ).isEqualTo(ToastAction.UNDO)

            viewModel.onToastAction(
                viewModel.state.value.toast!!
                    .id,
            )
            advanceUntilIdle()
            assertThat(
                viewModel.state.value.presets
                    .single()
                    .name,
            ).isEqualTo("Pane integrale")
            assertThat(viewModel.state.value.toast).isNull()
        }

    @Test
    fun `a learned portion is set by hand within bounds, and forgetting it can be undone exactly`() =
        runTest(dispatcher) {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
            advanceUntilIdle()
            assertThat(viewModel.state.value.memories).containsExactly(rice)

            viewModel.onUpdateMemoryGrams(rice.canonicalKey, 0)
            viewModel.onUpdateMemoryGrams(rice.canonicalKey, 3001)
            advanceUntilIdle()
            assertThat(
                viewModel.state.value.memories
                    .single()
                    .typicalGrams,
            ).isEqualTo(80.0)
            assertThat(viewModel.state.value.toast).isNull()

            viewModel.onUpdateMemoryGrams(rice.canonicalKey, 120)
            advanceUntilIdle()
            assertThat(
                viewModel.state.value.memories
                    .single()
                    .typicalGrams,
            ).isEqualTo(120.0)
            assertThat(
                viewModel.state.value.toast
                    ?.message,
            ).isEqualTo(AppMessage.GramsRemembered(120, "Riso basmati"))

            val edited =
                viewModel.state.value.memories
                    .single()
            viewModel.onDeleteMemory(rice.canonicalKey)
            advanceUntilIdle()
            assertThat(viewModel.state.value.memories).isEmpty()
            assertThat(
                viewModel.state.value.toast
                    ?.message,
            ).isEqualTo(AppMessage.MemoryDeleted("Riso basmati"))
            assertThat(
                viewModel.state.value.toast
                    ?.action,
            ).isEqualTo(ToastAction.UNDO)

            viewModel.onToastAction(
                viewModel.state.value.toast!!
                    .id,
            )
            advanceUntilIdle()
            assertThat(viewModel.state.value.memories).containsExactly(edited)
            assertThat(viewModel.state.value.toast).isNull()
        }

    @Test
    fun `a portion forgotten while it was being saved is not confirmed`() =
        runTest(dispatcher) {
            // Another screen forgets the food between the read and the write.
            val racing =
                object : FoodMemoryRepository by memory {
                    override suspend fun updateGrams(
                        canonicalKey: String,
                        grams: Double,
                    ): Boolean {
                        memory.remove(canonicalKey)
                        return memory.updateGrams(canonicalKey, grams)
                    }
                }
            val racingViewModel =
                SettingsViewModel(InMemorySettingsRepository(initial), presets, racing, initial, SequentialIds(start = 100), clock)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { racingViewModel.state.collect {} }
            advanceUntilIdle()

            racingViewModel.onUpdateMemoryGrams(rice.canonicalKey, 120)
            advanceUntilIdle()

            assertThat(racingViewModel.state.value.memories).isEmpty()
            assertThat(racingViewModel.state.value.toast).isNull()
        }

    @Test
    fun `undoing a forget restores the row as it was removed, not as the screen last read it`() =
        runTest(dispatcher) {
            // The diary learns the food again between Settings' read and its delete.
            val racing =
                object : FoodMemoryRepository by memory {
                    override suspend fun remove(canonicalKey: String): FoodMemory? {
                        memory.updateGrams(canonicalKey, 95.0)
                        return memory.remove(canonicalKey)
                    }
                }
            val racingViewModel =
                SettingsViewModel(InMemorySettingsRepository(initial), presets, racing, initial, SequentialIds(start = 100), clock)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { racingViewModel.state.collect {} }
            advanceUntilIdle()

            racingViewModel.onDeleteMemory(rice.canonicalKey)
            advanceUntilIdle()
            racingViewModel.onToastAction(
                racingViewModel.state.value.toast!!
                    .id,
            )
            advanceUntilIdle()

            assertThat(
                memory.memories
                    .first()
                    .single()
                    .typicalGrams,
            ).isEqualTo(95.0)
        }
}
