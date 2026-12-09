package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.theme.KatekiTheme

private val FlowGutter = 22.dp

/** A flow sheet's scrolling page, with the sheets' gutters. */
@Composable
internal fun FlowPage(
    tag: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = FlowGutter)
            .padding(top = 6.dp, bottom = 24.dp)
            .testTag(tag),
        content = content,
    )
}

/** A full-width button at the foot of a step. */
@Composable
internal fun WideInkButton(
    label: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
) = InkButton(
    label = label,
    onClick = onClick,
    modifier = modifier.fillMaxWidth().testTag(tag),
    kind = if (primary) InkButtonKind.PRIMARY else InkButtonKind.SECONDARY,
    enabled = enabled,
)

/** A quiet text button ("Ripristina", "Personalizza ›"). */
@Composable
internal fun TextAction(
    label: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = InkButton(label = label, onClick = onClick, modifier = modifier.testTag(tag), kind = InkButtonKind.TEXT)

/** A mono uppercase marker ("CONSIGLIATO", "AUTO · CUT") in a hairline capsule. */
@Composable
internal fun MonoBadge(
    text: String,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Text(
        text.uppercase(),
        style = KatekiTheme.type.badge,
        color = colors.inkSecondary,
        maxLines = 1,
        modifier =
            modifier
                .border(1.dp, colors.rule, RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** A hairline across the page. */
@Composable
internal fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(KatekiTheme.colors.hairline))
}

/** A section title inside a flow step. */
@Composable
internal fun StepHeading(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        style = KatekiTheme.type.sectionItalic,
        color = KatekiTheme.colors.ink,
        modifier = modifier.padding(top = 14.dp, bottom = 6.dp),
    )
}

/**
 * A single-choice row with something on its left ([leading]), a title, a line under it and a
 * badge; the chosen one carries the check.
 */
@Composable
internal fun RadioRow(
    title: String,
    body: String?,
    selected: Boolean,
    tag: String,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = KatekiTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics { this.selected = selected }
            .pressScale(role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Box(Modifier.padding(end = 14.dp)) { leading() }
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = KatekiTheme.type.body, color = colors.ink, modifier = Modifier.weight(1f, fill = false))
                badge?.let { MonoBadge(it, Modifier.padding(start = 8.dp)) }
            }
            body?.let { Text(it, style = KatekiTheme.type.small, color = colors.inkSecondary, modifier = Modifier.padding(top = 2.dp)) }
        }
        if (selected) {
            Icon(InkIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.padding(start = 8.dp).size(16.dp))
        }
    }
}
