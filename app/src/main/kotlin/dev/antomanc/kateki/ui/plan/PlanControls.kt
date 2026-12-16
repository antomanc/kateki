package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.then
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.BodyMass
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import java.time.DayOfWeek

/** A mono label above a control, as in the settings. */
@Composable
internal fun FieldLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        style = KatekiTheme.type.label,
        color = KatekiTheme.colors.inkSecondary,
        modifier = modifier.padding(top = 14.dp, bottom = 6.dp),
    )
}

/** A quiet line of explanation. */
@Composable
internal fun Hint(
    text: String,
    modifier: Modifier = Modifier,
    warning: Boolean = false,
) {
    Text(
        text,
        style = KatekiTheme.type.small,
        color = if (warning) KatekiTheme.colors.ink else KatekiTheme.colors.inkSecondary,
        modifier = modifier,
    )
}

/** One choice among a few short values, as equal round pills. */
@Composable
internal fun <T> OptionPills(
    options: ImmutableList<T>,
    selected: T?,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    tagPrefix: String,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { index, option ->
            Pill(
                text = label(option),
                active = option == selected,
                role = Role.RadioButton,
                onClick = { onSelect(option) },
                modifier = Modifier.weight(1f).testTag("${tagPrefix}_$index"),
            )
        }
    }
}

/** The seven days as round toggles, Monday first; [single] makes it a one-day choice. */
@Composable
internal fun WeekdayPicker(
    selected: ImmutableSet<DayOfWeek>,
    onToggle: (DayOfWeek) -> Unit,
    tagPrefix: String,
    modifier: Modifier = Modifier,
    single: Boolean = false,
) {
    val labels = WeekdayLabels.map { stringResource(it) }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DayOfWeek.entries.forEachIndexed { index, day ->
            Pill(
                text = labels[index],
                active = day in selected,
                role = if (single) Role.RadioButton else Role.Checkbox,
                onClick = { onToggle(day) },
                modifier = Modifier.weight(1f).testTag("${tagPrefix}_${day.value}"),
                height = 40,
            )
        }
    }
}

private val WeekdayLabels =
    listOf(
        R.string.weekday_mon,
        R.string.weekday_tue,
        R.string.weekday_wed,
        R.string.weekday_thu,
        R.string.weekday_fri,
        R.string.weekday_sat,
        R.string.weekday_sun,
    )

@Composable
private fun Pill(
    text: String,
    active: Boolean,
    role: Role,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Int = 44,
) {
    val colors = KatekiTheme.colors
    Box(
        modifier
            .height(height.dp)
            .clip(CircleShape)
            .background(if (active) colors.fill else colors.fill.copy(alpha = 0f))
            .border(1.dp, colors.rule, CircleShape)
            .semantics { this.selected = active }
            .pressScale(role = role, onClickLabel = text, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = KatekiTheme.type.label,
            color = if (active) colors.ink else colors.inkSecondary,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A number field that saves when the keyboard is done or focus leaves. While the text is not a
 * value [parse] accepts, the border turns to the error colour; leaving then puts the last saved
 * value back. An empty field saves null when [allowEmpty].
 */
@Composable
internal fun <T : Any> CommitNumberField(
    value: T?,
    format: (T) -> String,
    parse: (String) -> T?,
    onCommit: (T?) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    decimal: Boolean = false,
    allowEmpty: Boolean = false,
    placeholder: String = "",
    suffix: String? = null,
) {
    val colors = KatekiTheme.colors
    val shown = value?.let(format).orEmpty()
    val state = rememberTextFieldState(shown)
    val focusManager = LocalFocusManager.current
    val currentShown by rememberUpdatedState(shown)
    val currentParse by rememberUpdatedState(parse)
    var focused by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }

    LaunchedEffect(shown) { if (!focused && state.text.toString() != shown) state.setTextAndPlaceCursorAtEnd(shown) }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { text ->
            invalid = !(text.isBlank() && allowEmpty) && currentParse(text) == null
        }
    }

    fun commit() {
        val text = state.text.toString()
        when {
            text == currentShown -> Unit
            text.isBlank() && allowEmpty -> onCommit(null)
            parse(text) != null -> onCommit(parse(text))
            else -> state.setTextAndPlaceCursorAtEnd(currentShown)
        }
    }

    BasicTextField(
        state = state,
        inputTransformation = if (decimal) DecimalOnly else DigitsOnly,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = KatekiTheme.type.macro.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions =
            KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = ImeAction.Done),
        onKeyboardAction = { focusManager.clearFocus() },
        modifier =
            modifier
                .onFocusChanged { focus ->
                    if (focused && !focus.isFocused) commit()
                    if (!focused && focus.isFocused) state.edit { selection = TextRange(0, length) }
                    focused = focus.isFocused
                }.semantics {
                    contentDescription = label
                    if (invalid) error(label)
                },
        decorator = { field ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(colors.field)
                    .border(1.dp, if (invalid) colors.error else colors.rule, CircleShape)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (state.text.isEmpty()) Text(placeholder, style = KatekiTheme.type.macro, color = colors.placeholder, maxLines = 1)
                    field()
                }
                suffix?.let { Text(it, style = KatekiTheme.type.label, color = colors.inkSecondary) }
            }
        },
    )
}

/** A labelled [CommitNumberField] for whole numbers within [range]. */
@Composable
internal fun IntField(
    label: String,
    value: Int?,
    range: IntRange,
    onCommit: (Int?) -> Unit,
    modifier: Modifier = Modifier,
    allowEmpty: Boolean = false,
    suffix: String? = null,
) {
    Column(modifier) {
        FieldLabel(label)
        CommitNumberField(
            value = value,
            format = { it.toString() },
            parse = { text -> text.toIntOrNull()?.takeIf { it in range } },
            onCommit = onCommit,
            label = label,
            allowEmpty = allowEmpty,
            suffix = suffix,
        )
    }
}

private const val MAX_DIGITS = 5

private val DigitsOnly =
    InputTransformation.maxLengthReject(MAX_DIGITS).then {
        if (!asCharSequence().all(Char::isDigit)) revertAllChanges()
    }

private val DecimalOnly =
    InputTransformation.maxLengthReject(MAX_DIGITS).then {
        val text = asCharSequence()
        val separators = text.count(::isSeparator)
        if (!text.all { it.isDigit() || isSeparator(it) } || separators > 1) revertAllChanges()
    }

private fun isSeparator(char: Char) = char == '.' || char == ','

private val PlausibleKg = 30.0..300.0

/** Kilograms typed with either decimal separator, within a plausible human range. */
internal fun parseKg(text: String, unit: BodyMass = BodyMass.KG): Double? =
    text.replace(',', '.').toDoubleOrNull()?.let(unit::toKg)?.takeIf {
        it in
            PlausibleKg
    }
