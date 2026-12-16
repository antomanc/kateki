package dev.antomanc.kateki.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.then
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Supplement
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.shared.PillField
import dev.antomanc.kateki.ui.shared.SectionTitle
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.trend.amount
import dev.antomanc.kateki.ui.trend.nutrientGroupName
import dev.antomanc.kateki.ui.trend.nutrientName
import dev.antomanc.kateki.ui.trend.unitSymbol
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.flow.drop
import java.text.DecimalFormatSymbols
import java.time.DayOfWeek
import java.time.format.TextStyle

private const val MAX_AMOUNT_CHARS = 7
private const val SUMMARY_DOSES = 2

/**
 * Supplements, under the diet profile: each one a name, its nutrients per day taken and the days
 * of the week. They count in the trend tab's nutrient panel from the day they are added, and
 * never in a meal or in Health Connect.
 */
@Composable
internal fun SupplementsSection(
    supplements: ImmutableList<Supplement>,
    onSave: (SupplementDraft) -> Unit,
    onDelete: (Long) -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    // Saved with the screen: folding or unfolding the phone keeps a supplement half written.
    var editor by rememberSaveable(stateSaver = SupplementEditorSaver) { mutableStateOf<SupplementEditorState>(SupplementEditorState.Idle) }
    val editing = (editor as? SupplementEditorState.Editing)
    val close = { editor = SupplementEditorState.Idle }
    val save = { draft: SupplementDraft ->
        onSave(draft)
        editor = SupplementEditorState.Idle
    }
    Column {
        SectionTitle(stringResource(R.string.settings_supplements))
        Text(stringResource(R.string.settings_supplements_body), style = type.small, color = colors.inkSecondary)
        Spacer(Modifier.height(8.dp))
        supplements.forEachIndexed { index, supplement ->
            if (index > 0) Hairline()
            if (editing != null && editing.draft.id == supplement.id) {
                SupplementEditor(editing, onChange = { editor = it }, onSave = save, onCancel = close)
            } else {
                SupplementRow(
                    supplement,
                    onEdit = {
                        editor =
                            SupplementEditorState.Editing(
                                SupplementDraft(supplement.id, supplement.name, supplement.doses, supplement.days),
                            )
                    },
                    onDelete = { onDelete(supplement.id) },
                )
            }
        }
        if (editing != null && editing.draft.id == null) {
            if (supplements.isNotEmpty()) Hairline()
            SupplementEditor(editing, onChange = { editor = it }, onSave = save, onCancel = close)
        } else if (editing == null) {
            AddRow(
                stringResource(R.string.supplement_add),
                { editor = SupplementEditorState.Editing(SupplementDraft()) },
                Modifier.testTag("supplement_add"),
            )
        }
    }
}

@Composable
private fun Hairline() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(KatekiTheme.colors.hairline))
}

@Composable
private fun SupplementRow(
    supplement: Supplement,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val editLabel = stringResource(R.string.supplement_edit)
    val removeLabel = stringResource(R.string.supplement_remove)
    val doses =
        supplement.doses.entries
            .sortedBy { it.key.ordinal }
            .map { (nutrient, amount) -> "${nutrientName(nutrient)} ${formats.amount(amount)} ${unitSymbol(nutrient.unit)}" }
    val shown = doses.take(SUMMARY_DOSES) + listOfNotNull(if (doses.size > SUMMARY_DOSES) "+${doses.size - SUMMARY_DOSES}" else null)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(supplement.name, style = type.body, color = colors.ink, maxLines = 1)
            Text(
                (shown + daysLabel(supplement.days.toImmutableSet())).joinToString(" · "),
                style = type.label,
                color = colors.inkSecondary,
            )
        }
        IconAction(InkIcons.Edit, editLabel, onEdit)
        IconAction(InkIcons.Trash, removeLabel, onDelete)
    }
}

@Composable
private fun IconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .pressScale(onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = KatekiTheme.colors.inkSecondary, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun AddRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Row(
        modifier.fillMaxWidth().height(44.dp).pressScale(onClickLabel = label, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(InkIcons.Plus, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = KatekiTheme.type.small, color = colors.ink)
    }
}

/** "Every day", or the days in the locale's short names: "Mon, Thu". */
@Composable
private fun daysLabel(days: ImmutableSet<DayOfWeek>): String {
    if (days.isEmpty() || days.size == DayOfWeek.entries.size) return stringResource(R.string.supplement_every_day)
    val locale = LocalConfiguration.current.locales[0]
    return days.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, locale) }
}

