package dev.antomanc.kateki.ui.screenshots

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.diary.DayActions
import dev.antomanc.kateki.ui.diary.DayLinks
import dev.antomanc.kateki.ui.diary.DayOverlay
import dev.antomanc.kateki.ui.diary.DayScreen
import dev.antomanc.kateki.ui.diary.PlateEntry
import dev.antomanc.kateki.ui.diary.TimelineActions
import dev.antomanc.kateki.ui.diary.selectionRows
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime

private const val COMPACT = "it-w360dp-h800dp-xxhdpi"
private const val UNFOLDED = "it-w720dp-h840dp-xhdpi"

/** Golden images for full-screen Quick-Add (0-token DB + plate) and timeline multi-select mode. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TimelineQuickAddScreenshotTest : ScreenshotHarness() {
    private fun glass() =
        state {
            val milk =
                MealItem(
                    0,
                    "milk",
                    "Latte parzialmente scremato",
                    206.0,
                    Nutrients(46.0, 3.4, 5.0, 1.5),
                    WeightState.AS_SERVED,
                    NutritionSource.USDA,
                )
            copy(
                draft = "un bicchiere di latte",
                localResults =
                    persistentListOf(
                        milk,
                        milk.copy(foodKey = "whole", name = "Latte intero", per100g = Nutrients(64.0, 3.3, 5.0, 3.6)),
                        milk.copy(foodKey = "soy", name = "Bevanda di soia", grams = 200.0, per100g = Nutrients(39.0, 3.0, 2.0, 2.0)),
                        milk.copy(foodKey = "skim", name = "Latte scremato", per100g = Nutrients(35.0, 3.5, 5.0, 0.2)),
                    ),
                overlay = DayOverlay.QuickAdd(LocalTime.NOON),
            )
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun glass360Washi() = capture("glass_360", dark = false, glass())

    @Test
    @Config(qualifiers = COMPACT)
    fun glass360Sumi() = capture("glass_360", dark = true, glass())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun glass720Washi() = capture("glass_720", dark = false, glass())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun glass720Sumi() = capture("glass_720", dark = true, glass())

    private fun review() =
        state {
            val proposal = demo.first { it.clarification != null }
            copy(
                overlay =
                    DayOverlay.QuickAdd(
                        LocalTime.NOON,
                        plate = proposal.items.map { PlateEntry(it.id, it, proposal) }.toImmutableList(),
                        focusInput = false,
                        reviewId = proposal.id,
                    ),
            )
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun reviewWashi() = capture("review_360", false, review())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun reviewSumi() = capture("review_720", true, review())

    private val quickAddLegumes =
        state {
            val chickpeas =
                MealItem(
                    id = 501,
                    name = "Ceci cotti",
                    grams = 150.0,
                    per100g = Nutrients(164.0, 8.9, 27.4, 2.6),
                    source = NutritionSource.CURATED,
                    weightState = WeightState.COOKED,
                    foodKey = "curated_chickpeas",
                )
            val lentils =
                MealItem(
                    id = 502,
                    name = "Lenticchie cotte",
                    grams = 150.0,
                    per100g = Nutrients(116.0, 9.0, 20.1, 0.4),
                    source = NutritionSource.USDA,
                    weightState = WeightState.COOKED,
                    foodKey = "usda_lentils",
                )
            val beans =
                MealItem(
                    id = 503,
                    name = "Fagioli cannellini cotti",
                    grams = 150.0,
                    per100g = Nutrients(127.0, 8.7, 22.8, 0.5),
                    source = NutritionSource.CREA,
                    weightState = WeightState.COOKED,
                    foodKey = "crea_cannellini",
                )
            copy(
                draft = "150 grammi di legumi",
                localResults = persistentListOf(chickpeas, lentils, beans),
                overlay =
                    DayOverlay.QuickAdd(
                        targetTime = LocalTime.of(20, 0),
                        plate = persistentListOf(PlateEntry(1L, chickpeas)),
                    ),
            )
        }

    private val breakfast =
        state(
            listOf(
                "Arancia" to Nutrients(47.0, 0.9, 11.8, 0.1),
                "Pane integrale" to Nutrients(247.0, 13.0, 41.0, 3.4),
                "Uovo" to Nutrients(143.0, 12.6, 0.7, 9.5),
                "Mela" to Nutrients(52.0, 0.3, 13.8, 0.2),
            ).mapIndexed { index, (name, nutrients) ->
                val item =
                    demo
                        .first()
                        .items
                        .first()
                        .copy(id = index.toLong(), name = name, grams = 100.0, per100g = nutrients, foodKey = "sample_$index")
                Meal(
                    id = index + 10L,
                    time = if (index < 3) LocalTime.of(8, 38) else LocalTime.of(10, 0),
                    title = name,
                    state = MealState.Ready(listOf(item)),
                    groupId = if (index < 3) "breakfast" else null,
                )
            },
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun timelineHoursLight() = capture("timeline_hours_360", false, breakfast)

    @Test
    @Config(qualifiers = COMPACT)
    fun timelineHoursDark() = capture("timeline_hours_360", true, breakfast)

    @Test
    @Config(qualifiers = COMPACT)
    fun freeHourAndSittingHaveDifferentTargets() {
        val requests = mutableListOf<Pair<LocalTime, Long?>>()
        val actions =
            object : DayActions by NoActions {
                override val timeline =
                    object : TimelineActions by NoActions.timeline {
                        override fun onOpenQuickAdd(targetTime: LocalTime, focusInput: Boolean, anchorId: Long?) {
                            requests.add(targetTime to anchorId)
                        }
                    }
            }
        compose.setContent {
            KatekiTheme(dark = false) { DayScreen(breakfast, actions, DayLinks(openSettings = {}), camera = {}) }
        }
        compose.onNodeWithTag("ledger_add_10").performClick()
        compose.onNodeWithTag("free_hour_9").performScrollTo().performClick()
        compose.runOnIdle { assertThat(requests).containsExactly(LocalTime.of(8, 38) to 10L, LocalTime.of(9, 0) to null).inOrder() }
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun newSearchShowsFirstResultEvenWhenPreviousAnchorIsStillPresent() {
        val food = quickAddLegumes.localResults.first()
        val foods = List(24) { food.copy(foodKey = "food_$it") }.toImmutableList()
        val current = androidx.compose.runtime.mutableStateOf(quickAddLegumes.copy(draft = "leg", localResults = foods))
        compose.setContent {
            KatekiTheme(dark = false) { DayScreen(current.value, NoActions, DayLinks(openSettings = {}), camera = {}) }
        }
        val first = compose.onNodeWithTag("local_match_0")
        val top = first.getBoundsInRoot().top
        compose.onNodeWithTag("quick_add_results").performScrollToIndex(12)
        first.assertDoesNotExist()
        compose.runOnIdle { current.value = current.value.copy(draft = "legumi", searchingFoods = true) }
        compose.runOnIdle { current.value = current.value.copy(searchingFoods = false, localResults = foods.reversed().toImmutableList()) }
        assertThat(first.assertIsDisplayed().getBoundsInRoot().top).isEqualTo(top)
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun resultOpensQuantityUnlessTheQueryAlreadySpecifiesIt() {
        var opened: MealItem? = null
        var staged: MealItem? = null
        val current = androidx.compose.runtime.mutableStateOf(quickAddLegumes.copy(draft = "legumi"))
        val actions =
            object : DayActions by NoActions {
                override val timeline =
                    object : TimelineActions by NoActions.timeline {
                        override fun onOpenQuickAddFoodEditor(item: MealItem, plateEntryId: Long?) {
                            opened = item
                        }

                        override fun onQuickAddStageItem(item: MealItem) {
                            staged = item
                        }
                    }
            }
        compose.setContent {
            KatekiTheme(dark = false) { DayScreen(current.value, actions, DayLinks(openSettings = {}), camera = {}) }
        }
        compose.onNodeWithTag("local_match_0").performClick()
        compose.runOnIdle {
            assertThat(opened).isEqualTo(quickAddLegumes.localResults.first())
            assertThat(staged).isNull()
            opened = null
            current.value = quickAddLegumes
        }
        compose.onNodeWithTag("local_match_0").performClick()
        compose.runOnIdle {
            assertThat(opened).isNull()
            assertThat(staged?.grams).isEqualTo(150.0)
        }
    }

    private val estimating =
        state {
            copy(
                draft = "Riso con zucchine, tofu e sesamo",
                overlay = DayOverlay.QuickAdd(LocalTime.NOON, focusInput = false, estimateRequest = 5L),
            )
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun estimatingLight() = capture("estimating_360", dark = false, estimating)

    @Test
    @Config(qualifiers = COMPACT)
    fun estimatingDark() = capture("estimating_360", dark = true, estimating)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun estimatingWide() = capture("estimating_720", dark = true, estimating)

    private val waitingWithPlate =
        estimating.copy(
            overlay = (estimating.overlay as DayOverlay.QuickAdd).copy(plate = (quickAddLegumes.overlay as DayOverlay.QuickAdd).plate),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun waitingWithPlateLight() = capture("estimating_plate_360", dark = false, waitingWithPlate)

    @Test
    @Config(qualifiers = COMPACT)
    fun emptyFilter() =
        capture(
            "empty_filter_360",
            dark = false,
            state {
                copy(
                    draft = "2 arance",
                    overlay = DayOverlay.QuickAdd(LocalTime.NOON, focusInput = false, stateFilter = WeightState.COOKED),
                )
            },
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun pendingPlateStaysVisibleButCannotCommit() {
        var cancelled = false
        val actions =
            object : DayActions by NoActions {
                override fun onCancelEstimate() {
                    cancelled = true
                }
            }
        compose.setContent {
            KatekiTheme(dark = false) {
                DayScreen(waitingWithPlate, actions, DayLinks(openSettings = {}), camera = {})
            }
        }
        compose.onNodeWithTag("estimate_skeleton").assertIsDisplayed()
        compose.onNodeWithTag("quick_add_plate_commit").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("cancel_estimate").performClick()
        compose.runOnIdle { assertThat(cancelled).isTrue() }
    }

    private val timelineSelecting = state { copy(selectedRows = (demo[1].selectionRows() + demo[2].selectionRows()).toImmutableSet()) }

    @Test
    @Config(qualifiers = COMPACT)
    fun quickAddLegumesWashi() = capture("quick_add_legumes_360", dark = false, quickAddLegumes)

    @Test
    @Config(qualifiers = COMPACT)
    fun quickAddLegumesSumi() = capture("quick_add_legumes_360", dark = true, quickAddLegumes)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun quickAddLegumes720Washi() = capture("quick_add_legumes_720", dark = false, quickAddLegumes)

    @Test
    @Config(qualifiers = COMPACT)
    fun timelineSelectWashi() = capture("timeline_select_360", dark = false, timelineSelecting)

    @Test
    @Config(qualifiers = COMPACT)
    fun timelineSelectSumi() = capture("timeline_select_360", dark = true, timelineSelecting)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun quickAddLegumes720Sumi() = capture("quick_add_legumes_720", dark = true, quickAddLegumes)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun timelineSelect720Washi() = capture("timeline_select_720", dark = false, timelineSelecting)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun timelineSelect720Sumi() = capture("timeline_select_720", dark = true, timelineSelecting)

    private val history =
        state {
            copy(
                recentFoods = persistentListOf(demo[0].items.first(), demo[1].items.first(), demo[2].items.first()),
                overlay = DayOverlay.QuickAdd(LocalTime.NOON, focusInput = false, anchorId = demo.first().id),
            )
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun historyWashi() = capture("history_360", dark = false, history)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun historySumi() = capture("history_720", dark = true, history)

    @Test
    @Config(qualifiers = COMPACT)
    fun orangeCount() =
        capture(
            "orange_count_360",
            dark = false,
            state {
                copy(
                    draft = "2 arance",
                    overlay = DayOverlay.QuickAdd(LocalTime.NOON),
                    localResults =
                        persistentListOf(
                            MealItem(
                                5,
                                "usda_169097",
                                "Arancia",
                                262.0,
                                Nutrients(47.0, 0.9, 11.8, 0.1),
                                WeightState.RAW,
                                NutritionSource.USDA,
                            ),
                        ),
                )
            },
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun editQuantity() =
        capture(
            "quantity_360",
            timelineKey = "free_15",
            dark = true,
            state =
                state {
                    val meal = demo.last()
                    copy(
                        date = today.plusDays(1),
                        inlineGramEdit =
                            dev.antomanc.kateki.ui.diary
                                .InlineGramEdit(meal.id, meal.items.first().id),
                    )
                },
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun foodEditorSumi() =
        capture(
            "food_editor_360",
            dark = true,
            state =
                state {
                    val meal = demo.first { it.items.size > 1 }
                    val item = meal.items.first()
                    copy(
                        overlay =
                            DayOverlay.FoodEditor(
                                dev.antomanc.kateki.ui.diary.FoodEditorMode
                                    .EditLogged(meal.id, item.id, "m:${meal.id}"),
                            ),
                    )
                },
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun foodEditorWashi() =
        capture(
            "food_editor_360",
            dark = false,
            state =
                state {
                    val meal = demo.first { it.items.size > 1 }
                    val item = meal.items.first()
                    copy(
                        overlay =
                            DayOverlay.FoodEditor(
                                dev.antomanc.kateki.ui.diary.FoodEditorMode
                                    .EditLogged(meal.id, item.id, "m:${meal.id}"),
                            ),
                    )
                },
        )
}
