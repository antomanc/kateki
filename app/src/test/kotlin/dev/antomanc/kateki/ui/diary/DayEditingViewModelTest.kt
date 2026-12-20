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
        viewModel.onMealClick(state.meals.single().id)
        advanceUntilIdle()
        viewModel.timeline.onQuickAddCommitPlate()
        advanceUntilIdle()
        state.toast?.let { viewModel.onToastTimeout(it.id) }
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
            viewModel.onGramsChange(id, item.id, 173.0)
            viewModel.onSaveAsPreset()
            advanceUntilIdle()
            val saved = state.presets.single { it.id != 7L }
            assertThat(saved.items.first().grams).isEqualTo(173.0)
        }

    @Test
    fun `copy to multiple days keeps time and portions, confirms once and undoes only new entries`() =
        runTest(dispatcher) {
            subscribe()
            val id = logTofu()
            val first = today.plusDays(1)
            val past = today.minusDays(2)
            val last = today.plusDays(7)
            viewModel.onMealClick(id)
            advanceUntilIdle()
            val original = checkNotNull(state.openMeal)
            viewModel.transfer.onOpenForOpen()
            advanceUntilIdle()
            viewModel.transfer.onToggleDate(first)
            viewModel.transfer.onToggleDate(last)
            viewModel.transfer.onToggleDate(past)
            viewModel.transfer.onToggleDate(today.plusDays(8))
            viewModel.transfer.onConfirm()
            viewModel.transfer.onConfirm()
            advanceUntilIdle()
            val copies = diary.mealsInRange(today.minusDays(3), today.plusDays(8)).first()
            assertThat(copies.keys).containsExactly(past, today, first, last)
            val meals = copies.values.map { it.single() }
            assertThat(meals.map { it.id }.distinct()).hasSize(4)
            assertThat(meals.map { it.items.first().id }.distinct()).hasSize(4)
            assertThat(meals.all { it.time == original.time && it.totals == original.totals && it.groupId == null }).isTrue()
            assertThat(state.date).isEqualTo(today)
            assertThat(state.toast?.message).isEqualTo(AppMessage.CopiedToDays(3))
            viewModel.onToastAction(checkNotNull(state.toast).id)
            advanceUntilIdle()
            assertThat(diary.meals(past).first()).isEmpty()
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
            assertThat(viewModel.state.value.overlay).isInstanceOf(DayOverlay.FoodEditor::class.java)
            viewModel.timeline.onCommitFoodEditor(170.0, null)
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
    fun `meal time can be edited with undo and skips no-op updates`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            val originalTime = state.meals.single().time
            viewModel.onMealClick(mealId)
            viewModel.onTogglePanel(MealPanel.EditingTime)
            advanceUntilIdle()

            viewModel.onUpdateTime(LocalTime.of(13, 30))
            advanceUntilIdle()

            assertThat(state.openMeal!!.time).isEqualTo(LocalTime.of(13, 30))
            assertThat(state.mealDetail?.activePanel).isEqualTo(MealPanel.None)
            assertThat(state.toast?.message).isEqualTo(AppMessage.TimeUpdated(LocalTime.of(13, 30)))
            assertThat(state.toast?.action).isEqualTo(ToastAction.UNDO)

            viewModel.onToastAction(checkNotNull(state.toast).id)
            advanceUntilIdle()
            assertThat(state.openMeal!!.time).isEqualTo(originalTime)

            viewModel.onUpdateTime(originalTime)
            advanceUntilIdle()
            assertThat(state.toast).isNull()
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

    @Test
    fun `moving a grouped meal to another day demotes lone partner and undo restores both`() =
        runTest(dispatcher) {
            val crackers =
                Meal(
                    100,
                    LocalTime.of(13, 0),
                    "Crackers",
                    MealState.Ready(listOf(presetItems.single().copy(id = 101))),
                    groupId = "g-lunch",
                )
            val pane =
                Meal(
                    200,
                    LocalTime.of(13, 15),
                    "Pane",
                    MealState.Ready(listOf(presetItems.single().copy(id = 201))),
                    groupId = "g-lunch",
                )
            diary.upsert(today, crackers)
            diary.upsert(today, pane)
            subscribe()
            advanceUntilIdle()

            viewModel.onMealClick(pane.id)
            advanceUntilIdle()
            viewModel.transfer.onOpenForMeal(pane.id)
            advanceUntilIdle()

            // Switching to MOVE clears selection, restores original time, and disallows same day for whole meal.
            viewModel.transfer.onModeChange(TransferMode.MOVE)
            viewModel.transfer.onToggleDate(today)
            advanceUntilIdle()
            assertThat((state.overlay as DayOverlay.MealTransfer).selectedDates).isEmpty()

            val tomorrow = today.plusDays(1)
            viewModel.transfer.onToggleDate(tomorrow)
            viewModel.transfer.onTimeChange(LocalTime.of(18, 45))
            viewModel.transfer.onConfirm()
            advanceUntilIdle()

            assertThat(state.date).isEqualTo(today)
            assertThat(state.toast?.message).isEqualTo(AppMessage.MovedToDay(tomorrow, today))
            val todayRemaining = diary.meals(today).first().single()
            assertThat(todayRemaining.id).isEqualTo(crackers.id)
            assertThat(todayRemaining.groupId).isNull()
            val moved = diary.meals(tomorrow).first().single()
            assertThat(moved.time).isEqualTo(LocalTime.of(18, 45))
            assertThat(moved.groupId).isNull()

            viewModel.onToastAction(checkNotNull(state.toast).id)
            advanceUntilIdle()
            assertThat(diary.meals(tomorrow).first()).isEmpty()
            assertThat(diary.meals(today).first().map { it.id to it.groupId }).containsExactly(
                crackers.id to "g-lunch",
                pane.id to "g-lunch",
            )
        }

    @Test
    fun `single item copy captures unsettled ruler grams and joins existing target sitting`() =
        runTest(dispatcher) {
            val oats = presetItems.single().copy(id = 301, name = "Avena", grams = 50.0)
            val soy = presetItems.single().copy(id = 302, name = "Latte di soia", grams = 200.0)
            val breakfast = Meal(300, LocalTime.of(8, 0), "Colazione", MealState.Ready(listOf(oats, soy)))
            val tomorrow = today.plusDays(1)
            val targetLunch = Meal(400, LocalTime.of(13, 0), "Pasta", MealState.Ready(listOf(presetItems.single().copy(id = 401))))
            diary.upsert(today, breakfast)
            diary.upsert(tomorrow, targetLunch)
            subscribe()
            advanceUntilIdle()

            viewModel.onMealClick(breakfast.id, oats.id)
            viewModel.onGramsChange(breakfast.id, oats.id, 85.0)
            viewModel.transfer.onOpenForItem(breakfast.id, oats.id)
            advanceUntilIdle()

            val transfer = state.overlay as DayOverlay.MealTransfer
            val subject = transfer.subject as TransferSubject.SingleItem
            assertThat(subject.item.grams).isEqualTo(85.0)

            viewModel.transfer.onToggleDate(tomorrow)
            advanceUntilIdle()
            val sittings = (state.overlay as DayOverlay.MealTransfer).targetDaySittings
            assertThat(sittings).hasSize(1)
            val lunchSitting = sittings.single()
            viewModel.transfer.onSelectItemDestination(
                ItemDestination.ExistingSitting(lunchSitting.key, lunchSitting.primaryId, lunchSitting.groupId, lunchSitting.endTime),
            )
            viewModel.transfer.onConfirm()
            advanceUntilIdle()

            val tomorrowMeals = diary.meals(tomorrow).first()
            assertThat(tomorrowMeals).hasSize(2)
            assertThat(tomorrowMeals.map { it.groupId }.distinct()).hasSize(1)
            assertThat(tomorrowMeals.first().groupId).isNotNull()
            assertThat(
                tomorrowMeals
                    .last()
                    .items
                    .single()
                    .grams,
            ).isEqualTo(85.0)

            viewModel.onToastAction(checkNotNull(state.toast).id)
            advanceUntilIdle()
            val reverted = diary.meals(tomorrow).first().single()
            assertThat(reverted.id).isEqualTo(targetLunch.id)
            assertThat(reverted.groupId).isNull()
        }

    @Test
    fun `single item move on same day extracts from multi-item meal or deletes empty 1-item meal, with undo`() =
        runTest(dispatcher) {
            val oats = presetItems.single().copy(id = 501, name = "Avena", grams = 50.0)
            val apple = presetItems.single().copy(id = 502, name = "Mela", grams = 150.0)
            val breakfast = Meal(500, LocalTime.of(8, 0), "Colazione", MealState.Ready(listOf(oats, apple)))
            val snack = Meal(600, LocalTime.of(16, 0), "Yogurt", MealState.Ready(listOf(presetItems.single().copy(id = 601))))
            diary.upsert(today, breakfast)
            diary.upsert(today, snack)
            subscribe()
            advanceUntilIdle()

            // Move Apple from Breakfast to 11:00 as a new standalone meal on the same day.
            viewModel.onMealClick(breakfast.id, apple.id)
            viewModel.transfer.onOpenForItem(breakfast.id, apple.id)
            advanceUntilIdle()
            viewModel.transfer.onModeChange(TransferMode.MOVE)
            viewModel.transfer.onToggleDate(today)
            advanceUntilIdle()
            // Same-day source sitting (m:500) is excluded, only Snack (m:600) appears.
            assertThat((state.overlay as DayOverlay.MealTransfer).targetDaySittings.map { it.key }).containsExactly("m:600")
            viewModel.transfer.onTimeChange(LocalTime.of(11, 0))
            viewModel.transfer.onConfirm()
            advanceUntilIdle()

            assertThat(state.toast?.message).isEqualTo(AppMessage.MovedToTime(LocalTime.of(11, 0)))
            assertThat(
                diary
                    .meals(today)
                    .first()
                    .find { it.id == breakfast.id }
                    ?.items,
            ).containsExactly(oats)
            assertThat(diary.meals(today).first().any { it.time == LocalTime.of(11, 0) && it.title == "Mela" }).isTrue()

            viewModel.onToastAction(checkNotNull(state.toast).id)
            advanceUntilIdle()
            assertThat(
                diary
                    .meals(today)
                    .first()
                    .find { it.id == breakfast.id }
                    ?.items,
            ).containsExactly(oats, apple).inOrder()
            assertThat(diary.meals(today).first().none { it.time == LocalTime.of(11, 0) }).isTrue()

            // Move the sole item out of Snack -> deletes Snack and moves it to yesterday.
            val yesterday = today.minusDays(1)
            viewModel.onMealClick(snack.id)
            viewModel.transfer.onOpenForItem(snack.id, 601L)
            advanceUntilIdle()
            viewModel.transfer.onModeChange(TransferMode.MOVE)
            viewModel.transfer.onToggleDate(yesterday)
            viewModel.transfer.onConfirm()
            advanceUntilIdle()

            assertThat(diary.meals(today).first().none { it.id == snack.id }).isTrue()
            assertThat(
                diary
                    .meals(yesterday)
                    .first()
                    .single()
                    .title,
            ).isEqualTo("Pane")

            viewModel.onToastAction(checkNotNull(state.toast).id)
            advanceUntilIdle()
            assertThat(diary.meals(yesterday).first()).isEmpty()
            assertThat(diary.meals(today).first().any { it.id == snack.id }).isTrue()
        }

    @Test
    fun `removing an item from the timeline works with no sheet open`() =
        runTest(dispatcher) {
            subscribe()
            val mealId = logTofu()
            val oil =
                state.meals
                    .single()
                    .items
                    .last()

            viewModel.onRemoveItem(mealId, oil.id)
            advanceUntilIdle()

            assertThat(
                diary
                    .meals(today)
                    .first()
                    .single()
                    .items,
            ).doesNotContain(oil)
            assertThat(state.meals.single().items).doesNotContain(oil)
            assertThat(state.toast?.message).isEqualTo(AppMessage.ItemRemoved(oil.name))
            assertThat(state.toast?.action).isEqualTo(ToastAction.UNDO)
        }
}