@Composable
private fun SupplementEditor(
    editing: SupplementEditorState.Editing,
    onChange: (SupplementEditorState.Editing) -> Unit,
    onSave: (SupplementDraft) -> Unit,
    onCancel: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val draft = editing.draft
    val change = { next: SupplementDraft -> onChange(editing.copy(draft = next)) }
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).testTag("supplement_editor")) {
        PillField(
            value = draft.name,
            onValueChange = { change(draft.copy(name = it)) },
            placeholder = stringResource(R.string.supplement_name_hint),
        )
        draft.doses.entries.sortedBy { it.key.ordinal }.forEach { (nutrient, amount) ->
            // Keyed, so a field's text stays with its nutrient when rows come and go.
            key(nutrient) {
                DoseRow(
                    nutrient = nutrient,
                    amount = amount,
                    onAmount = { change(draft.copy(doses = draft.doses + (nutrient to it))) },
                    onRemove = { change(draft.copy(doses = draft.doses - nutrient)) },
                )
            }
        }
        if (editing.pickingNutrient) {
            NutrientPicker(exclude = draft.doses.keys.toImmutableSet()) { nutrient ->
                onChange(SupplementEditorState.Editing(draft.copy(doses = draft.doses + (nutrient to 0.0)), pickingNutrient = false))
            }
        } else {
            AddRow(
                stringResource(R.string.supplement_add_nutrient),
                { onChange(editing.copy(pickingNutrient = true)) },
                Modifier.padding(top = 4.dp),
            )
        }
        Text(
            stringResource(R.string.supplement_days),
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
        )
        DayPicker(draft.days.toImmutableSet()) { change(draft.copy(days = it)) }
        val ready = draft.name.isNotBlank() && draft.doses.values.any { it > 0.0 }
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            InkButton(stringResource(R.string.supplement_save), { onSave(draft) }, enabled = ready)
            InkButton(stringResource(R.string.supplement_cancel), onCancel, kind = InkButtonKind.SECONDARY)
        }
    }
}

@Composable
private fun DoseRow(
    nutrient: Nutrient,
    amount: Double,
    onAmount: (Double) -> Unit,
    onRemove: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val name = nutrientName(nutrient)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = type.small, color = colors.ink, modifier = Modifier.weight(1f))
        AmountField(amount, onAmount, name, Modifier.width(88.dp))
        Text(
            unitSymbol(nutrient.unit),
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.width(28.dp).padding(start = 6.dp),
        )
        IconAction(InkIcons.Close, stringResource(R.string.supplement_remove_nutrient, name), onRemove)
    }
}

internal fun exactText(
    amount: Double,
    separator: Char,
): String =
    amount
        .toBigDecimal()
        .stripTrailingZeros()
        .toPlainString()
        .replace('.', separator)

private val DecimalOnly =
    InputTransformation.maxLengthReject(MAX_AMOUNT_CHARS).then {
        if (!isDecimal(asCharSequence())) revertAllChanges()
    }

private fun isSeparator(char: Char) = char == ',' || char == '.'

private fun isDecimal(text: CharSequence) = text.all { it.isDigit() || isSeparator(it) } && text.count(::isSeparator) <= 1

/** A small field for a dose: digits and one decimal separator, comma or point alike. */
@Composable
private fun AmountField(
    amount: Double,
    onAmount: (Double) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val separator = DecimalFormatSymbols.getInstance(LocalConfiguration.current.locales[0]).decimalSeparator
    // The saved dose exactly, without grouping or rounding, so opening it changes nothing.
    val state = rememberTextFieldState(if (amount > 0.0) exactText(amount, separator) else "")
    val current by rememberUpdatedState(onAmount)
    LaunchedEffect(state) {
        // Only what the user types reaches the draft.
        snapshotFlow { state.text.toString() }.drop(1).collect { text ->
            current(text.replace(',', '.').toDoubleOrNull() ?: 0.0)
        }
    }
    BasicTextField(
        state = state,
        inputTransformation = DecimalOnly,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = KatekiTheme.type.macro.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.semantics { contentDescription = label },
        decorator = { field ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(colors.field)
                    .border(1.dp, colors.rule, CircleShape)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) { field() }
        },
    )
}

