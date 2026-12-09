package dev.antomanc.kateki.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.ImmutableList

@Immutable
data class Segment(
    val label: String,
    val hint: String? = null,
)

/**
 * A whisper-light segmented switch: 1 dp rule, warm-stone fill on the active segment, muted ink
 * elsewhere. Used for one-tap clarifications and settings choices.
 */
@Composable
fun SegmentedSwitch(
    segments: ImmutableList<Segment>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showCheck: Boolean = true,
    enabled: Boolean = true,
) {
    val colors = KatekiTheme.colors
    Row(
        modifier
            .border(1.dp, colors.rule, RoundedCornerShape(9.dp))
            .padding(2.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        segments.forEachIndexed { index, segment ->
            SegmentButton(segment, selected = index == selectedIndex, showCheck = showCheck, enabled = enabled) { onSelect(index) }
        }
    }
}

@Composable
private fun SegmentButton(
    segment: Segment,
    selected: Boolean,
    showCheck: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val background by animateColorAsState(if (selected) colors.fill else colors.fill.copy(alpha = 0f), Motion.settle(), label = "seg")
    val content by animateColorAsState(if (selected) colors.ink else colors.inkSecondary, Motion.settle(), label = "segText")
    Row(
        Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(background)
            .semantics { this.selected = selected }
            .pressScale(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected && showCheck) {
            Icon(InkIcons.Check, contentDescription = null, tint = content, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(segment.label, style = type.small, color = content, maxLines = 1)
        segment.hint?.let {
            Spacer(Modifier.width(4.dp))
            Text(it, style = type.label, color = colors.stone, maxLines = 1)
        }
    }
}
