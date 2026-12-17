package dev.antomanc.kateki.ui.diary

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.fake.FakeMealEstimationEngine
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemoryFoodMemoryRepository
import dev.antomanc.kateki.core.data.InMemoryPresetRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.estimation.MealEstimator
import dev.antomanc.kateki.platform.Dictation
import dev.antomanc.kateki.platform.DictationEvent
import dev.antomanc.kateki.platform.MealPhotos
import dev.antomanc.kateki.ui.shared.AppMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Pre-logging behaviour on future days: no auto-join, repeat on target day, copy from previous day. */
@OptIn(ExperimentalCoroutinesApi::class)
class FutureDayViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val today = LocalDate.of(2026, 12, 4)
    private val clock = Clock.fixed(Instant.parse("2026-12-04T16:05:00Z"), ZoneOffset.UTC)
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    private val ids = SequentialIds(start = 1_000)
    private val diary = InMemoryDiaryRepository()
    private val bread = MealItem(1, "bread", "Pane", 60.0, Nutrients(250.0, 9.0, 48.0, 2.0), WeightState.AS_SERVED, NutritionSource.CURATED)
    private val presets = InMemoryPresetRepository(listOf(Preset(7, "Pane", listOf(bread))))
    private lateinit var viewModel: DayViewModel

    private val silence =
        object : Dictation {
            override fun listen(): Flow<DictationEvent> = emptyFlow()

            override fun stop() = Unit
        }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val settingsRepo = InMemorySettingsRepository(settings)
        val engine = FakeMealEstimationEngine(Language.IT, ids)
        viewModel =
            DayViewModel(
                repos = DayRepositories(diary, presets, settingsRepo, InMemoryFoodMemoryRepository()),
                services =
                    DayServices(
                        engine = engine,
                        estimator = MealEstimator(diary, settingsRepo, engine) {},
                        dictation = silence,
                        barcodes = { ProductLookup.NotFound },
                        labels = { error("No label scans here") },
                        productCache = { _, _ -> },
                        photos = MealPhotos {},
                        background = CoroutineScope(dispatcher),
                    ),
                ids = ids,
                clock = clock,
                language = Language.IT,
                initialSettings = settings,
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.subscribe() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        advanceUntilIdle()
    }

    private val state: DayUiState get() = viewModel.state.value

    private fun TestScope.logTofu(): Long {
        viewModel.onDraftChange("tofu alla piastra")
        viewModel.onSubmit()
        advanceUntilIdle()
        viewModel.onMealClick(state.meals.last().id)
        advanceUntilIdle()
        viewModel.timeline.onQuickAddCommitPlate()
        advanceUntilIdle()
        return state.meals.last().id
    }

    @Test
    fun `pre-logging on a future day disables auto-join and copies onto that future day`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onNextDay()
            advanceUntilIdle()
            val tomorrow = today.plusDays(1)
            assertThat(state.date).isEqualTo(tomorrow)

            val firstId = logTofu()
            assertThat(state.dockTargetSitting).isNull()

            // A second meal right after does not auto-join on a future day.
            viewModel.onQuickAdd(7)
            advanceUntilIdle()
            assertThat(state.meals).hasSize(2)
            assertThat(state.meals.map { it.groupId }).containsExactly(null, null)

            // Copying a meal on a future day opens empty and lets the user copy onto that future day.
            viewModel.onMealClick(firstId)
            advanceUntilIdle()
            viewModel.transfer.onOpenForOpen()
            advanceUntilIdle()
            val transfer = state.overlay as DayOverlay.MealTransfer
            assertThat(transfer.selectedDates).isEmpty()
            viewModel.transfer.onToggleDate(tomorrow)
            viewModel.transfer.onConfirm()
            advanceUntilIdle()
            assertThat(state.date).isEqualTo(tomorrow)
            assertThat(state.meals).hasSize(3)
            assertThat(state.toast?.message).isEqualTo(AppMessage.CopiedToDay(tomorrow, today))
        }

    @Test
    fun `copying on tomorrow copies today's ready meals`() =
        runTest(dispatcher) {
            subscribe()
            logTofu()
            viewModel.onNextDay()
            advanceUntilIdle()
            assertThat(state.hasPreviousDayMeals).isTrue()
            assertThat(state.meals).isEmpty()

            viewModel.onCopyPreviousDay()
            advanceUntilIdle()
            assertThat(state.meals).hasSize(1)
            assertThat(state.meals.single().title).isEqualTo(
                diary
                    .meals(today)
                    .first()
                    .single()
                    .title,
            )
        }
}
