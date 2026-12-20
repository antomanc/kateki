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
import dev.antomanc.kateki.core.model.MealState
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

    private suspend fun TestScope.logTofu(legacy: Boolean = false): Long {
        viewModel.onDraftChange("tofu e zucchine")
        viewModel.onSubmit()
        advanceUntilIdle()
        confirmEstimate(viewModel, diary, legacy)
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
            val pending = state.meals.single()
            assertThat(pending.status).isEqualTo(MealStatus.REVIEW)
            assertThat((pending.state as MealState.Review).proposal.clarification).isNotNull()
            assertThat(state.summary.consumed.kcal).isEqualTo(0)
            viewModel.onMealClick(pending.id)
            advanceUntilIdle()
            viewModel.timeline.onQuickAddCommitPlate()
            advanceUntilIdle()
            val meal = state.meals.single()
            assertThat(meal.status).isEqualTo(MealStatus.READY)
            assertThat(meal.clarification).isNull()
            assertThat(meal.totalKcalRounded).isGreaterThan(0)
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
            val mealId = logTofu(legacy = true)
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
    fun `a diary portion opens the requested ingredient and saves the edit when dismissed`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            val item =
                state.meals
                    .single()
                    .items
                    .last()
            viewModel.onMealClick(mealId, item.id)
            advanceUntilIdle()
            assertThat(state.mealDetail?.expandedItem?.itemId).isEqualTo(item.id)

            viewModel.onGramsChange(mealId, item.id, 17.0)
            viewModel.onDismissSheet()
            advanceUntilIdle()
            assertThat(
                state.meals
                    .single()
                    .items
                    .last()
                    .grams,
            ).isEqualTo(17.0)
            assertThat(state.summary.consumed.kcal).isEqualTo(state.meals.single().totalKcalRounded)
        }

    @Test
    fun `grams on the ruler update meal and day live`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            viewModel.onMealClick(mealId)
            advanceUntilIdle()
            val tofu = state.openMeal!!.items.first()
            viewModel.onItemClick(mealId, tofu.id)

            viewModel.onGramsChange(mealId, tofu.id, 200.0)
            advanceUntilIdle()

            assertThat(
                state.openMeal!!
                    .items
                    .first()
                    .grams,
            ).isEqualTo(200.0)
            assertThat(state.summary.consumed.kcal).isEqualTo(state.meals.single().totalKcalRounded)

            viewModel.onGramsSettle(mealId, tofu.id)
            advanceUntilIdle()
            assertThat(state.toast).isNull()
            assertThat(memory.byKey.value).isEmpty()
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
            viewModel.onRemoveItem(mealId, oil.id)
            advanceUntilIdle()
            assertThat(state.openMeal!!.items).doesNotContain(oil)
            assertThat(state.toast?.action).isEqualTo(ToastAction.UNDO)
            assertThat(state.settings.knowsItemGestures).isTrue()

            viewModel.onToastAction(
                viewModel.state.value.toast!!
                    .id,
            )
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
    fun `navigates up to 7 days into the future and back to the past`() =
        runTest(dispatcher) {
            subscribe()
            repeat(10) { viewModel.onNextDay() }
            advanceUntilIdle()
            assertThat(state.date).isEqualTo(today.plusDays(DayUiState.MAX_FUTURE_DAYS))
            assertThat(state.isFuture).isTrue()
            assertThat(state.canGoForward).isFalse()

            viewModel.onJumpToToday()
            advanceUntilIdle()
            assertThat(state.date).isEqualTo(today)
            assertThat(state.canGoForward).isTrue()

            viewModel.onPreviousDay()
            advanceUntilIdle()
            assertThat(state.date).isEqualTo(today.minusDays(1))
            assertThat(state.isToday).isFalse()
            assertThat(state.isFuture).isFalse()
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
    fun `the ruler saves once it settles without writing to saved products`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            viewModel.onMealClick(mealId)
            advanceUntilIdle()
            val tofu = state.openMeal!!.items.first()
            viewModel.onItemClick(mealId, tofu.id)

            viewModel.onGramsChange(mealId, tofu.id, 180.0)
            viewModel.onGramsChange(mealId, tofu.id, 190.0)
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
            viewModel.onGramsSettle(mealId, tofu.id)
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
            assertThat(memory.byKey.value).isEmpty()
        }

    @Test
    fun `removing an item or answering a clarification does not write to saved products`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu(legacy = true)
            viewModel.onClarificationAnswer(mealId, optionIndex = 0)
            advanceUntilIdle()
            assertThat(memory.byKey.value).isEmpty()

            viewModel.onMealClick(mealId)
            advanceUntilIdle()
            val first = state.openMeal!!.items.first()
            viewModel.onRemoveItem(mealId, first.id)
            advanceUntilIdle()
            viewModel.onToastTimeout(state.toast!!.id)
            advanceUntilIdle()
            assertThat(memory.byKey.value).isEmpty()
        }

    @Test
    fun `a past meal defaults to copying onto today at now and stays on the viewed day, undoably`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onPreviousDay()
            advanceUntilIdle()
            val mealId = logTofu()
            val original = state.meals.single()
            viewModel.onMealClick(mealId)
            viewModel.transfer.onOpenForOpen()
            advanceUntilIdle()
            val open = state.overlay as DayOverlay.MealTransfer
            assertThat(open.selectedDates).containsExactly(today)
            assertThat(open.targetTime).isEqualTo(LocalTime.of(17, 5))

            viewModel.transfer.onConfirm()
            advanceUntilIdle()
            assertThat(state.date).isEqualTo(today.minusDays(1))
            assertThat(state.toast?.message).isEqualTo(AppMessage.CopiedToDay(today, today))
            val copy = diary.meals(today).first().single()
            assertThat(copy.id).isNotEqualTo(mealId)
            assertThat(copy.items.map { it.grams }).isEqualTo(original.items.map { it.grams })
            assertThat(copy.clarification).isNull()

            viewModel.onToastAction(checkNotNull(state.toast).id)
            advanceUntilIdle()
            assertThat(diary.meals(today).first()).isEmpty()
        }

    @Test
    fun `a batch becomes one portion and a preset, undoably`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            val batch = state.meals.single()
            val presetsBefore = state.presets
            viewModel.onMealClick(mealId)
            viewModel.onTogglePanel(MealPanel.Splitting)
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

            viewModel.onToastAction(
                viewModel.state.value.toast!!
                    .id,
            )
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

            viewModel.onToastAction(
                viewModel.state.value.toast!!
                    .id,
            )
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

            viewModel.onToastAction(
                viewModel.state.value.toast!!
                    .id,
            )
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

            assertThat(state.meals.single().status).isEqualTo(MealStatus.REVIEW)
            assertThat(state.summary.consumed.kcal).isEqualTo(0)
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
            assertThat(meal.status).isEqualTo(MealStatus.REVIEW)
            assertThat((meal.state as MealState.Review).proposal.items).isNotEmpty()
            assertThat(state.overlay).isInstanceOf(DayOverlay.None::class.java)
        }

    @Test
    fun `a scanned product waits for confirmation at its serving`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onBarcode("8000000000017")
            advanceUntilIdle()
            assertThat(state.meals).isEmpty()

            viewModel.onOpenCamera()
            viewModel.onBarcode("8000000000017")
            viewModel.onBarcode("8000000000017")
            advanceUntilIdle()
            assertThat(viewModel.state.value.overlay).isInstanceOf(DayOverlay.FoodEditor::class.java)
            assertThat(state.meals).isEmpty()
            val mode = (state.overlay as DayOverlay.FoodEditor).mode as FoodEditorMode.AddToPlate
            assertThat(mode.item.grams).isEqualTo(170.0)
            viewModel.timeline.onCommitFoodEditor(170.0, null)
            advanceUntilIdle()

            val meal = state.meals.single()
            assertThat(meal.title).isEqualTo("Yogurt di soia proteico")
            assertThat(meal.status).isEqualTo(MealStatus.READY)
            val item = meal.items.single()
            assertThat(item.grams).isEqualTo(170.0)
            assertThat(item.source).isEqualTo(NutritionSource.OFF)
            assertThat(state.overlay).isEqualTo(DayOverlay.None())
            assertThat(meal.totalKcalRounded).isEqualTo(92)
            // In the pantry: typed later, it grounds to this label.
            val kept = checkNotNull(memory.byKey.value[item.foodKey])
            assertThat(kept.typicalGrams).isEqualTo(170.0)
            assertThat(kept.correctionCount).isEqualTo(0)
        }

    @Test
    fun `a product the diet rules out is logged but not kept among the person's foods`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onOpenCamera()
            viewModel.onBarcode("8000000000024")
            advanceUntilIdle()
            assertThat(viewModel.state.value.overlay).isInstanceOf(DayOverlay.FoodEditor::class.java)
            viewModel.timeline.onCommitFoodEditor(100.0, null)
            advanceUntilIdle()

            assertThat(state.meals.single().title).isEqualTo("Formaggio fresco")
            assertThat(memory.byKey.value).doesNotContainKey("off_8000000000024")
        }

    @Test
    fun `an unknown or unreachable product keeps the camera open and says so`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onOpenCamera()
            viewModel.onBarcode("0000000000000")
            advanceUntilIdle()
            assertThat(((state.overlay as DayOverlay.Camera).scanState as BarcodeScanState.NotFound).code).isEqualTo("0000000000000")
            assertThat(state.toast).isNull()

            viewModel.onBarcode("80177173")
            advanceUntilIdle()
            assertThat(state.toast?.message).isEqualTo(AppMessage.ProductLookupFailed)
            assertThat(state.overlay).isInstanceOf(DayOverlay.Camera::class.java)
            assertThat(state.isLookingUpProduct).isFalse()
            assertThat(state.meals).isEmpty()
        }

    @Test
    fun `an undo pressed on a toast that was just replaced does nothing`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            viewModel.onDeleteMeal(mealId)
            advanceUntilIdle()
            val deleted = checkNotNull(state.toast)
            viewModel.onDeletePreset(7)
            advanceUntilIdle()
            val presetDeleted = checkNotNull(state.toast)
            assertThat(presetDeleted.message).isEqualTo(AppMessage.PresetDeleted("Pane"))

            // The press landed on the meal's toast as it faded out under the preset's.
            viewModel.onToastAction(deleted.id)
            advanceUntilIdle()

            assertThat(state.presets).isEmpty()
            assertThat(state.meals).isEmpty()
            assertThat(state.toast).isEqualTo(presetDeleted)
        }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private suspend fun TestScope.confirmEstimate(viewModel: DayViewModel, diary: InMemoryDiaryRepository, legacy: Boolean) {
    val meal =
        viewModel.state.value.meals
            .single()
    val review = meal.state as? MealState.Review
    if (review != null) {
        if (legacy) {
            diary.upsert(viewModel.state.value.date, meal.copy(state = review.proposal))
        } else {
            viewModel.onMealClick(meal.id)
            advanceUntilIdle()
            viewModel.timeline.onQuickAddCommitPlate()
        }
        advanceUntilIdle()
    }
    if (review != null) {
        viewModel.state.value.toast
            ?.let { viewModel.onToastTimeout(it.id) }
    }
    advanceUntilIdle()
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

/** A product the VEGAN profile rules out, as a shared fridge holds. */
private val ruledOut = soyYogurt.copy(id = "off_8000000000024", nameIt = "Formaggio fresco", dietClass = DietClass.VEGETARIAN)
private val products =
    mapOf(
        "8000000000017" to ProductLookup.Found(BrandedProduct(soyYogurt, servingGrams = 170.0)),
        "8000000000024" to ProductLookup.Found(BrandedProduct(ruledOut, servingGrams = 100.0)),
        "80177173" to ProductLookup.Unavailable,
    )
