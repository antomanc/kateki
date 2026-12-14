package dev.antomanc.kateki.ui.screenshots

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.antomanc.kateki.ui.diary.DayActions
import dev.antomanc.kateki.ui.diary.DayLinks
import dev.antomanc.kateki.ui.diary.DayOverlay
import dev.antomanc.kateki.ui.diary.DayScreen
import dev.antomanc.kateki.ui.diary.MealPanel
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.Toast
import dev.antomanc.kateki.ui.shared.ToastAction
import dev.antomanc.kateki.ui.theme.KatekiTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w360dp-h800dp-xxhdpi")
class MealEditInteractionTest : ScreenshotHarness() {
    @Test
    fun editWithSheetOpen() {
        val meal = pasta.copy(time = LocalTime.of(15, 0))
        val snack = demo.last()
        val detail = DayOverlay.MealDetail(meal.id)
        var day by mutableStateOf(state(listOf(meal, snack)) { copy(overlay = detail.copy(activePanel = MealPanel.EditingTime)) })
        compose.setContent {
            KatekiTheme(dark = true) {
                DayScreen(day, NoActions, DayLinks(openSettings = {}), {})
            }
        }
        compose.waitForIdle()
        val moved = meal.copy(time = LocalTime.of(20, 0))
        day = state(listOf(snack, moved)) { copy(overlay = detail, toast = Toast(1, AppMessage.TimeUpdated(moved.time), ToastAction.UNDO)) }
        compose.onNodeWithText("Undo").assertIsDisplayed()
        val removed = meal.items.first()
        day =
            state(listOf(snack, moved.withItems(meal.items.drop(1)))) {
                copy(overlay = detail, toast = Toast(2, AppMessage.ItemRemoved(removed.name), ToastAction.UNDO))
            }
        compose.onNodeWithText(removed.name).assertDoesNotExist()
        compose.onNodeWithText("Undo").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-xxhdpi")
    fun moreRevealsLastAction() {
        val detail = DayOverlay.MealDetail(pasta.id)
        val previous = demo.first().copy(time = pasta.time.minusMinutes(15))
        var day by mutableStateOf(state(listOf(previous, pasta)) { copy(overlay = detail) })
        val actions =
            object : DayActions by NoActions {
                override fun onTogglePanel(panel: MealPanel) {
                    day = day.copy(overlay = detail.copy(activePanel = panel))
                }
            }
        compose.setContent {
            KatekiTheme(dark = true) {
                DayScreen(day, actions, DayLinks(openSettings = {}), {})
            }
        }
        compose.onNodeWithTag("meal_more_button").performScrollTo().performClick()
        compose.onNodeWithTag("meal_join_previous").assertIsDisplayed()
    }
}
