package dev.antomanc.kateki.ui.screenshots

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.fake.FakeFoods
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanDraft
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealPlanTarget
import dev.antomanc.kateki.core.model.MealPlanTurn
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PlannedBarcodeProduct
import dev.antomanc.kateki.core.model.PlannedIngredient
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.diary.ComposerState
import dev.antomanc.kateki.ui.diary.DayActions
import dev.antomanc.kateki.ui.diary.DayLinks
import dev.antomanc.kateki.ui.diary.DayOverlay
import dev.antomanc.kateki.ui.diary.DayScreen
import dev.antomanc.kateki.ui.diary.MealPlannerStatus
import dev.antomanc.kateki.ui.diary.PlannerActions
import dev.antomanc.kateki.ui.diary.PlannerEntry
import dev.antomanc.kateki.ui.theme.KatekiTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val COMPACT = "it-w360dp-h800dp-xxhdpi"
private const val UNFOLDED = "it-w720dp-h840dp-xhdpi"

/**
 * Goldens of "Programma pasto" over the demo day: the planner before its first turn with a scanned
 * pack waiting, a plan with its note, a locked ingredient and what it leaves of the day, a custom
 * target that left the plan out of date, a turn with the AI and one that failed, and the hero's
 * entry once a draft exists.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MealPlannerScreenshotTest : ScreenshotHarness() {
    private val todayKey = today.toString()

    private fun food(
        key: String,
        grams: Double,
    ) = FakeFoods.item(key, grams, ids, Language.IT)

    private val granola =
        PlannedBarcodeProduct(
            barcode = "8001234567890",
            item =
                MealItem(
                    ids.next(),
                    "off_8001234567890",
                    "Granola croccante ai frutti rossi",
                    40.0,
                    Nutrients(452.0, 9.1, 63.0, 17.0),
                    WeightState.AS_SERVED,
                    NutritionSource.OFF,
                ),
        )

    private val proposal =
        MealPlanProposal(
            title = "Bowl di tofu, riso e zucchine",
            items =
                listOf(
                    PlannedIngredient(food("tofu", 150.0).copy(source = NutritionSource.CURATED), pinned = true),
                    // The planner doses grains raw, as they go into the pot.
                    PlannedIngredient(food("rice", 55.0).copy(weightState = WeightState.RAW, per100g = Nutrients(356.0, 7.5, 78.0, 0.9))),
                    PlannedIngredient(food("zucchini", 200.0)),
                    PlannedIngredient(food("olive_oil", 8.0)),
                ),
            note = "Il tofu resta a 150 g come hai chiesto; riso e olio dosati per chiudere le proteine della giornata.",
        )

    private fun inputState() =
        state {
            val draft = MealPlanDraft(todayKey, MealPlanTarget.RemainingToday, scannedProducts = listOf(granola))
            copy(overlay = DayOverlay.MealPlanner(draft, instruction = "Ho ceci, spinaci e pane integrale"))
        }

    private fun readyState() =
        state {
            val draft =
                MealPlanDraft(
                    todayKey,
                    MealPlanTarget.RemainingToday,
                    history = listOf(MealPlanTurn("tofu e riso, 150 g di tofu", assistantNote = proposal.note)),
                    proposal = proposal,
                )
            copy(overlay = DayOverlay.MealPlanner(draft))
        }

    private fun customState() =
        state {
            val draft =
                MealPlanDraft(
                    todayKey,
                    MealPlanTarget.Custom(kcal = 650, protein = 40),
                    proposal = proposal,
                    plannedTarget = MealPlanTarget.RemainingToday,
                )
            copy(overlay = DayOverlay.MealPlanner(draft, customKcal = "650", customProtein = "40"))
        }

    private fun planningState() =
        state {
            val draft = MealPlanDraft(todayKey, MealPlanTarget.Free)
            copy(overlay = DayOverlay.MealPlanner(draft, instruction = "cena leggera, niente olio", status = MealPlannerStatus.Planning))
        }

    private fun errorState() =
        state {
            val draft = MealPlanDraft(todayKey, MealPlanTarget.Free)
            copy(
                overlay =
                    DayOverlay.MealPlanner(
                        draft,
                        instruction = "cena leggera",
                        status = MealPlannerStatus.Error(EstimationErrorReason.NOT_CONFIGURED),
                    ),
            )
        }

    private fun draftEntryState() = state { copy(plannerEntry = PlannerEntry.Draft(proposal.totals.kcal)) }

    @Test
    @Config(qualifiers = COMPACT)
    fun `planner anchors survive slow replies and IME send respects dictation`() {
        var sent = 0
        val plannerActions =
            object : PlannerActions by NoActions.planner {
                override fun onPlannerSubmit() {
                    sent++
                }
            }
        val actions =
            object : DayActions by NoActions {
                override val planner = plannerActions
            }
        var day by mutableStateOf(errorState())
        compose.setContent {
            KatekiTheme(dark = false) {
                DayScreen(day, actions, DayLinks(openSettings = {}), camera = {})
            }
        }
        val field = compose.onNodeWithTag("planner_field")
        val send = compose.onNodeWithTag("planner_send")
        val target = compose.onNodeWithTag("planner_target")
        val initial = target.getBoundsInRoot()
        val trailing = send.getBoundsInRoot()
        val width = field.getBoundsInRoot().right
        compose.mainClock.autoAdvance = false
        field.performClick()
        day = day.copy(composer = ComposerState.Dictating("cena leggera"))
        compose.mainClock.advanceTimeBy(48)
        send.assertIsNotEnabled()
        field.performImeAction()
        compose.runOnIdle { assertThat(sent).isEqualTo(0) }
        val error = errorState()
        for (next in listOf(planningState(), error, readyState())) {
            day = next
            compose.mainClock.advanceTimeBy(64)
            assertThat(target.getBoundsInRoot()).isEqualTo(initial)
            assertThat(send.getBoundsInRoot()).isEqualTo(trailing)
            assertThat(field.getBoundsInRoot().right).isEqualTo(width)
            if (next == error) {
                send.assertIsEnabled().performClick()
            } else {
                send.assertIsNotEnabled()
            }
        }
        compose.runOnIdle { assertThat(sent).isEqualTo(1) }
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun inputWashi() = capture("planner_input_360", dark = false, inputState())

    @Test
    @Config(qualifiers = COMPACT)
    fun inputSumi() = capture("planner_input_360", dark = true, inputState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun input720Washi() = capture("planner_input_720", dark = false, inputState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun input720Sumi() = capture("planner_input_720", dark = true, inputState())

    @Test
    @Config(qualifiers = COMPACT)
    fun readyWashi() = capture("planner_ready_360", dark = false, readyState())

    @Test
    @Config(qualifiers = COMPACT)
    fun readySumi() = capture("planner_ready_360", dark = true, readyState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun ready720Washi() = capture("planner_ready_720", dark = false, readyState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun ready720Sumi() = capture("planner_ready_720", dark = true, readyState())

    @Test
    @Config(qualifiers = COMPACT)
    fun customWashi() = capture("planner_custom_360", dark = false, customState())

    @Test
    @Config(qualifiers = COMPACT)
    fun customSumi() = capture("planner_custom_360", dark = true, customState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun custom720Washi() = capture("planner_custom_720", dark = false, customState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun custom720Sumi() = capture("planner_custom_720", dark = true, customState())

    @Test
    @Config(qualifiers = COMPACT)
    fun previewFit() = capture("planner_fit_360", dark = false, customState(), clickTag = "planner_fit")

    @Test
    @Config(qualifiers = UNFOLDED)
    fun previewFit720Sumi() = capture("planner_fit_720", dark = true, customState(), clickTag = "planner_fit")

    @Test
    @Config(qualifiers = COMPACT)
    fun planningWashi() = capture("planner_planning_360", dark = false, planningState())

    @Test
    @Config(qualifiers = COMPACT)
    fun errorWashi() = capture("planner_error_360", dark = false, errorState())

    @Test
    @Config(qualifiers = COMPACT)
    fun draftEntryWashi() = capture("planner_entry_draft_360", dark = false, draftEntryState())
}
