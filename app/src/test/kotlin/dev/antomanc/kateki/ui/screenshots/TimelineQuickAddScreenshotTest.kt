package dev.antomanc.kateki.ui.screenshots

import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.diary.DayOverlay
import dev.antomanc.kateki.ui.diary.PlateEntry
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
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

    private val timelineSelecting = state { copy(selectedMealIds = persistentSetOf(demo[1].id, demo[2].id)) }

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
            dark = true,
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
}
