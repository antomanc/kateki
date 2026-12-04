package dev.antomanc.kateki.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion

private val MaxToastWidth = 420.dp
private val ToastShape = RoundedCornerShape(22.dp)

/**
 * Transient confirmation: a compact raised pill, centred over the content, with an optional undo.
 * It wraps its text (up to [MaxToastWidth]) so it never reads as a full-width banner.
 */
@Composable
fun InkToast(
    message: String?,
    actionLabel: String?,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(Motion.settle()) + slideInVertically(Motion.settle<IntOffset>()) { it / 4 },
        exit = fadeOut(Motion.settle()) + slideOutVertically(Motion.settle<IntOffset>()) { it / 4 },
        modifier = modifier,
    ) {
        Row(
            Modifier
                .padding(horizontal = 16.dp)
                .widthIn(max = MaxToastWidth)
                .heightIn(min = 44.dp)
                .shadow(12.dp, ToastShape, ambientColor = colors.shade, spotColor = colors.shade)
                .clip(ToastShape)
                .background(colors.sheet)
                .border(1.dp, colors.rule, ToastShape)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(start = 18.dp, end = if (actionLabel != null) 4.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                message.orEmpty(),
                style = type.small,
                color = colors.ink,
                modifier = Modifier.weight(1f, fill = false).padding(vertical = 11.dp),
            )
            if (actionLabel != null) {
                Text(
                    actionLabel,
                    style = type.smallMedium,
                    color = colors.accent,
                    modifier =
                        Modifier
                            .padding(
                                start = 6.dp,
                            ).clip(ToastShape)
                            .pressScale(onClick = onAction)
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                )
            }
        }
    }
}
