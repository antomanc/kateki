package dev.antomanc.kateki.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.window.core.layout.WindowSizeClass
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.components.InkSheet
import dev.antomanc.kateki.ui.components.InkToast
import dev.antomanc.kateki.ui.components.InkToastContent
import dev.antomanc.kateki.ui.day.DayActions
import dev.antomanc.kateki.ui.day.DayLinks
import dev.antomanc.kateki.ui.day.DayScreen
import dev.antomanc.kateki.ui.day.DayToast
import dev.antomanc.kateki.ui.day.DayUiState
import dev.antomanc.kateki.ui.day.NutrientSheetContent
import dev.antomanc.kateki.ui.day.SettingsActions
import dev.antomanc.kateki.ui.day.SettingsScreen
import dev.antomanc.kateki.ui.day.SettingsSlots
import dev.antomanc.kateki.ui.day.TrendActions
import dev.antomanc.kateki.ui.day.TrendPlan
import dev.antomanc.kateki.ui.day.TrendScreen
import dev.antomanc.kateki.ui.day.TrendUiState
import dev.antomanc.kateki.ui.day.text
import dev.antomanc.kateki.ui.plan.CheckInCard
import dev.antomanc.kateki.ui.plan.OnboardingContent
import dev.antomanc.kateki.ui.plan.PlanActions
import dev.antomanc.kateki.ui.plan.PlanSheetContent
import dev.antomanc.kateki.ui.plan.PlanUiState
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

private const val SHEET_PANE_FRACTION = 0.55f
private val PlanToastDuration = 2400.milliseconds

/** The settings tab's state and what it does, plus the sections that own their own state. */
@Immutable
class SettingsTab(
    val settings: UserSettings,
    val actions: SettingsActions,
    val slots: SettingsSlots,
)

/** The calorie plan, shared by the diary and the trend tab. */
@Immutable
class PlanTab(
    val state: PlanUiState,
    val actions: PlanActions,
)

/**
 * The whole app: the three tabs behind one navigation bar (or rail on the inner display), and
 * above them the plan sheet and the first-launch setup, which any tab can open.
 */
@Composable
fun KatekiApp(
    tab: KatekiTab,
    onTabSelect: (KatekiTab) -> Unit,
    day: DayUiState,
    dayActions: DayActions,
    trend: TrendUiState,
    trendActions: TrendActions,
    plan: PlanTab,
    settings: SettingsTab,
    camera: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val wide =
        currentWindowAdaptiveInfoV2().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    var planOpen by rememberSaveable { mutableStateOf(false) }
    var nutrientsOpen by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        plan.actions.onShown()
        onPauseOrDispose {}
    }
    val links =
        DayLinks(
            openSettings = { onTabSelect(KatekiTab.SETTINGS) },
            openPlan = { planOpen = true },
            checkIn = { cardModifier -> CheckInCard(plan.state, plan.actions, cardModifier) },
        )
    Box(modifier.fillMaxSize()) {
        KatekiNavigation(tab, onTabSelect, wide) {
            when (tab) {
                KatekiTab.DIARY -> {
                    DayScreen(day, dayActions, links, camera)
                }

                KatekiTab.TREND -> {
                    TrendScreen(
                        trend,
                        trendActions,
                        TrendPlan(plan.state, plan.actions, onOpen = { planOpen = true }, onOpenNutrients = { nutrientsOpen = true }),
                    )
                }

                KatekiTab.SETTINGS -> {
                    Box(Modifier.fillMaxSize()) {
                        SettingsScreen(
                            settings = settings.settings,
                            actions = settings.actions,
                            slots = settings.slots,
                            presets = day.presets,
                            onRenamePreset = dayActions::onRenamePreset,
                            onDeletePreset = dayActions::onDeletePreset,
                        )
                        // Renaming or deleting a usual confirms (and undoes) here too.
                        DayToast(day, dayActions, links, Modifier.align(Alignment.BottomCenter), bottomPadding = 16.dp)
                    }
                }
            }
        }
        // On the inner display the sheets take the right pane, as the meal sheet does.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .fillMaxHeight()
                .fillMaxWidth(if (wide) SHEET_PANE_FRACTION else 1f),
        ) {
            PlanSheets(
                plan,
                settings,
                planOpen,
                onPlanDismiss = { planOpen = false },
                showOnboarding = day.showOnboarding,
            ) { openSettings ->
                plan.actions.onFinishOnboarding()
                if (openSettings) onTabSelect(KatekiTab.SETTINGS)
            }
            trend.nutrients?.let { report ->
                InkSheet(
                    visible = nutrientsOpen && tab == KatekiTab.TREND,
                    onDismiss = { nutrientsOpen = false },
                    dismissLabel = stringResource(R.string.sheet_close),
                    topInset = 72.dp,
                ) {
                    NutrientSheetContent(report)
                }
            }
            PlanToast(plan, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun PlanSheets(
    plan: PlanTab,
    settings: SettingsTab,
    planOpen: Boolean,
    onPlanDismiss: () -> Unit,
    showOnboarding: Boolean,
    onFinishOnboarding: (openSettings: Boolean) -> Unit,
) {
    val dismiss = stringResource(R.string.sheet_close)
    InkSheet(visible = planOpen, onDismiss = onPlanDismiss, dismissLabel = dismiss, topInset = 72.dp) {
        PlanSheetContent(plan.state, plan.actions)
    }
    InkSheet(
        visible = showOnboarding && plan.state.isLoaded,
        onDismiss = { onFinishOnboarding(false) },
        dismissLabel = dismiss,
        topInset = 72.dp,
    ) {
        OnboardingContent(
            state = plan.state,
            actions = plan.actions,
            diet = settings.settings.diet.profile,
            onDietChange = settings.actions::onDietProfileChange,
            onFinish = onFinishOnboarding,
        )
    }
}

@Composable
private fun PlanToast(
    plan: PlanTab,
    modifier: Modifier = Modifier,
) {
    val toast = plan.state.toast
    toast?.let {
        LaunchedEffect(it.id) {
            delay(PlanToastDuration)
            plan.actions.onToastTimeout(it.id)
        }
    }
    InkToast(
        content = toast?.let { InkToastContent(key = it.id, message = it.message.text(), actionLabel = null) },
        onAction = {},
        modifier = modifier.navigationBarsPadding().padding(bottom = 84.dp),
    )
}
