package dev.antomanc.kateki.ui.day

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import kotlinx.collections.immutable.ImmutableList

/** The names that fit on the line, and how many more there are. */
@Immutable
internal data class NameSummary(
    val shown: String,
    val hidden: Int,
)

/**
 * Keeps as many whole names as [fits] one line together with the "+N" count of the rest, so a
 * name is never cut in half. One name is always shown: if even that does not fit, the caller
 * ellipsizes it and keeps the count.
 */
internal fun summarizeNames(
    names: List<String>,
    fits: (String) -> Boolean,
): NameSummary {
    require(names.isNotEmpty())
    for (shownCount in names.size downTo 2) {
        val hidden = names.size - shownCount
        val shown = names.take(shownCount).joinToString(", ")
        if (fits(if (hidden > 0) "$shown +$hidden" else shown)) return NameSummary(shown, hidden)
    }
    return NameSummary(names.first(), names.size - 1)
}

/** One line: "pasta di semola, pesto vegano +1". */
@Composable
internal fun IngredientSummary(
    names: ImmutableList<String>,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val summary =
            remember(names, style, width) {
                summarizeNames(names) { text ->
                    !measurer.measure(text, style, maxLines = 1, constraints = Constraints(maxWidth = width)).hasVisualOverflow
                }
            }
        Row {
            Text(
                summary.shown,
                style = style,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (summary.hidden > 0) Text(" +${summary.hidden}", style = style, color = color, maxLines = 1)
        }
    }
}
