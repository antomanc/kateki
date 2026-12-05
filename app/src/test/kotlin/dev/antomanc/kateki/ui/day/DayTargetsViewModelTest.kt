package dev.antomanc.kateki.ui.day

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.fake.FakeMealEstimationEngine
import dev.antomanc.kateki.core.data.InMemoryDailyTargetRepository
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemoryFoodMemoryRepository
import dev.antomanc.kateki.core.data.InMemoryPresetRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.InMemoryWeightRepository
import dev.antomanc.kateki.core.model.AdaptiveSettings
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.GoalMode
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingTargets
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.estimation.MealEstimator
import dev.antomanc.kateki.platform.Dictation
import dev.antomanc.kateki.platform.DictationEvent
import dev.antomanc.kateki.platform.MealPhotos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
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
import java.time.LocalTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class DayTargetsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-04T16:05:00Z"), ZoneId.of("Europe/Rome"))
    private val today = LocalDate.of(2026, 12, 4)
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN), Targets.DEFAULT)
    private val ids = SequentialIds(start = 1_000)
    private val diary = InMemoryDiaryRepository()
    private val dailyTargets = InMemoryDailyTargetRepository()
    private val weights = InMemoryWeightRepository()
    private lateinit var viewModel: DayViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val settingsRepo = InMemorySettingsRepository(settings)
        val engine = FakeMealEstimationEngine(Language.IT, ids)
        viewModel =
            DayViewModel(
                repos =
                    DayRepositories(
                        diary = diary,
                        presets = InMemoryPresetRepository(),
                        settings = settingsRepo,
                        foodMemory = InMemoryFoodMemoryRepository(),
                        foods =
                            object : FoodSearch {
                                override suspend fun search(
                                    queries: List<String>,
                                    diet: DietaryProfile,
                                    weightStateHint: WeightState?,
                                    limit: Int,
                                ) = emptyMap<String, List<FoodCandidate>>()

                                override suspend fun find(id: String) = null
                            },
                        dailyTargets = dailyTargets,
                        weights = weights,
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
                        photos = MealPhotos {},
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
    fun `training cycling applies scheduled targets and 1-tap toggle overrides the viewed day`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()
            assertThat(state.dayKind).isNull()

            // 2026-12-04 is a Friday (ISO day 5) -> scheduled TRAINING day by default (1, 3, 5).
            val training = Targets(2700, 150, 350, 75)
            viewModel.onTrainingTargetsChange(TrainingTargets(enabled = true, training = training, trainingDays = setOf(1, 3, 5)))
            advanceUntilIdle()

            assertThat(state.dayKind).isEqualTo(DayKind.TRAINING)
            assertThat(state.summary.targets).isEqualTo(training)

            // Flip Friday to REST with 1 tap.
            viewModel.onToggleDayKind()
            advanceUntilIdle()
            assertThat(state.dayKind).isEqualTo(DayKind.REST)
            assertThat(state.summary.targets).isEqualTo(Targets.DEFAULT)

            // Tapping again clears the override back to scheduled TRAINING.
            viewModel.onToggleDayKind()
            advanceUntilIdle()
            assertThat(state.dayKind).isEqualTo(DayKind.TRAINING)
            assertThat(state.summary.targets).isEqualTo(training)
        }

    @Test
    fun `logging weight updates EWMA snapshot and applying adaptive proposal updates daily targets`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()

            // Seed 14 days of steady 2200 kcal intake with flat weight (75.0 kg -> TDEE ~ 2200 kcal).
            for (d in 14 downTo 1) {
                val date = today.minusDays(d.toLong())
                val item =
                    MealItem(
                        ids.next(),
                        "base",
                        "Meal",
                        100.0,
                        Nutrients(2200.0, 140.0, 260.0, 65.0),
                        WeightState.COOKED,
                        NutritionSource.CREA,
                    )
                diary.upsert(date, Meal(ids.next(), LocalTime.of(13, 0), "Meal", listOf(item), MealStatus.READY))
                weights.log(date, 75.0)
            }
            viewModel.onAdaptiveSettingsChange(AdaptiveSettings(enabled = true, goalMode = GoalMode.CUT, weeklyRateKg = -0.4))
            viewModel.onLogWeight(75.0)
            advanceUntilIdle()

            assertThat(state.metabolic?.latestEwmaKg).isWithin(0.05).of(75.0)
            val proposal = state.metabolic?.proposal
            assertThat(proposal).isNotNull()
            assertThat(proposal!!.targets.kcal).isLessThan(Targets.DEFAULT.kcal)

            viewModel.onApplyTargetProposal()
            advanceUntilIdle()
            assertThat(state.settings.targets).isEqualTo(proposal.targets)
        }
}
