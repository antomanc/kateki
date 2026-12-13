package dev.antomanc.kateki.ui.shared

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.InkToast
import dev.antomanc.kateki.ui.components.InkToastContent
import kotlinx.coroutines.delay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** A toast with a button stays longer, so there is time to reach it. */
private val ActionToastDuration = 4200.milliseconds
private val ToastDuration = 2400.milliseconds

/** How long [toast] stays before its owner is told it timed out. */
internal fun toastDuration(toast: Toast): Duration = if (toast.action != null) ActionToastDuration else ToastDuration

/**
 * Shows the state holder's [toast] above the navigation bar, times it out through [onTimeout]
 * and passes its button to [onAction] with the id of the toast that was pressed; a press on a
 * toast already being replaced is dropped here, and the holder checks the id again. Every tab
 * shows its toasts through this one host.
 */
@Composable
fun ToastHost(
    toast: Toast?,
    onTimeout: (toastId: Long) -> Unit,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 84.dp,
    onAction: (toastId: Long, action: ToastAction) -> Unit = { _, _ -> },
) {
    val timeout by rememberUpdatedState(onTimeout)
    val accessibility = LocalAccessibilityManager.current
    toast?.let {
        LaunchedEffect(it.id, accessibility) {
            val duration = toastDuration(it).inWholeMilliseconds
            delay(
                accessibility?.calculateRecommendedTimeoutMillis(
                    originalTimeoutMillis = duration,
                    containsText = true,
                    containsControls = it.action != null,
                ) ?: duration,
            )
            timeout(it.id)
        }
    }
    InkToast(
        content =
            toast?.let {
                InkToastContent(
                    key = it.id,
                    message = it.message.text(),
                    actionLabel =
                        when (it.action) {
                            ToastAction.UNDO -> stringResource(R.string.toast_undo)
                            ToastAction.OPEN_SETTINGS -> stringResource(R.string.toast_open_settings)
                            ToastAction.SEPARATE -> stringResource(R.string.toast_separate)
                            null -> null
                        },
                )
            },
        onAction = { key ->
            val pressed = toast?.takeIf { it.id == key }
            pressed?.action?.let { onAction(pressed.id, it) }
        },
        modifier = modifier.navigationBarsPadding().padding(bottom = bottomPadding),
    )
}
