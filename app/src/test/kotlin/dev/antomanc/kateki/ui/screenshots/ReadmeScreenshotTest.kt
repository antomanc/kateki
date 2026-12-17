package dev.antomanc.kateki.ui.screenshots

import android.content.Context
import android.os.Bundle
import android.widget.FrameLayout
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.fake.DemoDay
import dev.antomanc.kateki.core.ai.fake.FakeFoods
import dev.antomanc.kateki.core.model.ActivityLevel
import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInDecision
import dev.antomanc.kateki.core.model.DayIntake
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.MealPlanDraft
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealPlanTarget
import dev.antomanc.kateki.core.model.MealPlanTurn
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.PlannedIngredient
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.SignalLevel
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TdeeConfidence
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import dev.antomanc.kateki.core.model.WeeklyIntakeSummary
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.model.WeightTrendPoint
import dev.antomanc.kateki.ui.app.KatekiApp
import dev.antomanc.kateki.ui.app.KatekiTab
import dev.antomanc.kateki.ui.app.PlanTab
import dev.antomanc.kateki.ui.app.SettingsTab
import dev.antomanc.kateki.ui.components.KcalTargetStep
import dev.antomanc.kateki.ui.diary.DayOverlay
import dev.antomanc.kateki.ui.diary.DayUiState
import dev.antomanc.kateki.ui.diary.ExpandedItem
import dev.antomanc.kateki.ui.diary.MealPanel
import dev.antomanc.kateki.ui.diary.PlateEntry
import dev.antomanc.kateki.ui.plan.PhaseData
import dev.antomanc.kateki.ui.plan.PlanUiState
import dev.antomanc.kateki.ui.plan.buildState
import dev.antomanc.kateki.ui.settings.AiSection
import dev.antomanc.kateki.ui.settings.AiSettingsState
import dev.antomanc.kateki.ui.settings.BackupSection
import dev.antomanc.kateki.ui.settings.BackupState
import dev.antomanc.kateki.ui.settings.SettingsSlots
import dev.antomanc.kateki.ui.settings.SettingsUiState
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.trend.TrendUiState
import dev.antomanc.kateki.widget.TodayWidgetContent
import dev.antomanc.kateki.widget.TodayWidgetState
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import dev.antomanc.kateki.ui.components.DayIntake as ChartDayIntake

private const val PHONE = "en-w360dp-h780dp-xhdpi"
private const val UNFOLDED = "en-w720dp-h840dp-xhdpi"
private const val WIDGET = "en-w411dp-h891dp-xxxhdpi"

