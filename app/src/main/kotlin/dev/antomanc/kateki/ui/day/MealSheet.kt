package dev.antomanc.kateki.ui.day

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.ui.components.GramRuler
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.LocalInkHaptics
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.SourceBadge
import dev.antomanc.kateki.ui.components.StarFilled
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val Gutter = 22.dp
private const val REMOVE_FRACTION = 0.35f
private const val REMOVE_VELOCITY = 2_400f
private const val REVEAL_ALPHA_MIN = 0.06f
private const val REVEAL_ALPHA_MAX = 0.16f
private const val TRASH_MIN_SCALE = 0.7f
private const val REFINING_ALPHA = 0.4f

/** Meal detail: itemized ingredients with grams, state and source; ruler, swipe to remove, preset, refine. */
@Composable
fun MealSheetContent(
    meal: Meal,
    expandedItemId: Long?,
    isSaved: Boolean,
    isRefining: Boolean,
    actions: DayActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val totals = meal.totals
    Column(modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
        Row(Modifier.padding(start = Gutter, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(meal.title, style = type.title, color = colors.ink)
                Text(
                    formats.time(meal.time) + " · " + pluralStringResource(R.plurals.ingredient_count, meal.items.size, meal.items.size),
                    style = type.label,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            val close = stringResource(R.string.sheet_close)
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .pressScale(onClickLabel = close, onClick = actions::onDismissSheet)
                    .semantics { contentDescription = close },
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(20.dp))
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            OdometerNumber(totals.kcal, type.headline, colors.ink, Modifier.alignByBaseline())
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.kcal_unit), style = type.label, color = colors.inkSecondary, modifier = Modifier.alignByBaseline())
            Spacer(Modifier.weight(1f))
            val letters =
                listOf(
                    stringResource(R.string.macro_protein_letter) to colors.protein,
                    stringResource(R.string.macro_carbs_letter) to colors.carbs,
                    stringResource(R.string.macro_fat_letter) to colors.fat,
                )
            Text(
                buildAnnotatedString { appendMacros(totals, letters, leadingSeparator = false) },
                style = type.label,
                color = colors.inkSecondary,
                modifier = Modifier.alignByBaseline(),
            )
        }
        Box(
            Modifier
                .padding(horizontal = Gutter)
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.hairline),
        )
        Column(Modifier.alpha(if (isRefining) REFINING_ALPHA else 1f)) {
            meal.items.forEachIndexed { index, item ->
                key(item.id) {
                    IngredientRow(
                        item = item,
                        expanded = item.id == expandedItemId,
                        showDivider = index > 0,
                        onClick = { actions.onItemClick(item.id) },
                        onRemove = { actions.onRemoveItem(item.id) },
                        onGramsChange = { actions.onGramsChange(item.id, it) },
                        onGramsSettle = { actions.onGramsSettle(item.id) },
                    )
                }
            }
        }
        Text(
            stringResource(R.string.sheet_hint),
            style = type.small,
            color = colors.inkSecondary,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(horizontal = Gutter, vertical = 14.dp),
        )
        SaveAsPreset(isSaved, actions::onSaveAsPreset, Modifier.padding(horizontal = Gutter - 4.dp))
        RefineField(isRefining, actions::onRefine, Modifier.padding(horizontal = Gutter, vertical = 10.dp))
    }
}

