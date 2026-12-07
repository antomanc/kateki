package dev.antomanc.kateki.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.shared.SectionTitle
import dev.antomanc.kateki.ui.theme.KatekiTheme

private const val ZIP = "application/zip"

/**
 * Export the notebook to a file the user picks, or replace it with one. Restoring asks first:
 * it overwrites everything on this phone.
 */
@Composable
fun BackupSection(
    state: BackupState,
    actions: BackupActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    var confirming by rememberSaveable { mutableStateOf(false) }
    val export =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ZIP)) { uri ->
            uri?.let { actions.onExport(it.toString()) }
        }
    val restore =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                confirming = false
                actions.onRestore(uri.toString())
            }
        }
    val working = state == BackupState.Working
    Column(modifier) {
        SectionTitle(stringResource(R.string.settings_backup))
        Text(stringResource(R.string.backup_body), style = KatekiTheme.type.small, color = colors.inkSecondary)
        Column(Modifier.padding(top = 6.dp)) {
            ActionRow(stringResource(R.string.backup_export), enabled = !working, showDivider = false) {
                export.launch(actions.suggestedName())
            }
            ActionRow(stringResource(R.string.backup_restore), enabled = !working, showDivider = true) { confirming = !confirming }
            AnimatedVisibility(confirming) {
                Column {
                    Text(stringResource(R.string.backup_restore_warning), style = KatekiTheme.type.small, color = colors.inkSecondary)
                    ActionRow(
                        stringResource(R.string.backup_restore_choose),
                        enabled = !working,
                        showDivider = false,
                        tint = colors.accent,
                    ) {
                        restore.launch(arrayOf(ZIP, "application/octet-stream"))
                    }
                }
            }
        }
        BackupStatus(state)
    }
}

@Composable
private fun BackupStatus(state: BackupState) {
    val text =
        when (state) {
            BackupState.Idle -> {
                return
            }

            BackupState.Working -> {
                stringResource(R.string.backup_working)
            }

            is BackupState.Exported -> {
                pluralStringResource(R.plurals.backup_exported, state.summary.meals, state.summary.meals)
            }

            is BackupState.Restored -> {
                pluralStringResource(R.plurals.backup_restored, state.summary.meals, state.summary.meals)
            }

            is BackupState.Failed -> {
                stringResource(
                    when {
                        state.notABackup -> R.string.backup_not_a_backup
                        state.restoring -> R.string.backup_failed_restore
                        else -> R.string.backup_failed_export
                    },
                )
            }
        }
    val color = if (state is BackupState.Failed) KatekiTheme.colors.error else KatekiTheme.colors.inkSecondary
    Text(
        text,
        style = KatekiTheme.type.small,
        color = color,
        modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** A row that does something: label, a chevron, hairlines between rows. */
@Composable
private fun ActionRow(
    label: String,
    enabled: Boolean,
    showDivider: Boolean,
    tint: Color = KatekiTheme.colors.ink,
    onClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    Column {
        if (showDivider) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .pressScale(role = Role.Button, enabled = enabled, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = KatekiTheme.type.body, color = if (enabled) tint else colors.inkSecondary, modifier = Modifier.weight(1f))
            Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
        }
    }
}
