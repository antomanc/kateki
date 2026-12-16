package dev.antomanc.kateki.ui.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.ui.app.KatekiTab
import dev.antomanc.kateki.ui.diary.DayHeader
import dev.antomanc.kateki.ui.diary.DayLinks
import dev.antomanc.kateki.ui.settings.AiSettingsState
import dev.antomanc.kateki.ui.settings.BackupState
import dev.antomanc.kateki.ui.settings.SettingsScreen
import dev.antomanc.kateki.ui.settings.SettingsUiState
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.SumiColors
import dev.antomanc.kateki.ui.theme.WashiColors
import dev.antomanc.kateki.ui.trend.WeeklySummaryBlock
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w360dp-h800dp-xxhdpi")
class NotebookInteractionTest : ScreenshotHarness() {
    @Test
    fun `each opaque reading ink clears 4 point 5 on each reading surface`() {
        for (c in listOf(WashiColors, SumiColors)) {
            for (paper in listOf(c.canvas, c.sheet, c.field, c.fill)) {
                for (ink in listOf(c.ink, c.inkSecondary, c.placeholder, c.stone, c.accent, c.protein, c.carbs, c.fat, c.error)) {
                    val p = paper.luminance()
                    val i = ink.luminance()
                    val contrast = (maxOf(p, i) + .05f) / (minOf(p, i) + .05f)
                    com.google.common.truth.Truth
                        .assertWithMessage("$ink on $paper")
                        .that(contrast)
                        .isAtLeast(4.5f)
                }
            }
        }
    }

    @Test
    fun `a narrow pane with a phase and training keeps both arrows and all dates`() {
        var day by mutableStateOf(state { copy(dayKind = DayKind.REST) })
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.3f)) {
                KatekiTheme(dark = true) {
                    Column(Modifier.width(249.dp)) {
                        DayHeader(day, NoActions, DayLinks(openSettings = {}, phaseChip = "Cut"), 20.dp)
                        Box(Modifier.size(1.dp).testTag("below"))
                    }
                }
            }
        }

        fun anchor() = compose.onNodeWithContentDescription("Next day").getBoundsInRoot()

        fun height() = compose.onNodeWithTag("below").getBoundsInRoot().top
        val initial = anchor()
        val below = height()
        for (i in 0..7) {
            day = day.copy(date = today.minusDays(i.toLong()), dayKind = if (i % 2 == 0) DayKind.TRAINING else DayKind.REST)
            compose.waitForIdle()
            compose.onNodeWithTag("day_kind_toggle").assertIsDisplayed()
            compose.onNodeWithTag("diary_phase_chip").assertIsDisplayed()
            compose.onNodeWithContentDescription("Previous day").assertIsDisplayed()
            assertThat(anchor()).isEqualTo(initial)
            assertThat(height()).isEqualTo(below)
        }
    }

    @Test
    fun `settings hub navigates to backup and appearance at large text and back`() {
        compose.setContent {
            CompositionLocalProvider(
                LocalReducedMotion provides true,
                LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.4f),
            ) {
                KatekiTheme(dark = false) {
                    SettingsScreen(
                        SettingsUiState(settings, state().presets),
                        NoSettingsActions,
                        slots(AiSettingsState(isLoaded = true), BackupState.Idle),
                    )
                }
            }
        }
        compose.onNodeWithTag("settings_hub_diary").assertIsDisplayed()
        compose.onNodeWithTag("settings_hub_data").performScrollTo().performClick()
        compose.onNodeWithText("Backup").assertIsDisplayed()
        compose.onNodeWithTag("settings_sub_back").performClick()
        compose.onNodeWithTag("settings_hub_appearance").performScrollTo().performClick()
        compose.onNodeWithText("Theme").assertIsDisplayed()
        compose.onNodeWithTag("settings_sub_back").performClick()
        compose.onNodeWithTag("settings_hub_diary").assertIsDisplayed()
    }

    @Test
    fun `switching metric and day or deselecting keeps the next section in place`() {
        compose.setContent {
            KatekiTheme(dark = false) {
                Column(Modifier.padding(horizontal = 22.dp)) {
                    WeeklySummaryBlock(demoSnapshot.weeklySummary) {}
                    Box(Modifier.size(12.dp).testTag("below"))
                }
            }
        }

        fun anchor() = compose.onNodeWithTag("below").getBoundsInRoot().top
        val initial = anchor()
        compose.mainClock.autoAdvance = false
        for (tag in listOf("week_2026-12-03", "week_axis_PROTEIN", "week_2026-12-02", "week_axis_FAT", "week_2026-12-02")) {
            compose.onNodeWithTag(tag).performClick()
            repeat(3) {
                compose.mainClock.advanceTimeBy(32)
                assertThat(anchor()).isEqualTo(initial)
            }
        }
        compose.onNodeWithTag("week_open").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "it-w360dp-h800dp-xxhdpi")
    fun settingsDiarySubpage() =
        capture(
            "settings_diary_360",
            dark = false,
            state(),
            tab = KatekiTab.SETTINGS,
            clickTag = "settings_hub_diary",
        )

    @Test
    @Config(qualifiers = "it-w720dp-h840dp-xxhdpi")
    fun settingsDiarySubpageExpanded() =
        capture(
            "settings_diary_720",
            dark = true,
            state(),
            tab = KatekiTab.SETTINGS,
            clickTag = "settings_hub_diary",
        )
}