/** Show only the active nutrient family, keeping the dose unit beside each selectable name. */
@Composable
private fun NutrientPicker(
    exclude: ImmutableSet<Nutrient>,
    onPick: (Nutrient) -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    var expanded by rememberSaveable { mutableStateOf(exclude.firstOrNull()?.group?.name) }
    Column(Modifier.padding(top = 8.dp).testTag("supplement_picker")) {
        Nutrient.entries
            .filter { it !in exclude && it != Nutrient.ALCOHOL }
            .groupBy { it.group }
            .forEach { (group, nutrients) ->
                val open = expanded == group.name
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .pressScale {
                            expanded = if (open) null else group.name
                        }.testTag("supplement_group_${group.name}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(nutrientGroupName(group), style = type.body, color = colors.ink, modifier = Modifier.weight(1f))
                    Text(nutrients.size.toString(), style = type.label, color = colors.inkSecondary)
                    Icon(
                        InkIcons.ChevronDown,
                        null,
                        Modifier.padding(start = 8.dp).size(16.dp).rotate(if (open) 180f else 0f),
                        tint = colors.accent,
                    )
                }
                if (open) {
                    nutrients.forEach { nutrient ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .pressScale { onPick(nutrient) }
                                .padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(nutrientName(nutrient), style = type.small, color = colors.ink, modifier = Modifier.weight(1f))
                            Text(unitSymbol(nutrient.unit), style = type.label, color = colors.inkSecondary)
                            Icon(InkIcons.Plus, null, Modifier.padding(start = 8.dp).size(18.dp), tint = colors.accent)
                        }
                    }
                }
                Hairline()
            }
    }
}

/** Seven round toggles, Monday first; none or all of them selected means every day. */
@Composable
private fun DayPicker(
    days: ImmutableSet<DayOfWeek>,
    onChange: (Set<DayOfWeek>) -> Unit,
) {
    val colors = KatekiTheme.colors
    val locale = LocalConfiguration.current.locales[0]
    val everyDay = days.isEmpty() || days.size == DayOfWeek.entries.size
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        DayOfWeek.entries.forEach { day ->
            val on = everyDay || day in days
            val name = day.getDisplayName(TextStyle.FULL, locale)
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .then(if (on) Modifier.background(colors.fill) else Modifier)
                    .border(1.dp, colors.rule, CircleShape)
                    .semantics {
                        selected = on
                        contentDescription = name
                    }.pressScale(role = Role.Checkbox) {
                        val current = if (everyDay) DayOfWeek.entries.toSet() else days
                        val next = if (day in current) current - day else current + day
                        // Taking it on no day at all makes no sense: back to every day.
                        onChange(if (next.isEmpty() || next.size == DayOfWeek.entries.size) emptySet() else next)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    day.getDisplayName(TextStyle.NARROW, locale),
                    style = KatekiTheme.type.label,
                    color = if (on) colors.ink else colors.inkSecondary,
                )
            }
        }
    }
}

/** The open editor as plain values, so rememberSaveable keeps it across a fold or a rotation. */
private val SupplementEditorSaver: Saver<SupplementEditorState, Any> =
    listSaver(
        save = { state ->
            when (state) {
                SupplementEditorState.Idle -> {
                    emptyList()
                }

                is SupplementEditorState.Editing -> {
                    val draft = state.draft
                    listOf(
                        draft.id ?: NEW_SUPPLEMENT,
                        draft.name,
                        draft.doses.entries.joinToString(";") { (nutrient, amount) -> "${nutrient.name}=$amount" },
                        draft.days.joinToString(",") { it.value.toString() },
                        state.pickingNutrient,
                    )
                }
            }
        },
        restore = { values ->
            if (values.isEmpty()) {
                SupplementEditorState.Idle
            } else {
                val doses =
                    (values[2] as String)
                        .split(';')
                        .filter { it.isNotEmpty() }
                        .associate { entry ->
                            val (name, amount) = entry.split('=')
                            Nutrient.valueOf(name) to amount.toDouble()
                        }
                val days =
                    (values[3] as String)
                        .split(',')
                        .filter { it.isNotEmpty() }
                        .map { DayOfWeek.of(it.toInt()) }
                        .toSet()
                val id = (values[0] as Long).takeUnless { it == NEW_SUPPLEMENT }
                SupplementEditorState.Editing(SupplementDraft(id, values[1] as String, doses, days), values[4] as Boolean)
            }
        },
    )

/** Stands for a null id, which a saved list cannot hold. */
private const val NEW_SUPPLEMENT = -1L
