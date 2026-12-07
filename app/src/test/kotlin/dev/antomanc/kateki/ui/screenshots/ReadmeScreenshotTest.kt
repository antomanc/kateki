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
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.app.KatekiApp
import dev.antomanc.kateki.ui.app.KatekiTab
import dev.antomanc.kateki.ui.app.PlanTab
import dev.antomanc.kateki.ui.app.SettingsTab
import dev.antomanc.kateki.ui.diary.DayOverlay
import dev.antomanc.kateki.ui.diary.DayUiState
import dev.antomanc.kateki.ui.diary.ExpandedItem
import dev.antomanc.kateki.ui.diary.MealPanel
import dev.antomanc.kateki.ui.plan.PlanUiState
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
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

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
        openComposer: Boolean = false,
        click: String? = null,
        scrollTo: String? = null,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                KatekiTheme(dark = dark) {
                    KatekiApp(
                        tab = KatekiTab.DIARY,
                        onTabSelect = {},
                        day = state,
                        dayActions = NoActions,
                        trend = TrendUiState(state.today),
                        trendActions = NoTrendActions,
                        plan =
                            PlanTab(
                                PlanUiState(
                                    state.today,
                                    budget = PlanBudget(PlanBudget.SINCE_ALWAYS, Targets(2300, 140, 260, 75)),
                                    isLoaded = true,
                                ),
                                NoPlanActions,
                            ),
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
