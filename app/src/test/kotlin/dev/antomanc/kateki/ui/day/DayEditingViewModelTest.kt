package dev.antomanc.kateki.ui.day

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
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.nutrition.off.BrandedProduct
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.estimation.MealEstimator
import dev.antomanc.kateki.platform.Dictation
import dev.antomanc.kateki.platform.DictationEvent
import dev.antomanc.kateki.platform.MealPhotos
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
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN), Targets.DEFAULT)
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

    private val pastaFood =
        FoodCandidate(
            id = "crea_pasta_raw",
            nameEn = "Durum wheat pasta",
            nameIt = "Pasta di semola",
            category = "Cereals",
            weightState = WeightState.RAW,
            per100g = Nutrients(kcal = 353.0, protein = 10.9, carbs = 72.2, fat = 1.4),
            yieldFactor = 2.4,
            dietClass = DietClass.PLANT,
            source = NutritionSource.CREA,
        )
    private val fage =
        FoodCandidate(
            id = "off_5201054015667",
            nameEn = "Fage Total",
            nameIt = "Yogurt greco Fage Total",
            category = "Packaged",
            weightState = WeightState.AS_SERVED,
            per100g = Nutrients(54.0, 10.3, 3.0, 0.0),
            yieldFactor = null,
            dietClass = DietClass.VEGETARIAN,
            source = NutritionSource.OFF,
        )
    private val foods =
        object : FoodSearch {
            override suspend fun search(
                queries: List<String>,
                diet: DietaryProfile,
                weightStateHint: WeightState?,
                limit: Int,
            ): Map<String, List<FoodCandidate>> =
                queries.associateWith { query ->
                    listOf(pastaFood).filter {
                        it.nameEn.contains(query, ignoreCase = true) || (it.nameIt?.contains(query, ignoreCase = true) == true)
                    }
                }

            override suspend fun find(id: String): FoodCandidate? = if (id == pastaFood.id) pastaFood else null
        }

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
                repos = DayRepositories(diary, presets, settingsRepository, memory, foods),
                services =
                    DayServices(
                        engine = engine,
                        estimator = MealEstimator(diary, settingsRepository, engine) {},
                        dictation = idleDictation,
                        barcodes = { code ->
                            if (code == "5201054015667") ProductLookup.Found(BrandedProduct(fage, 170.0)) else ProductLookup.NotFound
                        },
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

    private fun TestScope.logTofu(): Long {
        viewModel.onDraftChange("tofu e zucchine")
        viewModel.onSubmit()
        advanceUntilIdle()
        return state.meals.single().id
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
            viewModel.onBarcode("5201054015667")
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
    fun `deleting a preset can be undone and renaming persists`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()

            viewModel.onRenamePreset(7, "Pane integrale")
            advanceUntilIdle()
            assertThat(state.presets.single().name).isEqualTo("Pane integrale")
            assertThat(state.toast?.message).isEqualTo(DayMessage.PresetRenamed("Pane integrale"))

            viewModel.onDeletePreset(7)
            advanceUntilIdle()
            assertThat(state.presets).isEmpty()
            assertThat(state.toast?.action).isEqualTo(ToastAction.UNDO)

            viewModel.onToastAction()
            advanceUntilIdle()
            assertThat(state.presets.single().name).isEqualTo("Pane integrale")
        }

    @Test
    fun `offline food search adds an ingredient and expands its ruler`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            val beforeCount =
                state.meals
                    .single()
                    .items.size
            viewModel.onMealClick(mealId)
            viewModel.onOpenFoodSearch()
            viewModel.onFoodSearchQueryChange("pasta")
            advanceUntilIdle()

            assertThat(state.sheet).isEqualTo(DaySheet.FoodSearch(mealId))
            val candidate = state.foodSearchResults.single()
            assertThat(candidate.foodKey).isEqualTo("crea_pasta_raw")

            viewModel.onAddIngredient(candidate)
            advanceUntilIdle()
            assertThat(state.sheet).isEqualTo(DaySheet.MealDetail(mealId))
            assertThat(state.openMeal!!.items).hasSize(beforeCount + 1)
            val added = state.openMeal!!.items.last()
            assertThat(added.name).isEqualTo("Pasta di semola")
            assertThat(state.expandedItemId).isEqualTo(added.id)
        }

    @Test
    fun `toggling weight state converts raw to cooked using yield factor`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            viewModel.onMealClick(mealId)
            viewModel.onOpenFoodSearch()
            viewModel.onFoodSearchQueryChange("pasta")
            advanceUntilIdle()
            viewModel.onAddIngredient(state.foodSearchResults.single())
            advanceUntilIdle()

            val pastaItem = state.openMeal!!.items.last()
            assertThat(pastaItem.weightState).isEqualTo(WeightState.RAW)
            val rawKcalPer100 = pastaItem.per100g.kcal

            viewModel.onToggleItemWeightState(pastaItem.id)
            advanceUntilIdle()

            val cookedItem = state.openMeal!!.items.last()
            assertThat(cookedItem.weightState).isEqualTo(WeightState.COOKED)
            assertThat(cookedItem.per100g.kcal).isWithin(0.1).of(rawKcalPer100 / 2.4)
            assertThat(state.toast?.message).isEqualTo(DayMessage.WeightStateConverted("Pasta di semola", WeightState.COOKED))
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
            assertThat(state.toast?.message).isEqualTo(DayMessage.TimeUpdated(LocalTime.of(13, 30)))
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
            assertThat(state.toast?.message).isEqualTo(DayMessage.DayCopied)
            assertThat(state.toast?.action).isEqualTo(ToastAction.UNDO)

            viewModel.onToastAction()
            advanceUntilIdle()
            assertThat(state.meals).isEmpty()
        }

    @Test
    fun `completing onboarding persists flag and optionally opens settings`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onCompleteOnboarding(openSettings = true)
            advanceUntilIdle()

            assertThat(state.settings.onboardingDone).isTrue()
            assertThat(state.sheet).isEqualTo(DaySheet.Settings)
        }

    @Test
    fun `failed meal persists error reason`() =
        runTest(dispatcher) {
            subscribe()
            failure = EstimationException("bad key", EstimationException.Reason.AUTH)
            logTofu()

            val failed = state.meals.single()
            assertThat(failed.status).isEqualTo(MealStatus.ERROR)
            assertThat(failed.errorMessage).isEqualTo(EstimationException.Reason.AUTH.name)
        }
}
