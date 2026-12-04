package dev.antomanc.kateki.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion

/** Transient confirmation in inverse ink, with an optional undo action. */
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
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.inverse)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(message.orEmpty(), style = type.small, color = colors.onInverse, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
            if (actionLabel != null) {
                Text(
                    actionLabel,
                    style = type.smallMedium.copy(textDecoration = TextDecoration.Underline),
                    color = colors.onInverse,
                    modifier = Modifier.pressScale(onClick = onAction).padding(horizontal = 10.dp, vertical = 12.dp),
                )
            }
        }
    }
}
