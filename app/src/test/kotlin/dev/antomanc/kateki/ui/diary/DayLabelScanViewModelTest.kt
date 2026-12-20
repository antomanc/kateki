package dev.antomanc.kateki.ui.diary

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.fake.FakeMealEstimationEngine
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemoryFoodMemoryRepository
import dev.antomanc.kateki.core.data.InMemoryPresetRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionLabel
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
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
import java.time.ZoneId

/** A barcode Open Food Facts does not know, read from its nutrition label instead. */
@OptIn(ExperimentalCoroutinesApi::class)
class DayLabelScanViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-04T16:05:00Z"), ZoneId.of("Europe/Rome"))
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    private val ids = SequentialIds(start = 1_000)
    private val diary = InMemoryDiaryRepository()
    private lateinit var viewModel: DayViewModel

    private val deletedPhotos = mutableListOf<String>()

    /** Products kept under their barcode, as `off_cache` keeps them. */
    private val cached = mutableMapOf<String, BrandedProduct>()

    /** Label photos the AI was asked to read, and what it answers. */
    private val labelPhotos = mutableListOf<String>()
    private var labelFailure: EstimationException? = null
    private var labelAnswer =
        CompletableDeferred<NutritionLabel>().apply {
            complete(
                NutritionLabel(
                    name = "Crackers integrali",
                    brand = "Forno Rossi",
                    per100g = Nutrients(420.0, 11.0, 68.0, 10.0),
                    micronutrientsPer100g = Micronutrients(mapOf(Nutrient.SODIUM to 500.0)),
                    servingGrams = 30.0,
                    dietClass = DietClass.PLANT,
                ),
            )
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
        val engine = FakeMealEstimationEngine(Language.IT, ids)
        viewModel =
            DayViewModel(
                repos = DayRepositories(diary, InMemoryPresetRepository(), settingsRepository, InMemoryFoodMemoryRepository()),
                services =
                    DayServices(
                        engine = engine,
                        estimator = MealEstimator(diary, settingsRepository, engine) {},
                        dictation = silence,
                        barcodes = { code -> cached[code]?.let(ProductLookup::Found) ?: ProductLookup.NotFound },
                        labels = { uri ->
                            labelPhotos += uri
                            labelFailure?.let { throw it }
                            labelAnswer.await()
                        },
                        productCache = { code, product -> cached[code] = product },
                        photos = MealPhotos { deletedPhotos += it },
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

    private val scanState get() = (state.overlay as? DayOverlay.Camera)?.scanState

    /** The label scan the camera is in, as the shutter would carry it. */
    private val label get() = scanState as BarcodeScanState.ScanningLabel

    /** Opens the camera on an unknown code and asks to photograph its label. */
    private fun TestScope.aimAtLabel() {
        viewModel.onOpenCamera()
        viewModel.onBarcode(CODE)
        advanceUntilIdle()
        assertThat((scanState as BarcodeScanState.NotFound).code).isEqualTo(CODE)
        viewModel.onScanLabel()
        advanceUntilIdle()
    }

    @Test
    fun `an unknown product is read from its label, kept for the next scan, and logged on its ruler`() =
        runTest(dispatcher) {
            subscribe()
            aimAtLabel()
            assertThat(label.code).isEqualTo(CODE)

            // Aiming at the label, the camera reads no barcode.
            viewModel.onBarcode("8000000000017")
            advanceUntilIdle()
            assertThat(state.meals).isEmpty()

            viewModel.onLabelPhotoTaken(PHOTO, label)
            advanceUntilIdle()
            assertThat(viewModel.state.value.overlay).isInstanceOf(DayOverlay.FoodEditor::class.java)
            viewModel.timeline.onCommitFoodEditor(30.0, null)
            advanceUntilIdle()

            val meal = state.meals.single()
            val item = meal.items.single()
            assertThat(meal.title).isEqualTo("Crackers integrali · Forno Rossi")
            assertThat(item.grams).isEqualTo(30.0)
            assertThat(item.source).isEqualTo(NutritionSource.OFF)
            assertThat(item.micronutrientsPer100g[Nutrient.SODIUM]).isEqualTo(500.0)
            assertThat(state.overlay).isEqualTo(DayOverlay.None())
            assertThat(cached.getValue(CODE).food.id).isEqualTo("off_$CODE")
            assertThat(deletedPhotos).containsExactly(PHOTO)

            viewModel.onOpenCamera()
            viewModel.onBarcode(CODE)
            advanceUntilIdle()
            assertThat(viewModel.state.value.overlay).isInstanceOf(DayOverlay.FoodEditor::class.java)
            viewModel.timeline.onCommitFoodEditor(30.0, null)
            advanceUntilIdle()
            assertThat(state.meals).hasSize(2)
            assertThat(labelPhotos).containsExactly(PHOTO)
        }

    @Test
    fun `a label that cannot be read says why and lets the user photograph it again`() =
        runTest(dispatcher) {
            subscribe()
            labelFailure = EstimationException("No provider", EstimationErrorReason.NOT_CONFIGURED)
            aimAtLabel()
            viewModel.onLabelPhotoTaken(PHOTO, label)
            advanceUntilIdle()

            assertThat((scanState as BarcodeScanState.NotFound).code).isEqualTo(CODE)
            assertThat(state.toast?.message).isEqualTo(AppMessage.EstimateFailed(EstimationErrorReason.NOT_CONFIGURED))
            assertThat(state.toast?.action).isEqualTo(ToastAction.OPEN_SETTINGS)
            assertThat(state.meals).isEmpty()
            assertThat(cached).isEmpty()
            assertThat(deletedPhotos).containsExactly(PHOTO)
        }

    @Test
    fun `closing the camera while the label is read cancels it and deletes the photo`() =
        runTest(dispatcher) {
            subscribe()
            labelAnswer = CompletableDeferred()
            aimAtLabel()
            viewModel.onLabelPhotoTaken(PHOTO, label)
            advanceUntilIdle()
            assertThat(labelPhotos).hasSize(1)
            assertThat((scanState as BarcodeScanState.ExtractingLabel).code).isEqualTo(CODE)

            viewModel.onDismissSheet()
            advanceUntilIdle()

            assertThat(state.overlay).isEqualTo(DayOverlay.None())
            assertThat(state.meals).isEmpty()
            assertThat(cached).isEmpty()
            assertThat(deletedPhotos).containsExactly(PHOTO)
        }

    @Test
    fun `a label photo that lands after the user went back to scanning is deleted unread`() =
        runTest(dispatcher) {
            subscribe()
            aimAtLabel()
            val aimedAt = label
            viewModel.onKeepScanning()
            advanceUntilIdle()
            assertThat(scanState).isInstanceOf(BarcodeScanState.Cooldown::class.java)

            viewModel.onLabelPhotoTaken(PHOTO, aimedAt)
            advanceUntilIdle()

            assertThat(labelPhotos).isEmpty()
            assertThat(deletedPhotos).containsExactly(PHOTO)
        }

    @Test
    fun `a label photo taken for an earlier scan of the same code is not read as the new scan's label`() =
        runTest(dispatcher) {
            subscribe()
            aimAtLabel()
            val earlier = label
            viewModel.onDismissSheet()
            aimAtLabel()
            assertThat(label.code).isEqualTo(earlier.code)
            assertThat(label).isNotEqualTo(earlier)

            viewModel.onLabelPhotoTaken(PHOTO, earlier)
            advanceUntilIdle()

            assertThat(labelPhotos).isEmpty()
            assertThat(deletedPhotos).containsExactly(PHOTO)
            assertThat(scanState).isEqualTo(label)
            assertThat(cached).isEmpty()
        }

    private companion object {
        const val CODE = "8000000000001"
        const val PHOTO = "file:///photos/label.webp"
    }
}
