package dev.antomanc.kateki.ui.screenshots

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.fake.DemoDay
import dev.antomanc.kateki.core.data.backup.BackupSummary
import dev.antomanc.kateki.core.model.ActivityLevel
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInStatus
import dev.antomanc.kateki.core.model.DayIntake
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutrientPanel
import dev.antomanc.kateki.core.model.NutrientReport
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.Supplement
import dev.antomanc.kateki.core.model.TargetProposal
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TdeeConfidence
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeeklyIntakeSummary
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.model.WeightTrendPoint
import dev.antomanc.kateki.ui.app.KatekiApp
import dev.antomanc.kateki.ui.app.KatekiTab
import dev.antomanc.kateki.ui.app.PlanTab
import dev.antomanc.kateki.ui.app.SettingsTab
import dev.antomanc.kateki.ui.day.AiSection
import dev.antomanc.kateki.ui.day.AiSettingsActions
import dev.antomanc.kateki.ui.day.AiSettingsState
import dev.antomanc.kateki.ui.day.BackupActions
import dev.antomanc.kateki.ui.day.BackupSection
import dev.antomanc.kateki.ui.day.BackupState
import dev.antomanc.kateki.ui.day.DayActions
import dev.antomanc.kateki.ui.day.DayMessage
import dev.antomanc.kateki.ui.day.DayScreen
import dev.antomanc.kateki.ui.day.DaySheet
import dev.antomanc.kateki.ui.day.DayUiState
import dev.antomanc.kateki.ui.day.KeyCheck
import dev.antomanc.kateki.ui.day.QuickLog
import dev.antomanc.kateki.ui.day.SettingsActions
import dev.antomanc.kateki.ui.day.SettingsSlots
import dev.antomanc.kateki.ui.day.SupplementDraft
import dev.antomanc.kateki.ui.day.Toast
import dev.antomanc.kateki.ui.day.ToastAction
import dev.antomanc.kateki.ui.day.TrendActions
import dev.antomanc.kateki.ui.day.TrendUiState
import dev.antomanc.kateki.ui.plan.PlanActions
import dev.antomanc.kateki.ui.plan.PlanUiState
import dev.antomanc.kateki.ui.plan.buildState
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

private const val COMPACT = "it-w360dp-h800dp-xxhdpi"
private const val UNFOLDED = "it-w720dp-h840dp-xhdpi"

/** Goldens of the weekly nutrient panel, its sheet and the supplements in settings. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NutrientScreenshotTest : ScreenshotHarness() {
    /** Five days of the demo diary, with a daily vitamin D and a weekly B12. */
    private val nutrientReport by lazy {
        NutrientPanel.report(
            (1L..5L).associate { today.minusDays(it) to demo },
            listOf(
                Supplement(1, "D3", mapOf(Nutrient.VITAMIN_D to 25.0), since = today.minusDays(30)),
                Supplement(2, "B12", mapOf(Nutrient.VITAMIN_B12 to 1000.0), setOf(DayOfWeek.MONDAY), today.minusDays(30)),
            ),
            demoPlanSettings.profile,
            DietaryProfile.VEGAN,
            today,
        )
    }

    private val nutrientTrend by lazy { trend.copy(nutrients = nutrientReport) }

    @Test
    @Config(qualifiers = COMPACT)
    fun trendNutrientsWashi() =
        capture(
            "trend_nutrients_360",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            scrollTo = "Copia per il tuo coach AI",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun trendNutrientsSumi() =
        capture(
            "trend_nutrients_360",
            dark = true,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            scrollTo = "Copia per il tuo coach AI",
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun trendNutrients720Washi() =
        capture(
            "trend_nutrients_720",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            scrollTo = "Copia per il tuo coach AI",
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun trendNutrients720Sumi() =
        capture(
            "trend_nutrients_720",
            dark = true,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            scrollTo = "Copia per il tuo coach AI",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun trendWaitingWashi() =
        capture(
            "trend_nutrients_waiting_360",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = trend.copy(nutrients = NutrientReport(days = 1, statuses = emptyList())),
            scrollTo = "Nutrienti",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun nutrientSheetWashi() =
        capture(
            "nutrient_sheet_360",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            clickTag = "trend_nutrients_all",
            scrollToClick = true,
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun nutrientSheetSumi() =
        capture(
            "nutrient_sheet_360",
            dark = true,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            clickTag = "trend_nutrients_all",
            scrollToClick = true,
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun nutrientSheet720Washi() =
        capture(
            "nutrient_sheet_720",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            clickTag = "trend_nutrients_all",
            scrollToClick = true,
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun nutrientSheet720Sumi() =
        capture(
            "nutrient_sheet_720",
            dark = true,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            clickTag = "trend_nutrients_all",
            scrollToClick = true,
        )

    private fun supplementsState() =
        state {
            copy(
                settings =
                    settings.copy(
                        supplements =
                            listOf(
                                Supplement(
                                    1,
                                    "Vitamina D3",
                                    mapOf(Nutrient.VITAMIN_D to 25.0),
                                    setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY),
                                    today,
                                ),
                            ),
                    ),
            )
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsSupplementsWashi() =
        capture(
            "settings_supplements_360",
            dark = false,
            supplementsState(),
            tab = KatekiTab.SETTINGS,
            clickTag = "supplement_add",
            scrollToClick = true,
            scrollTo = "Annulla",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsSupplementsSumi() =
        capture(
            "settings_supplements_360",
            dark = true,
            supplementsState(),
            tab = KatekiTab.SETTINGS,
            clickTag = "supplement_add",
            scrollToClick = true,
            scrollTo = "Annulla",
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun settingsSupplements720Washi() =
        capture(
            "settings_supplements_720",
            dark = false,
            supplementsState(),
            tab = KatekiTab.SETTINGS,
            clickTag = "supplement_add",
            scrollToClick = true,
            scrollTo = "Annulla",
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun settingsSupplements720Sumi() =
        capture(
            "settings_supplements_720",
            dark = true,
            supplementsState(),
            tab = KatekiTab.SETTINGS,
            clickTag = "supplement_add",
            scrollToClick = true,
            scrollTo = "Annulla",
        )
}
