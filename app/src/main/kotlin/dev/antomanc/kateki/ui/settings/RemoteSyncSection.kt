package dev.antomanc.kateki.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.shared.PillField
import dev.antomanc.kateki.ui.shared.SectionTitle
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.persistentListOf

private val SyncUrlKeyboard =
    KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)

/**
 * Opt-in self-hosted MCP agent sync configuration (off by default).
 * Stays quiet as a single Off/On switch until enabled, then reveals the HTTPS server URL,
 * Keystore-backed sync token, manual sync action, and live status line.
 */
@Composable
fun RemoteSyncSection(
    state: RemoteSyncUiState,
    actions: RemoteSyncActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(modifier) {
        SectionTitle(stringResource(R.string.settings_agent_sync))
        Text(stringResource(R.string.settings_agent_sync_body), style = type.small, color = colors.inkSecondary)
        Spacer(Modifier.height(12.dp))
        SegmentedSwitch(
            segments = persistentListOf(Segment(stringResource(R.string.health_off)), Segment(stringResource(R.string.health_on))),
            selectedIndex = if (state.enabled) 1 else 0,
            onSelect = { index -> actions.onEnabledChange(index == 1) },
            showCheck = false,
        )
        AnimatedVisibility(state.enabled) {
            Column(Modifier.padding(top = 4.dp)) {
                SyncFieldLabel(stringResource(R.string.sync_server_url))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    PillField(
                        value = state.serverUrlDraft,
                        onValueChange = actions::onServerUrlDraftChange,
                        placeholder = stringResource(R.string.sync_server_url_hint),
                        keyboardOptions = SyncUrlKeyboard,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.canSaveUrl) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .heightIn(min = 44.dp)
                                .pressScale(onClick = actions::onServerUrlSave)
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(stringResource(R.string.ai_key_save), style = type.smallMedium, color = colors.ink)
                        }
                    }
                }
                if (state.serverUrlDraft.isNotEmpty() && !state.draftValid) {
                    Text(
                        stringResource(R.string.sync_server_url_invalid),
                        style = type.small,
                        color = colors.error,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (state.canEditToken) {
                    SyncFieldLabel(stringResource(R.string.sync_token_label))
                    if (state.hasToken) {
                        SavedSyncToken(actions::onTokenClear)
                    } else {
                        SyncTokenField(actions::onTokenSave)
                    }
                }
                Spacer(Modifier.height(14.dp))
                InkButton(
                    label = stringResource(if (state.status == RemoteSyncUiStatus.Syncing) R.string.sync_working else R.string.sync_now),
                    onClick = actions::onSyncNow,
                    enabled = state.canSyncNow,
                    kind = InkButtonKind.SECONDARY,
                    modifier = Modifier.fillMaxWidth(),
                )
                SyncStatusLine(state.status)
                AgentNotebook(state, actions)
            }
        }
    }
}

@Composable
private fun SyncFieldLabel(text: String) {
    Text(
        text,
        style = KatekiTheme.type.label,
        color = KatekiTheme.colors.inkSecondary,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
    )
}

@Composable
private fun SyncTokenField(onSave: (String) -> Unit) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val field = rememberTextFieldState()
    val hint = stringResource(R.string.sync_token_hint)

    fun save() {
        val token = field.text.toString()
        if (token.isBlank()) return
        onSave(token)
        field.edit { replace(0, length, "") }
    }
    BasicSecureTextField(
        state = field,
        textStyle = type.body.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        onKeyboardAction = { save() },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        decorator = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(colors.field)
                    .border(1.dp, colors.rule, CircleShape)
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (field.text.isEmpty()) Text(hint, style = type.body, color = colors.placeholder, maxLines = 1)
                    inner()
                }
                if (field.text.isNotBlank()) {
                    Box(
                        Modifier.heightIn(min = 40.dp).pressScale(onClick = ::save).padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(stringResource(R.string.ai_key_save), style = type.smallMedium, color = colors.ink)
                    }
                }
            }
        },
    )
}

@Composable
private fun SavedSyncToken(onRemove: () -> Unit) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(CircleShape)
            .border(1.dp, colors.rule, CircleShape)
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("••••••••", style = type.label, color = colors.ink)
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.sync_token_saved),
            style = type.small,
            color = colors.inkSecondary,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier.heightIn(min = 40.dp).pressScale(onClick = onRemove).padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.ai_key_remove), style = type.smallMedium, color = colors.inkSecondary)
        }
    }
}

@Composable
private fun SyncStatusLine(status: RemoteSyncUiStatus) {
    val colors = KatekiTheme.colors
    val text =
        when (status) {
            RemoteSyncUiStatus.Idle -> stringResource(R.string.sync_status_idle)
            RemoteSyncUiStatus.Syncing -> stringResource(R.string.sync_working)
            is RemoteSyncUiStatus.Synced -> stringResource(R.string.sync_status_ok, status.revision)
            is RemoteSyncUiStatus.Failed -> stringResource(R.string.sync_status_failed, status.message)
        }
    val color = if (status is RemoteSyncUiStatus.Failed) colors.error else colors.inkSecondary
    Text(
        text,
        style = KatekiTheme.type.small,
        color = color,
        modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
}
