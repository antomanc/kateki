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
import dev.antomanc.kateki.platform.ShareLaunch
import dev.antomanc.kateki.ui.shared.AppMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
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
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The dock's photo: taken, replaced, removed, or shared in from another app. */
@OptIn(ExperimentalCoroutinesApi::class)
class DayDockViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-04T16:05:00Z"), ZoneId.of("Europe/Rome"))
    private val today = LocalDate.of(2026, 12, 4)
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    private val ids = SequentialIds(start = 1_000)
    private val diary = InMemoryDiaryRepository()
    private lateinit var viewModel: DayViewModel
    private val deletedPhotos = mutableListOf<String>()

    /** Shared pictures being copied in, by their URI; one not held back here is copied at once. */
    private val sharedCopies = mutableMapOf<String, CompletableDeferred<String>>()

    private val silence =
        object : Dictation {
            override fun listen(): Flow<DictationEvent> = emptyFlow()

            override fun stop() = Unit
        }

    private val catalog =
        object : FoodSearch {
            private val tofu =
                FoodCandidate(
                    "local_tofu",
                    "Firm tofu",
                    "Tofu compatto",
                    "Soy",
                    WeightState.AS_SERVED,
                    Nutrients(135.0, 15.0, 3.0, 7.0),
                    null,
                    DietClass.PLANT,
                    NutritionSource.USDA,
                )

            override suspend fun search(
                queries: List<String>,
                diet: DietaryProfile,
                weightStateHint: WeightState?,
                limit: Int,
            ) = queries.associateWith {
                when (it) {
                    "tofu" -> listOf(tofu, tofu.copy(id = "dairy", dietClass = DietClass.VEGETARIAN))
                    "salsa" -> listOf(tofu.copy(id = "sauce", nameEn = "Sauce", nameIt = "Salsa", category = "Fats and Oils"))
                    else -> emptyList()
                }
            }

            override suspend fun find(id: String) = tofu.takeIf { it.id == id }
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
                        InMemoryPresetRepository(),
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
                        photos = MealPhotos { deletedPhotos += it },
                        background = CoroutineScope(dispatcher),
                        sharedPhotos = { uri ->
                            sharedCopies[uri]?.await() ?: "file:///photos/${uri.substringAfterLast('/')}.webp"
                        },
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
    fun `an unweighed dock result asks for quantity and returns to a focused plate`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onDraftChange("tofu")
            advanceUntilIdle()
            viewModel.onLogLocal(state.draft, state.localResults.single())
            advanceUntilIdle()
            assertThat(state.overlay).isInstanceOf(DayOverlay.FoodEditor::class.java)
            assertThat(state.meals).isEmpty()
            viewModel.timeline.onCommitFoodEditor(87.0, null)
            advanceUntilIdle()
            val plate = state.overlay as DayOverlay.QuickAdd
            assertThat(plate.focusInput).isTrue()
            val entry = plate.plate.single()
            assertThat(entry.item.grams).isEqualTo(87.0)
            assertThat(state.draft).isEmpty()
        }

    @Test
    fun `a local dressing keeps the fine ruler when logged`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onDraftChange("37g salsa")
            advanceUntilIdle()
            viewModel.onLogLocal(state.draft, state.localResults.single())
            advanceUntilIdle()
            val meal = state.meals.single()
            assertThat(meal.items.single().isAddedFat).isTrue()
        }

    @Test
    fun `a weighed local choice respects the diet, debounces, consumes once, and can be undone`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onDraftChange("100g tofu")
            viewModel.onDraftChange("125,5g tofu")
            advanceUntilIdle()
            val item = state.localResults.single()
            assertThat(item.name).isEqualTo("Tofu compatto")
            assertThat(item.grams).isEqualTo(125.5)
            val text = state.draft
            viewModel.onLogLocal(text, item)
            viewModel.onLogLocal(text, item)
            advanceUntilIdle()
            val logged =
                state.meals
                    .single()
                    .items
                    .single()
            assertThat(logged).isEqualTo(item.copy(id = logged.id))
            assertThat(logged.id).isNotEqualTo(0L)
            assertThat(state.draft).isEmpty()
            assertThat(state.localResults).isEmpty()
            viewModel.onToastAction(checkNotNull(state.toast).id)
            advanceUntilIdle()
            assertThat(state.meals).isEmpty()
        }

    @Test
    fun `a stale catalog result never replaces a changed meal or a photo`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onDraftChange("100g tofu")
            advanceUntilIdle()
            val item = state.localResults.single()
            viewModel.onDraftChange("100g tofu + 20g oil")
            viewModel.onLogLocal("100g tofu", item)
            advanceUntilIdle()
            assertThat(state.localResults).isEmpty()
            viewModel.onDraftChange("100g tofu")
            viewModel.onPhotoTaken("camera.webp")
            advanceUntilIdle()
            assertThat(state.localResults).isEmpty()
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
            viewModel.onShared("pasta al pomodoro", "content://media/shared")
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
    fun `shared words alone keep the unsent photo, and only they are capped, never what was typed`() =
        runTest(dispatcher) {
            subscribe()
            val typed = "x".repeat(ShareLaunch.MAX_TEXT + 100)
            viewModel.onPhotoTaken("file:///photos/a.webp")
            viewModel.onDraftChange(typed)
            viewModel.onShared("y".repeat(ShareLaunch.MAX_TEXT + 40), imageUri = null)
            advanceUntilIdle()

            assertThat(state.draft).isEqualTo(typed + " " + "y".repeat(ShareLaunch.MAX_TEXT))
            assertThat(state.draftPhoto).isEqualTo("file:///photos/a.webp")
            assertThat(deletedPhotos).isEmpty()
        }

    @Test
    fun `an earlier share that finishes copying last never replaces the newer photo`() =
        runTest(dispatcher) {
            subscribe()
            val slow = CompletableDeferred<String>()
            sharedCopies["content://media/first"] = slow
            viewModel.onShared("primo", "content://media/first")
            advanceUntilIdle()
            viewModel.onShared("secondo", "content://media/second")
            advanceUntilIdle()
            assertThat(state.draftPhoto).isEqualTo("file:///photos/second.webp")

            slow.complete("file:///photos/first.webp")
            advanceUntilIdle()

            assertThat(state.draftPhoto).isEqualTo("file:///photos/second.webp")
            assertThat(state.draft).isEqualTo("secondo")
            assertThat(deletedPhotos).containsExactly("file:///photos/first.webp")
        }

    @Test
    fun `a shared picture that cannot be copied still brings its words, and says so`() =
        runTest(dispatcher) {
            subscribe()
            sharedCopies["content://media/gone"] = CompletableDeferred<String>().apply { completeExceptionally(IOException("gone")) }
            viewModel.onShared("pasta", "content://media/gone")
            advanceUntilIdle()

            assertThat(state.draft).isEqualTo("pasta")
            assertThat(state.draftPhoto).isNull()
            assertThat(state.toast?.message).isEqualTo(AppMessage.PhotoFailed)
        }
}
