package dev.antomanc.kateki.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.window.core.layout.WindowSizeClass
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.CheckInStatus
import dev.antomanc.kateki.core.model.GuardrailLevel
import dev.antomanc.kateki.ui.components.HeadingPeek
import dev.antomanc.kateki.ui.components.InkFullScreen
import dev.antomanc.kateki.ui.components.InkSheet
import dev.antomanc.kateki.ui.components.MarginNote
import dev.antomanc.kateki.ui.components.turnPage
import dev.antomanc.kateki.ui.diary.DayActions
import dev.antomanc.kateki.ui.diary.DayLinks
import dev.antomanc.kateki.ui.diary.DayOverlay
import dev.antomanc.kateki.ui.diary.DayScreen
import dev.antomanc.kateki.ui.diary.DaySheets
import dev.antomanc.kateki.ui.diary.DayToast
import dev.antomanc.kateki.ui.diary.DayUiState
import dev.antomanc.kateki.ui.format.LocalUnits
import dev.antomanc.kateki.ui.plan.OnboardingContent
import dev.antomanc.kateki.ui.plan.PhaseHeroState
import dev.antomanc.kateki.ui.plan.PlanActions
import dev.antomanc.kateki.ui.plan.PlanFlowHost
import dev.antomanc.kateki.ui.plan.PlanFlowOverlay
import dev.antomanc.kateki.ui.plan.PlanSheetContent
import dev.antomanc.kateki.ui.plan.PlanUiState
import dev.antomanc.kateki.ui.plan.guardrailNote
import dev.antomanc.kateki.ui.settings.SettingsActions
import dev.antomanc.kateki.ui.settings.SettingsScreen
import dev.antomanc.kateki.ui.settings.SettingsSlots
import dev.antomanc.kateki.ui.settings.SettingsUiState
import dev.antomanc.kateki.ui.shared.ToastHost
import dev.antomanc.kateki.ui.trend.NutrientSheetContent
import dev.antomanc.kateki.ui.trend.TrendActions
import dev.antomanc.kateki.ui.trend.TrendPlan
import dev.antomanc.kateki.ui.trend.TrendScreen
import dev.antomanc.kateki.ui.trend.TrendUiState

private const val SHEET_PANE_FRACTION = 0.55f

/** The settings tab's state and what it does, plus the sections that own their own state. */
@Immutable
class SettingsTab(
    val state: SettingsUiState,
    val actions: SettingsActions,
    val slots: SettingsSlots,
)

/** The calorie plan, shared by the diary and the trend tab. */
@Immutable
class PlanTab(
    val state: PlanUiState,
    val actions: PlanActions,
)

/** What the app shows above every tab: nothing, the plan sheet, or the week's nutrients (trend tab only). */
@Immutable
sealed interface AppOverlay {
    data object None : AppOverlay

    data object Plan : AppOverlay

    data object Nutrients : AppOverlay

