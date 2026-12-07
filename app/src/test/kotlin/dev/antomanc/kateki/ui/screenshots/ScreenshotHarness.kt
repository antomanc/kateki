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

/** The plan the pictures show: 2,300 kcal on an average day. */
internal val DemoTargets = Targets(2300, 140, 260, 75)

/** What every golden of the app shell shares: the demo diary, the plan, the trend, and `capture`. */
abstract class ScreenshotHarness {
    @get:Rule
    val compose = createComposeRule()

    protected val today = LocalDate.of(2026, 12, 4)
    protected val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN))
    protected val ids = SequentialIds()
    protected val demo = DemoDay.meals(Language.IT, ids)
    protected val presets = DemoDay.presets(Language.IT, ids)

    protected val demoBudget = PlanBudget(PlanBudget.SINCE_ALWAYS, DemoTargets, origin = BudgetOrigin.CHECK_IN)

    /** A guided cut: 75 kg toward 72 at 0.5 % a week, the profile filled in, the check-in on Monday. */
    protected val demoPlanSettings =
        PlanSettings(
            mode = PlanMode.COLLABORATIVE,
            profile = BodyProfile(Sex.MALE, 1992, 178, ActivityLevel.MODERATE),
            goal = PlanGoal(GoalDirection.LOSE, weeklyRatePct = 0.5, targetWeightKg = 72.0),
            lastCheckIn = today.minusDays(4),
        )

    protected fun plan(budget: PlanBudget) =
        buildState(today, demoSnapshot, budget, settings.copy(plan = demoPlanSettings)).copy(todayTargets = budget.on(today, null))

    protected val demoPlan by lazy { plan(demoBudget) }

    protected fun state(
        meals: List<Meal> = demo,
        build: DayUiState.() -> DayUiState = { this },
    ) = DayUiState(
        date = today,
        today = today,
        meals = meals.toImmutableList(),
        summary = NutritionCalculator.summary(meals, DemoTargets),
        presets = presets.toImmutableList(),
        settings = settings,
    ).build()

    protected fun capture(
        name: String,
        dark: Boolean,
        state: DayUiState,
        openComposer: Boolean = false,
        ai: AiSettingsState = AiSettingsState(),
        scrollTo: String? = null,
        backup: BackupState = BackupState.Idle,
        click: String? = null,
        tab: KatekiTab = KatekiTab.DIARY,
        trend: TrendUiState = TrendUiState(today),
        scrubChart: Boolean = false,
        plan: PlanUiState = demoPlan,
        clickTag: String? = null,
        clickTimes: Int = 1,
        scrollToClick: Boolean = false,
    ) {
        val themed = state.copy(settings = state.settings.copy(theme = if (dark) ThemePreference.SUMI else ThemePreference.WASHI))
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                KatekiTheme(dark = dark) {
                    KatekiApp(
                        tab = tab,
                        onTabSelect = {},
                        day = themed,
                        dayActions = NoActions,
                        trend = trend,
                        trendActions = NoTrendActions,
                        plan = PlanTab(plan, NoPlanActions),
                        settings = SettingsTab(themed.settings, NoSettingsActions, slots(ai, backup)),
                        camera = {},
                    )
                }
            }
        }
        if (openComposer) compose.onNode(hasSetTextAction()).performClick()
        clickTag?.let { tag ->
            if (scrollToClick) compose.onNodeWithTag(tag).performScrollTo()
            repeat(clickTimes) { compose.onNodeWithTag(tag).performClick() }
        }
        click?.let { compose.onNodeWithText(it).performClick() }
        scrollTo?.let { compose.onNodeWithText(it).performScrollTo() }
        if (scrubChart) {
            compose.onNodeWithTag("trend_chart").performTouchInput { swipeRight(startX = left + 8f, endX = width * 0.4f) }
            compose.onNodeWithTag("trend_readout_date").assertTextEquals(scrubbedDate)
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/${name}_${if (dark) "sumi" else "washi"}.png")
    }

    protected fun slots(
        ai: AiSettingsState,
        backup: BackupState,
    ) = SettingsSlots(ai = { AiSection(ai, NoAiActions) }, backup = { BackupSection(backup, NoBackupActions) })

    protected val pasta get() = demo[2]

    protected fun sheetState() =
        state {
            copy(selectedMealId = pasta.id, sheet = DaySheet.MealDetail(pasta.id), expandedItemId = pasta.items.first().id)
        }

    protected fun pendingState() =
        state(
            demo +
                Meal(
                    ids.next(),
                    LocalTime.of(17, 5),
                    "tofu e zucchine",
                    emptyList(),
                    MealStatus.PENDING,
                    input = MealInput("tofu e zucchine"),
                ),
        )

    protected val demoSnapshot =
        MetabolicSnapshot(
            trendPoints =
                listOf(
                    WeightTrendPoint(today.minusDays(13), 75.8, 75.8),
                    WeightTrendPoint(today.minusDays(11), 76.2, 75.9),
                    WeightTrendPoint(today.minusDays(9), 75.4, 75.7),
                    WeightTrendPoint(today.minusDays(7), 75.6, 75.6),
                    WeightTrendPoint(today.minusDays(5), 75.1, 75.4),
                    WeightTrendPoint(today.minusDays(3), 75.3, 75.3),
                    WeightTrendPoint(today.minusDays(1), 74.9, 75.1),
                    WeightTrendPoint(today, 74.8, 75.0),
                ),
            latestRawKg = 74.8,
            latestEwmaKg = 75.0,
            weeklyWeightDeltaKg = -0.35,
            estimatedTdee = 2480,
            confidence = TdeeConfidence.CONFIDENT,
            weighInCount = 8,
            validIntakeDays = 14,
            weighInSpanDays = 13,
            weeklySummary =
                WeeklyIntakeSummary(
                    avgKcal = 2050,
                    avgProtein = 148,
                    avgCarbs = 235,
                    avgFat = 58,
                    daysLogged = 7,
                    adherencePct = 91,
                    dailyBars =
                        listOf(
                            DayIntake(today.minusDays(7), RoundedNutrients(2120, 150, 240, 60), targetKcal = 2650),
                            DayIntake(today.minusDays(6), RoundedNutrients(1980, 145, 225, 55), targetKcal = 2300),
                            DayIntake(today.minusDays(5), RoundedNutrients(2210, 155, 260, 62), targetKcal = 2650),
                            DayIntake(today.minusDays(4), RoundedNutrients(1940, 142, 218, 54), targetKcal = 2300),
                            DayIntake(today.minusDays(3), RoundedNutrients(2080, 148, 240, 58), targetKcal = 2650),
                            DayIntake(today.minusDays(2), RoundedNutrients(2020, 146, 230, 57), targetKcal = 2300),
                            DayIntake(today.minusDays(1), RoundedNutrients(2000, 150, 232, 58), targetKcal = 2300),
                        ),
                ),
        )

    // Sliding to 40 % of the chart lands on the weigh-in 7 days before today, 2026-11-27.
    protected val scrubbedDate = "27 nov"

    protected val trend = TrendUiState(today, snapshot = demoSnapshot)
}