@Composable
private fun IngredientRow(
    item: MealItem,
    expanded: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    onGramsChange: (Int) -> Unit,
    onGramsSettle: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val scope = rememberCoroutineScope()
    val haptics = LocalInkHaptics.current
    val offset = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(1) }
    var armed by remember { mutableStateOf(false) }
    val threshold = width * REMOVE_FRACTION
    val removeLabel = stringResource(R.string.item_remove)
    val chip by animateColorAsState(if (expanded) colors.fill else colors.fill.copy(alpha = 0f), Motion.settle(), label = "chip")
    Column {
        if (showDivider) {
            Box(
                Modifier
                    .padding(horizontal = Gutter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.hairline),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { width = it.width }
                .drawBehind {
                    // Only the strip the row uncovers is tinted, as a rounded pill: no hard edges
                    // against the hairlines above and below.
                    val revealed = -offset.value
                    if (revealed > 0f) {
                        val progress = (revealed / threshold).coerceIn(0f, 1f)
                        val inset = 4.dp.toPx()
                        drawRoundRect(
                            color = colors.error.copy(alpha = REVEAL_ALPHA_MIN + (REVEAL_ALPHA_MAX - REVEAL_ALPHA_MIN) * progress),
                            topLeft = Offset(size.width - revealed, inset),
                            size = Size(revealed - inset, size.height - inset * 2),
                            cornerRadius = CornerRadius(12.dp.toPx()),
                        )
                    }
                },
        ) {
            Icon(
                InkIcons.Trash,
                contentDescription = null,
                tint = colors.error,
                modifier =
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = Gutter)
                        .size(20.dp)
                        .graphicsLayer {
                            val progress = (-offset.value / threshold).coerceIn(0f, 1f)
                            alpha = progress
                            scaleX = TRASH_MIN_SCALE + (1f - TRASH_MIN_SCALE) * progress
                            scaleY = scaleX
                        },
            )
            Row(
                Modifier
                    .offset { IntOffset(offset.value.roundToInt(), 0) }
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .background(colors.sheet)
                    .draggable(
                        orientation = Orientation.Horizontal,
                        // UNDISPATCHED keeps drag steps ordered and done before onDragStopped decides.
                        state =
                            rememberDraggableState { delta ->
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    offset.snapTo((offset.value + delta).coerceIn(-width.toFloat(), 0f))
                                    val past = -offset.value > threshold
                                    if (past != armed) {
                                        armed = past
                                        if (past) haptics.confirm()
                                    }
                                }
                            },
                        onDragStopped = { velocity ->
                            if (armed || velocity < -REMOVE_VELOCITY) {
                                offset.animateTo(-width.toFloat(), Motion.settle())
                                onRemove()
                            } else {
                                offset.animateTo(0f, Motion.settle())
                            }
                            armed = false
                        },
                    ).semantics {
                        customActions =
                            listOf(
                                CustomAccessibilityAction(removeLabel) {
                                    onRemove()
                                    true
                                },
                            )
                    }.pressScale(onClick = onClick)
                    .padding(horizontal = Gutter, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = type.body, color = colors.ink)
                    val badges = listOfNotNull(item.weightState.badge(), item.source.badge())
                    Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        badges.forEach { SourceBadge(it) }
                    }
                }
                Text(
                    "${item.grams.roundToInt()} g",
                    style = type.macro,
                    color = if (expanded) colors.ink else colors.inkSecondary,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(chip)
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                )
                Spacer(Modifier.width(12.dp))
                Box(Modifier.width(44.dp), contentAlignment = Alignment.CenterEnd) {
                    OdometerNumber(item.nutrients.kcal.roundToInt(), type.itemKcal, colors.ink)
                }
            }
        }
        AnimatedVisibility(
            expanded,
            enter = expandVertically(Motion.settle()) + fadeIn(),
            exit =
                shrinkVertically(Motion.settle()) + fadeOut(),
        ) {
            Column(Modifier.background(colors.sheet).padding(bottom = 12.dp)) {
                GramRuler(
                    grams = item.grams.roundToInt(),
                    onGramsChange = onGramsChange,
                    onSettle = onGramsSettle,
                    accessibilityLabel = stringResource(R.string.item_grams_ruler, item.name),
                    modifier = Modifier.padding(top = 2.dp),
                )
                val n = item.nutrients
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Row {
                        MacroFigure(stringResource(R.string.macro_protein_letter), formats.decimal(n.protein), colors.protein)
                        Spacer(Modifier.width(18.dp))
                        MacroFigure(stringResource(R.string.macro_carbs_letter), formats.decimal(n.carbs), colors.carbs)
                        Spacer(Modifier.width(18.dp))
                        MacroFigure(stringResource(R.string.macro_fat_letter), formats.decimal(n.fat), colors.fat)
                    }
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = Gutter - 12.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .pressScale(onClickLabel = removeLabel, onClick = onRemove)
                            .semantics { contentDescription = removeLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(InkIcons.Trash, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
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

@Composable
private fun SaveAsPreset(
    saved: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Row(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(8.dp))
            .pressScale(enabled = !saved, onClick = onSave)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (saved) InkIcons.StarFilled else InkIcons.Star,
            contentDescription = null,
            tint = if (saved) colors.accent else colors.ink,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(if (saved) R.string.sheet_saved_preset else R.string.sheet_save_preset),
            style = KatekiTheme.type.small,
            color = colors.ink,
        )
    }
}

@Composable
private fun RefineField(
    refining: Boolean,
    onRefine: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val field = rememberTextFieldState()
    val text = field.text.toString()
    val placeholder = stringResource(R.string.sheet_refine_placeholder)
    val send = stringResource(R.string.sheet_refine_send)

    fun submit() {
        if (text.isNotBlank() && !refining) {
            onRefine(text)
            field.clearText()
        }
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(CircleShape)
            .background(colors.field)
            .border(1.dp, colors.rule, CircleShape)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            state = field,
            lineLimits = TextFieldLineLimits.SingleLine,
            enabled = !refining,
            textStyle = type.body.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = { submit() },
            modifier = Modifier.weight(1f).semantics { contentDescription = placeholder },
            decorator = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text(placeholder, style = type.body, color = colors.placeholder, maxLines = 1)
                    inner()
                }
            },
        )
        AnimatedVisibility(text.isNotBlank(), enter = fadeIn(Motion.settle()), exit = fadeOut(Motion.settle())) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(colors.ink)
                    .pressScale(onClickLabel = send) { submit() }
                    .semantics { contentDescription = send },
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.ArrowUp, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(18.dp))
            }
        }
    }
}
