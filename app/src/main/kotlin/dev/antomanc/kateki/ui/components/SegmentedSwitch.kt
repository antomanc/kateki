package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.ImmutableList

@Immutable
data class Segment(
    val label: String,
    val hint: String? = null,
)

/**
 * The rule is deliberately more compact than its finger targets. Switch the entire group to
 * a vertical list when one label would otherwise consume a neighbour's space. Measure the actual
 * translations, not the screen: this can live in half a foldable or at the end of a question.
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
    val space = markSpace(segments, showCheck)
    Layout(
        modifier =
            modifier
                .selectableGroup()
                .drawBehind {
                    val inset = 7.dp.toPx()
                    if (size.height > inset * 2) {
                        drawRoundRect(
                            colors.rule,
                            Offset(0f, inset),
                            Size(size.width, size.height - inset * 2),
                            CornerRadius(9.dp.toPx()),
                            Stroke(1.dp.toPx()),
                        )
                    }
                }.padding(horizontal = 2.dp),
        content = {
            segments.forEachIndexed { index, segment ->
                SegmentButton(segment, selected = index == selectedIndex, space, enabled) { onSelect(index) }
            }
        },
    ) { children, constraints ->
        val widths = children.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val stack = widths.sum() > constraints.maxWidth
        val width = constraints.constrainWidth(widths.sum())
        val choices =
            children.mapIndexed { i, child ->
                child.measure(Constraints.fixedWidth(if (stack) width else widths[i]))
            }
        val height = if (stack) choices.sumOf { it.height } else choices.maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            var offset = 0
            choices.forEach {
                if (stack) {
                    it.placeRelative(0, offset)
                    offset += it.height
                } else {
                    it.placeRelative(offset, (height - it.height) / 2)
                    offset += it.width
                }
            }
        }
    }
}

/** An answer replaces its signed delta with a check. Both use the same trailing column. */
@Composable
private fun markSpace(segments: ImmutableList<Segment>, showCheck: Boolean): Dp {
    if (!showCheck) return 0.dp
    if (segments.none { it.hint != null }) return 14.dp
    val measure = rememberTextMeasurer()
    val style = KatekiTheme.type.label
    val width = segments.maxOf { measure.measure(it.hint ?: if (segments.size == 2) "" else "−99P", style).size.width }
    return with(LocalDensity.current) { maxOf(14.dp, width.toDp()) }
}

@Composable
private fun SegmentButton(
    segment: Segment,
    selected: Boolean,
    space: Dp,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val wash by animateFloatAsState(
        if (selected) 1f else 0f,
        if (LocalReducedMotion.current) snap() else Motion.ease(if (selected) 220 else 120),
        label = "segment wash",
    )
    Row(
        Modifier
            .widthIn(min = 48.dp)
            .heightIn(min = 48.dp)
            .semantics { this.selected = selected }
            .pressScale(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .drawBehind {
                val inset = 9.dp.toPx()
                val reach = size.width * (1f - wash) / 2f
                drawRoundRect(
                    colors.fill,
                    Offset(reach, inset),
                    Size(size.width * wash, (size.height - inset * 2).coerceAtLeast(0f)),
                    CornerRadius(7.dp.toPx()),
                    alpha = wash,
                )
            }.padding(horizontal = if (space > 0.dp) 6.dp else 9.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            segment.label,
            style = type.small,
            color = if (selected) colors.ink else colors.inkSecondary,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (space > 0.dp) {
            Box(Modifier.padding(start = 4.dp).width(space), contentAlignment = Alignment.Center) {
                if (selected) {
                    Icon(InkIcons.Check, contentDescription = null, tint = colors.ink, modifier = Modifier.size(14.dp))
                } else if (segment.hint != null) {
                    Text(segment.hint, style = type.label, color = colors.inkSecondary)
                }
            }
        }
    }
}
