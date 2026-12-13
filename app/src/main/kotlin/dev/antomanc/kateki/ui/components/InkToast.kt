package dev.antomanc.kateki.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

private val MaxToastWidth = 420.dp
private val ToastShape = RoundedCornerShape(22.dp)

/** One toast to show: [key] changes when a new message replaces the current one. */
@Immutable
data class InkToastContent(
    val key: Any,
    val message: String,
    val actionLabel: String?,
)

/**
 * Transient confirmation: a compact raised pill, centred over the content, with an optional undo.
 * [onAction] gets the [InkToastContent.key] of the toast whose button was pressed: while one toast
 * cross-fades into the next, both are drawn, and the press belongs to the one under the finger.
 * It wraps its text (up to [MaxToastWidth]) so it never reads as a full-width banner. The last
 * content stays on screen while the pill fades out, so it leaves whole, never as an empty shrinking
 * capsule; a new message replacing a visible one cross-fades inside the pill as it resizes.
 */
@Composable
fun InkToast(
    content: InkToastContent?,
    onAction: (key: Any) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val still = LocalReducedMotion.current
    val last = remember { LastToast() }
    if (content != null) last.value = content
    AnimatedVisibility(
        visible = content != null,
        enter = if (still) EnterTransition.None else fadeIn(Motion.settle()) + slideInVertically(Motion.settle<IntOffset>()) { it / 4 },
        exit = if (still) ExitTransition.None else fadeOut(Motion.settle()) + slideOutVertically(Motion.settle<IntOffset>()) { it / 4 },
        modifier = modifier,
    ) {
        val shown = last.value ?: return@AnimatedVisibility
        Box(
            Modifier
                .padding(horizontal = 16.dp)
                .widthIn(max = MaxToastWidth)
                .heightIn(min = 44.dp)
                .shadow(12.dp, ToastShape, ambientColor = colors.shade, spotColor = colors.shade)
                .clip(ToastShape)
                .background(colors.sheet)
                .border(1.dp, colors.rule, ToastShape)
                .then(if (still) Modifier else Modifier.animateContentSize(Motion.settle()))
                .semantics { liveRegion = LiveRegionMode.Polite },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = shown,
                contentKey = { it.key },
                transitionSpec = {
                    if (still) {
                        EnterTransition.None togetherWith ExitTransition.None using null
                    } else {
                        fadeIn(Motion.settle()) togetherWith fadeOut(Motion.settle()) using null
                    }
                },
                label = "toast",
            ) { toast ->
                Row(
                    Modifier.padding(start = 18.dp, end = if (toast.actionLabel != null) 4.dp else 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        toast.message,
                        style = type.small,
                        color = colors.ink,
                        // Alone, a wrapped message stays centred in the pill; next to an action it
                        // reads left to right into it.
                        textAlign = if (toast.actionLabel == null) TextAlign.Center else TextAlign.Start,
                        modifier = Modifier.weight(1f, fill = false).padding(vertical = 11.dp),
                    )
                    if (toast.actionLabel != null) {
                        Text(
                            toast.actionLabel,
                            style = type.smallMedium,
                            color = colors.accent,
                            modifier =
                                Modifier
                                    .padding(start = 6.dp)
                                    .clip(ToastShape)
                                    .pressScale(onClick = { onAction(toast.key) })
                                    .heightIn(min = 48.dp)
                                    .wrapContentHeight()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

private class LastToast {
    var value: InkToastContent? = null
}
