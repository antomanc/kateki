package dev.antomanc.kateki.ui.trend

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.IntakeReview
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.ui.app.KatekiTab
import dev.antomanc.kateki.ui.screenshots.ScreenshotHarness
import dev.antomanc.kateki.ui.theme.KatekiTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "it-w360dp-h800dp-xxhdpi")
class WeeklySummaryTest : ScreenshotHarness() {
    @Test
    fun selectAnotherBarBeforeOpeningTheDay() {
        var opened: LocalDate? = null
        compose.setContent {
            KatekiTheme(dark = false) { WeeklySummaryBlock(demoSnapshot.weeklySummary) { opened = it } }
        }
        compose.onNodeWithTag("week_open").assertDoesNotExist()
        compose.onNodeWithTag("week_${today.minusDays(1)}").performClick()
        compose.onNodeWithTag("week_${today.minusDays(3)}").performClick()
        compose.onNodeWithTag("week_open").performClick()
        assertThat(opened).isEqualTo(today.minusDays(3))
    }

    @Test
    fun partialOnlyWeekKeepsEveryRecordedDayAndNoFalseAverage() {
        val week = demoSnapshot.weeklySummary
        val partial = week.copy(daysLogged = 0, dailyBars = week.dailyBars.map { it.copy(complete = false) })
        var opened: LocalDate? = null
        compose.setContent { KatekiTheme(dark = false) { WeeklySummaryBlock(partial) { opened = it } } }
        compose.onNodeWithTag("week_axis_PROTEIN").performClick().assertIsSelected()
        compose.onNodeWithTag("week_${today.minusDays(1)}").performClick()
        compose.onNodeWithTag("week_axis_CARBS").performClick().assertIsSelected()
        compose.onNodeWithTag("week_open").performClick()
        assertThat(opened).isEqualTo(today.minusDays(1))
    }

    @Test
    fun blankDayRequiresExplicitFast() {
        var result: IntakeReview? = null
        val blank =
            demoSnapshot.weeklySummary.dailyBars
                .last()
                .copy(nutrients = RoundedNutrients.ZERO, complete = false)
        val snapshot = demoSnapshot.copy(diaryWindow = listOf(blank))
        compose.setContent {
            KatekiTheme(dark = false) { ReviewDays(snapshot, { _, review -> result = review }) {} }
        }
        compose.onNodeWithText("Verifica diario", substring = true).performClick()
        compose.onNodeWithText("Vuoto", substring = true).performClick()
        compose.onNodeWithText("Completo").assertDoesNotExist()
        compose.onNodeWithText("Digiuno").performClick()
        assertThat(result).isEqualTo(IntakeReview.FAST)
    }

    @Test
    fun selectedDay() =
        capture(
            "week_selected_360",
            dark = true,
            state(),
            tab = KatekiTab.TREND,
            trend = trend,
            clickTag = "week_${today.minusDays(2)}",
            scrollToClick = true,
            scrollTo = "2 dic · 2.020 / 2.300 kcal",
        )
}
