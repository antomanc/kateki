package dev.antomanc.kateki.ui.diary

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.fake.FakeMealEstimationEngine
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemoryFoodMemoryRepository
import dev.antomanc.kateki.core.data.InMemoryPresetRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.plan.InMemoryPlanRepository
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.estimation.MealEstimator
import dev.antomanc.kateki.platform.Dictation
import dev.antomanc.kateki.platform.DictationEvent
import dev.antomanc.kateki.platform.MealPhotos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class DayTargetsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-04T16:05:00Z"), ZoneId.of("Europe/Rome"))
    private val today = LocalDate.of(2026, 12, 4)
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    private val ids = SequentialIds(start = 1_000)
    private val diary = InMemoryDiaryRepository()
    private val plan = InMemoryPlanRepository()
    private val settingsRepo = InMemorySettingsRepository(settings)
    private lateinit var viewModel: DayViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val engine = FakeMealEstimationEngine(Language.IT, ids)
        viewModel =
            DayViewModel(
                repos =
                    DayRepositories(
                        diary = diary,
                        presets = InMemoryPresetRepository(),
                        settings = settingsRepo,
                        foodMemory = InMemoryFoodMemoryRepository(),
                        plan = plan,
                    ),
                services =
                    DayServices(
                        engine = engine,
                        estimator = MealEstimator(diary, settingsRepo, engine) {},
                        dictation =
                            object : Dictation {
                                override fun listen() = emptyFlow<DictationEvent>()

                                override fun stop() = Unit
                            },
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
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.subscribe() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
    }

    private val state get() = viewModel.state.value

    @Test
    fun `a training split sets the day's targets and one tap flips the viewed day`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()
            assertThat(state.dayKind).isNull()

            // 2026-12-04 is a Friday: a training day in the Monday, Wednesday, Friday split.
            val split = TrainingSplit(enabled = true, days = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY), bonusPct = 15)
            val budget = PlanBudget(PlanBudget.SINCE_ALWAYS, Targets(2300, 140, 264, 76), split)
            plan.put(budget)
            advanceUntilIdle()

            assertThat(state.dayKind).isEqualTo(DayKind.TRAINING)
            assertThat(state.summary.targets).isEqualTo(budget.targetsFor(DayKind.TRAINING))

            viewModel.onToggleDayKind()
            advanceUntilIdle()
            assertThat(state.dayKind).isEqualTo(DayKind.REST)
            assertThat(state.summary.targets).isEqualTo(budget.targetsFor(DayKind.REST))

            // Flipping back to the scheduled kind clears the override.
            viewModel.onToggleDayKind()
            advanceUntilIdle()
            assertThat(state.dayKind).isEqualTo(DayKind.TRAINING)
            assertThat(plan.dayKinds(today, today).first()).isEmpty()
        }
}
