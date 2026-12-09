package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList

/**
 * One line of a ledger: [label] on the left, [value] right-aligned in mono, an optional [delta]
 * ("−120") before it. [indented] lines are a breakdown of the line above; [muted] ones are context.
 */
@Immutable
data class LedgerRow(
    val label: String,
    val value: String,
    val delta: String? = null,
    val indented: Boolean = false,
    val muted: Boolean = false,
)

/**
 * The accounting table of the Weekly Check-in's `Il conto` and the milestone recap: Inter labels,
 * tabular mono figures on one right edge, and an optional [totalRow] under a rule in Newsreader.
 */
@Composable
fun LedgerTable(
    rows: ImmutableList<LedgerRow>,
    modifier: Modifier = Modifier,
    totalRow: LedgerRow? = null,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(modifier.fillMaxWidth()) {
        rows.forEach { row ->
            LedgerLine(row, labelStyle = if (row.indented) type.small else type.body, valueStyle = type.label)
        }
        if (totalRow != null) {
            Spacer(
                Modifier
                    .padding(top = 4.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.rule),
            )
            LedgerLine(totalRow, labelStyle = type.body, valueStyle = type.rowKcal, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun LedgerLine(
    row: LedgerRow,
    labelStyle: TextStyle,
    valueStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val text = if (row.muted) colors.inkSecondary else colors.ink
    Row(
        modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(start = if (row.indented) 14.dp else 0.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(row.label, style = labelStyle, color = text, modifier = Modifier.weight(1f))
        row.delta?.let { Text(it, style = KatekiTheme.type.label, color = colors.inkSecondary, maxLines = 1) }
        Text(row.value, style = valueStyle, color = text, maxLines = 1)
    }
}
