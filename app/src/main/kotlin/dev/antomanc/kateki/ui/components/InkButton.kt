package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme

/** How much a button asks for: one primary per surface, a secondary beside it, the rest as text. */
enum class InkButtonKind { PRIMARY, SECONDARY, TEXT }

/**
 * The app's one button. Primary is an ink pill with paper text, secondary a pill outlined by the
 * rule, text a bare label; all three are 48dp tall. None of them uses the accent, which marks
 * selection only (DESIGN.md, The One Seal Rule).
 */
@Composable
fun InkButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: InkButtonKind = InkButtonKind.PRIMARY,
    enabled: Boolean = true,
) {
    val colors = KatekiTheme.colors
    val surface =
        when (kind) {
            InkButtonKind.PRIMARY -> Modifier.background(if (enabled) colors.primaryButton else colors.track)
            InkButtonKind.SECONDARY -> Modifier.border(1.dp, colors.rule, CircleShape)
            InkButtonKind.TEXT -> Modifier
        }
    val textColor =
        when {
            !enabled -> colors.inkSecondary
            kind == InkButtonKind.PRIMARY -> colors.canvas
            else -> colors.ink
        }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .then(surface)
            .pressScale(enabled = enabled, onClickLabel = label, onClick = onClick)
            .padding(horizontal = if (kind == InkButtonKind.TEXT) 12.dp else 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = if (kind == InkButtonKind.PRIMARY) KatekiTheme.type.smallMedium else KatekiTheme.type.small,
            color = textColor,
            textAlign = TextAlign.Center,
        )
    }
}