    companion object {
        private val all = listOf(None, Plan, Nutrients)

        /** Kept across rotation and process death as its index. */
        val Saver: Saver<AppOverlay, Int> = Saver(save = { all.indexOf(it) }, restore = { all.getOrElse(it) { None } })
    }
}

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
    CompositionLocalProvider(
        LocalUnits provides day.settings.units,
    ) {
        val wide =
            currentWindowAdaptiveInfoV2().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
        var overlay by rememberSaveable(stateSaver = AppOverlay.Saver) { mutableStateOf<AppOverlay>(AppOverlay.None) }
        // The tab the overlay was opened on: moving to another tab, by hand or from a shortcut, closes it.
        var overlayTab by rememberSaveable { mutableStateOf(tab) }
        LaunchedEffect(tab) {
            if (tab != overlayTab) {
                overlay = AppOverlay.None
                overlayTab = tab
            }
        }
        // A shortcut or the widget starts logging on the diary: nothing may stay open over it.
        LaunchedEffect(day.quickLog) {
            if (day.quickLog != null) {
                overlay = AppOverlay.None
                plan.actions.phases.onCloseFlow()
            }
        }
        LaunchedEffect(plan.state.flow) {
            if (plan.state.flow != PlanFlowOverlay.None) overlay = AppOverlay.None
        }
        LifecycleResumeEffect(Unit) {
            dayActions.onShown()
            plan.actions.onShown()
            onPauseOrDispose {}
        }
        // First-launch setup outranks the other sheets.
        val onboarding = day.showOnboarding && plan.state.isLoaded
        val shown = if (onboarding) AppOverlay.None else overlay
        val phaseChip = diaryPhaseChip(plan.state.hero)
        val checkInDue = plan.state.checkIn is CheckInStatus.Due
        val onOpenCheckIn: (() -> Unit)? =
            if (checkInDue) {
                if (plan.state.phase != null) {
                    plan.actions.phases::onOpenCheckIn
                } else {
                    { onTabSelect(KatekiTab.TREND) }
                }
            } else {
                null
            }
        val limitGuardrail =
            plan.state.guardrails.active
                .firstOrNull { it.level == GuardrailLevel.LIMIT }
        val links =
            DayLinks(
                openSettings = { onTabSelect(KatekiTab.SETTINGS) },
                openPlan = { overlay = AppOverlay.Plan },
                phaseChip = phaseChip,
                openTrend = { onTabSelect(KatekiTab.TREND) },
                onOpenCheckIn = onOpenCheckIn,
                level3Notice =
                    limitGuardrail?.let { guardrail ->
                        { noticeModifier ->
                            MarginNote(
                                note = guardrailNote(guardrail),
                                modifier = noticeModifier,
                                onPrimaryAction = { plan.actions.phases.onGuardrailAction(guardrail) },
                                onWhy = { plan.actions.phases.onOpenGuardrail(guardrail) },
                            )
                        }
                    },
            )
        Box(modifier.fillMaxSize()) {
            KatekiNavigation(
                selected = tab,
                onSelect = onTabSelect,
                wide = wide,
                pendingUpdate = settings.slots.pendingUpdate,
                hideBottomBar = tab == KatekiTab.DIARY && day.isSelecting,
            ) {
                Box(Modifier.fillMaxSize().turnPage(tab.ordinal)) {
                    when (tab) {
                        KatekiTab.DIARY -> {
                            DayScreen(day, dayActions, links, camera, renderSheets = wide)
                        }

                        KatekiTab.TREND -> {
                            TrendScreen(
                                trend,
                                trendActions,
                                TrendPlan(
                                    plan.state,
                                    plan.actions,
                                    onOpen = { overlay = AppOverlay.Plan },
                                    onOpenNutrients = { overlay = AppOverlay.Nutrients },
                                    onOpenDay = { date ->
                                        dayActions.onOpenDiaryDate(date)
                                        onTabSelect(KatekiTab.DIARY)
                                    },
                                ),
                            )
                        }

                        KatekiTab.SETTINGS -> {
                            SettingsScreen(settings.state, settings.actions, settings.slots)
                        }
                    }
                }
            }
            // On the inner display the sheets take the right pane, as the meal sheet does;
            // on compact displays, diary sheets also cover the bottom NavigationBar cleanly.
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(if (wide) SHEET_PANE_FRACTION else 1f),
            ) {
                if (!wide && tab == KatekiTab.DIARY && day.isLoaded) {
                    DaySheets(day, dayActions, links, camera)
                    if (day.overlay !is DayOverlay.None) {
                        DayToast(day, dayActions, links, Modifier.align(Alignment.BottomCenter).imePadding())
                    }
                }
                PlanSheets(
                    plan,
                    planOpen = shown == AppOverlay.Plan,
                    onPlanDismiss = { overlay = AppOverlay.None },
                )
                trend.nutrients?.let { report ->
                    InkSheet(
                        visible = shown == AppOverlay.Nutrients && tab == KatekiTab.TREND,
                        onDismiss = { overlay = AppOverlay.None },
                        dismissLabel = stringResource(R.string.sheet_close),
                        topInset = 72.dp,
                    ) {
                        NutrientSheetContent(report)
                    }
                }
                PlanToast(plan, Modifier.align(Alignment.BottomCenter))
            }
            // Full-screen phase rituals and first-launch onboarding own the entire viewport (no sheet peeking).
            PlanFlowHost(plan.state, plan.actions)
            InkFullScreen(
                visible = onboarding,
                onDismiss = { plan.actions.onFinishOnboarding() },
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    OnboardingContent(
                        state = plan.state,
                        actions = plan.actions,
                        diet = settings.state.settings.diet.profile,
                        onDietChange = settings.actions::onDietProfileChange,
                        onUnitsChange = settings.actions::onUnitsChange,
                        onFinish = { openSettings ->
                            plan.actions.onFinishOnboarding()
                            if (openSettings) onTabSelect(KatekiTab.SETTINGS)
                        },
                        modifier = Modifier.widthIn(max = 560.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanSheets(
    plan: PlanTab,
    planOpen: Boolean,
    onPlanDismiss: () -> Unit,
) {
    val dismiss = stringResource(R.string.sheet_close)
    InkSheet(visible = planOpen, onDismiss = onPlanDismiss, dismissLabel = dismiss, topInset = HeadingPeek) {
        PlanSheetContent(plan.state, plan.actions)
    }
}

@Composable
private fun diaryPhaseChip(hero: PhaseHeroState): String? =
    when (hero) {
        PhaseHeroState.NoPhase -> {
            null
        }

        is PhaseHeroState.Cutting -> {
            val total = hero.totalWeeks
            if (total != null) {
                stringResource(R.string.diary_chip_cut_of, hero.week, total)
            } else {
                stringResource(R.string.diary_chip_cut, hero.week)
            }
        }

        is PhaseHeroState.OnBreak -> {
            stringResource(R.string.diary_chip_break, hero.day, hero.totalDays)
        }

        is PhaseHeroState.Maintaining -> {
            stringResource(R.string.diary_chip_maintain)
        }

        is PhaseHeroState.Bulking -> {
            stringResource(R.string.diary_chip_bulk, hero.week)
        }
    }

@Composable
private fun PlanToast(
    plan: PlanTab,
    modifier: Modifier = Modifier,
) {
    ToastHost(toast = plan.state.toast, onTimeout = plan.actions::onToastTimeout, modifier = modifier)
}
