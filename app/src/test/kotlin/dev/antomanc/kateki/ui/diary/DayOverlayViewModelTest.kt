package dev.antomanc.kateki.ui.diary

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.fake.FakeMealEstimationEngine
import dev.antomanc.kateki.core.data.DiaryRepository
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
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** The day's overlay, camera and calendar state machines, and the edits they must not lose or race. */
@OptIn(ExperimentalCoroutinesApi::class)
class DayOverlayViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = MovableClock(Instant.parse("2026-12-04T16:05:00Z"))
    private val today = LocalDate.of(2026, 12, 4)
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    private val ids = SequentialIds(start = 1_000)
    private val diary = InMemoryDiaryRepository()
    private var diaryObservationDelay = 0L
    private val observedDiary =
        object : DiaryRepository by diary {
            override fun meals(date: LocalDate): Flow<List<Meal>> = diary.meals(date).onEach { delay(diaryObservationDelay) }
        }
    private val engine = FakeMealEstimationEngine(Language.IT, ids)
    private lateinit var viewModel: DayViewModel

    /** Every code the camera asked Open Food Facts about, and an answer the test can hold back. */
    private val lookups = mutableListOf<String>()
    private var answer = CompletableDeferred<ProductLookup>().apply { complete(ProductLookup.NotFound) }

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

    private val silence =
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
                repos = DayRepositories(observedDiary, InMemoryPresetRepository(), settingsRepository, InMemoryFoodMemoryRepository()),
                services =
                    DayServices(
                        engine = engine,
                        estimator = MealEstimator(diary, settingsRepository, engine) {},
                        dictation = silence,
                        barcodes = { code ->
                            lookups += code
                            answer.await()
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

    private fun TestScope.openTofu(): Meal {
        viewModel.onDraftChange("tofu e zucchine")
        viewModel.onSubmit()
        advanceUntilIdle()
        viewModel.onMealClick(state.meals.single().id)
        advanceUntilIdle()
        viewModel.timeline.onQuickAddCommitPlate()
        advanceUntilIdle()
        state.toast?.let { viewModel.onToastTimeout(it.id) }
        advanceUntilIdle()
        val meal = state.meals.single()
        viewModel.onMealClick(meal.id)
        advanceUntilIdle()
        return meal
    }

    @Test
    fun `a code that found nothing is not looked up again on every frame`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onOpenCamera()
            repeat(30) {
                viewModel.onBarcode("0000000000000")
                advanceUntilIdle()
            }
            assertThat(lookups).containsExactly("0000000000000")
            assertThat(((state.overlay as DayOverlay.Camera).scanState as BarcodeScanState.NotFound).code).isEqualTo("0000000000000")
            assertThat(state.toast).isNull()

            viewModel.onKeepScanning()
            viewModel.onBarcode("0000000000000")
            advanceUntilIdle()
            assertThat(lookups).hasSize(1)
            assertThat((state.overlay as DayOverlay.Camera).scanState).isInstanceOf(BarcodeScanState.Cooldown::class.java)

            clock.advance(Duration.ofSeconds(6))
            viewModel.onBarcode("0000000000000")
            advanceUntilIdle()
            assertThat(lookups).hasSize(2)
        }

    @Test
    fun `cancelling the scan quantity leaves the diary and repository unchanged`() =
        runTest(dispatcher) {
            subscribe()
            answer = CompletableDeferred(ProductLookup.Found(BrandedProduct(soyYogurt, servingGrams = 170.0)))
            viewModel.onOpenCamera()
            viewModel.onBarcode("8000000000017")
            advanceUntilIdle()
            assertThat(state.overlay).isInstanceOf(DayOverlay.FoodEditor::class.java)
            viewModel.onDismissSheet()
            advanceUntilIdle()
            assertThat(state.meals).isEmpty()
            assertThat(diary.meals(today).first()).isEmpty()
        }

    @Test
    fun `a product found after the camera closed is not logged`() =
        runTest(dispatcher) {
            subscribe()
            answer = CompletableDeferred()
            viewModel.onOpenCamera()
            viewModel.onBarcode("8000000000017")
            advanceUntilIdle()
            assertThat(state.isLookingUpProduct).isTrue()

            viewModel.onDismissSheet()
            answer.complete(ProductLookup.Found(BrandedProduct(soyYogurt, servingGrams = 170.0)))
            advanceUntilIdle()

            assertThat(state.meals).isEmpty()
            assertThat(state.overlay).isEqualTo(DayOverlay.None())
        }

    @Test
    fun `a lookup left behind by a closed camera neither logs nor closes a new scan of the same code`() =
        runTest(dispatcher) {
            subscribe()
            val first = CompletableDeferred<ProductLookup>()
            answer = first
            viewModel.onOpenCamera()
            viewModel.onBarcode("8000000000017")
            advanceUntilIdle()
            viewModel.onDismissSheet()
            viewModel.onPreviousDay()
            val second = CompletableDeferred<ProductLookup>()
            answer = second
            viewModel.onOpenCamera()
            viewModel.onBarcode("8000000000017")
            advanceUntilIdle()
            assertThat(lookups).hasSize(2)

            first.complete(ProductLookup.Found(BrandedProduct(soyYogurt, servingGrams = 170.0)))
            advanceUntilIdle()

            assertThat(diary.meals(today).first()).isEmpty()
            assertThat(state.meals).isEmpty()
            assertThat(state.isLookingUpProduct).isTrue()

            second.complete(ProductLookup.Found(BrandedProduct(soyYogurt, servingGrams = 170.0)))
            advanceUntilIdle()
            assertThat(viewModel.state.value.overlay).isInstanceOf(DayOverlay.FoodEditor::class.java)
            viewModel.timeline.onCommitFoodEditor(170.0, null)
            advanceUntilIdle()
            assertThat(state.meals).hasSize(1)
            assertThat(diary.meals(today).first()).isEmpty()
            assertThat(state.overlay).isInstanceOf(DayOverlay.None::class.java)
        }

    @Test
    fun `a denied camera still opens the sheet, for the gallery`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onCameraDenied()
            advanceUntilIdle()

            assertThat(state.overlay).isEqualTo(DayOverlay.Camera())
            assertThat(state.toast?.message).isEqualTo(AppMessage.CameraDenied)
        }

    @Test
    fun `a meal still being estimated does not open, and a failed one with nothing to retry says why`() =
        runTest(dispatcher) {
            subscribe()
            diary.upsert(today, Meal(1, LocalTime.NOON, "tofu", MealState.Pending(MealInput("tofu"))))
            diary.upsert(today, Meal(2, LocalTime.MIDNIGHT, "", MealState.Failed(null, EstimationErrorReason.UNREADABLE)))
            advanceUntilIdle()

            viewModel.onMealClick(1)
            advanceUntilIdle()
            assertThat(state.overlay).isEqualTo(DayOverlay.None())

            viewModel.onMealClick(2)
            advanceUntilIdle()
            assertThat(state.overlay).isEqualTo(DayOverlay.None())
            assertThat(state.toast?.message).isEqualTo(AppMessage.EstimateFailed(EstimationErrorReason.UNREADABLE))
        }

    @Test
    fun `closing the sheet mid-drag saves the grams the ruler showed`() =
        runTest(dispatcher) {
            subscribe()
            val meal = openTofu()
            val tofu = meal.items.first()
            viewModel.onItemClick(meal.id, tofu.id)
            viewModel.onGramsChange(meal.id, tofu.id, 230.0)
            viewModel.onDismissSheet()
            advanceUntilIdle()

            assertThat(state.overlay).isEqualTo(DayOverlay.None())
            assertThat(
                state.meals
                    .single()
                    .items
                    .first()
                    .grams,
            ).isEqualTo(230.0)
        }

    @Test
    fun `a scanned portion stays at 125 g while the diary observes the save`() =
        runTest(dispatcher) {
            subscribe()
            answer = CompletableDeferred(ProductLookup.Found(BrandedProduct(soyYogurt, servingGrams = 170.0)))
            viewModel.onOpenCamera()
            viewModel.onBarcode("8000000000017")
            advanceUntilIdle()
            assertThat(viewModel.state.value.overlay).isInstanceOf(DayOverlay.FoodEditor::class.java)
            viewModel.timeline.onCommitFoodEditor(170.0, null)
            advanceUntilIdle()
            val meal = state.meals.single()
            val item = meal.items.single()

            viewModel.onMealClick(meal.id, item.id)
            advanceUntilIdle()

            fun displayedItem() =
                state.meals
                    .single()
                    .items
                    .single()

            diaryObservationDelay = 200
            viewModel.onGramsChange(meal.id, item.id, 125.0)
            runCurrent()
            assertThat(displayedItem().grams).isEqualTo(125.0)
            viewModel.onGramsSettle(meal.id, item.id)
            runCurrent()

            val savedMeal = checkNotNull(diary.find(meal.id)).meal
            assertThat(savedMeal.items.single().grams).isEqualTo(125.0)
            assertThat(displayedItem().grams).isEqualTo(125.0)
            advanceUntilIdle()
            assertThat(displayedItem().grams).isEqualTo(125.0)
        }

    @Test
    fun `a ruler still closing is not listened to`() =
        runTest(dispatcher) {
            subscribe()
            val meal = openTofu()
            val tofu = meal.items.first()
            viewModel.onItemClick(meal.id, tofu.id)
            viewModel.onGramsChange(meal.id, tofu.id, 230.0)
            viewModel.onItemClick(meal.id, tofu.id)
            advanceUntilIdle()
            assertThat(state.mealDetail?.expandedItem).isNull()

            // The closing ruler keeps reporting during its exit animation, and so would another meal's.
            viewModel.onGramsChange(meal.id, tofu.id, 260.0)
            viewModel.onGramsChange(meal.id + 1, tofu.id, 270.0)
            viewModel.onGramsSettle(meal.id, tofu.id)
            advanceUntilIdle()

            assertThat(state.mealDetail?.expandedItem).isNull()
            assertThat(
                diary
                    .meals(today)
                    .first()
                    .single()
                    .items
                    .first()
                    .grams,
            ).isEqualTo(230.0)
            assertThat(state.toast).isNull()
        }

    @Test
    fun `a double tap on split splits once`() =
        runTest(dispatcher) {
            subscribe()
            val meal = openTofu()
            viewModel.onTogglePanel(MealPanel.Splitting)
            advanceUntilIdle()

            viewModel.onSplitMeal(0.5)
            viewModel.onSplitMeal(0.5)
            advanceUntilIdle()

            assertThat(state.presets).hasSize(1)
            assertThat(state.mealDetail).isEqualTo(DayOverlay.MealDetail(meal.id))
            val portion = state.meals.single()
            assertThat(portion.totalKcalRounded).isLessThan(meal.totalKcalRounded)
            assertThat(state.toast?.message).isEqualTo(AppMessage.Split(portion.totalKcalRounded))
        }

    @Test
    fun `closing the sheet cancels a correction, and none lands afterwards`() =
        runTest(dispatcher) {
            subscribe()
            val meal = openTofu()
            viewModel.onRefine("senza olio")
            advanceTimeBy(100)
            assertThat(state.mealDetail?.isRefining).isTrue()

            viewModel.onDismissSheet()
            advanceUntilIdle()

            assertThat(state.meals.single().items).isEqualTo(meal.items)
            assertThat(state.toast?.message).isNotEqualTo(AppMessage.Refined)
        }

    @Test
    fun `while a correction runs the meal takes no other edit`() =
        runTest(dispatcher) {
            subscribe()
            val meal = openTofu()
            viewModel.onRefine("senza olio")
            advanceTimeBy(100)

            viewModel.onRemoveItem(meal.id, meal.items.first().id)
            viewModel.onItemClick(meal.id, meal.items.first().id)
            viewModel.onTogglePanel(MealPanel.Splitting)
            viewModel.onSplitMeal(0.5)
            advanceTimeBy(100)
            assertThat(state.mealDetail).isEqualTo(DayOverlay.MealDetail(meal.id, isRefining = true))

            advanceUntilIdle()
            assertThat(state.toast?.message).isEqualTo(AppMessage.Refined)
            assertThat(state.presets).isEmpty()
        }

    @Test
    fun `one panel at a time, and opening an ingredient closes it`() =
        runTest(dispatcher) {
            subscribe()
            val meal = openTofu()
            val tofu = meal.items.first()

            viewModel.onTogglePanel(MealPanel.EditingTime)
            viewModel.onTogglePanel(MealPanel.Nutrients)
            advanceUntilIdle()
            assertThat(state.mealDetail?.activePanel).isEqualTo(MealPanel.Nutrients)

            viewModel.onItemClick(meal.id, tofu.id)
            advanceUntilIdle()
            assertThat(state.mealDetail?.activePanel).isEqualTo(MealPanel.None)
            assertThat(state.mealDetail?.expandedItem).isEqualTo(ExpandedItem(tofu.id, mealId = meal.id))

            viewModel.onTogglePanel(MealPanel.Splitting)
            advanceUntilIdle()
            assertThat(state.mealDetail?.expandedItem).isNull()
            viewModel.onTogglePanel(MealPanel.Splitting)
            advanceUntilIdle()
            assertThat(state.mealDetail?.activePanel).isEqualTo(MealPanel.None)
        }

    @Test
    fun `backing out of MealTransfer restores the originating MealDetail sheet`() =
        runTest(dispatcher) {
            subscribe()
            val meal = openTofu()

            viewModel.transfer.onOpenForOpen()
            advanceUntilIdle()
            assertThat(state.overlay).isInstanceOf(DayOverlay.MealTransfer::class.java)

            viewModel.transfer.onBack()
            advanceUntilIdle()
            assertThat(state.mealDetail?.mealId).isEqualTo(meal.id)
        }

    @Test
    fun `tapping a one-item standalone meal auto-expands its ruler`() =
        runTest(dispatcher) {
            val single =
                Meal(
                    1L,
                    LocalTime.NOON,
                    "Mela",
                    MealState.Ready(
                        listOf(
                            MealItem(
                                10L,
                                "apple",
                                "Mela",
                                150.0,
                                Nutrients(52.0, 0.3, 14.0, 0.2),
                                WeightState.AS_SERVED,
                                NutritionSource.CURATED,
                            ),
                        ),
                    ),
                )
            diary.upsert(today, single)
            subscribe()
            advanceUntilIdle()

            viewModel.onMealClick(1L)
            advanceUntilIdle()

            assertThat(state.mealDetail).isEqualTo(DayOverlay.MealDetail(1L, ExpandedItem(10L, mealId = 1L)))
        }

    @Test
    fun `tapping a collapsed gram chip enters exact gram mode in one step`() =
        runTest(dispatcher) {
            subscribe()
            val meal = openTofu()
            val tofu = meal.items.first()
            assertThat(state.mealDetail?.expandedItem).isNull()

            viewModel.onItemEditExactGrams(meal.id, tofu.id)
            advanceUntilIdle()
            assertThat(state.mealDetail?.expandedItem).isEqualTo(
                ExpandedItem(tofu.id, mealId = meal.id, editingExactGrams = true),
            )

            viewModel.onGramsChange(meal.id, tofu.id, 175.0)
            viewModel.onGramsSettle(meal.id, tofu.id)
            advanceUntilIdle()

            assertThat(state.mealDetail?.expandedItem?.editingExactGrams).isFalse()
            assertThat(
                diary
                    .meals(today)
                    .first()
                    .single()
                    .items
                    .first()
                    .grams,
            ).isEqualTo(175.0)
        }

    @Test
    fun `past midnight the screen that showed today moves to the new today`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()
            clock.advance(Duration.ofHours(8))
            viewModel.onShown()
            advanceUntilIdle()

            assertThat(state.today).isEqualTo(today.plusDays(1))
            assertThat(state.date).isEqualTo(today.plusDays(1))
        }

    @Test
    fun `past midnight a screen on an older day stays there`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onPreviousDay()
            clock.advance(Duration.ofHours(8))
            viewModel.onShown()
            advanceUntilIdle()

            assertThat(state.today).isEqualTo(today.plusDays(1))
            assertThat(state.date).isEqualTo(today.minusDays(1))
        }

    /** A clock the test moves forward. */
    private class MovableClock(
        private var now: Instant,
        private val zone: ZoneId = ZoneId.of("Europe/Rome"),
    ) : Clock() {
        fun advance(by: Duration) {
            now = now.plus(by)
        }

        override fun instant(): Instant = now

        override fun getZone(): ZoneId = zone

        override fun withZone(zone: ZoneId): Clock = MovableClock(now, zone)
    }
}
