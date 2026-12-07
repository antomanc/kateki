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
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.nutrition.off.BrandedProduct
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.estimation.MealEstimator
import dev.antomanc.kateki.platform.Dictation
import dev.antomanc.kateki.platform.DictationEvent
import dev.antomanc.kateki.platform.DictationProblem
import dev.antomanc.kateki.platform.MealPhotos
import dev.antomanc.kateki.platform.ShareLaunch
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
class DayViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-04T16:05:00Z"), ZoneId.of("Europe/Rome"))
    private val today = LocalDate.of(2026, 12, 4)
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    private val ids = SequentialIds(start = 1_000)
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
    private val deletedPhotos = mutableListOf<String>()
    private val photos = MealPhotos { deletedPhotos += it }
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
    private val products =
        mapOf(
            "5201054015667" to ProductLookup.Found(BrandedProduct(fage, servingGrams = 170.0)),
            "80177173" to ProductLookup.Unavailable,
        )

    /** Speech the test feeds in; stopping completes it like a pause would. */
    private val dictation =
        object : Dictation {
            val speech = Channel<DictationEvent>(Channel.UNLIMITED)

            override fun listen(): Flow<DictationEvent> =
                flow {
                    for (event in speech) {
                        emit(event)
                        if (event !is DictationEvent.Partial) return@flow
                    }
                }

            override fun stop() {
                speech.trySend(DictationEvent.Final("tofu e zucchine grigliate"))
            }
        }

    /** When set, every estimate fails with it, as a misconfigured or offline provider would. */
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

    /** Background runs the queue asked for. */
    private var queueRuns = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val settingsRepository = InMemorySettingsRepository(settings)
        viewModel =
            DayViewModel(
                repos =
                    DayRepositories(
                        diary = diary,
                        presets = presets,
                        settings = settingsRepository,
                        foodMemory = memory,
                    ),
                services =
                    DayServices(
                        engine = engine,
                        estimator = MealEstimator(diary, settingsRepository, engine) { queueRuns++ },
                        dictation = dictation,
                        barcodes = { code -> products[code] ?: ProductLookup.NotFound },
                        labels = { error("No label scans here") },
                        productCache = { _, _ -> },
                        photos = photos,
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
    fun `submit shows a pending meal, then the estimate`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onDraftChange("tofu e zucchine")
            viewModel.onSubmit()
            advanceTimeBy(100)

            assertThat(state.draft).isEmpty()
            assertThat(state.meals.single().status).isEqualTo(MealStatus.PENDING)
            assertThat(state.meals.single().time).isEqualTo(LocalTime.of(17, 5))
            assertThat(state.summary.consumed.kcal).isEqualTo(0)

            advanceUntilIdle()
            val meal = state.meals.single()
            assertThat(meal.status).isEqualTo(MealStatus.READY)
            assertThat(meal.clarification).isNotNull()
            assertThat(state.summary.consumed.kcal).isEqualTo(meal.totalKcalRounded)
            assertThat(state.summary.remainingKcal).isEqualTo(Targets.DEFAULT.kcal - meal.totalKcalRounded)
        }

    @Test
    fun `placeholder state is replaced by loaded data`() =
        runTest(dispatcher) {
            assertThat(state.isLoaded).isFalse()
            subscribe()
            advanceUntilIdle()
            assertThat(state.isLoaded).isTrue()
            assertThat(state.presets).hasSize(1)
        }

    @Test
    fun `blank draft is not submitted`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onDraftChange("   ")
            viewModel.onSubmit()
            advanceUntilIdle()
            assertThat(state.meals).isEmpty()
        }

    @Test
    fun `answering a clarification swaps the items and confirms`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            val before = state.meals.single().totalKcalRounded

            viewModel.onClarificationAnswer(mealId, optionIndex = 0)
            advanceUntilIdle()

            val meal = state.meals.single()
            assertThat(meal.clarification).isNull()
            assertThat(meal.items.none { it.isAddedFat }).isTrue()
            assertThat(meal.totalKcalRounded).isLessThan(before)
            assertThat(state.toast?.message).isInstanceOf(AppMessage.ClarificationAnswered::class.java)
        }

    @Test
    fun `grams on the ruler update meal and day live`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            viewModel.onMealClick(mealId)
            advanceUntilIdle()
            val tofu = state.openMeal!!.items.first()

            viewModel.onGramsChange(tofu.id, 200)
            advanceUntilIdle()

            assertThat(
                state.openMeal!!
                    .items
                    .first()
                    .grams,
            ).isEqualTo(200.0)
            assertThat(state.summary.consumed.kcal).isEqualTo(state.meals.single().totalKcalRounded)

            viewModel.onGramsSettle(tofu.id)
            advanceUntilIdle()
            assertThat(state.toast?.message).isEqualTo(AppMessage.GramsRemembered(200, tofu.name))
        }

    @Test
    fun `removing an item can be undone in place`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            viewModel.onMealClick(mealId)
            advanceUntilIdle()
            val items = state.openMeal!!.items
            val oil = items.last()

            assertThat(state.settings.knowsItemGestures).isFalse()
            viewModel.onRemoveItem(oil.id)
            advanceUntilIdle()
            assertThat(state.openMeal!!.items).doesNotContain(oil)
            assertThat(state.toast?.action).isEqualTo(ToastAction.UNDO)
            assertThat(state.settings.knowsItemGestures).isTrue()

            viewModel.onToastAction()
            advanceUntilIdle()
            assertThat(state.openMeal!!.items).isEqualTo(items)
            assertThat(state.toast).isNull()
        }

    @Test
    fun `refine applies the engine correction`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            viewModel.onMealClick(mealId)
            advanceUntilIdle()

            viewModel.onRefine("senza olio")
            advanceTimeBy(100)
            assertThat(state.mealDetail?.isRefining).isTrue()

            advanceUntilIdle()
            assertThat(state.mealDetail?.isRefining).isFalse()
            assertThat(state.openMeal!!.items.none { it.isAddedFat }).isTrue()
            assertThat(state.toast?.message).isEqualTo(AppMessage.Refined)
        }

    @Test
    fun `quick add logs a preset on the viewed day with fresh ids`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onPreviousDay()
            viewModel.onQuickAdd(7)
            advanceUntilIdle()

            assertThat(state.date).isEqualTo(today.minusDays(1))
            val meal = state.meals.single()
            assertThat(meal.title).isEqualTo("Pane")
            assertThat(meal.items.single().id).isNotEqualTo(presetItems.single().id)
            assertThat(state.summary.consumed.kcal).isEqualTo(150)
        }

    @Test
    fun `a shortcut brings back today with nothing open, once`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onPreviousDay()
            viewModel.onOpenCamera()
            viewModel.onQuickLog(QuickLog.CAMERA)
            advanceUntilIdle()

            assertThat(state.date).isEqualTo(today)
            assertThat(state.overlay).isInstanceOf(DayOverlay.None::class.java)
            assertThat(state.quickLog).isEqualTo(QuickLog.CAMERA)

            viewModel.onQuickLogHandled()
            advanceUntilIdle()
            assertThat(state.quickLog).isNull()
        }

    @Test
    fun `cannot navigate past today`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onNextDay()
            advanceUntilIdle()
            assertThat(state.date).isEqualTo(today)

            viewModel.onPreviousDay()
            advanceUntilIdle()
            assertThat(state.date).isEqualTo(today.minusDays(1))
            assertThat(state.isToday).isFalse()
        }

    @Test
    fun `dictation streams words after what was typed and stops on the second tap`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onDraftChange("pranzo: ")
            viewModel.onDictate()
            advanceUntilIdle()
            assertThat(state.isDictating).isTrue()

            dictation.speech.send(DictationEvent.Partial("tofu e"))
            advanceUntilIdle()
            assertThat(state.draft).isEqualTo("pranzo: tofu e")

            viewModel.onDictate()
            advanceUntilIdle()
            assertThat(state.draft).isEqualTo("pranzo: tofu e zucchine grigliate")
            assertThat(state.isDictating).isFalse()
        }

    @Test
    fun `a dictation failure keeps the typed text and says why`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onDraftChange("caffè")
            viewModel.onDictate()
            dictation.speech.send(DictationEvent.Failed(DictationProblem.OFFLINE))
            advanceUntilIdle()

            assertThat(state.draft).isEqualTo("caffè")
            assertThat(state.isDictating).isFalse()
            assertThat(state.toast?.message).isEqualTo(AppMessage.DictationFailed(DictationProblem.OFFLINE))
        }

    @Test
    fun `toast timeout only clears the matching toast`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onQuickAdd(7)
            advanceUntilIdle()
            val toast = state.toast!!

            viewModel.onToastTimeout(toast.id + 1)
            assertThat(state.toast).isEqualTo(toast)

            viewModel.onToastTimeout(toast.id)
            advanceUntilIdle()
            assertThat(state.toast).isNull()
        }

    @Test
    fun `the ruler saves once it settles and teaches the portion`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            viewModel.onMealClick(mealId)
            advanceUntilIdle()
            val tofu = state.openMeal!!.items.first()

            viewModel.onGramsChange(tofu.id, 180)
            viewModel.onGramsChange(tofu.id, 190)
            advanceUntilIdle()
            assertThat(
                diary
                    .meals(today)
                    .first()
                    .single()
                    .items
                    .first()
                    .grams,
            ).isEqualTo(tofu.grams)
            assertThat(memory.byKey.value).isEmpty()

            assertThat(state.settings.knowsItemGestures).isFalse()
            viewModel.onGramsSettle(tofu.id)
            advanceUntilIdle()

            assertThat(state.settings.knowsItemGestures).isTrue()
            assertThat(
                diary
                    .meals(today)
                    .first()
                    .single()
                    .items
                    .first()
                    .grams,
            ).isEqualTo(190.0)
            assertThat(
                state.openMeal!!
                    .items
                    .first()
                    .grams,
            ).isEqualTo(190.0)
            assertThat(
                memory.byKey.value
                    .getValue(tofu.foodKey)
                    .typicalGrams,
            ).isEqualTo(190.0)
        }

    @Test
    fun `a removal teaches the portion only once it can no longer be undone`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            viewModel.onMealClick(mealId)
            advanceUntilIdle()
            val oil = state.openMeal!!.items.first { it.isAddedFat }

            viewModel.onRemoveItem(oil.id)
            advanceUntilIdle()
            viewModel.onToastAction()
            advanceUntilIdle()
            assertThat(memory.byKey.value).isEmpty()

            viewModel.onRemoveItem(oil.id)
            advanceUntilIdle()
            assertThat(memory.byKey.value).isEmpty()
            viewModel.onToastTimeout(state.toast!!.id)
            advanceUntilIdle()

            assertThat(
                memory.byKey.value
                    .getValue(oil.foodKey)
                    .typicalGrams,
            ).isEqualTo(0.0)
        }

    @Test
    fun `answering a clarification teaches the chosen items`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            val option =
                state.meals
                    .single()
                    .clarification!!
                    .options[0]

            viewModel.onClarificationAnswer(mealId, optionIndex = 0)
            advanceUntilIdle()

            assertThat(memory.byKey.value.keys).containsExactlyElementsIn(option.items.map { it.foodKey })
        }

    @Test
    fun `a past meal is logged again today, undoably`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            val original = state.meals.single()
            viewModel.onPreviousDay()
            viewModel.onNextDay()
            viewModel.onMealClick(mealId)
            advanceUntilIdle()

            viewModel.onRepeatMeal()
            advanceUntilIdle()

            val copy = state.meals.last()
            assertThat(state.meals).hasSize(2)
            assertThat(copy.id).isNotEqualTo(mealId)
            assertThat(copy.items.map { it.grams }).isEqualTo(original.items.map { it.grams })
            assertThat(copy.items.map { it.id }).containsNoneIn(original.items.map { it.id })
            assertThat(copy.clarification).isNull()
            assertThat(state.overlay).isInstanceOf(DayOverlay.None::class.java)
            assertThat(state.toast?.message).isEqualTo(AppMessage.Repeated)

            viewModel.onToastAction()
            advanceUntilIdle()
            assertThat(state.meals).containsExactly(original)
        }

    @Test
    fun `a batch becomes one portion and a preset, undoably`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            val batch = state.meals.single()
            val presetsBefore = state.presets
            viewModel.onMealClick(mealId)
            advanceUntilIdle()

            viewModel.onSplitMeal(0.25)
            advanceUntilIdle()

            val portion = state.meals.single()
            assertThat(
                portion.items.map { it.grams },
            ).isEqualTo(batch.items.map { Math.round(it.grams * 0.25).coerceAtLeast(1).toDouble() })
            val preset = state.presets.single { it.name == batch.title }
            assertThat(preset.items.map { it.grams }).isEqualTo(portion.items.map { it.grams })
            assertThat(state.toast?.message).isEqualTo(AppMessage.Split(portion.totalKcalRounded))

            viewModel.onToastAction()
            advanceUntilIdle()
            assertThat(state.meals).containsExactly(batch)
            assertThat(state.presets).isEqualTo(presetsBefore)
        }

    @Test
    fun `deleting a meal closes its sheet and can be undone`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            val meal = state.meals.single()
            viewModel.onMealClick(mealId)
            advanceUntilIdle()

            viewModel.onDeleteMeal(mealId)
            advanceUntilIdle()
            assertThat(state.meals).isEmpty()
            assertThat(state.openMeal).isNull()
            assertThat(state.toast?.message).isEqualTo(AppMessage.MealDeleted)
            assertThat(state.toast?.action).isEqualTo(ToastAction.UNDO)

            viewModel.onToastAction()
            advanceUntilIdle()
            assertThat(state.meals).containsExactly(meal)
            assertThat(state.toast).isNull()
        }

    @Test
    fun `a meal deleted while estimating stays deleted`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onDraftChange("tofu e zucchine")
            viewModel.onSubmit()
            advanceTimeBy(100)
            val pending = state.meals.single()
            assertThat(pending.status).isEqualTo(MealStatus.PENDING)

            viewModel.onDeleteMeal(pending.id)
            advanceUntilIdle()

            assertThat(state.meals).isEmpty()
        }

    @Test
    fun `deleting a meal teaches nothing`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()

            viewModel.onDeleteMeal(mealId)
            advanceUntilIdle()
            viewModel.onToastTimeout(state.toast!!.id)
            advanceUntilIdle()

            assertThat(memory.byKey.value).isEmpty()
            assertThat(state.meals).isEmpty()
        }

    @Test
    fun `without a provider the meal fails and the toast leads to settings`() =
        runTest(dispatcher) {
            subscribe()
            failure = EstimationException("No AI provider configured", EstimationErrorReason.NOT_CONFIGURED)
            val mealId = logTofu()

            assertThat(state.meals.single().status).isEqualTo(MealStatus.ERROR)
            assertThat(state.toast?.message).isEqualTo(AppMessage.EstimateFailed(EstimationErrorReason.NOT_CONFIGURED))
            assertThat(state.toast?.action).isEqualTo(ToastAction.OPEN_SETTINGS)

            viewModel.onToastAction()
            advanceUntilIdle()
            assertThat(state.overlay).isInstanceOf(DayOverlay.None::class.java)
            assertThat(state.toast).isNull()
            assertThat(state.meals.single().id).isEqualTo(mealId)
        }

    @Test
    fun `an offline meal waits in the queue, and a tap estimates it now`() =
        runTest(dispatcher) {
            subscribe()
            failure = EstimationException("offline", EstimationErrorReason.OFFLINE)
            val mealId = logTofu()
            assertThat(state.meals.single().status).isEqualTo(MealStatus.QUEUED)
            assertThat(state.toast?.message).isEqualTo(AppMessage.Queued)
            assertThat(queueRuns).isEqualTo(1)

            failure = null
            viewModel.onMealClick(mealId)
            advanceUntilIdle()

            assertThat(state.meals.single().status).isEqualTo(MealStatus.READY)
            assertThat(state.overlay).isInstanceOf(DayOverlay.None::class.java)
        }

    @Test
    fun `tapping a failed meal estimates it again`() =
        runTest(dispatcher) {
            subscribe()
            failure = EstimationException("down", EstimationErrorReason.PROVIDER)
            val mealId = logTofu()
            assertThat(state.meals.single().status).isEqualTo(MealStatus.ERROR)
            assertThat(state.toast?.action).isNull()
            assertThat(queueRuns).isEqualTo(0)

            failure = null
            viewModel.onMealClick(mealId)
            advanceUntilIdle()

            val meal = state.meals.single()
            assertThat(meal.id).isEqualTo(mealId)
            assertThat(meal.status).isEqualTo(MealStatus.READY)
            assertThat(meal.items).isNotEmpty()
            assertThat(state.overlay).isInstanceOf(DayOverlay.None::class.java)
        }

    @Test
    fun `a scanned product is logged at its serving and opens on the ruler`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onBarcode("5201054015667")
            advanceUntilIdle()
            assertThat(state.meals).isEmpty()

            viewModel.onOpenCamera()
            viewModel.onBarcode("5201054015667")
            viewModel.onBarcode("5201054015667")
            advanceUntilIdle()

            val meal = state.meals.single()
            assertThat(meal.title).isEqualTo("Yogurt greco Fage Total")
            assertThat(meal.status).isEqualTo(MealStatus.READY)
            val item = meal.items.single()
            assertThat(item.grams).isEqualTo(170.0)
            assertThat(item.source).isEqualTo(NutritionSource.OFF)
            assertThat(state.overlay).isEqualTo(DayOverlay.MealDetail(meal.id, ExpandedItem(item.id)))
            assertThat(meal.totalKcalRounded).isEqualTo(92)
        }

    @Test
    fun `an unknown or unreachable product keeps the camera open and says so`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onOpenCamera()
            viewModel.onBarcode("0000000000000")
            advanceUntilIdle()
            assertThat((state.overlay as DayOverlay.Camera).scanState).isEqualTo(BarcodeScanState.NotFound("0000000000000"))
            assertThat(state.toast).isNull()

            viewModel.onBarcode("80177173")
            advanceUntilIdle()
            assertThat(state.toast?.message).isEqualTo(AppMessage.ProductLookupFailed)
            assertThat(state.overlay).isInstanceOf(DayOverlay.Camera::class.java)
            assertThat(state.isLookingUpProduct).isFalse()
            assertThat(state.meals).isEmpty()
        }

    @Test
    fun `a photo waits in the dock and is sent with its note`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onOpenCamera()
            viewModel.onPhotoTaken("file:///photos/a.webp")
            advanceUntilIdle()
            assertThat(state.overlay).isInstanceOf(DayOverlay.None::class.java)
            assertThat(state.draftPhoto).isEqualTo("file:///photos/a.webp")

            viewModel.onDraftChange("tofu e zucchine")
            viewModel.onSubmit()
            advanceUntilIdle()

            val meal = state.meals.single()
            assertThat(meal.input?.photoUri).isEqualTo("file:///photos/a.webp")
            assertThat(meal.photo).isEqualTo("file:///photos/a.webp")
            assertThat(state.draftPhoto).isNull()
            assertThat(deletedPhotos).isEmpty()
        }

    @Test
    fun `a removed or replaced photo is deleted`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onPhotoTaken("file:///photos/a.webp")
            viewModel.onPhotoTaken("file:///photos/b.webp")
            viewModel.onRemovePhoto()
            advanceUntilIdle()

            assertThat(state.draftPhoto).isNull()
            assertThat(deletedPhotos).containsExactly("file:///photos/a.webp", "file:///photos/b.webp").inOrder()
        }

    @Test
    fun `a shared photo and caption wait in the dock on today, replacing an unsent photo`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onPhotoTaken("file:///photos/a.webp")
            viewModel.onDraftChange("cena:")
            viewModel.onPreviousDay()
            viewModel.onOpenCamera()
            viewModel.onSharedMeal("pasta al pomodoro", "file:///photos/shared.webp")
            advanceUntilIdle()

            assertThat(state.date).isEqualTo(today)
            assertThat(state.overlay).isInstanceOf(DayOverlay.None::class.java)
            assertThat(state.draft).isEqualTo("cena: pasta al pomodoro")
            assertThat(state.draftPhoto).isEqualTo("file:///photos/shared.webp")
            assertThat(state.quickLog).isEqualTo(QuickLog.WRITE)
            assertThat(deletedPhotos).containsExactly("file:///photos/a.webp")
            assertThat(state.meals).isEmpty()
        }

    @Test
    fun `shared words alone keep the unsent photo, and the draft stays capped`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onPhotoTaken("file:///photos/a.webp")
            viewModel.onSharedMeal("x".repeat(ShareLaunch.MAX_TEXT), photoUri = null)
            viewModel.onSharedMeal("more", photoUri = null)
            advanceUntilIdle()

            assertThat(state.draft).hasLength(ShareLaunch.MAX_TEXT)
            assertThat(state.draftPhoto).isEqualTo("file:///photos/a.webp")
            assertThat(deletedPhotos).isEmpty()
        }
}
