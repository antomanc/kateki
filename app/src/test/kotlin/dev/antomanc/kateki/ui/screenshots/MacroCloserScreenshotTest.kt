package dev.antomanc.kateki.ui.screenshots

import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.MacroCloser
import dev.antomanc.kateki.core.model.MacroFocus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.diary.CloserSuggestions
import dev.antomanc.kateki.ui.diary.DayOverlay
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val COMPACT = "it-w360dp-h800dp-xxhdpi"
private const val UNFOLDED = "it-w720dp-h840dp-xhdpi"

/**
 * Goldens of the macro closer over the demo day: vegan protein suggestions ranked from the
 * usuals and a handful of curated staples, and the quiet hint once nothing is left to close.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MacroCloserScreenshotTest : ScreenshotHarness() {
    private fun staple(
        id: String,
        nameIt: String,
        nutrients: Nutrients,
        source: NutritionSource = NutritionSource.CURATED,
    ) = FoodCandidate(id, nameIt, nameIt, "Test", WeightState.AS_SERVED, nutrients, null, DietClass.PLANT, source)

    private val staples =
        listOf(
            staple("cur_seitan", "Seitan", Nutrients(141.0, 24.7, 4.0, 1.9)),
            staple("cur_pea_protein", "Proteine di piselli in polvere", Nutrients(370.0, 77.8, 3.0, 6.0)),
            staple("cur_tofu_plain", "Tofu al naturale, compatto", Nutrients(144.0, 17.3, 2.8, 8.7)),
            staple("cur_tempeh", "Tempeh", Nutrients(192.0, 20.3, 7.6, 10.8)),
            staple("cur_edamame", "Edamame", Nutrients(121.0, 11.9, 8.9, 5.2)),
            staple("cur_lentils_cooked", "Lenticchie lessate", Nutrients(116.0, 9.0, 20.1, 0.4)),
            staple("usda_172429", "Piselli spezzati lessati", Nutrients(118.0, 8.3, 21.1, 0.4), NutritionSource.USDA),
        )

    /** The demo usuals are plant foods, as the nutrition core would say. */
    private fun plantDiets(presets: List<Preset>) = presets.flatMap { preset -> preset.items.map { it.foodKey to DietClass.PLANT } }.toMap()

    private fun closerState(focus: MacroFocus? = null) =
        state {
            val chosen = focus ?: MacroCloser.defaultFocus(summary)
            val suggestions =
                MacroCloser.suggest(
                    summary,
                    chosen,
                    DietaryProfile.VEGAN,
                    presets,
                    emptyList(),
                    staples,
                    plantDiets(presets),
                    italian = true,
                )
            copy(overlay = DayOverlay.MacroCloser(chosen, CloserSuggestions.Ready(suggestions.toImmutableList())))
        }

    /** The demo day with a late dinner on top: under 50 kcal left. */
    private fun closedState() =
        state {
            val full = summary.copy(remainingKcal = 30, consumed = summary.consumed.copy(kcal = DemoTargets.kcal - 30))
            copy(summary = full, overlay = DayOverlay.MacroCloser(MacroFocus.PROTEIN, CloserSuggestions.Ready(persistentListOf())))
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun closerWashi() = capture("macro_closer_360", dark = false, closerState())

    @Test
    @Config(qualifiers = COMPACT)
    fun closerSumi() = capture("macro_closer_360", dark = true, closerState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun closer720Washi() = capture("macro_closer_720", dark = false, closerState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun closer720Sumi() = capture("macro_closer_720", dark = true, closerState())

    @Test
    @Config(qualifiers = COMPACT)
    fun closerCarbsWashi() = capture("macro_closer_carbs_360", dark = false, closerState(MacroFocus.CARBS))

    @Test
    @Config(qualifiers = COMPACT)
    fun closerClosedWashi() = capture("macro_closer_closed_360", dark = false, closedState())

    @Test
    @Config(qualifiers = COMPACT)
    fun closerClosedSumi() = capture("macro_closer_closed_360", dark = true, closedState())
}
