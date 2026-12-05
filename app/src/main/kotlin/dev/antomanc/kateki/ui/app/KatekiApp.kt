package dev.antomanc.kateki.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.day.DayActions
import dev.antomanc.kateki.ui.day.DayLinks
import dev.antomanc.kateki.ui.day.DayScreen
import dev.antomanc.kateki.ui.day.DayToast
import dev.antomanc.kateki.ui.day.DayUiState
import dev.antomanc.kateki.ui.day.SettingsActions
import dev.antomanc.kateki.ui.day.SettingsScreen
import dev.antomanc.kateki.ui.day.SettingsSlots
import dev.antomanc.kateki.ui.day.TrendActions
import dev.antomanc.kateki.ui.day.TrendScreen
import dev.antomanc.kateki.ui.day.TrendUiState

/** The settings tab's state and what it does, plus the sections that own their own state. */
@Immutable
class SettingsTab(
    val settings: UserSettings,
    val actions: SettingsActions,
    val slots: SettingsSlots,
)

/** The whole app: the three tabs behind one navigation bar (or rail on the inner display). */
@Composable
fun KatekiApp(
    tab: KatekiTab,
    onTabSelect: (KatekiTab) -> Unit,
    day: DayUiState,
    dayActions: DayActions,
    trend: TrendUiState,
    trendActions: TrendActions,
    settings: SettingsTab,
    camera: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val wide =
        currentWindowAdaptiveInfoV2().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val links = DayLinks(settings.actions) { onTabSelect(KatekiTab.SETTINGS) }
    KatekiNavigation(tab, onTabSelect, wide, modifier) {
        when (tab) {
            KatekiTab.DIARY -> {
                DayScreen(day, dayActions, links, camera)
            }

            KatekiTab.TREND -> {
                TrendScreen(trend, trendActions)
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
}
