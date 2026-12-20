package dev.antomanc.kateki.ui.diary

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.MealPlannerEngine
import dev.antomanc.kateki.core.ai.fake.FakeMealEstimationEngine
import dev.antomanc.kateki.core.ai.fake.FakeMealPlannerEngine
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemoryFoodMemoryRepository
import dev.antomanc.kateki.core.data.InMemoryMealPlanDraftRepository
import dev.antomanc.kateki.core.data.InMemoryPresetRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanDraft
import dev.antomanc.kateki.core.model.MealPlanRequest
import dev.antomanc.kateki.core.model.MealPlanTarget
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.model.aim
import dev.antomanc.kateki.core.model.fitPortions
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
import kotlin.time.Duration.Companion.milliseconds

/**
 * "Programma pasto" on the day: the draft kept across closing the sheet, targets that never call
 * the AI by themselves, turns sent and failed, the ruler and the locks, removing with undo,
 * logging and saving, and the camera's photos and products coming back to the planner.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MealPlannerViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-04T13:00:00Z"), ZoneId.of("UTC"))
    private val today = LocalDate.of(2026, 12, 4)
    private val todayKey = today.toString()
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    private val ids = SequentialIds(start = 1_000)
    private val diary = InMemoryDiaryRepository()
    private val presets = InMemoryPresetRepository()
    private val memory = InMemoryFoodMemoryRepository()
    private val drafts = InMemoryMealPlanDraftRepository()
    private val engine = FakeMealEstimationEngine(Language.IT, ids)
    private val deleted = mutableListOf<String>()
    private lateinit var viewModel: DayViewModel

    /** What the planner was asked, and what it answers: the offline fake, or a failure. */
    private val requests = mutableListOf<MealPlanRequest>()
    private var failure: EstimationException? = null
    private var gate = CompletableDeferred<Unit>().apply { complete(Unit) }
    private val fake = FakeMealPlannerEngine(Language.IT, ids, latency = 0.milliseconds)
    private val planner =
        MealPlannerEngine { request ->
            requests += request
            gate.await()
            failure?.let { throw it }
            fake.plan(request)
        }

    private var spoken: List<DictationEvent> = emptyList()
    private val dictation =
        object : Dictation {
            override fun listen(): Flow<DictationEvent> = flowOf(*spoken.toTypedArray())

            override fun stop() = Unit
        }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val settingsRepository = InMemorySettingsRepository(settings)
        viewModel =
            DayViewModel(
                repos = DayRepositories(diary, presets, settingsRepository, memory, planDrafts = drafts),
                services =
                    DayServices(
                        engine = engine,
                        estimator = MealEstimator(diary, settingsRepository, engine) {},
                        dictation = dictation,
                        barcodes = { code -> if (code == "8001") ProductLookup.Found(granola) else ProductLookup.NotFound },
                        labels = { error("No label scans here") },
                        productCache = { _, _ -> },
                        photos = MealPhotos { deleted += it },
                        background = CoroutineScope(dispatcher),
                        planner = planner,
                    ),
                ids = ids,
                clock = clock,
                language = Language.IT,
                initialSettings = settings,
            )
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** Collects the state and lets it load: the planner opens on today's numbers only once they are there. */
    private fun TestScope.subscribe() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        advanceUntilIdle()
    }

    private val state get() = viewModel.state.value
    private val open get() = state.overlay as DayOverlay.MealPlanner
    private val plan get() = viewModel.planner
    private val proposal get() = open.draft.proposal!!

    private suspend fun saved(): MealPlanDraft? = drafts.observe(todayKey).first()

    /** A lunch of 1,500 kcal: with 2,300 a day, what is left fits one meal. */
    private suspend fun logLunch() {
        val item = MealItem(1, "pasta", "Pasta", 400.0, Nutrients(375.0, 12.0, 75.0, 2.0), WeightState.RAW, NutritionSource.USDA)
        diary.upsert(today, Meal(50, LocalTime.NOON, "Pranzo", MealState.Ready(listOf(item))))
    }

    private fun TestScope.openPlanned(words: String = "tofu e riso") {
        plan.onOpenMealPlanner()
        advanceUntilIdle()
        plan.onPlannerInstructionChange(words)
        plan.onPlannerSubmit()
        advanceUntilIdle()
    }

    @Test
    fun `a fresh planner aims at what suits the day`() =
        runTest(dispatcher) {
            subscribe()
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            assertThat(open.draft.target).isEqualTo(MealPlanTarget.Free)
            assertThat(state.plannerEntry).isEqualTo(PlannerEntry.New)

            viewModel.onDismissSheet()
            logLunch()
            advanceUntilIdle()
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            assertThat(open.draft.target).isEqualTo(MealPlanTarget.RemainingToday)
        }

    @Test
    fun `a saved draft reopens with its custom numbers in the fields`() =
        runTest(dispatcher) {
            drafts.save(MealPlanDraft(todayKey, MealPlanTarget.Custom(kcal = 600, protein = 40)))
            subscribe()
            advanceUntilIdle()
            assertThat(state.plannerEntry).isEqualTo(PlannerEntry.Draft(kcal = null))

            plan.onOpenMealPlanner()
            advanceUntilIdle()

            assertThat(open.customKcal).isEqualTo("600")
            assertThat(open.customProtein).isEqualTo("40")
            assertThat(open.customCarbs).isEmpty()
        }

    @Test
    fun `the planner works on today and future days with independent drafts, not past days`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onPreviousDay()
            advanceUntilIdle()
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            assertThat(state.overlay).isInstanceOf(DayOverlay.None::class.java)

            // Plan on today first, leaving a draft behind.
            viewModel.onJumpToToday()
            advanceUntilIdle()
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            plan.onPlannerInstructionChange("tofu e riso")
            plan.onPlannerSubmit()
            advanceUntilIdle()
            val todayDraft = open.draft
            viewModel.onDismissSheet()
            advanceUntilIdle()

            // Move to tomorrow: fresh planner, separate draft, logs onto tomorrow without touching today's draft.
            val tomorrow = today.plusDays(1)
            viewModel.onNextDay()
            advanceUntilIdle()
            assertThat(state.plannerEntry).isEqualTo(PlannerEntry.New)
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            assertThat(open.draft.dateKey).isEqualTo(tomorrow.toString())
            plan.onPlannerInstructionChange("avena e soia")
            plan.onPlannerSubmit()
            advanceUntilIdle()
            plan.onPlannerLogMeal()
            advanceUntilIdle()

            assertThat(diary.meals(tomorrow).first()).hasSize(1)
            assertThat(diary.meals(today).first()).isEmpty()
            assertThat(drafts.observe(tomorrow.toString()).first()).isNull()
            assertThat(drafts.observe(today.toString()).first()).isEqualTo(todayDraft)
        }

    @Test
    fun `a turn plans the meal, keeps the conversation and clears what it sent`() =
        runTest(dispatcher) {
            subscribe()
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            gate = CompletableDeferred()
            plan.onPlannerInstructionChange("tofu e riso")
            plan.onPlannerSubmit()
            runCurrent()
            assertThat(open.status).isEqualTo(MealPlannerStatus.Planning)

            gate.complete(Unit)
            advanceUntilIdle()

            assertThat(open.status).isEqualTo(MealPlannerStatus.Idle)
            assertThat(open.instruction).isEmpty()
            assertThat(proposal.items).isNotEmpty()
            assertThat(
                open.draft.history
                    .single()
                    .instruction,
            ).isEqualTo("tofu e riso")
            assertThat(requests.single().diet.profile).isEqualTo(DietaryProfile.VEGAN)
            assertThat(saved()).isEqualTo(open.draft)
            assertThat(state.plannerEntry).isEqualTo(PlannerEntry.Draft(proposal.totals.kcal))
        }

    @Test
    fun `the planner sees today's meals and the plan so far`() =
        runTest(dispatcher) {
            logLunch()
            subscribe()
            openPlanned()
            val first = proposal

            plan.onPlannerInstructionChange("più tofu")
            plan.onPlannerSubmit()
            advanceUntilIdle()

            val second = requests.last()
            assertThat(second.todayMeals.single().title).isEqualTo("Pranzo")
            assertThat(second.currentProposal).isEqualTo(first)
            assertThat(second.history.map { it.instruction }).containsExactly("tofu e riso")
            assertThat(open.draft.history).hasSize(2)
        }

    @Test
    fun `a failed turn keeps the plan, the words and the photo for another try`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            val before = open.draft
            failure = EstimationException("down", EstimationErrorReason.OFFLINE)

            plan.onPlannerInstructionChange("senza olio")
            plan.onPlannerOpenCamera()
            viewModel.onPhotoTaken("file:///fridge.webp")
            plan.onPlannerSubmit()
            advanceUntilIdle()

            assertThat(open.status).isEqualTo(MealPlannerStatus.Error(EstimationErrorReason.OFFLINE))
            assertThat(open.draft).isEqualTo(before)
            assertThat(open.instruction).isEqualTo("senza olio")
            assertThat(open.photoUri).isEqualTo("file:///fridge.webp")
            assertThat(deleted).isEmpty()
        }

    @Test
    fun `offline fit applies only a current preview and persists it without calling the planner`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            val old = proposal
            val calls = requests.size
            plan.onPlannerTargetModeChange(MealPlanTargetMode.CUSTOM)
            plan.onPlannerCustomFieldChange(PlannerTargetField.KCAL, (old.totals.kcal + 100).toString())
            advanceUntilIdle()
            val preview =
                checkNotNull(
                    proposal.fitPortions(
                        open.draft.target
                            .aim(state.summary)
                            .required,
                    ),
                )
            plan.onPlannerFit(old)
            advanceUntilIdle()
            assertThat(open.draft.isStale).isTrue()
            plan.onPlannerFit(preview)
            advanceUntilIdle()
            assertThat(open.draft.isStale).isFalse()
            assertThat(saved()?.proposal).isEqualTo(preview)
            assertThat(requests).hasSize(calls)
        }

    @Test
    fun `a new target marks the plan out of date without calling the AI, until recalculated`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            val calls = requests.size

            plan.onPlannerTargetModeChange(MealPlanTargetMode.CUSTOM)
            plan.onPlannerCustomFieldChange(PlannerTargetField.KCAL, "5a00")
            advanceUntilIdle()

            assertThat(requests).hasSize(calls)
            assertThat(open.draft.isStale).isTrue()
            assertThat(saved()?.isStale).isTrue()
            assertThat(open.customKcal).isEqualTo("500")
            assertThat(open.draft.target).isEqualTo(MealPlanTarget.Custom(kcal = 500))
            assertThat(saved()?.target).isEqualTo(MealPlanTarget.Custom(kcal = 500))

            plan.onPlannerRecalculate()
            advanceUntilIdle()

            assertThat(requests.last().instruction).isEmpty()
            assertThat(requests.last().target).isEqualTo(MealPlanTarget.Custom(kcal = 500))
            assertThat(open.draft.isStale).isFalse()
        }

    @Test
    fun `an out of date plan stays so after the sheet is closed, and going back to its target clears it`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            val planned = open.draft.target
            val other = if (planned == MealPlanTarget.Free) MealPlanTargetMode.REMAINING_TODAY else MealPlanTargetMode.FREE

            plan.onPlannerTargetModeChange(other)
            advanceUntilIdle()
            viewModel.onDismissSheet()
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            assertThat(open.draft.isStale).isTrue()

            plan.onPlannerTargetModeChange(planned.mode)
            advanceUntilIdle()
            assertThat(open.draft.isStale).isFalse()
        }

    @Test
    fun `a custom target starts from the plan's energy`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            plan.onPlannerTargetModeChange(MealPlanTargetMode.CUSTOM)
            advanceUntilIdle()
            assertThat(open.customKcal).isEqualTo(proposal.totals.kcal.toString())
        }

    @Test
    fun dismissingPlannerSavesTheDisplayedFractionalPortion() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            val id =
                proposal.items
                    .first()
                    .item.id
            plan.onPlannerItemClick(id)
            plan.onPlannerGramsChange(id, 82.75)
            viewModel.onDismissSheet()
            advanceUntilIdle()
            val item = requireNotNull(saved()?.proposal).items.first()
            assertThat(item.item.grams).isEqualTo(82.75)
            assertThat(item.pinned).isTrue()
        }

    @Test
    fun `the ruler moves the totals live and pins the grams it settles on, without learning them`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            val item = proposal.items.first().item
            plan.onPlannerItemClick(item.id)
            plan.onPlannerGramsChange(item.id, 250.0)
            advanceUntilIdle()

            assertThat(open.liveItems.first().grams).isEqualTo(250.0)
            assertThat(proposal.items.first().pinned).isFalse()

            plan.onPlannerGramsSettle(item.id)
            advanceUntilIdle()

            assertThat(
                proposal.items
                    .first()
                    .item.grams,
            ).isEqualTo(250.0)
            assertThat(proposal.items.first().pinned).isTrue()
            assertThat(
                saved()
                    ?.proposal
                    ?.items
                    ?.first()
                    ?.pinned,
            ).isTrue()
            assertThat(memory.top(10)).isEmpty()
        }

    @Test
    fun `a lock toggles and is saved`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            val item = proposal.items.last().item
            plan.onPlannerTogglePin(item.id)
            advanceUntilIdle()
            assertThat(
                saved()
                    ?.proposal
                    ?.items
                    ?.last()
                    ?.pinned,
            ).isTrue()

            plan.onPlannerTogglePin(item.id)
            advanceUntilIdle()
            assertThat(proposal.items.last().pinned).isFalse()
        }

    @Test
    fun `a removed item is excluded from later turns, and undo brings both back`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            val removed = proposal.items[1].item

            plan.onPlannerRemoveItem(removed.id)
            advanceUntilIdle()

            assertThat(proposal.items.map { it.item.id }).doesNotContain(removed.id)
            assertThat(open.draft.excludedNames).containsExactly(removed.name)
            assertThat(state.toast?.message).isEqualTo(AppMessage.ItemRemoved(removed.name))

            viewModel.onToastAction(state.toast!!.id)
            advanceUntilIdle()

            assertThat(proposal.items[1].item).isEqualTo(removed)
            assertThat(open.draft.excludedNames).isEmpty()
            assertThat(saved()).isEqualTo(open.draft)
            assertThat(memory.top(10)).isEmpty()
        }

    @Test
    fun `a removed item stays out when the planner refines`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            val removed = proposal.items[1].item
            plan.onPlannerRemoveItem(removed.id)
            plan.onPlannerInstructionChange("più riso")
            plan.onPlannerSubmit()
            advanceUntilIdle()

            assertThat(requests.last().excludedNames).containsExactly(removed.name)
            assertThat(proposal.items.map { it.item.name }).doesNotContain(removed.name)
        }

    @Test
    fun `saving keeps the plan among the usuals and the sheet open`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            plan.onPlannerSaveAsPreset()
            advanceUntilIdle()

            val preset = presets.presets.first().single()
            assertThat(preset.name).isEqualTo(proposal.title)
            assertThat(preset.photo).isNull()
            assertThat(preset.items.map { it.name }).isEqualTo(proposal.items.map { it.item.name })
            assertThat(state.isPlanSaved).isTrue()
            assertThat(state.overlay).isInstanceOf(DayOverlay.MealPlanner::class.java)
        }

    @Test
    fun `logging writes a ready meal without the photo, drops the draft, and undo brings the draft back`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            plan.onPlannerOpenCamera()
            viewModel.onPhotoTaken("file:///fridge.webp")
            val planned = open.draft
            val expected = proposal

            plan.onPlannerLogMeal()
            advanceUntilIdle()

            val meal = diary.meals(today).first().single()
            assertThat(meal.status).isEqualTo(MealStatus.READY)
            assertThat(meal.title).isEqualTo(expected.title)
            assertThat(meal.photo).isNull()
            assertThat(meal.time).isEqualTo(LocalTime.of(13, 0))
            assertThat(meal.items.map { it.grams }).isEqualTo(expected.items.map { it.item.grams })
            assertThat(state.overlay).isEqualTo(DayOverlay.None(selectedMealId = meal.id))
            assertThat(saved()).isNull()
            assertThat(deleted).containsExactly("file:///fridge.webp")
            assertThat(memory.top(10)).isEmpty()
            assertThat(state.toast?.action).isEqualTo(ToastAction.UNDO)

            viewModel.onToastAction(state.toast!!.id)
            advanceUntilIdle()

            assertThat(diary.meals(today).first()).isEmpty()
            assertThat(saved()).isEqualTo(planned)
        }

    @Test
    fun `starting over drops the draft and the photo`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            plan.onPlannerOpenCamera()
            viewModel.onPhotoTaken("file:///fridge.webp")

            plan.onPlannerReset()
            advanceUntilIdle()

            assertThat(open.draft.proposal).isNull()
            assertThat(open.draft.history).isEmpty()
            assertThat(open.photoUri).isNull()
            assertThat(saved()).isNull()
            assertThat(deleted).containsExactly("file:///fridge.webp")
        }

    @Test
    fun `the camera's photo comes back to the planner, and closing the camera keeps the words`() =
        runTest(dispatcher) {
            subscribe()
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            plan.onPlannerInstructionChange("cena leggera")

            plan.onPlannerOpenCamera()
            advanceUntilIdle()
            val camera = state.overlay as DayOverlay.Camera
            assertThat(camera.target).isInstanceOf(CameraTarget.Planner::class.java)

            viewModel.onDismissSheet()
            advanceUntilIdle()
            assertThat(open.instruction).isEqualTo("cena leggera")

            plan.onPlannerOpenCamera()
            viewModel.onPhotoTaken("file:///first.webp")
            plan.onPlannerOpenCamera()
            viewModel.onPhotoTaken("file:///second.webp")
            advanceUntilIdle()

            assertThat(open.photoUri).isEqualTo("file:///second.webp")
            assertThat(open.instruction).isEqualTo("cena leggera")
            assertThat(deleted).containsExactly("file:///first.webp")
            assertThat(state.draftPhoto).isNull()
        }

    @Test
    fun `a barcode scanned for the planner waits for the next turn instead of being logged`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            plan.onPlannerOpenCamera()

            scanGranola(viewModel)

            val scanned = open.draft.scannedProducts.single()
            assertThat(scanned.barcode).isEqualTo("8001")
            assertThat(scanned.pinned).isFalse()
            assertThat(scanned.item.grams).isEqualTo(40.0)
            assertThat(saved()?.scannedProducts).containsExactly(scanned)
            assertThat(diary.meals(today).first()).isEmpty()
            assertThat(memory.top(10)).isEmpty()
            assertThat(open.canSubmit).isTrue()

            plan.onPlannerToggleScannedPin("8001")
            plan.onPlannerSubmit()
            advanceUntilIdle()

            assertThat(
                requests
                    .last()
                    .scannedProducts
                    .single()
                    .pinned,
            ).isTrue()
            assertThat(open.draft.scannedProducts).isEmpty()
        }

    @Test
    fun `a scanned product can be let go before it is sent`() =
        runTest(dispatcher) {
            subscribe()
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            plan.onPlannerOpenCamera()
            scanGranola(viewModel)

            plan.onPlannerRemoveScannedProduct("8001")
            advanceUntilIdle()

            assertThat(open.draft.scannedProducts).isEmpty()
            assertThat(saved()?.scannedProducts).isEmpty()
        }

    @Test
    fun `closing the planner keeps the draft, drops the unsent photo and stops a turn`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            val planned = open.draft
            plan.onPlannerOpenCamera()
            viewModel.onPhotoTaken("file:///fridge.webp")
            gate = CompletableDeferred()
            plan.onPlannerInstructionChange("più tofu")
            plan.onPlannerSubmit()
            runCurrent()

            viewModel.onDismissSheet()
            gate.complete(Unit)
            advanceUntilIdle()

            assertThat(state.overlay).isEqualTo(DayOverlay.None())
            assertThat(saved()).isEqualTo(planned)
            assertThat(deleted).containsExactly("file:///fridge.webp")
            assertThat(state.plannerEntry).isEqualTo(PlannerEntry.Draft(planned.proposal!!.totals.kcal))
        }

    @Test
    fun `dictation writes into the planner's words`() =
        runTest(dispatcher) {
            subscribe()
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            plan.onPlannerInstructionChange("cena")
            spoken = listOf(DictationEvent.Final("con ceci"))

            plan.onPlannerDictate()
            advanceUntilIdle()

            assertThat(open.instruction).isEqualTo("cena con ceci")
            assertThat(state.draft).isEmpty()
            assertThat(state.composer).isEqualTo(ComposerState.Idle)
        }

    @Test
    fun `the closer leads to the planner`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onOpenMacroCloser()
            advanceUntilIdle()
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            assertThat(state.overlay).isInstanceOf(DayOverlay.MealPlanner::class.java)
        }

    @Test
    fun `recalculate keeps pending scanned products and does not add an empty turn to history`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            val historyBefore = open.draft.history
            plan.onPlannerOpenCamera()
            scanGranola(viewModel)
            plan.onPlannerTargetModeChange(MealPlanTargetMode.CUSTOM)
            plan.onPlannerCustomFieldChange(PlannerTargetField.KCAL, "550")
            advanceUntilIdle()

            plan.onPlannerRecalculate()
            advanceUntilIdle()

            assertThat(requests.last().scannedProducts).isEmpty()
            assertThat(open.draft.scannedProducts.map { it.barcode }).containsExactly("8001")
            assertThat(open.draft.history).isEqualTo(historyBefore)
        }

    @Test
    fun `rescanning a previously excluded product clears it from exclusions`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()
            val name = granola.food.nameIt ?: granola.food.nameEn
            drafts.save(open.draft.copy(excludedNames = listOf(name)))
            viewModel.onDismissSheet()
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            assertThat(open.draft.excludedNames).containsExactly(name)

            plan.onPlannerOpenCamera()
            scanGranola(viewModel)

            assertThat(open.draft.excludedNames).isEmpty()
            assertThat(open.draft.scannedProducts.map { it.barcode }).containsExactly("8001")
        }

    @Test
    fun `rapid save as preset does not duplicate presets`() =
        runTest(dispatcher) {
            subscribe()
            openPlanned()

            plan.onPlannerSaveAsPreset()
            plan.onPlannerSaveAsPreset()
            advanceUntilIdle()

            assertThat(presets.presets.first()).hasSize(1)
        }

    @Test
    fun `tapping open while planner is already open preserves typed text and photo`() =
        runTest(dispatcher) {
            subscribe()
            plan.onOpenMealPlanner()
            advanceUntilIdle()
            plan.onPlannerInstructionChange("tofu e riso")
            plan.onPlannerOpenCamera()
            viewModel.onPhotoTaken("file:///fridge.webp")

            plan.onOpenMealPlanner()
            advanceUntilIdle()

            assertThat(open.instruction).isEqualTo("tofu e riso")
            assertThat(open.photoUri).isEqualTo("file:///fridge.webp")
            assertThat(deleted).isEmpty()
        }
}

private val granola =
    BrandedProduct(
        FoodCandidate(
            "off_8001",
            "Granola",
            "Granola",
            "Test",
            WeightState.AS_SERVED,
            Nutrients(450.0, 10.0, 60.0, 18.0),
            null,
            DietClass.PLANT,
            NutritionSource.OFF,
        ),
        servingGrams = 40.0,
    )

@OptIn(ExperimentalCoroutinesApi::class)
private fun TestScope.scanGranola(viewModel: DayViewModel) {
    viewModel.onBarcode("8001")
    advanceUntilIdle()
    assertThat(viewModel.state.value.overlay).isInstanceOf(DayOverlay.FoodEditor::class.java)
    viewModel.timeline.onCommitFoodEditor(40.0, null)
    advanceUntilIdle()
}
