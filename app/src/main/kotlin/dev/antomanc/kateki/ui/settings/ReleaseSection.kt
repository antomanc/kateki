package dev.antomanc.kateki.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.antomanc.kateki.BuildConfig
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.shared.SectionTitle
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.updates.REPOSITORY
import dev.antomanc.kateki.updates.UpdateCenter
import dev.antomanc.kateki.updates.UpdatePhase
import dev.antomanc.kateki.updates.UpdateState
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import java.io.File

/** A quiet, opt-in action at the point where someone is already interested in the project. No prompt or click counter. */
@Composable
internal fun ReleaseSection(
    center: UpdateCenter,
    state: UpdateState,
    supported: Boolean = BuildConfig.GITHUB_UPDATES,
    version: String = BuildConfig.VERSION_NAME,
) {
    val handler = LocalUriHandler.current
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    var error by remember { mutableStateOf(false) }
    val open: (String) -> Unit = { url ->
        error =
            try {
                handler.openUri(url)
                false
            } catch (_: IllegalArgumentException) {
                true
            }
    }
    Column {
        SectionTitle(stringResource(R.string.release_title))
        Text("Kateki  ·  $version", style = type.rowTitle, color = colors.ink)
        if (supported) {
            UpdateControls(center, state, open) { error = it }
        }
        InkButton(
            stringResource(R.string.release_star),
            { open(REPOSITORY) },
            Modifier.fillMaxWidth(),
            kind = InkButtonKind.TEXT,
        )
        if (error) Text(stringResource(R.string.release_open_error), style = type.small, color = colors.error)
    }
}

@Composable
private fun UpdateControls(center: UpdateCenter, state: UpdateState, open: (String) -> Unit, error: (Boolean) -> Unit) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val scope = rememberCoroutineScope()
    val release = state.visible
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        allowed = BuildConfig.GITHUB_UPDATES && context.packageManager.canRequestPackageInstalls()
        onPauseOrDispose {}
    }
    val status =
        when (state.phase) {
            UpdatePhase.IDLE -> null
            UpdatePhase.CURRENT -> R.string.release_current
            UpdatePhase.CHECKING -> R.string.release_checking
            UpdatePhase.DOWNLOADING -> R.string.release_downloading
            UpdatePhase.READY -> if (allowed) R.string.release_verified else R.string.release_permission
            UpdatePhase.OFFLINE -> R.string.release_unavailable
            UpdatePhase.INVALID -> R.string.release_invalid
        }
    Column {
        Text(
            stringResource(R.string.release_daily),
            style = type.small,
            color = colors.inkSecondary,
            modifier = Modifier.padding(vertical = 10.dp),
        )
        SegmentedSwitch(
            segments = persistentListOf(Segment(stringResource(R.string.health_off)), Segment(stringResource(R.string.health_on))),
            selectedIndex = if (state.automatic) 1 else 0,
            onSelect = { scope.launch { center.daily(it == 1) } },
            showCheck = false,
        )
        if (release != null) {
            val megabytes = (release.bytes + BYTES_PER_MB - 1) / BYTES_PER_MB
            InkButton(
                stringResource(R.string.release_notes, release.version, megabytes),
                { open(release.notes) },
                Modifier.fillMaxWidth(),
                kind = InkButtonKind.TEXT,
            )
        }
        if (status != null) {
            Text(
                stringResource(status),
                style = type.small,
                color = colors.inkSecondary,
                modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        val full = Modifier.fillMaxWidth().padding(top = 8.dp)
        when {
            release == null -> {
                InkButton(
                    stringResource(R.string.release_check),
                    { scope.launch { center.checkForUpdates(manual = true) } },
                    full,
                    kind = InkButtonKind.SECONDARY,
                    enabled = !state.busy,
                )
            }

            state.phase != UpdatePhase.READY -> {
                InkButton(stringResource(R.string.release_download), { scope.launch { center.download() } }, full, enabled = !state.busy)
            }

            !allowed -> {
                InkButton(stringResource(R.string.release_allow), { error(!context.openInstallSettings()) }, full)
            }

            else -> {
                InkButton(
                    stringResource(R.string.release_install),
                    { scope.launch { center.verifiedFile()?.let { error(!context.openInstaller(it)) } } },
                    full,
                )
            }
        }
        if (release != null) {
            if (state.phase == UpdatePhase.INVALID || state.phase == UpdatePhase.OFFLINE) {
                InkButton(
                    stringResource(R.string.release_check),
                    { scope.launch { center.checkForUpdates(manual = true) } },
                    Modifier.fillMaxWidth(),
                    kind = InkButtonKind.TEXT,
                )
            }
            InkButton(
                stringResource(R.string.release_skip),
                { scope.launch { center.skip() } },
                Modifier.fillMaxWidth(),
                kind = InkButtonKind.TEXT,
                enabled = !state.busy,
            )
        }
    }
}

private const val BYTES_PER_MB = 1_000_000L

private fun Context.openInstallSettings() =
    launchSystem { Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", packageName, null)) }

private fun Context.openInstaller(apk: File) =
    launchSystem {
        val uri = FileProvider.getUriForFile(this, "$packageName.updates", apk)
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

private fun Context.launchSystem(build: () -> Intent): Boolean =
    try {
        startActivity(build())
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: SecurityException) {
        false
    }
