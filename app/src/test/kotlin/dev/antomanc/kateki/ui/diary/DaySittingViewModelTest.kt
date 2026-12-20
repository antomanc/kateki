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
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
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
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.coroutines.CompletableDeferred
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

/** Peer meal sittings: auto-joining within 30 minutes, detaching, joining, and sitting-wide actions. */
@OptIn(ExperimentalCoroutinesApi::class)
class DaySittingViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val today = LocalDate.of(2026, 12, 4)
    private var nowInstant = Instant.parse("2026-12-04T13:20:00Z")
    private val clock =
        object : Clock() {
            override fun getZone(): ZoneId = ZoneId.of("UTC")

            override fun withZone(zone: ZoneId): Clock = this

            override fun instant(): Instant = nowInstant
        }
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    private val ids = SequentialIds(start = 1_000)
    private val diary = InMemoryDiaryRepository()
    private val presets = InMemoryPresetRepository()
    private val fakeEngine = FakeMealEstimationEngine(Language.IT, ids)
    private var nextGate: CompletableDeferred<Unit>? = null
    private var failOffline: Boolean = false
    private val engine: MealEstimationEngine =
        object : MealEstimationEngine {
            override suspend fun estimate(
                input: MealInput,
                diet: DietPreferences,
            ): MealEstimate {
                nextGate?.await()
                if (failOffline) throw EstimationException("offline", EstimationErrorReason.OFFLINE)
                return fakeEngine.estimate(input, diet)
            }

            override suspend fun refine(
                meal: Meal,
                instruction: String,
                diet: DietPreferences,
            ): MealEstimate = fakeEngine.refine(meal, instruction, diet)
        }
    private lateinit var viewModel: DayViewModel

    private val crackers =
        FoodCandidate(
            id = "off_crackers",
            nameEn = "Wholemeal crackers",
            nameIt = "Crackers integrali",
            category = "Packaged",
            weightState = WeightState.AS_SERVED,
            per100g = Nutrients(400.0, 11.0, 66.0, 10.0),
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
                repos = DayRepositories(diary, presets, settingsRepository, InMemoryFoodMemoryRepository()),
                services =
                    DayServices(
                        engine = engine,
                        estimator = MealEstimator(diary, settingsRepository, engine) {},
                        dictation = silence,
                        barcodes = { ProductLookup.Found(BrandedProduct(crackers, servingGrams = 30.0)) },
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

    private fun sampleMeal(
        id: Long,
        time: LocalTime,
        title: String,
        kcal: Double = 300.0,
        groupId: String? = null,
    ): Meal =
        Meal(
            id = id,
            time = time,
            title = title,
            state =
                MealState.Ready(
                    listOf(
                        MealItem(
                            id = id * 10,
                            foodKey = "f$id",
                            name = title,
                            grams = 100.0,
                            per100g = Nutrients(kcal, 10.0, 30.0, 8.0),
                            weightState = WeightState.AS_SERVED,
                            source = NutritionSource.CURATED,
                        ),
                    ),
                ),
            groupId = groupId,
        )

    @Test
    fun `submitting within 30 minutes joins the recent sitting and Separate toast reverses it`() =
        runTest(dispatcher) {
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 10), "Crackers integrali", 120.0))
            subscribe()

            assertThat(
                viewModel.state.value.dockTargetSitting
                    ?.primaryId,
            ).isEqualTo(1L)

            viewModel.onDraftChange("Pasta al pesto")
            viewModel.onSubmit()
            advanceUntilIdle()

            val afterJoin = viewModel.state.value
            assertThat(afterJoin.sittings).hasSize(1)
            assertThat(afterJoin.sittings.single().isGroup).isTrue()
            assertThat(afterJoin.sittings.single().meals).hasSize(2)
            assertThat(afterJoin.toast?.message).isEqualTo(AppMessage.AddedToSitting(LocalTime.of(13, 10)))
            assertThat(afterJoin.toast?.action).isEqualTo(ToastAction.SEPARATE)

            viewModel.onToastAction(afterJoin.toast!!.id)
            advanceUntilIdle()

            val afterSeparate = viewModel.state.value
            assertThat(afterSeparate.sittings.single().meals).hasSize(2)
            assertThat(afterSeparate.meals.all { it.groupId == null }).isTrue()
        }

    @Test
    fun `dismissing the dock target chip logs the next submission as a standalone sitting`() =
        runTest(dispatcher) {
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 10), "Crackers integrali", 120.0))
            subscribe()

            viewModel.sittings.onDetachDockTarget()
            advanceUntilIdle()
            assertThat(viewModel.state.value.dockTargetSitting).isNull()

            viewModel.onDraftChange("Mela")
            viewModel.onSubmit()
            advanceUntilIdle()

            assertThat(
                viewModel.state.value.sittings
                    .single()
                    .meals,
            ).hasSize(2)
            assertThat(
                viewModel.state.value.meals
                    .all { it.groupId == null },
            ).isTrue()
        }

    @Test
    fun `barcode scan auto-joins recent sitting and offers Separate toast`() =
        runTest(dispatcher) {
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 15), "Pasta al pesto", 440.0))
            subscribe()

            viewModel.onOpenCamera()
            viewModel.onBarcode("8000000000017")
            advanceUntilIdle()
            assertThat(viewModel.state.value.overlay).isInstanceOf(DayOverlay.FoodEditor::class.java)
            viewModel.timeline.onCommitFoodEditor(170.0, null)
            advanceUntilIdle()

            val ui = viewModel.state.value
            assertThat(ui.sittings).hasSize(1)
            assertThat(ui.sittings.single().meals).hasSize(2)
            assertThat(ui.toast?.message).isEqualTo(AppMessage.AddedToSitting(LocalTime.of(13, 15)))
            assertThat(ui.toast?.action).isEqualTo(ToastAction.SEPARATE)
        }

    @Test
    fun `Add to sitting attaches dock even outside the 30 minute window`() =
        runTest(dispatcher) {
            nowInstant = Instant.parse("2026-12-04T16:30:00Z")
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 15), "Crackers", 120.0, groupId = "g1"))
            diary.upsert(today, sampleMeal(2, LocalTime.of(13, 20), "Riso", 440.0, groupId = "g1"))
            subscribe()

            assertThat(viewModel.state.value.dockTargetSitting).isNull()

            viewModel.sittings.onSittingClick("g:g1")
            advanceUntilIdle()
            viewModel.sittings.onAddToSitting("g:g1")
            advanceUntilIdle()

            assertThat(
                viewModel.state.value.dockTargetSitting
                    ?.key,
            ).isEqualTo("g:g1")
            assertThat(viewModel.state.value.quickLog).isEqualTo(QuickLog.WRITE)

            viewModel.onDraftChange("Mela")
            viewModel.onSubmit()
            advanceUntilIdle()

            assertThat(viewModel.state.value.sittings).hasSize(1)
            assertThat(
                viewModel.state.value.sittings
                    .single()
                    .meals,
            ).hasSize(3)
            // Attached entry outside the live window adopts the sitting's endTime so order stays chronological.
            assertThat(
                viewModel.state.value.sittings
                    .single()
                    .endTime,
            ).isEqualTo(LocalTime.of(13, 20))
        }

    @Test
    fun `detaching a meal clears a lone partner groupId and undo re-links both`() =
        runTest(dispatcher) {
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 15), "Crackers", 120.0, groupId = "g1"))
            diary.upsert(today, sampleMeal(2, LocalTime.of(13, 20), "Riso", 440.0, groupId = "g1"))
            subscribe()

            viewModel.sittings.onSittingClick("g:g1")
            advanceUntilIdle()
            viewModel.sittings.onDetachMeal(1)
            advanceUntilIdle()

            assertThat(
                viewModel.state.value.sittings
                    .single()
                    .meals,
            ).hasSize(2)
            assertThat(
                viewModel.state.value.meals
                    .all { it.groupId == null },
            ).isTrue()
            assertThat(viewModel.state.value.openSitting).isNull()

            val toast = viewModel.state.value.toast!!
            assertThat(toast.message).isEqualTo(AppMessage.MealSeparated)
            viewModel.onToastAction(toast.id)
            advanceUntilIdle()

            assertThat(viewModel.state.value.sittings).hasSize(1)
            assertThat(
                viewModel.state.value.sittings
                    .single()
                    .groupId,
            ).isEqualTo("g1")
        }

    @Test
    fun `joining previous sitting links standalone meal and opens sitting sheet`() =
        runTest(dispatcher) {
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 15), "Pasta", 440.0))
            diary.upsert(today, sampleMeal(2, LocalTime.of(14, 15), "Mela", 80.0))
            subscribe()

            viewModel.onMealClick(2)
            advanceUntilIdle()
            viewModel.sittings.onJoinPreviousSitting(2)
            advanceUntilIdle()

            assertThat(viewModel.state.value.sittings).hasSize(1)
            assertThat(
                viewModel.state.value.openSitting
                    ?.meals
                    ?.map { it.id },
            ).containsExactly(1L, 2L)

            val toast = viewModel.state.value.toast!!
            assertThat(toast.message).isEqualTo(AppMessage.MealJoined(LocalTime.of(13, 15)))
            viewModel.onToastAction(toast.id)
            advanceUntilIdle()

            assertThat(viewModel.state.value.sittings).hasSize(2)
        }

    @Test
    fun `sitting sheet saves as preset, shifts times preserving offsets, and deletes with undo`() =
        runTest(dispatcher) {
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 15), "Crackers", 120.0, groupId = "g1"))
            diary.upsert(today, sampleMeal(2, LocalTime.of(13, 35), "Riso", 440.0, groupId = "g1"))
            subscribe()

            viewModel.sittings.onSittingClick("g:g1")
            advanceUntilIdle()
            viewModel.onSaveAsPreset()
            advanceUntilIdle()
            val savedPreset = presets.presets.first().single()
            assertThat(savedPreset.name).isEqualTo("Crackers, Riso")
            assertThat(savedPreset.items).hasSize(2)

            viewModel.onTogglePanel(MealPanel.EditingTime)
            viewModel.onUpdateTime(LocalTime.of(14, 0))
            advanceUntilIdle()
            assertThat(
                viewModel.state.value.mealDetail
                    ?.activePanel,
            ).isEqualTo(MealPanel.None)
            assertThat(
                viewModel.state.value.meals
                    .map { it.time },
            ).containsExactly(LocalTime.of(14, 0), LocalTime.of(14, 20))
                .inOrder()
            assertThat(
                viewModel.state.value.toast
                    ?.message,
            ).isEqualTo(AppMessage.TimeUpdated(LocalTime.of(14, 0)))

            viewModel.onToastAction(checkNotNull(viewModel.state.value.toast).id)
            advanceUntilIdle()
            assertThat(
                viewModel.state.value.meals
                    .map { it.time },
            ).containsExactly(LocalTime.of(13, 15), LocalTime.of(13, 35))
                .inOrder()

            viewModel.onDeleteOpen()
            advanceUntilIdle()
            assertThat(viewModel.state.value.meals).isEmpty()

            viewModel.onToastAction(checkNotNull(viewModel.state.value.toast).id)
            advanceUntilIdle()
            assertThat(viewModel.state.value.meals).hasSize(2)
            assertThat(viewModel.state.value.sittings).hasSize(1)
        }

    @Test
    fun `sitting copies with independent groups and moves across days with undo`() =
        runTest(dispatcher) {
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 15), "Crackers", 120.0, groupId = "g1"))
            diary.upsert(today, sampleMeal(2, LocalTime.of(13, 35), "Riso", 440.0, groupId = "g1"))
            subscribe()

            val tomorrow = today.plusDays(1)
            val afterTomorrow = today.plusDays(2)
            viewModel.sittings.onSittingClick("g:g1")
            advanceUntilIdle()
            viewModel.transfer.onOpenForOpen()
            advanceUntilIdle()
            viewModel.transfer.onToggleDate(tomorrow)
            viewModel.transfer.onToggleDate(afterTomorrow)
            viewModel.transfer.onTimeChange(LocalTime.of(12, 30))
            viewModel.transfer.onConfirm()
            advanceUntilIdle()
            assertThat(
                viewModel.state.value.toast
                    ?.message,
            ).isEqualTo(AppMessage.CopiedToDays(2))

            val tomorrowMeals = diary.meals(tomorrow).first()
            val afterMeals = diary.meals(afterTomorrow).first()
            assertThat(tomorrowMeals.map { it.time }).containsExactly(LocalTime.of(12, 30), LocalTime.of(12, 50)).inOrder()
            assertThat(tomorrowMeals.map { it.groupId }.distinct()).hasSize(1)
            assertThat(tomorrowMeals.first().groupId).isNotEqualTo("g1")
            assertThat(afterMeals.first().groupId).isNotEqualTo(tomorrowMeals.first().groupId)

            viewModel.onToastAction(checkNotNull(viewModel.state.value.toast).id)
            advanceUntilIdle()
            assertThat(diary.meals(tomorrow).first()).isEmpty()
            assertThat(diary.meals(afterTomorrow).first()).isEmpty()

            viewModel.sittings.onSittingClick("g:g1")
            advanceUntilIdle()
            viewModel.transfer.onOpenForOpen()
            advanceUntilIdle()
            viewModel.transfer.onModeChange(TransferMode.MOVE)
            viewModel.transfer.onToggleDate(tomorrow)
            viewModel.transfer.onTimeChange(LocalTime.of(19, 0))
            viewModel.transfer.onConfirm()
            advanceUntilIdle()
            assertThat(viewModel.state.value.meals).isEmpty()
            assertThat(diary.meals(tomorrow).first().map { it.time })
                .containsExactly(LocalTime.of(19, 0), LocalTime.of(19, 20))
                .inOrder()

            viewModel.onToastAction(checkNotNull(viewModel.state.value.toast).id)
            advanceUntilIdle()
            assertThat(viewModel.state.value.sittings).hasSize(1)
            assertThat(diary.meals(tomorrow).first()).isEmpty()
        }

    @Test
    fun `sitting with a pending entry blocks Move mode while still allowing Copy of ready entries`() =
        runTest(dispatcher) {
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 15), "Crackers", 120.0, groupId = "g1"))
            diary.upsert(
                today,
                Meal(2, LocalTime.of(13, 18), "Pasta", MealState.Pending(MealInput("Pasta")), groupId = "g1"),
            )
            subscribe()

            viewModel.sittings.onSittingClick("g:g1")
            advanceUntilIdle()
            viewModel.transfer.onOpenForOpen()
            advanceUntilIdle()

            viewModel.transfer.onModeChange(TransferMode.MOVE)
            advanceUntilIdle()
            assertThat((viewModel.state.value.overlay as DayOverlay.MealTransfer).mode).isEqualTo(TransferMode.COPY)

            val tomorrow = today.plusDays(1)
            viewModel.transfer.onToggleDate(tomorrow)
            viewModel.transfer.onConfirm()
            advanceUntilIdle()
            assertThat(diary.meals(tomorrow).first().map { it.title }).containsExactly("Crackers")
        }

    @Test
    fun `fast logging preserves groupId when an anchor meal finishes estimating`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            nextGate = gate
            subscribe()

            viewModel.onDraftChange("Pasta al pesto")
            viewModel.onSubmit()
            advanceUntilIdle()
            assertThat(
                viewModel.state.value.meals
                    .single()
                    .status,
            ).isEqualTo(MealStatus.PENDING)

            viewModel.onDraftChange("Insalata verde")
            viewModel.onSubmit()
            advanceUntilIdle()
            assertThat(viewModel.state.value.sittings).hasSize(1)
            assertThat(
                viewModel.state.value.sittings
                    .single()
                    .meals,
            ).hasSize(2)

            gate.complete(Unit)
            advanceUntilIdle()

            val ui = viewModel.state.value
            assertThat(ui.meals.all { it.status == MealStatus.REVIEW }).isTrue()
            assertThat(ui.summary.consumed.kcal).isEqualTo(0)
            assertThat(ui.sittings).hasSize(1)
            assertThat(ui.sittings.single().meals).hasSize(2)
        }

    @Test
    fun `detaching a pending meal stays detached after its estimate lands`() =
        runTest(dispatcher) {
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 15), "Crackers", 120.0, groupId = "g1"))
            diary.upsert(today, sampleMeal(2, LocalTime.of(13, 18), "Riso", 440.0, groupId = "g1"))
            val gate = CompletableDeferred<Unit>()
            nextGate = gate
            subscribe()

            viewModel.onDraftChange("Mela")
            viewModel.onSubmit()
            advanceUntilIdle()
            val toast = viewModel.state.value.toast!!
            assertThat(toast.action).isEqualTo(ToastAction.SEPARATE)

            viewModel.onToastAction(toast.id)
            advanceUntilIdle()
            gate.complete(Unit)
            advanceUntilIdle()

            assertThat(
                viewModel.state.value.sittings
                    .single()
                    .meals,
            ).hasSize(3)
            assertThat(
                viewModel.state.value.meals
                    .last()
                    .groupId,
            ).isNull()
        }

    @Test
    fun `offline auto-join keeps the Separate toast instead of overwriting it with Queued`() =
        runTest(dispatcher) {
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 15), "Crackers", 120.0))
            failOffline = true
            subscribe()

            viewModel.onDraftChange("Pasta")
            viewModel.onSubmit()
            advanceUntilIdle()

            val ui = viewModel.state.value
            assertThat(ui.meals.last().status).isEqualTo(MealStatus.QUEUED)
            assertThat(ui.toast?.message).isEqualTo(AppMessage.AddedToSitting(LocalTime.of(13, 15)))
            assertThat(ui.toast?.action).isEqualTo(ToastAction.SEPARATE)
        }

    @Test
    fun `undoing a sitting delete turns any previously pending meal into retryable ERROR`() =
        runTest(dispatcher) {
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 15), "Crackers", 120.0, groupId = "g1"))
            diary.upsert(
                today,
                Meal(2, LocalTime.of(13, 18), "Pasta", MealState.Pending(MealInput("Pasta")), groupId = "g1"),
            )
            subscribe()

            viewModel.sittings.onSittingClick("g:g1")
            advanceUntilIdle()
            viewModel.onDeleteOpen()
            advanceUntilIdle()

            viewModel.onToastAction(
                viewModel.state.value.toast!!
                    .id,
            )
            advanceUntilIdle()

            val restoredPending =
                viewModel.state.value.meals
                    .first { it.id == 2L }
            assertThat(restoredPending.status).isEqualTo(MealStatus.ERROR)
        }

    @Test
    fun `ingredients inside a multi-entry sitting edit in place without leaving the sheet`() =
        runTest(dispatcher) {
            diary.upsert(today, sampleMeal(1, LocalTime.of(13, 15), "Crackers", 120.0, groupId = "g1"))
            diary.upsert(today, sampleMeal(2, LocalTime.of(13, 35), "Riso", 440.0, groupId = "g1"))
            subscribe()

            viewModel.sittings.onSittingClick("g:g1")
            advanceUntilIdle()
            viewModel.onItemClick(2L, 20L)
            advanceUntilIdle()

            assertThat(
                viewModel.state.value.mealDetail
                    ?.sittingKey,
            ).isEqualTo("g:g1")
            assertThat(
                viewModel.state.value.mealDetail
                    ?.expandedItem,
            ).isEqualTo(ExpandedItem(itemId = 20L, mealId = 2L))

            viewModel.onGramsChange(2L, 20L, 180.0)
            advanceUntilIdle()
            assertThat(
                viewModel.state.value.openSitting
                    ?.totals
                    ?.kcal,
            ).isEqualTo(912)

            viewModel.onGramsSettle(2L, 20L)
            advanceUntilIdle()
            assertThat(
                viewModel.state.value.mealDetail
                    ?.sittingKey,
            ).isEqualTo("g:g1")
            assertThat(
                diary
                    .find(2L)!!
                    .meal.items
                    .single()
                    .grams,
            ).isEqualTo(180.0)
        }
}
