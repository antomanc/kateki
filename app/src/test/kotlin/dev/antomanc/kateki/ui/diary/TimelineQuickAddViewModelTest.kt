package dev.antomanc.kateki.ui.diary

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.Language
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
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.estimation.MealEstimator
import dev.antomanc.kateki.platform.Dictation
import dev.antomanc.kateki.platform.DictationEvent
import dev.antomanc.kateki.platform.MealPhotos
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
class TimelineQuickAddViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-04T16:05:00Z"), ZoneId.of("Europe/Rome"))
    private val today = LocalDate.of(2026, 12, 4)
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    private val ids = SequentialIds(start = 2_000)
    private val diary = InMemoryDiaryRepository()
    private val presets = InMemoryPresetRepository()
    private lateinit var viewModel: DayViewModel

    private val silence =
        object : Dictation {
            override fun listen(): Flow<DictationEvent> = emptyFlow()

            override fun stop() = Unit
        }

    private val chickpeas =
        FoodCandidate(
            id = "cur_chickpeas",
            nameEn = "Chickpeas cooked",
            nameIt = "Ceci cotti",
            category = "Legumes",
            weightState = WeightState.COOKED,
            per100g = Nutrients(164.0, 8.9, 27.4, 2.6),
            yieldFactor = null,
            dietClass = DietClass.PLANT,
            source = NutritionSource.CURATED,
        )

    private val catalog =
        object : FoodSearch {
            override suspend fun search(
                queries: List<String>,
                diet: DietaryProfile,
                weightStateHint: WeightState?,
                limit: Int,
            ) = queries.associateWith { q ->
                if (q.contains("legum", ignoreCase = true) || q.contains("ceci", ignoreCase = true)) {
                    listOf(chickpeas)
                } else {
                    emptyList()
                }
            }

            override suspend fun find(id: String) =
                if (id == "usda_169097") {
                    chickpeas.copy(id = id, nameIt = "Arancia", nameEn = "Orange", per100g = Nutrients(47.0, 0.9, 11.8, 0.1))
                } else {
                    chickpeas.takeIf { it.id == id }
                }
        }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val settingsRepository = InMemorySettingsRepository(settings)
        val engine = FakeMealEstimationEngine(Language.IT, ids)
        viewModel =
            DayViewModel(
                repos =
                    DayRepositories(
                        diary,
                        presets,
                        settingsRepository,
                        InMemoryFoodMemoryRepository(),
                        search = catalog,
                    ),
                services =
                    DayServices(
                        engine = engine,
                        estimator = MealEstimator(diary, settingsRepository, engine) {},
                        dictation = silence,
                        barcodes = { error("No barcodes here") },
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

    @Test
    fun `local food query parses Italian weight phrases, plain terms, and rejects compound meals`() {
        val phrase = LocalFoodQuery.parse("150 grammi di legumi")
        assertThat(phrase?.name).isEqualTo("legumi")
        assertThat(phrase?.grams).isWithin(0.01).of(150.0)
        assertThat(phrase?.explicitGrams).isTrue()

        val shortPhrase = LocalFoodQuery.parse("150g di legumi")
        assertThat(shortPhrase?.name).isEqualTo("legumi")
        assertThat(shortPhrase?.grams).isWithin(0.01).of(150.0)

        val apostrophe = LocalFoodQuery.parse("15g d'olio")
        assertThat(apostrophe?.name).isEqualTo("olio")
        assertThat(apostrophe?.grams).isWithin(0.01).of(15.0)

        val countNotGrams = LocalFoodQuery.parse("2 uova")
        assertThat(countNotGrams?.name).isEqualTo("2 uova")
        assertThat(countNotGrams?.explicitGrams).isFalse()
        assertThat(countNotGrams?.grams).isWithin(0.01).of(100.0)

        val plain = LocalFoodQuery.parse("legumi cotti")
        assertThat(plain?.name).isEqualTo("legumi cotti")
        assertThat(plain?.grams).isWithin(0.01).of(100.0)
        assertThat(plain?.explicitGrams).isFalse()
        assertThat(plain?.stateHint).isEqualTo(WeightState.COOKED)

        val trailing = LocalFoodQuery.parse("tofu 125,5g")
        assertThat(trailing?.name).isEqualTo("tofu")
        assertThat(trailing?.grams).isWithin(0.01).of(125.5)

        assertThat(LocalFoodQuery.parse("100g tofu + 20g olio")).isNull()
    }

    @Test
    fun `quick add plate stages items and commits them at the chosen hour`() =
        runTest(dispatcher) {
            subscribe()
            val dinnerTime = LocalTime.of(20, 0)
            viewModel.timeline.onOpenQuickAdd(dinnerTime)
            viewModel.onDraftChange("150 grammi di legumi")
            advanceUntilIdle()

            val firstMatch =
                viewModel.state.value.localResults
                    .first()
            assertThat(firstMatch.grams).isWithin(0.01).of(150.0)
            viewModel.timeline.onQuickAddStageItem(firstMatch)
            viewModel.timeline.onQuickAddStageItem(firstMatch.copy(name = "Lenticchie cotte", grams = 100.0))
            advanceUntilIdle()

            val overlay = viewModel.state.value.overlay as DayOverlay.QuickAdd
            assertThat(overlay.plate).hasSize(2)
            assertThat(viewModel.state.value.draft).isEmpty()

            viewModel.timeline.onQuickAddCommitPlate()
            advanceUntilIdle()

            assertThat(viewModel.state.value.overlay).isInstanceOf(DayOverlay.None::class.java)
            val logged = diary.meals(today).first()
            assertThat(logged).hasSize(2)
            assertThat(logged.first().groupId).isNotNull()
            assertThat(logged.last().groupId).isEqualTo(logged.first().groupId)
            assertThat(logged.map { it.time }).containsExactly(dinnerTime, dinnerTime)
            assertThat(logged.map { it.title }).containsExactly("Ceci cotti", "Lenticchie cotte")

            val toastId =
                viewModel.state.value.toast!!
                    .id
            viewModel.onToastAction(toastId)
            advanceUntilIdle()
            assertThat(diary.meals(today).first()).isEmpty()
        }

    @Test
    fun `inline timeline gram edit updates totals live and commits to repository`() =
        runTest(dispatcher) {
            subscribe()
            val item =
                MealItem(
                    id = 10,
                    name = "Avena",
                    grams = 50.0,
                    per100g = Nutrients(380.0, 13.0, 66.0, 7.0),
                    source = NutritionSource.CURATED,
                    weightState = WeightState.RAW,
                    foodKey = "cur_oats",
                )
            val meal = Meal(1, LocalTime.of(8, 0), "Avena", MealState.Ready(listOf(item)))
            diary.upsert(today, meal)
            advanceUntilIdle()

            assertThat(viewModel.state.value.summary.consumed.kcal).isEqualTo(190)

            viewModel.timeline.onStartInlineGramEdit(meal.id, item.id)
            viewModel.timeline.onInlineGramChange(meal.id, item.id, 100.0)
            advanceUntilIdle()

            assertThat(viewModel.state.value.summary.consumed.kcal).isEqualTo(380)

            viewModel.timeline.onCommitInlineGramEdit(meal.id, item.id)
            advanceUntilIdle()

            assertThat(viewModel.state.value.inlineGramEdit).isNull()
            assertThat(
                diary
                    .meals(today)
                    .first()
                    .single()
                    .items
                    .single()
                    .grams,
            ).isWithin(0.01).of(100.0)
        }

    private fun sampleMeal(
        id: Long,
        hour: Int,
        name: String,
        per100g: Nutrients,
    ): Meal =
        Meal(
            id = id,
            time = LocalTime.of(hour, 0),
            title = name,
            state =
                MealState.Ready(
                    listOf(
                        MealItem(
                            id = id + 10,
                            name = name,
                            grams = 150.0,
                            per100g = per100g,
                            source = NutritionSource.CURATED,
                            weightState = WeightState.COOKED,
                            foodKey = "cur_${name.lowercase()}",
                        ),
                    ),
                ),
        )

    @Test
    fun `moving one ingredient into an occupied hour preserves the rest and undo restores the meal`() =
        runTest(dispatcher) {
            subscribe()
            val base = sampleMeal(1, 9, "Yogurt", chickpeas.per100g)
            val extra = sampleMeal(2, 9, "Banana", chickpeas.per100g).items.single()
            val breakfast = base.withItems(base.items + extra)
            val lunch = sampleMeal(3, 13, "Ceci", chickpeas.per100g).copy(time = LocalTime.of(13, 48))
            diary.upsert(today, breakfast)
            diary.upsert(today, lunch)
            advanceUntilIdle()
            viewModel.timeline.onToggleSelectItem(breakfast.id, extra.id)
            viewModel.timeline.onBulkMoveTime(LocalTime.of(13, 0))
            advanceUntilIdle()
            val hours = viewModel.state.value.sittings
            assertThat(hours).hasSize(2)
            assertThat(hours.first().allItems).containsExactlyElementsIn(base.items)
            assertThat(hours.last().allItems.map { it.name }).containsExactly("Banana", "Ceci").inOrder()
            assertThat(hours.last().startTime).isEqualTo(LocalTime.of(13, 0))
            assertThat(hours.last().endTime).isEqualTo(lunch.time)
            viewModel.onToastAction(
                viewModel.state.value.toast!!
                    .id,
            )
            advanceUntilIdle()
            assertThat(diary.meals(today).first()).containsExactly(breakfast, lunch)
        }

    @Test
    fun `multi select moves meals to another hour, saves usual, and deletes with undo`() =
        runTest(dispatcher) {
            subscribe()
            val m1 = sampleMeal(1, 8, "Yogurt", Nutrients(60.0, 4.0, 4.0, 2.0))
            val m2 = sampleMeal(2, 13, "Ceci", Nutrients(164.0, 8.9, 27.4, 2.6))
            diary.upsert(today, m1)
            diary.upsert(today, m2)
            advanceUntilIdle()

            viewModel.timeline.onToggleSelectMeal(m1.id)
            viewModel.timeline.onToggleSelectMeal(m2.id)
            advanceUntilIdle()
            assertThat(viewModel.state.value.selectedMealIds).containsExactly(m1.id, m2.id)

            viewModel.timeline.onBulkMoveTime(LocalTime.of(20, 0))
            advanceUntilIdle()
            assertThat(diary.meals(today).first().map { it.time }).containsExactly(LocalTime.of(20, 0), LocalTime.of(20, 0))

            viewModel.timeline.onToggleSelectAll()
            viewModel.timeline.onBulkSaveAsPreset()
            advanceUntilIdle()
            assertThat(presets.presets.first()).hasSize(1)

            viewModel.timeline.onToggleSelectAll()
            viewModel.timeline.onBulkDeleteSelected()
            advanceUntilIdle()
            assertThat(diary.meals(today).first()).isEmpty()

            val toastId =
                viewModel.state.value.toast!!
                    .id
            viewModel.onToastAction(toastId)
            advanceUntilIdle()
            assertThat(diary.meals(today).first()).hasSize(2)
        }

    @Test
    fun `back from Rapido returns to Quick-Add preserving staged plate and target time`() =
        runTest(dispatcher) {
            subscribe()
            val dinnerTime = LocalTime.of(20, 0)
            viewModel.timeline.onOpenQuickAdd(dinnerTime)
            viewModel.onDraftChange("150g legumi")
            advanceUntilIdle()
            val match =
                viewModel.state.value.localResults
                    .first()
            viewModel.timeline.onQuickAddStageItem(match)
            advanceUntilIdle()

            viewModel.onOpenMacroCloser()
            advanceUntilIdle()
            assertThat(viewModel.state.value.overlay).isInstanceOf(DayOverlay.MacroCloser::class.java)
            assertThat(
                viewModel.state.value.quickAddSession
                    ?.plate,
            ).hasSize(1)
            assertThat(
                viewModel.state.value.quickAddSession
                    ?.targetTime,
            ).isEqualTo(dinnerTime)

            viewModel.onDismissSheet()
            advanceUntilIdle()
            val returned = viewModel.state.value.overlay as DayOverlay.QuickAdd
            assertThat(returned.targetTime).isEqualTo(dinnerTime)
            assertThat(returned.plate).hasSize(1)

            // Backing out of Quick-Add root stashes the plate so it is resumable from the dock.
            viewModel.onDismissSheet()
            advanceUntilIdle()
            assertThat(viewModel.state.value.overlay).isInstanceOf(DayOverlay.None::class.java)
            assertThat(viewModel.state.value.resumablePlate).hasSize(1)
            assertThat(viewModel.state.value.resumablePlateTime).isEqualTo(dinnerTime)
        }

    @Test
    fun `adding to lunch targets the selected meal even with identical times and undo restores it`() =
        runTest(dispatcher) {
            subscribe()
            val lunch = sampleMeal(1, 13, "Ceci", chickpeas.per100g)
            val separate = sampleMeal(2, 13, "Pane", chickpeas.per100g)
            diary.upsert(today, lunch)
            diary.upsert(today, separate)
            advanceUntilIdle()
            viewModel.timeline.onOpenQuickAdd(lunch.time, focusInput = false, anchorId = lunch.id)
            viewModel.timeline.onQuickAddStageItems(List(3) { separate.items.single() })
            viewModel.onDismissSheet()
            viewModel.timeline.onOpenQuickAdd(lunch.time, focusInput = false)
            viewModel.timeline.onQuickAddCommitPlate()
            advanceUntilIdle()
            val sitting = viewModel.state.value.sittingForMeal(lunch.id)!!
            assertThat(sitting.meals).hasSize(5)
            assertThat(sitting.totals.kcal).isEqualTo(lunch.totals.kcal * 5)
            assertThat(viewModel.state.value.sittingForMeal(separate.id)).isEqualTo(sitting)
            assertThat(sitting.meals.single { it.id == separate.id }.groupId).isNull()
            viewModel.onToastAction(
                viewModel.state.value.toast!!
                    .id,
            )
            advanceUntilIdle()
            assertThat(diary.meals(today).first()).containsExactly(lunch, separate)
        }

    @Test
    fun `AI estimates retain input and resolve the question at confirmation`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.timeline.onOpenQuickAdd(LocalTime.NOON)
            viewModel.onDraftChange("porridge")
            viewModel.onSubmit()
            viewModel.onSubmit()
            advanceUntilIdle()
            assertThat(diary.meals(today).first()).isEmpty()
            val plate = (viewModel.state.value.overlay as DayOverlay.QuickAdd).plate
            assertThat(plate).isNotEmpty()
            viewModel.timeline.onQuickAddCommitPlate()
            advanceUntilIdle()
            val meal = diary.meals(today).first().single()
            assertThat(meal.items).containsExactlyElementsIn(plate.map { it.item })
            assertThat(plate.first().estimate?.clarification).isNotNull()
            assertThat(meal.clarification).isNull()
            assertThat(meal.input?.text).isEqualTo("porridge")
        }

    @Test
    fun `household portions preserve the food and use its density`() {
        for (text in listOf(
            "un bicchiere di latte",
            "a glass of milk",
            "un vaso de leche",
            "un verre de lait",
            "ein Glas Milch",
            "um copo de leite",
        )) {
            val parsed = checkNotNull(LocalFoodQuery.parse(text))
            assertThat(parsed.grams).isWithin(0.01).of(206.0)
            assertThat(parsed.measure).isEqualTo("≈ 200 ml")
        }
        assertThat(LocalFoodQuery.parse("due cucchiai d’olio")?.grams).isWithin(0.01).of(27.6)
        assertThat(LocalFoodQuery.parse("una fetta di pane")?.grams).isEqualTo(35.0)
        assertThat(LocalFoodQuery.parse("latte 150 ml")?.grams).isWithin(0.01).of(154.5)
        assertThat(LocalFoodQuery.parse("una fetta di torta")).isNull()
        assertThat(LocalFoodQuery.parse("un bicchiere di latte e pane")).isNull()
    }

    @Test
    fun `answering no oil preserves a manual portion and can be reversed before saving`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.timeline.onOpenQuickAdd(LocalTime.NOON)
            viewModel.onDraftChange("tofu e zucchine")
            viewModel.onSubmit()
            advanceUntilIdle()

            fun plate() = (viewModel.state.value.overlay as DayOverlay.QuickAdd).plate
            val tofu = plate().first { !it.item.isAddedFat }
            val mealId = checkNotNull(tofu.estimate).id
            viewModel.timeline.onPlateGrams(tofu.id, 123.0)
            advanceUntilIdle()
            val before = plate().plateTotals()
            viewModel.timeline.onPlateAnswer(mealId, 0)
            advanceUntilIdle()
            assertThat(plate().none { it.item.isAddedFat }).isTrue()
            assertThat(plate().plateTotals().kcal).isLessThan(before.kcal)
            assertThat(plate().first { it.id == tofu.id }.item.grams).isEqualTo(123.0)
            viewModel.timeline.onPlateAnswer(mealId, 1)
            advanceUntilIdle()
            assertThat(plate().plateTotals()).isEqualTo(before)
        }

    @Test
    fun `counts use food specific edible mass only for known whole foods`() {
        assertThat(CountedFood.portion("2 arance")).isEqualTo("usda_169097" to 262.0)
        assertThat(CountedFood.portion("1,5 banane")?.second).isEqualTo(177.0)
        assertThat(CountedFood.portion("2 uova")?.second).isEqualTo(100.0)
        assertThat(CountedFood.portion("2 arance e miele")).isNull()
        assertThat(CountedFood.portion("2 succhi")).isNull()
    }

    @Test
    fun `two oranges resolve locally and the reviewed quantity is reused from history`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.timeline.onOpenQuickAdd(LocalTime.NOON)
            viewModel.onDraftChange("2 arance")
            advanceUntilIdle()
            val item =
                viewModel.state.value.localResults
                    .single()
            assertThat(item.grams).isEqualTo(262.0)
            viewModel.timeline.onQuickAddStageItem(item)
            advanceUntilIdle()
            val entry = (viewModel.state.value.overlay as DayOverlay.QuickAdd).plate.single()
            viewModel.timeline.onPlateGrams(entry.id, 240.0)
            viewModel.timeline.onQuickAddCommitPlate()
            advanceUntilIdle()
            assertThat(
                viewModel.state.value.recentFoods
                    .single()
                    .grams,
            ).isEqualTo(240.0)
        }

    @Test
    fun `a late estimate cannot overwrite another plate`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.timeline.onOpenQuickAdd(LocalTime.NOON)
            viewModel.onDraftChange("porridge")
            viewModel.onSubmit()
            viewModel.onDismissSheet()
            viewModel.timeline.onOpenQuickAdd(LocalTime.of(20, 0))
            advanceUntilIdle()
            assertThat((viewModel.state.value.overlay as DayOverlay.QuickAdd).plate).isEmpty()
            assertThat(diary.meals(today).first()).isEmpty()
        }

    @Test
    fun `cancel keeps the request editable and prevents a late plate write`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.timeline.onOpenQuickAdd(LocalTime.NOON)
            viewModel.onDraftChange("porridge")
            viewModel.onSubmit()
            viewModel.onCancelEstimate()
            advanceUntilIdle()
            val ui = viewModel.state.value
            assertThat(ui.draft).isEqualTo("porridge")
            val qa = ui.overlay as DayOverlay.QuickAdd
            assertThat(qa.estimateRequest).isNull()
            assertThat(qa.plate).isEmpty()
            assertThat(diary.meals(today).first()).isEmpty()
        }
}
