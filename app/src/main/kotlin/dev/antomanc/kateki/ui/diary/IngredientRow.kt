package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DiaryDisplayPreferences
import dev.antomanc.kateki.core.model.FoodMass
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.ui.components.FoodIconView
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.SourceBadge
import dev.antomanc.kateki.ui.components.SwipeToRemove
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.flow.drop
import kotlin.math.roundToInt

private val RowGutter = 22.dp

/**
 * A planned ingredient's lock: [pinned] keeps its grams through every refinement. Ink when locked,
 * muted when free; never the accent, which marks the active field.
 */
@Immutable
internal class IngredientPin(
    val pinned: Boolean,
    val onToggle: () -> Unit,
)

@Composable
internal fun IngredientRow(
    item: MealItem,
    expanded: Boolean,
    showDivider: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    onGramsChange: (Double?) -> Unit,
    onGramsSettle: () -> Unit,
    modifier: Modifier = Modifier,
    /** The planner's lock beside the grams; meals logged in the diary have none. */
    pin: IngredientPin? = null,
    /** Optional Copy/Move trigger shown beside Remove inside a logged meal's expanded row. */
    onTransfer: (() -> Unit)? = null,
    editingExactGrams: Boolean = false,
    onEditExactGrams: (() -> Unit)? = null,
    display: DiaryDisplayPreferences = DiaryDisplayPreferences(),
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val removeLabel = stringResource(R.string.item_remove)
    val chip by animateColorAsState(if (expanded) colors.fill else Color.Transparent, Motion.settle(), label = "chip")
    var localEditingGrams by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(expanded) {
        if (!expanded) localEditingGrams = false
    }
    val showExactGrams = editingExactGrams || (expanded && localEditingGrams)
    val weightStateText = item.weightState.badge()?.lowercase()
    val isEstimate = item.source == NutritionSource.AI_ESTIMATE

    Column(modifier) {
        if (showDivider) {
            Box(
                Modifier
                    .padding(horizontal = RowGutter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.hairline),
            )
        }
        SwipeToRemove(onRemove = onRemove, removeLabel = removeLabel, surface = colors.sheet, enabled = enabled) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .pressScale(enabled = enabled, onClick = onClick)
                    .padding(horizontal = RowGutter, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FoodIconView(item = item, display = display, size = 24.dp, modifier = Modifier.padding(end = 10.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = type.body, color = colors.ink)
                    if (weightStateText != null || isEstimate) {
                        Row(
                            Modifier.padding(top = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (weightStateText != null) {
                                Text(weightStateText, style = type.label, color = colors.inkSecondary)
                            }
                            if (isEstimate) {
                                SourceBadge(item.source.badge())
                            }
                        }
                    }
                }
                pin?.let { PinToggle(it, item.name, enabled, Modifier.testTag("pin_${item.id}")) }
                if (showExactGrams) {
                    ExactGramsField(
                        initialGrams = item.grams,
                        pieceGrams = CountedFood.gramsFor(item.foodKey),
                        onPreview = onGramsChange,
                        label = stringResource(R.string.item_grams_input, item.name),
                        onCommit = {
                            localEditingGrams = false
                            onGramsSettle()
                        },
                    )
                } else {
                    val chipText: @Composable () -> Unit = {
                        Box(
                            Modifier
                                .heightIn(min = 48.dp)
                                .pressScale(
                                    enabled = enabled,
                                    onClickLabel = stringResource(R.string.item_grams_input, item.name),
                                ) {
                                    if (onEditExactGrams != null) {
                                        onEditExactGrams()
                                    } else {
                                        localEditingGrams = true
                                        if (!expanded) onClick()
                                    }
                                }.testTag("gram_chip_${item.id}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                formats.portion(item.grams),
                                style = type.macro,
                                color = colors.ink,
                                modifier =
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(chip)
                                        .border(1.dp, colors.rule, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                            )
                        }
                    }
                    if (pin != null) {
                        Box(Modifier.widthIn(min = 62.dp), contentAlignment = Alignment.CenterEnd) { chipText() }
                    } else {
                        chipText()
                    }
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.width(44.dp), contentAlignment = Alignment.CenterEnd) {
                    OdometerNumber(item.nutrients.kcal.roundToInt(), type.itemKcal, colors.ink)
                }
            }
        }
        AnimatedVisibility(
            expanded,
            enter = expandVertically(Motion.settle()) + fadeIn(),
            exit = shrinkVertically(Motion.settle()) + fadeOut(),
        ) {
            val details = remember { BringIntoViewRequester() }
            if (expanded && transition.currentState == EnterExitState.Visible) {
                LaunchedEffect(item.id) { details.bringIntoView() }
            }
            Column(Modifier.bringIntoViewRequester(details).background(colors.sheet).padding(bottom = 12.dp)) {
                val n = item.nutrients
                FlowRow(
                    Modifier.fillMaxWidth().padding(start = RowGutter, end = RowGutter - 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    // Hangs from the gutter like the name above.
                    Column {
                        Row {
                            MacroFigure(stringResource(R.string.macro_protein_letter), formats.decimal(n.protein), colors.protein)
                            Spacer(Modifier.width(18.dp))
                            MacroFigure(stringResource(R.string.macro_carbs_letter), formats.decimal(n.carbs), colors.carbs)
                            Spacer(Modifier.width(18.dp))
                            MacroFigure(stringResource(R.string.macro_fat_letter), formats.decimal(n.fat), colors.fat)
                        }
                        val provenance = listOfNotNull(item.source.badge(), weightStateText).joinToString(" · ")
                        if (provenance.isNotEmpty()) {
                            Text(
                                provenance,
                                style = type.label,
                                color = colors.inkSecondary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onTransfer != null) {
                            val copyLabel = stringResource(R.string.sheet_action_copy)
                            val copyDesc = stringResource(R.string.item_copy_cd, item.name)
                            Box(
                                Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .pressScale(enabled = enabled, onClickLabel = copyDesc, onClick = onTransfer)
                                    .semantics { contentDescription = copyDesc }
                                    .padding(horizontal = 12.dp)
                                    .testTag("item_copy_${item.id}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(copyLabel, style = type.small, color = colors.ink)
                            }
                        }
                        // A word, not a second trash can: the sheet's only trash icon deletes the whole meal.
                        Box(
                            Modifier
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .pressScale(enabled = enabled, onClickLabel = removeLabel, onClick = onRemove)
                                .semantics { contentDescription = removeLabel }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(removeLabel, style = type.small, color = colors.inkSecondary)
                        }
                    }
                }
            }
        }
    }
}

internal val QuantityPattern = Regex("""[0-9]{0,4}([.,][0-9]{0,2})?""")
private const val MAX_PORTION = 2000.0

internal fun FoodMass.input(grams: Double): String =
    display(grams)
        .toBigDecimal()
        .setScale(2, java.math.RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .toPlainString()

// Switching units only changes the text. Keep the unrounded mass until the next real edit.
private fun FoodMass.quantity(text: String, baseline: Double): Double? {
    if (text == input(baseline)) return baseline
    val value = text.replace(',', '.').toDoubleOrNull() ?: return null
    return (value * grams).takeIf { it > 0 && it <= MAX_PORTION }
}

@Composable
internal fun ExactGramsField(
    initialGrams: Double,
    label: String,
    onPreview: (Double?) -> Unit,
    onCommit: (Double) -> Unit,
    pieceGrams: Double? = null,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val defaultUnit = rememberFormats().units.food
    val original = rememberSaveable { initialGrams }
    var baseline by rememberSaveable { mutableStateOf(original) }
    var unit by rememberSaveable { mutableStateOf(defaultUnit) }
    var pieces by rememberSaveable { mutableStateOf(pieceGrams != null && original % pieceGrams == 0.0) }

    fun display() = if (pieces && pieceGrams != null) FoodMass.G.input(baseline / pieceGrams) else unit.input(baseline)

    fun parse(text: String): Double? {
        if (!pieces || pieceGrams == null) return unit.quantity(text, baseline)
        if (text == display()) return baseline
        val count = text.replace(',', '.').toDoubleOrNull() ?: return null
        return (count * pieceGrams).takeIf { it > 0 && it <= MAX_PORTION }
    }
    val start = display()
    val field = rememberTextFieldState(start, TextRange(0, start.length))
    val preview by rememberUpdatedState(onPreview)
    val quantity = parse(field.text.toString())
    val valid = quantity != null
    LaunchedEffect(field) {
        snapshotFlow { parse(field.text.toString()) }.drop(1).collect { grams ->
            preview(grams?.takeUnless { it == original })
        }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun submit() {
        if (valid) {
            if (quantity != original) onPreview(quantity)
            onCommit(quantity)
        }
    }

    fun switchUnit() {
        baseline = quantity ?: return
        if (pieces) {
            pieces = false
            unit = FoodMass.G
        } else if (unit == FoodMass.G) {
            unit = FoodMass.OZ
        } else {
            unit = FoodMass.G
            pieces = pieceGrams != null
        }
        field.edit {
            replace(0, length, display())
            selection = TextRange(0, length)
        }
    }

    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(colors.field)
            .border(1.dp, if (valid) colors.accent else colors.error, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            state = field,
            inputTransformation =
                InputTransformation {
                    if (!QuantityPattern.matches(asCharSequence())) revertAllChanges()
                },
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = type.macro.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            onKeyboardAction = { submit() },
            modifier =
                Modifier
                    .width(54.dp)
                    .focusRequester(focus)
                    .semantics { contentDescription = label }
                    .testTag("exact_grams_input"),
        )
        Text(
            if (pieces) stringResource(R.string.portion_pieces) else unit.symbol,
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.testTag("portion_unit").pressScale(enabled = valid, onClick = ::switchUnit).padding(8.dp),
        )
        Spacer(Modifier.width(4.dp))
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(colors.ink)
                .pressScale(onClickLabel = stringResource(R.string.meal_time_done), onClick = ::submit)
                .testTag("exact_grams_done"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(InkIcons.Check, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
internal fun PinToggle(
    pin: IngredientPin,
    name: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val description = stringResource(if (pin.pinned) R.string.planner_unpin else R.string.planner_pin, name)
    val state = stringResource(if (pin.pinned) R.string.planner_pinned_state else R.string.planner_free_state)
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .semantics {
                contentDescription = description
                stateDescription = state
            }.pressScale(enabled = enabled, role = Role.Switch, onClickLabel = description, onClick = pin.onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (pin.pinned) InkIcons.Lock else InkIcons.LockOpen,
            contentDescription = null,
            tint = if (pin.pinned) colors.ink else colors.inkSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun MacroFigure(
    letter: String,
    value: String,
    tone: Color,
) {
    Row {
        Text(letter, style = KatekiTheme.type.labelMedium, color = tone)
        Spacer(Modifier.width(4.dp))
        Text(value, style = KatekiTheme.type.label, color = KatekiTheme.colors.inkSecondary)
    }
}
