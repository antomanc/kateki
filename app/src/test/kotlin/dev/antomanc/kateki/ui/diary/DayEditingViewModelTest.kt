package dev.antomanc.kateki.ui.diary

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.ai.fake.FakeMealEstimationEngine
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemoryFoodMemoryRepository
import dev.antomanc.kateki.core.data.InMemoryPresetRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.nutrition.off.BrandedProduct
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.estimation.MealEstimator
import dev.antomanc.kateki.platform.Dictation
import dev.antomanc.kateki.platform.DictationEvent
import dev.antomanc.kateki.platform.MealPhotos
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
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
import java.time.LocalTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class DayEditingViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-04T16:05:00Z"), ZoneId.of("Europe/Rome"))
    private val today = LocalDate.of(2026, 12, 4)
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    private val ids = SequentialIds(start = 2_000)
    private val presetItems =
        listOf(
            MealItem(
                id = 1,
                foodKey = "bread",
                name = "Pane",
                grams = 60.0,
                per100g = Nutrients(kcal = 250.0, protein = 9.0, carbs = 48.0, fat = 2.0),
                weightState = WeightState.AS_SERVED,
                source = NutritionSource.CREA,
            ),
        )
    private val presets = InMemoryPresetRepository(listOf(Preset(id = 7, name = "Pane", items = presetItems)))
    private val memory = InMemoryFoodMemoryRepository()
    private val diary = InMemoryDiaryRepository()
    private lateinit var viewModel: DayViewModel
    private var failure: EstimationException? = null
    private val fake = FakeMealEstimationEngine(Language.IT, ids)
    private val engine =
        object : MealEstimationEngine {
            override suspend fun estimate(
                input: MealInput,
                diet: DietPreferences,
            ) = failure?.let { throw it } ?: fake.estimate(input, diet)

            override suspend fun refine(
                meal: Meal,
                instruction: String,
                diet: DietPreferences,
            ) = failure?.let { throw it } ?: fake.refine(meal, instruction, diet)
        }

    private val soyYogurt =
        FoodCandidate(
            id = "off_8000000000017",
            nameEn = "Soy protein yogurt",
            nameIt = "Yogurt di soia proteico",
            category = "Packaged",
            weightState = WeightState.AS_SERVED,
            per100g = Nutrients(54.0, 10.3, 3.0, 0.0),
            yieldFactor = null,
            dietClass = DietClass.PLANT,
            source = NutritionSource.OFF,
        )
    private val idleDictation =
        object : Dictation {
            override fun listen(): Flow<DictationEvent> = emptyFlow()

            override fun stop() = Unit
        }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val settingsRepository = InMemorySettingsRepository(settings)
        viewModel =
            DayViewModel(
                repos = DayRepositories(diary, presets, settingsRepository, memory),
                services =
                    DayServices(
                        engine = engine,
                        estimator = MealEstimator(diary, settingsRepository, engine) {},
                        dictation = idleDictation,
                        barcodes = { code ->
                            if (code == "8000000000017") ProductLookup.Found(BrandedProduct(soyYogurt, 170.0)) else ProductLookup.NotFound
                        },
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

    private fun TestScope.logTofu(): Long {
        viewModel.onDraftChange("tofu e zucchine")
        viewModel.onSubmit()
        advanceUntilIdle()
        return state.meals.single().id
    }

    @Test
    fun `saving a preset captures the last ruler movement before it settles`() =
        runTest(dispatcher) {
            subscribe()
            val id = logTofu()
            val item =
                state.meals
                    .single()
                    .items
                    .first()
            viewModel.onMealClick(id, item.id)
            viewModel.onGramsChange(id, item.id, 173)
            viewModel.onSaveAsPreset()
            advanceUntilIdle()
            val saved = state.presets.single { it.id != 7L }
            assertThat(saved.items.first().grams).isEqualTo(173.0)
        }

    @Test
    fun `copy to multiple days keeps time and portions, consumes once and undoes only new entries`() =
        runTest(dispatcher) {
            subscribe()
            val id = logTofu()
            val first = today.plusDays(1)
            val last = today.plusDays(7)
            viewModel.onMealClick(id)
            advanceUntilIdle()
            val original = checkNotNull(state.openMeal)
            viewModel.onTogglePanel(MealPanel.Scheduling)
            viewModel.onScheduleMeal(setOf(first, last, today, today.minusDays(1), today.plusDays(8)))
            viewModel.onScheduleMeal(setOf(first))
            advanceUntilIdle()
            val copies = diary.mealsInRange(today.minusDays(1), today.plusDays(8)).first()
            assertThat(copies.keys).containsExactly(today, first, last)
            val meals = copies.values.map { it.single() }
            assertThat(meals.map { it.id }.distinct()).hasSize(3)
            assertThat(meals.map { it.items.first().id }.distinct()).hasSize(3)
            assertThat(meals.all { it.time == original.time && it.totals == original.totals && it.groupId == null }).isTrue()
            viewModel.onToastAction(checkNotNull(state.toast).id)
            advanceUntilIdle()
            assertThat(diary.meals(first).first()).isEmpty()
            assertThat(diary.meals(last).first()).isEmpty()
            assertThat(diary.meals(today).first()).containsExactly(original)
        }

    @Test
    fun `a failed correction keeps the input and a successful retry can be undone`() =
        runTest(dispatcher) {
            subscribe()
            val id = logTofu()
            viewModel.onMealClick(id)
            advanceUntilIdle()
            val original = checkNotNull(state.openMeal)
            failure = EstimationException("offline", EstimationErrorReason.OFFLINE)
            viewModel.onRefine("senza olio")
            advanceUntilIdle()
            assertThat(state.mealDetail?.correctionRevision).isEqualTo(0)
            assertThat(state.openMeal).isEqualTo(original)
            failure = null
            viewModel.onRefine("senza olio")
            advanceUntilIdle()
            assertThat(state.mealDetail?.correctionRevision).isEqualTo(1)
            assertThat(state.openMeal?.items).isNotEqualTo(original.items)
            viewModel.onToastAction(checkNotNull(state.toast).id)
            advanceUntilIdle()
            assertThat(state.openMeal).isEqualTo(original)
        }

    @Test
    fun `submit and barcode log on a past day without jumping to today`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onPreviousDay()
            advanceUntilIdle()
            val yesterday = today.minusDays(1)

            viewModel.onDraftChange("tofu e zucchine")
            viewModel.onSubmit()
            advanceUntilIdle()
            assertThat(state.date).isEqualTo(yesterday)
            assertThat(state.meals).hasSize(1)

            viewModel.onOpenCamera()
            viewModel.onBarcode("8000000000017")
            advanceUntilIdle()
            assertThat(state.date).isEqualTo(yesterday)
            assertThat(state.meals).hasSize(2)
            assertThat(diary.meals(today).first()).isEmpty()
        }

    @Test
    fun `jump to today returns from multiple days ago`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onPreviousDay()
            viewModel.onPreviousDay()
            advanceUntilIdle()
            assertThat(state.date).isEqualTo(today.minusDays(2))

            viewModel.onJumpToToday()
            advanceUntilIdle()
            assertThat(state.date).isEqualTo(today)
            assertThat(state.isToday).isTrue()
        }

    @Test
    fun `deleting a preset can be undone`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()
            val name = state.presets.single().name

            viewModel.onDeletePreset(7)
            advanceUntilIdle()
            assertThat(state.presets).isEmpty()
            assertThat(state.toast?.action).isEqualTo(ToastAction.UNDO)

            viewModel.onToastAction(
                viewModel.state.value.toast!!
                    .id,
            )
            advanceUntilIdle()
            assertThat(state.presets.single().name).isEqualTo(name)
        }

    @Test
    fun `meal time can be edited and persists`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            viewModel.onMealClick(mealId)
            advanceUntilIdle()

            viewModel.onUpdateMealTime(LocalTime.of(13, 30))
            advanceUntilIdle()

            assertThat(state.openMeal!!.time).isEqualTo(LocalTime.of(13, 30))
            assertThat(state.toast?.message).isEqualTo(AppMessage.TimeUpdated(LocalTime.of(13, 30)))
        }

    @Test
    fun `copy previous day clones yesterday meals onto empty today, undoably`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onPreviousDay()
            logTofu()
            val yesterdayMeal = state.meals.single()
            viewModel.onJumpToToday()
            advanceUntilIdle()

            assertThat(state.meals).isEmpty()
            assertThat(state.hasPreviousDayMeals).isTrue()

            viewModel.onCopyPreviousDay()
            advanceUntilIdle()
            assertThat(state.meals).hasSize(1)
            assertThat(state.meals.single().id).isNotEqualTo(yesterdayMeal.id)
            assertThat(state.meals.single().title).isEqualTo(yesterdayMeal.title)
            assertThat(state.toast?.message).isEqualTo(AppMessage.DayCopied)
            assertThat(state.toast?.action).isEqualTo(ToastAction.UNDO)

            viewModel.onToastAction(
                viewModel.state.value.toast!!
                    .id,
            )
            advanceUntilIdle()
            assertThat(state.meals).isEmpty()
        }

    @Test
    fun `failed meal persists error reason`() =
        runTest(dispatcher) {
            subscribe()
            failure = EstimationException("bad key", EstimationErrorReason.AUTH)
            logTofu()

            val failed = state.meals.single()
            assertThat(failed.status).isEqualTo(MealStatus.ERROR)
            assertThat(failed.errorReason).isEqualTo(EstimationErrorReason.AUTH)
        }
}
