package dev.antomanc.kateki.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.InkSheet
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlin.math.roundToInt

internal enum class SettingsPart(
    @StringRes val title: Int,
) {
    AI(R.string.ai_title),
    THEME(R.string.settings_theme),
    UNITS(R.string.settings_units),
    DIET(R.string.settings_diet),
    SUPPLEMENTS(R.string.settings_supplements),
    HEALTH(R.string.settings_health),
    ASSISTANT(R.string.settings_assistant),
    AGENT_SYNC(R.string.settings_agent_sync),
    USUALS(R.string.settings_usuals),
    PRODUCTS(R.string.settings_memory),
    BACKUP(R.string.settings_backup),
    RELEASE(R.string.release_title),
    APPS(R.string.settings_other_apps),
}

/**
 * Store layout coordinates, not scroll percentages. The provider form, locale and text scale
 * all move the headings. Only mounted sections belong in the index, including on Android 14.
 */
@Composable
internal fun IndexAnchor(part: SettingsPart, positions: SnapshotStateMap<SettingsPart, Int>) {
    DisposableEffect(part, positions) { onDispose { positions.remove(part) } }
    Spacer(Modifier.onPlaced { positions[part] = it.positionInParent().y.roundToInt() })
}

@Composable
internal fun SettingsHeading(onOpen: () -> Unit) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.settings_title),
            style = type.titleItalic,
            color = colors.ink,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .pressScale(onClick = onOpen)
                .testTag("settings_index")
                .padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(InkIcons.Index, null, Modifier.size(18.dp), tint = colors.inkSecondary)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.settings_index), style = type.smallMedium, color = colors.ink)
        }
    }
}

@Composable
internal fun SettingsIndex(
    visible: Boolean,
    positions: SnapshotStateMap<SettingsPart, Int>,
    onJump: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val title = stringResource(R.string.settings_index)
    val close = stringResource(R.string.sheet_close)
    InkSheet(visible, onDismiss = onClose, dismissLabel = close, topInset = 64.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(
                    rememberScrollState(),
                ).navigationBarsPadding()
                .padding(horizontal = 22.dp)
                .padding(bottom = 16.dp)
                .semantics {
                    paneTitle =
                        title
                },
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = type.titleItalic, color = colors.ink, modifier = Modifier.weight(1f).semantics { heading() })
                Box(Modifier.size(48.dp).pressScale(onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(InkIcons.Close, close, Modifier.size(18.dp), tint = colors.inkSecondary)
                }
            }
            SettingsPart.entries.forEach { part ->
                val y = positions[part] ?: return@forEach
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .pressScale { onJump(y) }
                        .testTag("index_" + part.name)
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(part.title), style = type.body, color = colors.ink, modifier = Modifier.weight(1f))
                    Icon(InkIcons.ChevronRight, null, Modifier.size(16.dp), tint = colors.inkSecondary)
                }
            }
        }
    }
}
