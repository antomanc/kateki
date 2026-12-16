package dev.antomanc.kateki.ui.diary

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.screenshots.NoActions
import dev.antomanc.kateki.ui.screenshots.ScreenshotHarness
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "it-w360dp-h800dp-xxhdpi")
class DiaryPortionsTest : ScreenshotHarness() {
    @Test
    fun prepListTotalsOnlyTheSameFoodInTheSameState() {
        val rice = pasta.items.first().copy(name = "Riso", grams = 25.25, weightState = WeightState.RAW)
        val cooked = rice.copy(grams = 120.0, weightState = WeightState.COOKED)
        val list = prepList(listOf(rice, cooked, rice), Formats(Locale.ITALY), "crudo", "cotto")
        assertThat(list).isEqualTo("50,5 g · Riso (crudo)\n120 g · Riso (cotto)")
    }

    @Test
    fun scaleAddsToTheBowlUntilTareAndNeverChangesTheLog() {
        val state = state(listOf(pasta)) { copy(date = today.plusDays(1)) }
        compose.setContent {
            KatekiTheme(dark = false) { DayScreen(state, NoActions, DayLinks({}), camera = {}) }
        }
        compose.onNodeWithTag("scale_open").performClick()
        val target = compose.onNodeWithTag("scale_target", useUnmergedTree = true)
        target.assertTextEquals("195 g")
        compose.onNodeWithTag("scale_next").performClick()
        target.assertTextEquals("205 g")
        compose.onNodeWithTag("scale_back").performClick()
        target.assertTextEquals("195 g")
        compose.onNodeWithTag("scale_next").performClick()
        compose.onNodeWithTag("scale_tare").performClick()
        target.assertTextEquals("10 g")
        compose.onNodeWithTag("scale_next").performClick()
        target.assertTextEquals("20 g")
        compose.onNodeWithTag("scale_next").performClick()
        compose.onNodeWithTag("scale_session").assertDoesNotExist()
        assertThat(pasta.items.map { it.grams }).containsExactly(195.0, 10.0, 10.0)
    }

    @Test
    fun shortPeerTitlesAreEvenlySpacedWithOrWithoutPhotos() {
        val titles = listOf("Pane", "Pasta", "Mela")
        val meals =
            titles.mapIndexed { index, title ->
                pasta.copy(id = index.toLong(), title = title, groupId = "lunch", photo = if (index == 1) pasta.photo else null)
            }
        val state = state(meals)
        compose.setContent {
            KatekiTheme(dark = false) {
                DayScreen(state, NoActions, DayLinks({}), camera = {})
            }
        }
        val distances =
            titles
                .map {
                    compose
                        .onNodeWithText(it, useUnmergedTree = true)
                        .getUnclippedBoundsInRoot()
                        .top.value
                }.zipWithNext { a, b -> b - a }
        check(abs(distances.first() - distances.last()) < 1f) { "Title spacing in dp: $distances" }
    }

    @Test
    fun timelineDensityControlsInlineIngredientsAndGramChipStartsInlineEdit() {
        var opened: Pair<Long, Long?>? = null
        var inlineEdited: Pair<Long, Long>? = null
        val actions =
            object : DayActions by NoActions {
                override fun onMealClick(mealId: Long, itemId: Long?) {
                    opened = mealId to itemId
                }

                override val timeline: TimelineActions =
                    object : TimelineActions by NoActions.timeline {
                        override fun onStartInlineGramEdit(mealId: Long, itemId: Long) {
                            inlineEdited = mealId to itemId
                        }
                    }
            }
        var currentState by mutableStateOf(state(listOf(pasta)))
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                KatekiTheme(dark = false) { DayScreen(currentState, actions, DayLinks({}), camera = {}) }
            }
        }
        // Default COMPACT keeps today calm (no inline ingredients); tapping the meal opens MealSheet.
        compose.onNodeWithText("195 g").assertDoesNotExist()
        compose.onNodeWithTag("timeline_meal_${pasta.id}").performClick()
        assertThat(opened).isEqualTo(pasta.id to null)

        // Expanded mode (WITH_MACROS) or future pre-logged days unfold ingredients with 1-tap inline gram editing.
        currentState =
            state(listOf(pasta)) {
                copy(
                    settings =
                        settings.copy(
                            diaryDisplay =
                                settings.diaryDisplay.copy(
                                    density = dev.antomanc.kateki.core.model.TimelineDensity.WITH_MACROS,
                                ),
                        ),
                )
            }
        compose.onNodeWithText("195 g").assertIsDisplayed().performClick()
        assertThat(inlineEdited).isEqualTo(pasta.id to pasta.items.first().id)

        compose.onNodeWithTag("diary_ingredient_${pasta.id}_${pasta.items.first().id}").performClick()
        assertThat(opened).isEqualTo(pasta.id to pasta.items.first().id)

        currentState = state(listOf(pasta)) { copy(date = today.plusDays(1)) }
        compose.onNodeWithText("195 g").assertIsDisplayed()
    }

    @Test
    fun preloggedPeersStartExpandedAndSingleFoodsKeepFractionalGrams() {
        val single =
            pasta
                .copy(id = 123, groupId = "lunch", photo = null, title = "Olio")
                .withItems(listOf(pasta.items.last().copy(grams = 7.5)))
        val state = state(listOf(single, pasta.copy(groupId = "lunch"))) { copy(date = today.plusDays(1)) }
        compose.setContent {
            KatekiTheme(dark = false) { DayScreen(state, NoActions, DayLinks({}), camera = {}) }
        }
        compose.onNodeWithText("7,5 g").assertIsDisplayed()
        compose.onNodeWithTag("diary_ingredient_${pasta.id}_${pasta.items.first().id}").assertExists()
    }
}
