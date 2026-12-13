package dev.antomanc.kateki.ui.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.then
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.inkArrival
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.components.rememberSyncedTextFieldState
import dev.antomanc.kateki.ui.theme.KatekiTheme

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = KatekiTheme.type.sectionItalic,
        color = KatekiTheme.colors.ink,
        modifier = Modifier.padding(top = 24.dp, bottom = 10.dp).semantics { heading() },
    )
}

/** One option of a single-choice list: label, a check when selected, hairlines between rows. */
@Composable
internal fun ChoiceRow(
    label: String,
    selected: Boolean,
    showDivider: Boolean,
    onSelect: () -> Unit,
) {
    val colors = KatekiTheme.colors
    Column {
        if (showDivider) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .semantics { this.selected = selected }
                .pressScale(role = Role.RadioButton, onClick = onSelect),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = KatekiTheme.type.body, color = colors.ink, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(20.dp).inkArrival(selected, 200) { remaining ->
                    scale(1f - 0.7f * remaining) { this@inkArrival.drawContent() }
                },
                contentAlignment = Alignment.CenterEnd,
            ) {
                if (selected) Icon(InkIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
internal fun PillField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    BasicTextField(
        state = rememberSyncedTextFieldState(value, onValueChange),
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = type.body.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = keyboardOptions,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = placeholder },
        decorator = { field ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(colors.field)
                    .border(1.dp, colors.rule, CircleShape)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(placeholder, style = type.body, color = colors.placeholder, maxLines = 1)
                field()
            }
        },
    )
}

/** A small field for a positive whole number, in tabular figures. */
@Composable
internal fun NumberField(
    value: Int,
    onValue: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state =
        rememberSyncedTextFieldState(value.toString()) { text ->
            text.toIntOrNull()?.takeIf { it > 0 }?.let(onValue)
        }
    DigitsInput(state, modifier)
}

/**
 * The same field holding the digits exactly as typed, empty included, for a form that judges the
 * value itself (and says so, by enabling its save).
 */
@Composable
internal fun DigitsField(
    text: String,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    horizontalPadding: Dp = 16.dp,
    imeAction: ImeAction = ImeAction.Default,
) = DigitsInput(rememberSyncedTextFieldState(text, onTextChange), modifier, enabled, horizontalPadding, imeAction)

@Composable
private fun DigitsInput(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    horizontalPadding: Dp = 16.dp,
    imeAction: ImeAction = ImeAction.Default,
) {
    val colors = KatekiTheme.colors
    BasicTextField(
        state = state,
        enabled = enabled,
        inputTransformation = DigitsOnly,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = KatekiTheme.type.macro.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
        modifier = modifier,
        decorator = { field ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(colors.field)
                    .border(1.dp, colors.rule, CircleShape)
                    .padding(horizontal = horizontalPadding),
                contentAlignment = Alignment.CenterStart,
            ) { field() }
        },
    )
}

private const val MAX_DIGITS = 5

private val DigitsOnly =
    InputTransformation.maxLengthReject(MAX_DIGITS).then {
        if (!asCharSequence().all(Char::isDigit)) revertAllChanges()
    }
