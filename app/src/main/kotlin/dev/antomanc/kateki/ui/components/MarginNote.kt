package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.core.model.GuardrailLevel
import dev.antomanc.kateki.ui.theme.KatekiTheme

private val RuleWidth = 2.dp
private val RuleGap = 12.dp
private const val WHY_TAG = "why"

/**
 * A guardrail's words, all from string resources. [limitValue] is the clamped figure a Level 3
 * note shows in `error` ("1.450 kcal"); [whyLabel] opens the reasoning ("Perché?").
 */
@Immutable
data class MarginNoteModel(
    val level: GuardrailLevel,
    val body: String,
    val title: String? = null,
    val limitValue: String? = null,
    val primaryActionLabel: String? = null,
    val whyLabel: String? = null,
    val dismissLabel: String? = null,
)

/**
 * The three guardrail levels as structure, never as alarm (DESIGN.md, The Paper Rule):
 * - [GuardrailLevel.INFO]: a quiet `·` and a muted line, with an inline `Perché?` link.
 * - [GuardrailLevel.ADVISORY]: a 2 dp ink rule down the left margin, title and body, text actions.
 * - [GuardrailLevel.LIMIT]: the same rule, with the clamped [MarginNoteModel.limitValue] in
 *   `error`, the only coloured text a guardrail may carry.
 * Actions show only when their label is set.
 */
@Composable
fun MarginNote(
    note: MarginNoteModel,
    modifier: Modifier = Modifier,
    onPrimaryAction: () -> Unit = {},
    onWhy: () -> Unit = {},
    onDismiss: () -> Unit = {},
) {
    if (note.level == GuardrailLevel.INFO) {
        InfoNote(note, onWhy, modifier)
        return
    }
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(
        modifier
            .fillMaxWidth()
            .drawBehind { drawRect(colors.ink, size = Size(RuleWidth.toPx(), size.height)) }
            .padding(start = RuleWidth + RuleGap, top = 2.dp, bottom = 2.dp),
    ) {
        if (note.title != null || note.limitValue != null) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(note.title.orEmpty(), style = type.body, color = colors.ink, modifier = Modifier.weight(1f))
                if (note.level == GuardrailLevel.LIMIT && note.limitValue != null) {
                    Text(note.limitValue, style = type.rowKcal, color = colors.error, maxLines = 1)
                }
            }
        }
        Text(note.body, style = type.small, color = colors.inkSecondary, modifier = Modifier.padding(top = 2.dp))
        val actions =
            listOfNotNull(
                note.primaryActionLabel?.let { NoteAction(it, emphasized = true, onPrimaryAction) },
                note.whyLabel?.let { NoteAction(it, emphasized = false, onWhy) },
                note.dismissLabel?.let { NoteAction(it, emphasized = false, onDismiss) },
            )
        if (actions.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                actions.forEach { action ->
                    Box(
                        Modifier
                            .heightIn(min = 40.dp)
                            .pressScale(onClickLabel = action.label, onClick = action.onClick),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            action.label,
                            style = if (action.emphasized) type.smallMedium else type.small,
                            color = if (action.emphasized) colors.ink else colors.inkSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private class NoteAction(
    val label: String,
    val emphasized: Boolean,
    val onClick: () -> Unit,
)

@Composable
private fun InfoNote(
    note: MarginNoteModel,
    onWhy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val why by rememberUpdatedState(onWhy)
    val linkStyle = TextLinkStyles(SpanStyle(color = colors.ink, textDecoration = TextDecoration.Underline))
    val text =
        remember(note, linkStyle) {
            buildAnnotatedString {
                append(note.body)
                note.whyLabel?.let { label ->
                    append("  ")
                    withLink(LinkAnnotation.Clickable(WHY_TAG, linkStyle) { why() }) { append(label) }
                }
            }
        }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("·", style = type.label, color = colors.inkSecondary)
        Text(text, style = type.small, color = colors.inkSecondary)
    }
}