/**
 * The README's pictures, in English, from the same composables as the app. They are goldens
 * too, so the README cannot drift from the UI; `scripts/readme_images.py` composes the hero.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
class ReadmeScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 4)
    private val ids = SequentialIds()
    private val demo = DemoDay.meals(Language.EN, ids)
    private val presets = DemoDay.presets(Language.EN, ids)
    private val pasta = demo[2]

    private fun state(
        dark: Boolean,
        build: DayUiState.() -> DayUiState = { this },
    ) = DayUiState(
        date = today,
        today = today,
        meals = demo.toImmutableList(),
        summary = NutritionCalculator.summary(demo, Targets(2300, 140, 260, 75)),
        presets = presets.toImmutableList(),
        settings =
            UserSettings(
                if (dark) ThemePreference.SUMI else ThemePreference.WASHI,
                DietPreferences(DietaryProfile.VEGAN),
            ),
    ).build()

    private fun shoot(
        name: String,
        dark: Boolean,
        state: DayUiState,
        tab: KatekiTab = KatekiTab.DIARY,
        trend: TrendUiState = TrendUiState(state.today),
        planState: PlanUiState =
            PlanUiState(
                state.today,
                budget = PlanBudget(PlanBudget.SINCE_ALWAYS, Targets(2300, 140, 260, 75)),
                isLoaded = true,
            ),
        openComposer: Boolean = false,
        click: String? = null,
        scrollTo: String? = null,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                KatekiTheme(dark = dark) {
                    KatekiApp(
                        tab = tab,
                        onTabSelect = {},
                        day = state,
                        dayActions = NoActions,
                        trend = trend,
                        trendActions = NoTrendActions,
                        plan = PlanTab(planState, NoPlanActions),
                        settings =
                            SettingsTab(
                                SettingsUiState(state.settings, state.presets),
                                NoSettingsActions,
                                SettingsSlots(
                                    ai = { AiSection(AiSettingsState(isLoaded = true), NoAiActions) },
                                    backup = { BackupSection(BackupState.Idle, NoBackupActions) },
                                ),
                            ),
                        camera = {},
                    )
                }
            }
        }
        if (openComposer) compose.onNode(hasSetTextAction()).performClick()
        click?.let { compose.onNodeWithText(it).performClick() }
        scrollTo?.let { compose.onNodeWithText(it).performScrollTo() }
        // The focused field adds a popup root for its cursor handle; the picture is the screen.
        compose.onAllNodes(isRoot()).onFirst().captureRoboImage(path(name, dark))
    }

    private fun path(
        name: String,
        dark: Boolean,
    ) = "../docs/screenshots/${name}_${if (dark) "sumi" else "washi"}.png"

    private fun mealSheet(
        dark: Boolean,
        panel: MealPanel = MealPanel.None,
    ) = state(dark) { copy(overlay = DayOverlay.MealDetail(pasta.id, ExpandedItem(pasta.items.first().id), activePanel = panel)) }

    private fun typing(dark: Boolean) = state(dark) { copy(draft = "chickpea curry with rice, one bowl") }

    private fun glass(dark: Boolean) =
        state(dark) {
            val drinks = listOf("soy_drink", "oat_drink").map { FakeFoods.item(it, 200.0, ids, Language.EN) }
            copy(draft = "a glass of milk", localResults = drinks.toImmutableList(), overlay = DayOverlay.QuickAdd(demo.first().time))
        }

    private fun review(dark: Boolean) =
        state(dark) {
            val estimate = demo.first()
            val previous = demo.drop(1)
            copy(
                meals = previous.toImmutableList(),
                summary = NutritionCalculator.summary(previous, Targets(2300, 140, 260, 75)),
                overlay =
                    DayOverlay.QuickAdd(
                        estimate.time,
                        focusInput = false,
                        reviewId = estimate.id,
                        plate = estimate.items.map { PlateEntry(it.id, it, estimate) }.toImmutableList(),
                    ),
            )
        }

    private fun plannerSheet(dark: Boolean): DayUiState {
        val food = { key: String, grams: Double -> FakeFoods.item(key, grams, ids, Language.EN) }
        val proposal =
            MealPlanProposal(
                title = "Tofu, rice & zucchini bowl",
                items =
                    listOf(
                        PlannedIngredient(food("tofu", 150.0).copy(source = NutritionSource.CURATED), pinned = true),
                        PlannedIngredient(
                            food("rice", 55.0).copy(weightState = WeightState.RAW, per100g = Nutrients(356.0, 7.5, 78.0, 0.9)),
                        ),
                        PlannedIngredient(food("zucchini", 200.0)),
                        PlannedIngredient(food("olive_oil", 8.0)),
                    ),
                note = "Kept tofu pinned at 150 g; dosed rice and olive oil to hit your remaining protein and calories.",
            )
        val draft =
            MealPlanDraft(
                dateKey = today.toString(),
                target = MealPlanTarget.RemainingToday,
                history = listOf(MealPlanTurn("tofu and rice, 150 g tofu", assistantNote = proposal.note)),
                proposal = proposal,
            )
        return state(dark) { copy(overlay = DayOverlay.MealPlanner(draft)) }
    }

    private fun readmeSnapshot(): MetabolicSnapshot =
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
                            DayIntake(today.minusDays(7), RoundedNutrients(2120, 150, 240, 60), targetKcal = 2200),
                            DayIntake(today.minusDays(6), RoundedNutrients(1980, 145, 225, 55), targetKcal = 2050),
                            DayIntake(today.minusDays(5), RoundedNutrients(2150, 155, 250, 60), targetKcal = 2200),
                            DayIntake(today.minusDays(4), RoundedNutrients(1940, 142, 218, 54), targetKcal = 2050),
                            DayIntake(today.minusDays(3), RoundedNutrients(2080, 148, 240, 58), targetKcal = 2200),
                            DayIntake(today.minusDays(2), RoundedNutrients(2020, 146, 230, 57), targetKcal = 2050),
                            DayIntake(today.minusDays(1), RoundedNutrients(2000, 150, 232, 58), targetKcal = 2050),
                        ),
                ),
        )

    private fun readmeLog(phaseId: String): WeeklyCheckInLog =
        WeeklyCheckInLog(
            id = "log-1",
            date = today.minusWeeks(1),
            phaseId = phaseId,
            trendWeightKg = 75.4,
            estimatedTdeeKcal = 2490,
            previousKcal = 1960,
            proposedKcal = 2010,
            appliedKcal = 2010,
            appliedProteinG = 165,
            appliedCarbsG = 200,
            appliedFatG = 61,
            decision = CheckInDecision.APPLIED,
            biofeedback = Biofeedback(SignalLevel.GOOD, SignalLevel.MODERATE, SignalLevel.MODERATE, SignalLevel.GOOD),
        )

    private fun trendPair(dark: Boolean): Pair<TrendUiState, PlanUiState> {
        val phase =
            Phase(
                id = "cut-1",
                kind = PhaseKind.CUT,
                strategy = PhaseStrategy.INVERSE_CUT,
                startDate = today.minusWeeks(5),
                startWeightKg = 78.4,
                targetWeightKg = 71.4,
                startRatePct = 0.90,
                endRatePct = 0.35,
                startTdeeKcal = 2560,
                maxProgressRatio = 0.45,
            )
        val snapshot = readmeSnapshot()
        val trend =
            TrendUiState(
                today = today,
                snapshot = snapshot,
                allTrendPoints = snapshot.trendPoints.toImmutableList(),
                allPhases = persistentListOf(phase),
                dailyIntakes =
                    snapshot.weeklySummary.dailyBars
                        .map { ChartDayIntake(it.date, it.nutrients.kcal) }
                        .toImmutableList(),
                kcalSteps = persistentListOf(KcalTargetStep(today.minusWeeks(5), 2050)),
            )
        val budget = PlanBudget(PlanBudget.SINCE_ALWAYS, Targets(2050, 165, 210, 61), origin = BudgetOrigin.CHECK_IN)
        val userSettings =
            UserSettings(
                theme = if (dark) ThemePreference.SUMI else ThemePreference.WASHI,
                diet = DietPreferences(DietaryProfile.VEGAN),
                plan =
                    PlanSettings(
                        mode = PlanMode.COLLABORATIVE,
                        profile = BodyProfile(Sex.MALE, 1992, 178, ActivityLevel.MODERATE),
                        goal = PlanGoal(GoalDirection.LOSE, weeklyRatePct = 0.5, targetWeightKg = 71.4),
                        lastCheckIn = today.minusDays(4),
                    ),
            )
        val phaseData = PhaseData(active = phase, history = emptyList(), logs = listOf(readmeLog(phase.id)))
        val plan = buildState(today, snapshot, budget, userSettings, phaseData).copy(todayTargets = budget.on(today, null))
        return trend to plan
    }

    @Test
    @Config(qualifiers = PHONE)
    fun glassWashi() = shoot("glass", false, glass(false))

    @Test
    @Config(qualifiers = PHONE)
    fun glassSumi() = shoot("glass", true, glass(true))

    @Test
    @Config(qualifiers = PHONE)
    fun reviewWashi() = shoot("review", false, review(false))

    @Test
    @Config(qualifiers = PHONE)
    fun reviewSumi() = shoot("review", true, review(true))

    @Test
    @Config(qualifiers = PHONE)
    fun plannerWashi() = shoot("planner", dark = false, plannerSheet(dark = false))

    @Test
    @Config(qualifiers = PHONE)
    fun plannerSumi() = shoot("planner", dark = true, plannerSheet(dark = true))

    @Test
    @Config(qualifiers = PHONE)
    fun trendWashi() {
        val (trend, plan) = trendPair(dark = false)
        shoot("trend", dark = false, state(dark = false), tab = KatekiTab.TREND, trend = trend, planState = plan)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun trendSumi() {
        val (trend, plan) = trendPair(dark = true)
        shoot("trend", dark = true, state(dark = true), tab = KatekiTab.TREND, trend = trend, planState = plan)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun dayWashi() = shoot("day", dark = false, state(dark = false))

    @Test
    @Config(qualifiers = PHONE)
    fun daySumi() = shoot("day", dark = true, state(dark = true))

    @Test
    @Config(qualifiers = PHONE)
    fun mealWashi() = shoot("meal", dark = false, mealSheet(dark = false))

    @Test
    @Config(qualifiers = PHONE)
    fun mealSumi() = shoot("meal", dark = true, mealSheet(dark = true))

    @Test
    @Config(qualifiers = PHONE)
    fun logWashi() = shoot("log", dark = false, typing(dark = false), openComposer = true)

    @Test
    @Config(qualifiers = PHONE)
    fun logSumi() = shoot("log", dark = true, typing(dark = true), openComposer = true)

    @Test
    @Config(qualifiers = PHONE)
    fun portionsWashi() = shoot("portions", dark = false, mealSheet(dark = false, MealPanel.Splitting), scrollTo = "Split and save")

    @Test
    @Config(qualifiers = PHONE)
    fun portionsSumi() = shoot("portions", dark = true, mealSheet(dark = true, MealPanel.Splitting), scrollTo = "Split and save")

    @Test
    @Config(qualifiers = UNFOLDED)
    fun unfoldedWashi() = shoot("unfolded", dark = false, state(dark = false))

    @Test
    @Config(qualifiers = UNFOLDED)
    fun unfoldedSumi() = shoot("unfolded", dark = true, state(dark = true))

    @Test
    @Config(qualifiers = WIDGET)
    fun widgetWashi() = widget("widget", DpSize(330.dp, 130.dp), dark = false)

    @Test
    @Config(qualifiers = WIDGET)
    fun widgetSumi() = widget("widget", DpSize(330.dp, 130.dp), dark = true)

    @Test
    @Config(qualifiers = WIDGET)
    fun widgetRowWashi() = widget("widget_row", DpSize(330.dp, 64.dp), dark = false)

    @Test
    @Config(qualifiers = WIDGET)
    fun widgetRowSumi() = widget("widget_row", DpSize(330.dp, 64.dp), dark = true)

    /** The widget alone, edge to edge; the script rounds it onto a wallpaper. */
    private fun widget(
        name: String,
        size: DpSize,
        dark: Boolean,
    ) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val widget = TodayWidgetState.Sample.copy(theme = if (dark) ThemePreference.SUMI else ThemePreference.WASHI)
        val views =
            runBlocking {
                GlanceRemoteViews().compose(context, size, appWidgetOptions = Bundle()) { TodayWidgetContent(widget) }.remoteViews
            }
        compose.setContent {
            AndroidView(
                factory = { parent -> FrameLayout(parent).apply { addView(views.apply(parent, this)) } },
                modifier = Modifier.size(size),
            )
        }
        compose.onRoot().captureRoboImage(path(name, dark))
    }
}
