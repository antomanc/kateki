package dev.antomanc.kateki.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.theme.KatekiTheme

/** Wide enough for the longest label, Impostazioni, in the mono label face. */
private val RailWidth = 104.dp

/** The three places in the app. The diary is home; the dock lives only there. */
enum class KatekiTab(
    val label: Int,
    val icon: ImageVector,
) {
    DIARY(R.string.tab_diary, InkIcons.Diary),
    TREND(R.string.tab_trend, InkIcons.Trend),
    SETTINGS(R.string.tab_settings, InkIcons.Settings),
}

/**
 * Material 3 navigation in Washi and Sumi: a bar on the cover display, a rail from the medium
 * width class up. Paper colours, a hairline instead of elevation, a quiet `fill` indicator, ink
 * for the selected tab and mono labels. The bar steps aside while the keyboard is up, so the
 * dock sits on the keyboard.
 */
@Composable
fun KatekiNavigation(
    selected: KatekiTab,
    onSelect: (KatekiTab) -> Unit,
    wide: Boolean,
    modifier: Modifier = Modifier,
    pendingUpdate: Boolean = false,
    hideBottomBar: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = KatekiTheme.colors
    val showBar = !wide && !hideBottomBar
    var barHeight by remember { mutableIntStateOf(0) }
    Row(modifier.fillMaxSize().background(colors.canvas)) {
        if (wide) {
            NavigationRail(
                containerColor = colors.canvas,
                contentColor = colors.inkSecondary,
                modifier = Modifier.width(RailWidth),
            ) {
                Spacer(Modifier.height(12.dp))
                KatekiTab.entries.forEach { tab ->
                    NavigationRailItem(
                        selected = tab == selected,
                        onClick = { onSelect(tab) },
                        icon = { TabIcon(tab, pendingUpdate) },
                        label = { TabLabel(tab) },
                        colors =
                            NavigationRailItemDefaults.colors(
                                selectedIconColor = colors.ink,
                                selectedTextColor = colors.ink,
                                indicatorColor = colors.fill,
                                unselectedIconColor = colors.inkSecondary,
                                unselectedTextColor = colors.inkSecondary,
                            ),
                        modifier = Modifier.fillMaxWidth().testTag("tab_${tab.name.lowercase()}"),
                    )
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(colors.hairline))
        }
        Column(Modifier.weight(1f)) {
            Box(
                Modifier
                    .weight(1f)
                    .then(if (showBar) Modifier.consumeWindowInsets(WindowInsets(bottom = barHeight)) else Modifier),
            ) { content() }
            if (showBar) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
                NavigationBar(
                    modifier =
                        Modifier.onSizeChanged {
                            barHeight = it.height
                        },
                    containerColor = colors.canvas,
                    contentColor = colors.inkSecondary,
                    tonalElevation = 0.dp,
                ) {
                    KatekiTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = tab == selected,
                            onClick = { onSelect(tab) },
                            icon = { TabIcon(tab, pendingUpdate) },
                            label = { TabLabel(tab) },
                            colors =
                                NavigationBarItemDefaults.colors(
                                    selectedIconColor = colors.ink,
                                    selectedTextColor = colors.ink,
                                    indicatorColor = colors.fill,
                                    unselectedIconColor = colors.inkSecondary,
                                    unselectedTextColor = colors.inkSecondary,
                                ),
                            modifier = Modifier.testTag("tab_${tab.name.lowercase()}"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIcon(tab: KatekiTab, pendingUpdate: Boolean) {
    val marked = tab == KatekiTab.SETTINGS && pendingUpdate
    Box(Modifier.size(22.dp)) {
        Icon(tab.icon, contentDescription = if (marked) stringResource(R.string.release_pending) else null, modifier = Modifier.size(22.dp))
        if (marked) Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(KatekiTheme.colors.accent, CircleShape))
    }
}

@Composable
private fun TabLabel(tab: KatekiTab) {
    Text(stringResource(tab.label), style = KatekiTheme.type.label, maxLines = 1)
}
