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
import dev.antomanc.kateki.core.model.MacroCatalog
import dev.antomanc.kateki.core.model.MacroFocus
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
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

/** The macro closer on the day: open, switch focus, log in one tap and undo, and its empty state. */
@OptIn(ExperimentalCoroutinesApi::class)
class MacroCloserViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-04T19:30:00Z"), ZoneId.of("UTC"))
    private val today = LocalDate.of(2026, 12, 4)
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    private val ids = SequentialIds(start = 1_000)
    private val diary = InMemoryDiaryRepository()
    private val engine = FakeMealEstimationEngine(Language.IT, ids)
    private lateinit var viewModel: DayViewModel

    private val iron = Micronutrients(mapOf(Nutrient.IRON to 2.2))

    private fun staple(
        id: String,
        name: String,
        nutrients: Nutrients,
        diet: DietClass = DietClass.PLANT,
    ) = FoodCandidate(
        id,
        name,
        name,
        "Test",
        WeightState.AS_SERVED,
        nutrients,
        null,
        diet,
        NutritionSource.CURATED,
        micronutrientsPer100g = iron,
    )

    private val seitan = staple("cur_seitan", "Seitan", Nutrients(141.0, 24.7, 5.0, 2.0))
    private val banana = staple("usda_banana", "Banana", Nutrients(89.0, 1.1, 22.8, 0.3))
    private val chicken = staple("usda_chicken", "Petto di pollo", Nutrients(165.0, 31.0, 0.0, 3.6), DietClass.OMNIVORE)

    /** What the closer asked the catalog for, and a gate a test can hold the answer behind. */
    private val asked = mutableListOf<Pair<DietaryProfile, MacroFocus>>()
    private var gate = CompletableDeferred<Unit>().apply { complete(Unit) }

    private val catalog =
        MacroCatalog { diet, focus ->
            asked += diet to focus
            gate.await()
            listOf(seitan, banana, chicken)
        }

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
                repos =
                    DayRepositories(
                        diary,
                        InMemoryPresetRepository(),
                        settingsRepository,
                        InMemoryFoodMemoryRepository(),
                        catalog = catalog,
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

    private val state get() = viewModel.state.value

    private val closer get() = state.overlay as DayOverlay.MacroCloser

    private val ready get() = (closer.suggestions as CloserSuggestions.Ready).items

    private suspend fun logOn(vararg daysAgo: Long) =
        daysAgo.forEach { ago ->
            val apple = MealItem(1, "apple", "Mela", 150.0, Nutrients(52.0, 0.3, 14.0, 0.2), WeightState.AS_SERVED, NutritionSource.USDA)
            diary.upsert(today.minusDays(ago), Meal(100 + ago, LocalTime.NOON, "Mela", MealState.Ready(listOf(apple))))
        }

    @Test
    fun `the closer's tip waits for three logged days in the last week`() =
        runTest(dispatcher) {
            subscribe()
            logOn(1, 2)
            advanceUntilIdle()
            assertThat(state.showCloserHint).isFalse()

            logOn(5)
            advanceUntilIdle()
            assertThat(state.showCloserHint).isTrue()

            viewModel.onPreviousDay()
            advanceUntilIdle()
            assertThat(state.showCloserHint).isFalse()
        }

    @Test
    fun `opening the closer retires its tip for good`() =
        runTest(dispatcher) {
            subscribe()
            logOn(1, 2, 3)
            advanceUntilIdle()
            assertThat(state.showCloserHint).isTrue()

            viewModel.onOpenMacroCloser()
            advanceUntilIdle()

            assertThat(state.showCloserHint).isFalse()
            assertThat(state.settings.knowsMacroCloser).isTrue()
        }

    @Test
    fun `dismissing the tip hides it without opening the closer`() =
        runTest(dispatcher) {
            subscribe()
            logOn(1, 2, 3)
            advanceUntilIdle()

            viewModel.onDismissCloserHint()
            advanceUntilIdle()

            assertThat(state.showCloserHint).isFalse()
            assertThat(state.overlay).isInstanceOf(DayOverlay.None::class.java)
        }

    @Test
    fun `opening ranks the macro furthest from its target, within the diet`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()

            viewModel.onOpenMacroCloser()
            advanceUntilIdle()

            assertThat(closer.focus).isEqualTo(MacroFocus.PROTEIN)
            assertThat(asked).containsExactly(DietaryProfile.VEGAN to MacroFocus.PROTEIN)
            assertThat(ready.first().title).isEqualTo("Seitan")
            assertThat(ready.map { it.title }).doesNotContain("Petto di pollo")
        }

    @Test
    fun `a focus change ranks again, and the slower answer for the old focus is dropped`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()
            gate = CompletableDeferred()
            viewModel.onOpenMacroCloser()
            advanceUntilIdle()
            assertThat(closer.suggestions).isEqualTo(CloserSuggestions.Loading)

            gate = CompletableDeferred<Unit>().apply { complete(Unit) }
            viewModel.onMacroCloserFocusChange(MacroFocus.CARBS)
            advanceUntilIdle()

            assertThat(closer.focus).isEqualTo(MacroFocus.CARBS)
            assertThat(ready.first().title).isEqualTo("Banana")
            assertThat(asked.map { it.second }).containsExactly(MacroFocus.PROTEIN, MacroFocus.CARBS).inOrder()
        }

    @Test
    fun `one tap logs the suggestion now, with fresh ids and its nutrients, and undo removes it`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()
            viewModel.onOpenMacroCloser()
            advanceUntilIdle()
            val chosen = ready.first()

            viewModel.onLogCloserSuggestion(0)
            advanceUntilIdle()

            val meal = diary.meals(today).first().single()
            assertThat(meal.title).isEqualTo(chosen.title)
            assertThat(meal.time).isEqualTo(LocalTime.of(19, 30))
            assertThat(meal.status).isEqualTo(MealStatus.READY)
            assertThat(meal.items.map { it.id }).containsNoneOf(0L, meal.id)
            assertThat(meal.items.single().micronutrientsPer100g).isEqualTo(iron)
            assertThat(meal.totals).isEqualTo(chosen.totals)
            assertThat(state.overlay).isEqualTo(DayOverlay.None(selectedMealId = meal.id))
            assertThat(state.toast?.message).isEqualTo(AppMessage.PresetAdded("Seitan"))
            assertThat(state.toast?.action).isEqualTo(ToastAction.UNDO)

            viewModel.onToastAction(
                viewModel.state.value.toast!!
                    .id,
            )
            advanceUntilIdle()

            assertThat(diary.meals(today).first()).isEmpty()
        }

    @Test
    fun `a day with no kcal left offers nothing`() =
        runTest(dispatcher) {
            val dinner =
                MealItem(1, "pasta", "Pasta", 1400.0, Nutrients(150.0, 5.0, 30.0, 1.0), WeightState.COOKED, NutritionSource.CURATED)
            diary.upsert(today, Meal(2, LocalTime.of(13, 0), "Pasta", MealState.Ready(listOf(dinner))))
            subscribe()
            advanceUntilIdle()

            viewModel.onOpenMacroCloser()
            advanceUntilIdle()

            assertThat(ready).isEmpty()
            viewModel.onLogCloserSuggestion(0)
            advanceUntilIdle()
            assertThat(diary.meals(today).first()).hasSize(1)
        }

    @Test
    fun `the closer works on today and future days, not past days`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onPreviousDay()
            advanceUntilIdle()

            viewModel.onOpenMacroCloser()
            advanceUntilIdle()

            assertThat(state.overlay).isEqualTo(DayOverlay.None())
            assertThat(asked).isEmpty()

            val tomorrow = today.plusDays(1)
            viewModel.onJumpToToday()
            viewModel.onNextDay()
            advanceUntilIdle()

            viewModel.onOpenMacroCloser()
            advanceUntilIdle()
            assertThat(ready).isNotEmpty()

            viewModel.onLogCloserSuggestion(0)
            advanceUntilIdle()
            assertThat(diary.meals(tomorrow).first()).hasSize(1)
            assertThat(diary.meals(today).first()).isEmpty()
        }

    @Test
    fun `a meal landing under the open sheet ranks it again against what is left`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()
            viewModel.onOpenMacroCloser()
            advanceUntilIdle()
            assertThat(ready).isNotEmpty()

            val dinner =
                MealItem(1, "pasta", "Pasta", 1400.0, Nutrients(150.0, 5.0, 30.0, 1.0), WeightState.COOKED, NutritionSource.CURATED)
            diary.upsert(today, Meal(2, LocalTime.of(13, 0), "Pasta", MealState.Ready(listOf(dinner))))
            advanceUntilIdle()

            assertThat(asked).hasSize(2)
            assertThat(ready).isEmpty()
            viewModel.onLogCloserSuggestion(0)
            advanceUntilIdle()
            assertThat(diary.meals(today).first()).hasSize(1)
        }

    @Test
    fun `closing the sheet while it ranks keeps it closed`() =
        runTest(dispatcher) {
            subscribe()
            advanceUntilIdle()
            gate = CompletableDeferred()
            viewModel.onOpenMacroCloser()
            advanceUntilIdle()

            viewModel.onDismissSheet()
            gate.complete(Unit)
            advanceUntilIdle()

            assertThat(state.overlay).isEqualTo(DayOverlay.None())
        }
}
