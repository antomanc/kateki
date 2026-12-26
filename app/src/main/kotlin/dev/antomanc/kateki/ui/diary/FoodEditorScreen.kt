package dev.antomanc.kateki.ui.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.setTextAndSelectAll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.FoodIconResolver
import dev.antomanc.kateki.core.model.FoodIconStyle
import dev.antomanc.kateki.core.model.FoodMass
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.NutrientIntake
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.ui.components.ClearFocusOnKeyboardDismiss
import dev.antomanc.kateki.ui.components.FoodIconPickerContent
import dev.antomanc.kateki.ui.components.FoodIconView
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.InkSheet
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.roundToInt

private val EditorGutter = 22.dp
private const val OUNCE_STEP = 10.0
private const val GRAMS_PER_OUNCE = 28.349523125
private const val DEFAULT_PIECE_GRAMS = 100.0
private const val MAX_EDITOR_GRAMS = 5000.0

private enum class EditorUnit { GRAMS, OUNCES, PIECES }

/**
 * Unified single-food editor used for both editing a logged food from the diary timeline and
 * adjusting/adding a food from Quick-Add search, recents, or the staged plate.
 */
@Composable
internal fun FoodEditorScreen(
    state: DayUiState,
    editor: DayOverlay.FoodEditor,
    actions: DayActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val display = state.settings.diaryDisplay

    val resolved =
        remember(editor.mode, state.meals, state.sittings) {
            when (val mode = editor.mode) {
                is FoodEditorMode.EditLogged -> {
                    val meal = state.meals.firstOrNull { it.id == mode.mealId }
                    val item = meal?.items?.firstOrNull { it.id == mode.itemId }
                    val sitting = state.sittings.firstOrNull { it.key == mode.sittingKey } ?: state.sittingForMeal(mode.mealId)
                    if (meal != null && item != null) {
                        ResolvedEditorSubject(
                            item = item,
                            initialTime = meal.time,
                            sitting = sitting,
                            mealId = meal.id,
                            isLogged = true,
                            isExistingPlateItem = false,
                            focusQuantity = mode.focusQuantity,
                        )
                    } else {
                        null
                    }
                }

                is FoodEditorMode.AddToPlate -> {
                    ResolvedEditorSubject(
                        item = mode.item,
                        initialTime = mode.targetTime,
                        sitting = null,
                        mealId = null,
                        isLogged = false,
                        isExistingPlateItem =
                            mode.plateEntryId != null || (mode.scan != null && mode.scan.target !is CameraTarget.QuickAdd),
                        focusQuantity = true,
                    )
                }
            }
        } ?: return

    val item = resolved.item
    val pieceGrams = remember(item.foodKey) { CountedFood.gramsFor(item.foodKey) }
    val preferredUnit =
        remember(state.settings.units.food, pieceGrams) {
            if (state.settings.units.food == FoodMass.OZ) EditorUnit.OUNCES else EditorUnit.GRAMS
        }
    var activeUnit by remember(item.id, item.foodKey) { mutableStateOf(preferredUnit) }
    var draftGrams by remember(item.id, item.foodKey, item.grams) { mutableDoubleStateOf(item.grams) }
    val qtyState = rememberTextFieldState(formatUnitValue(draftGrams, activeUnit, pieceGrams))
    var lastFormattedQty by remember(item.id, item.foodKey, item.grams) {
        mutableStateOf<String?>(formatUnitValue(draftGrams, activeUnit, pieceGrams))
    }
    val qtyFocusRequester = remember { FocusRequester() }
    var qtyFocused by remember { mutableStateOf(false) }

    ClearFocusOnKeyboardDismiss(qtyFocused)
    LaunchedEffect(item.id, item.foodKey, item.grams, activeUnit) {
        val formatted = formatUnitValue(draftGrams, activeUnit, pieceGrams)
        lastFormattedQty = formatted
        if (qtyFocused || resolved.focusQuantity) {
            qtyState.setTextAndSelectAll(formatted)
        } else {
            qtyState.setTextAndPlaceCursorAtEnd(formatted)
        }
    }
    LaunchedEffect(resolved.focusQuantity, item.id, item.foodKey) {
        if (resolved.focusQuantity) {
            qtyState.edit { selectAll() }
            try {
                qtyFocusRequester.requestFocus()
            } catch (_: IllegalStateException) {
                // Focus node may detach during rapid overlay dismissal.
            }
        }
    }
    LaunchedEffect(qtyState, activeUnit, pieceGrams) {
        snapshotFlow { qtyState.text.toString() }.collect { raw ->
            if (raw == lastFormattedQty) {
                lastFormattedQty = null
                return@collect
            }
            lastFormattedQty = null
            val parsed = raw.replace(',', '.').toDoubleOrNull()
            if (parsed != null && parsed > 0.0) {
                draftGrams = unitToGrams(parsed, activeUnit, pieceGrams).coerceIn(1.0, MAX_EDITOR_GRAMS)
            }
        }
    }
    var selectedTime by remember(resolved.initialTime) { mutableStateOf(resolved.initialTime) }
    var timePickerOpen by remember { mutableStateOf(false) }
    var iconPickerOpen by remember { mutableStateOf(false) }
    var nutrientsExpanded by remember { mutableStateOf(false) }

    val resolvedIcon =
        remember(item.icon, item.foodKey, item.name, display.iconOverrides) {
            FoodIconResolver.resolve(
                explicitIcon = item.icon,
                foodKey = item.foodKey,
                name = item.name,
                overrides = display.iconOverrides,
            )
        }
    val draftItem = remember(item, draftGrams) { item.copy(grams = draftGrams) }
    val thisNutrients = draftItem.nutrients
    val baseConsumed =
        remember(state.summary.consumed, resolved.isLogged, item.nutrients) {
            val c = state.summary.consumed
            if (resolved.isLogged) {
                Nutrients(
                    kcal = (c.kcal.toDouble() - item.nutrients.kcal).coerceAtLeast(0.0),
                    protein = (c.protein.toDouble() - item.nutrients.protein).coerceAtLeast(0.0),
                    carbs = (c.carbs.toDouble() - item.nutrients.carbs).coerceAtLeast(0.0),
                    fat = (c.fat.toDouble() - item.nutrients.fat).coerceAtLeast(0.0),
                )
            } else {
                Nutrients(c.kcal.toDouble(), c.protein.toDouble(), c.carbs.toDouble(), c.fat.toDouble())
            }
        }
    val intake = remember(draftItem) { NutrientIntake.of(listOf(draftItem)) }
    val knownShare = remember(draftItem) { NutrientIntake.knownShare(listOf(draftItem)) }

    Box(modifier.fillMaxSize().background(colors.canvas)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding(),
        ) {
            FoodEditorTopBar(
                timeLabel = formats.time(selectedTime),
                onBack = actions::onDismissSheet,
                onTimeClick = { timePickerOpen = true },
            )

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 96.dp),
            ) {
                // Hero: tappable icon (opens icon picker) + title + source/100g
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EditorGutter, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (display.iconStyle != FoodIconStyle.NONE) {
                        Box(
                            Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.field)
                                .pressScale(onClickLabel = stringResource(R.string.food_icon_picker_title)) {
                                    iconPickerOpen = true
                                }.testTag("food_editor_icon"),
                            contentAlignment = Alignment.Center,
                        ) {
                            FoodIconView(
                                icon = resolvedIcon,
                                style = display.iconStyle,
                                size = 38.dp,
                                inkTint = colors.ink,
                            )
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.name,
                            style = type.title,
                            color = colors.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("food_editor_title"),
                        )
                        val sourceLabel = editorSourceLabel(item.source)
                        val per100 = "${formats.integer(item.per100g.kcal.roundToInt())} ${stringResource(R.string.kcal_unit)} / 100 g"
                        Text(
                            "$sourceLabel · $per100",
                            style = type.label,
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }

                // Quantity input + unit selector
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EditorGutter, vertical = 8.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier
                            .width(156.dp)
                            .drawBehind {
                                drawLine(
                                    color = colors.accent,
                                    start = Offset(0f, size.height),
                                    end = Offset(size.width, size.height),
                                    strokeWidth = 1.5.dp.toPx(),
                                )
                            }.padding(bottom = 4.dp),
                    ) {
                        BasicTextField(
                            state = qtyState,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            textStyle = type.headline.copy(color = colors.ink),
                            cursorBrush = SolidColor(colors.accent),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .focusRequester(qtyFocusRequester)
                                    .onFocusChanged { focusState ->
                                        val nowFocused = focusState.isFocused
                                        if (nowFocused && !qtyFocused) {
                                            qtyState.edit { selectAll() }
                                        }
                                        qtyFocused = nowFocused
                                    }.testTag("food_editor_qty"),
                        )
                    }

                    UnitSelectorPill(
                        unit = activeUnit,
                        hasPieces = pieceGrams != null,
                        onCycle = {
                            val options =
                                buildList {
                                    add(EditorUnit.GRAMS)
                                    add(EditorUnit.OUNCES)
                                    if (pieceGrams != null) add(EditorUnit.PIECES)
                                }
                            activeUnit = options[(options.indexOf(activeUnit) + 1) % options.size]
                        },
                    )
                }

                val conversionText =
                    when {
                        activeUnit == EditorUnit.PIECES -> "≈ ${formats.portion(draftGrams)}"

                        pieceGrams != null -> "≈ ${formatPieceCount(
                            draftGrams / pieceGrams,
                        )} ${stringResource(R.string.food_editor_unit_pieces)}"

                        activeUnit == EditorUnit.OUNCES -> "≈ ${formats.integer(draftGrams.roundToInt())} g"

                        else -> ""
                    }
                if (conversionText.isNotEmpty()) {
                    Text(
                        conversionText,
                        style = type.label,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(start = EditorGutter, end = EditorGutter, bottom = 10.dp),
                    )
                }

                // Section 1: This food
                EditorSectionHeading(stringResource(R.string.food_editor_this_food))
                ThisFoodMacroGrid(thisNutrients)

                Spacer(Modifier.height(14.dp))

                // Section 2: Day after
                EditorSectionHeading(stringResource(R.string.food_editor_day_after))
                DayAfterMacroGrid(
                    baseConsumed = baseConsumed,
                    addition = thisNutrients,
                    targets = state.summary.targets,
                )

                Spacer(Modifier.height(14.dp))

                // Optional "In meal" row linking to full MealSheet for meal-level actions
                if (resolved.isLogged && resolved.sitting != null) {
                    val sitting = resolved.sitting
                    val count = sitting.allItems.size
                    val mealLabel =
                        sitting.meals
                            .firstOrNull()
                            ?.title
                            ?.takeIf { it.isNotBlank() && count > 1 }
                            ?: formats.time(sitting.startTime)
                    val summary = "$mealLabel · ${pluralStringResource(R.plurals.ingredient_count, count, count)}"
                    EditorLinkRow(
                        label = stringResource(R.string.food_editor_in_meal),
                        value = "$summary ›",
                        onClick = { actions.sittings.onSittingClick(sitting.key) },
                        modifier = Modifier.testTag("food_editor_in_meal"),
                    )
                }

                // Expandable nutrients row
                if (intake.amounts.isNotEmpty()) {
                    MealNutrients(
                        intake = intake,
                        knownShare = knownShare,
                        expanded = nutrientsExpanded,
                        onToggle = { nutrientsExpanded = !nutrientsExpanded },
                        modifier = Modifier.padding(horizontal = EditorGutter, vertical = 6.dp).testTag("food_editor_nutrients"),
                    )
                }
            }
        }

        // Fixed thumb-zone footer dock
        FoodEditorFooter(
            isLogged = resolved.isLogged,
            isExistingPlateItem = resolved.isExistingPlateItem,
            onCopy = {
                resolved.mealId?.let { mealId ->
                    actions.transfer.onOpenForItem(mealId, item.id)
                }
            },
            onMove = {
                resolved.mealId?.let { mealId ->
                    actions.transfer.onOpenForItem(mealId, item.id)
                    actions.transfer.onModeChange(TransferMode.MOVE)
                }
            },
            onDelete = {
                resolved.mealId?.let { mealId ->
                    actions.onDismissSheet()
                    actions.onRemoveItem(mealId, item.id)
                }
            },
            onCommit = {
                actions.timeline.onCommitFoodEditor(
                    grams = draftGrams,
                    time = selectedTime.takeIf { it != resolved.initialTime },
                )
            },
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        InkSheet(
            visible = timePickerOpen,
            onDismiss = { timePickerOpen = false },
            dismissLabel = stringResource(R.string.sheet_close),
        ) {
            QuickHourPickerSheetContent(
                title = stringResource(R.string.quick_add_time_title),
                selectedHour = selectedTime.hour,
                onSelectHour = { hour ->
                    selectedTime = LocalTime.of(hour, 0)
                    timePickerOpen = false
                },
                onClose = { timePickerOpen = false },
            )
        }

        InkSheet(
            visible = iconPickerOpen,
            onDismiss = { iconPickerOpen = false },
            dismissLabel = stringResource(R.string.sheet_close),
        ) {
            FoodIconPickerContent(
                selected = resolvedIcon,
                style = display.iconStyle,
                hasOverride = item.foodKey in display.iconOverrides,
                onPick = { picked ->
                    actions.timeline.onSetFoodIconOverride(item.foodKey, picked.id)
                    iconPickerOpen = false
                },
                onReset = {
                    actions.timeline.onSetFoodIconOverride(item.foodKey, null)
                    iconPickerOpen = false
                },
            )
        }
    }
}

private data class ResolvedEditorSubject(
    val item: MealItem,
    val initialTime: LocalTime,
    val sitting: dev.antomanc.kateki.core.model.MealSitting?,
    val mealId: Long?,
    val isLogged: Boolean,
    val isExistingPlateItem: Boolean,
    val focusQuantity: Boolean = false,
)

@Composable
private fun FoodEditorTopBar(
    timeLabel: String,
    onBack: () -> Unit,
    onTimeClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .pressScale(onClickLabel = stringResource(R.string.sheet_close), onClick = onBack)
                .testTag("food_editor_back"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(InkIcons.ArrowLeft, contentDescription = null, tint = colors.ink, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.weight(1f))
        Row(
            Modifier
                .clip(CircleShape)
                .border(1.dp, colors.rule, CircleShape)
                .pressScale(onClick = onTimeClick)
                .padding(horizontal = 12.dp, vertical = 7.dp)
                .testTag("food_editor_time"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(timeLabel, style = type.label, color = colors.ink)
            Icon(InkIcons.ChevronDown, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun UnitSelectorPill(
    unit: EditorUnit,
    hasPieces: Boolean,
    onCycle: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val label =
        when (unit) {
            EditorUnit.GRAMS -> "g"
            EditorUnit.OUNCES -> "oz"
            EditorUnit.PIECES -> stringResource(R.string.food_editor_unit_pieces)
        }
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.field)
            .pressScale(onClick = onCycle)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("food_editor_unit"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = type.body, color = colors.ink)
        if (hasPieces || unit != EditorUnit.PIECES) {
            Icon(InkIcons.ChevronDown, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun EditorSectionHeading(text: String) {
    Text(
        text.uppercase(),
        style = KatekiTheme.type.badge,
        color = KatekiTheme.colors.inkSecondary,
        modifier = Modifier.padding(start = EditorGutter, end = EditorGutter, top = 8.dp, bottom = 6.dp),
    )
}

@Composable
private fun ThisFoodMacroGrid(nutrients: Nutrients) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val r = nutrients.rounded()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = EditorGutter),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MacroMetricCell(
            value = formats.integer(r.kcal),
            unit = stringResource(R.string.kcal_unit),
            label = stringResource(R.string.food_editor_energy),
            accent = null,
            modifier = Modifier.weight(1.2f),
        )
        MacroMetricCell(
            value = formats.integer(r.protein),
            unit = "g",
            label = stringResource(R.string.macro_protein_letter),
            accent = colors.protein,
            modifier = Modifier.weight(1f),
        )
        MacroMetricCell(
            value = formats.integer(r.carbs),
            unit = "g",
            label = stringResource(R.string.macro_carbs_letter),
            accent = colors.carbs,
            modifier = Modifier.weight(1f),
        )
        MacroMetricCell(
            value = formats.integer(r.fat),
            unit = "g",
            label = stringResource(R.string.macro_fat_letter),
            accent = colors.fat,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun MacroMetricCell(
    value: String,
    unit: String,
    label: String,
    accent: Color?,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, style = type.title, color = colors.ink)
            Text(unit, style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(bottom = 2.dp))
        }
        Text(label, style = type.label, color = accent ?: colors.inkSecondary)
    }
}

@Composable
private fun DayAfterMacroGrid(
    baseConsumed: Nutrients,
    addition: Nutrients,
    targets: dev.antomanc.kateki.core.model.Targets,
) {
    val colors = KatekiTheme.colors
    val formats = rememberFormats()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = EditorGutter),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DayAfterCell(
            remaining = targets.kcal - (baseConsumed.kcal + addition.kcal).roundToInt(),
            baseShare = (baseConsumed.kcal / targets.kcal.coerceAtLeast(1)).toFloat(),
            addShare = (addition.kcal / targets.kcal.coerceAtLeast(1)).toFloat(),
            unit = "",
            label = stringResource(R.string.kcal_unit),
            barColor = colors.ink,
            formats = formats,
            modifier = Modifier.weight(1.2f),
        )
        DayAfterCell(
            remaining = targets.protein - (baseConsumed.protein + addition.protein).roundToInt(),
            baseShare = (baseConsumed.protein / targets.protein.coerceAtLeast(1)).toFloat(),
            addShare = (addition.protein / targets.protein.coerceAtLeast(1)).toFloat(),
            unit = "g",
            label = stringResource(R.string.macro_protein_letter),
            barColor = colors.protein,
            formats = formats,
            modifier = Modifier.weight(1f),
        )
        DayAfterCell(
            remaining = targets.carbs - (baseConsumed.carbs + addition.carbs).roundToInt(),
            baseShare = (baseConsumed.carbs / targets.carbs.coerceAtLeast(1)).toFloat(),
            addShare = (addition.carbs / targets.carbs.coerceAtLeast(1)).toFloat(),
            unit = "g",
            label = stringResource(R.string.macro_carbs_letter),
            barColor = colors.carbs,
            formats = formats,
            modifier = Modifier.weight(1f),
        )
        DayAfterCell(
            remaining = targets.fat - (baseConsumed.fat + addition.fat).roundToInt(),
            baseShare = (baseConsumed.fat / targets.fat.coerceAtLeast(1)).toFloat(),
            addShare = (addition.fat / targets.fat.coerceAtLeast(1)).toFloat(),
            unit = "g",
            label = stringResource(R.string.macro_fat_letter),
            barColor = colors.fat,
            formats = formats,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DayAfterCell(
    remaining: Int,
    baseShare: Float,
    addShare: Float,
    unit: String,
    label: String,
    barColor: Color,
    formats: Formats,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val over = remaining < 0
    val statusSuffix = stringResource(if (over) R.string.food_editor_over_short else R.string.food_editor_left_short)
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(formats.integer(abs(remaining)), style = type.title, color = if (over) colors.accent else colors.ink)
            if (unit.isNotEmpty()) {
                Text(unit, style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
        Text(
            "$label $statusSuffix",
            style = type.label,
            color = if (over) colors.accent else colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(5.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.track)
                .drawBehind {
                    val b = baseShare.coerceIn(0f, 1f)
                    val a = addShare.coerceIn(0f, 1f - b)
                    if (b > 0f) {
                        drawRect(barColor.copy(alpha = 0.42f), size = size.copy(width = size.width * b))
                    }
                    if (a > 0f) {
                        drawRect(
                            color = if (over) colors.accent else barColor,
                            topLeft = Offset(size.width * b, 0f),
                            size = size.copy(width = size.width * a),
                        )
                    }
                },
        )
    }
}

@Composable
private fun EditorLinkRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(
        modifier
            .fillMaxWidth()
            .drawBehind {
                drawLine(colors.hairline, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
            }.clickable(onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = EditorGutter, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = type.body, color = colors.ink)
        Text(
            value,
            style = type.label,
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
private fun FoodEditorFooter(
    isLogged: Boolean,
    isExistingPlateItem: Boolean,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .background(colors.canvas)
            .drawBehind {
                drawLine(colors.hairline, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
            }.navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (isLogged) {
            FooterIconAction(InkIcons.Copy, stringResource(R.string.sheet_action_copy), onCopy)
            FooterIconAction(InkIcons.ArrowRight, stringResource(R.string.food_editor_move), onMove)
            FooterIconAction(InkIcons.Trash, stringResource(R.string.item_remove), onDelete, tint = colors.error)
        }
        val ctaLabel =
            when {
                isLogged || isExistingPlateItem -> stringResource(R.string.ai_key_save)
                else -> stringResource(R.string.food_editor_add_to_plate)
            }
        InkButton(
            label = ctaLabel,
            onClick = onCommit,
            modifier = Modifier.weight(1f).testTag("food_editor_commit"),
        )
    }
}

@Composable
private fun FooterIconAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = KatekiTheme.colors.inkSecondary,
) {
    Column(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .pressScale(onClickLabel = label, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        Text(label, style = KatekiTheme.type.label, color = tint, maxLines = 1)
    }
}

@Composable
private fun editorSourceLabel(source: NutritionSource): String =
    when (source) {
        NutritionSource.CREA -> stringResource(R.string.source_crea)
        NutritionSource.USDA -> stringResource(R.string.source_usda)
        NutritionSource.CURATED -> stringResource(R.string.source_curated)
        NutritionSource.OFF -> stringResource(R.string.source_off)
        NutritionSource.USER_LABEL -> stringResource(R.string.source_user_label)
        NutritionSource.PRESET -> stringResource(R.string.source_preset)
        NutritionSource.AI_ESTIMATE -> stringResource(R.string.source_estimate)
    }

private fun formatUnitValue(
    grams: Double,
    unit: EditorUnit,
    pieceGrams: Double?,
): String =
    when (unit) {
        EditorUnit.GRAMS -> grams.roundToInt().toString()
        EditorUnit.OUNCES -> (((grams / GRAMS_PER_OUNCE) * OUNCE_STEP).roundToInt() / OUNCE_STEP).toString()
        EditorUnit.PIECES -> formatPieceCount(grams / (pieceGrams ?: DEFAULT_PIECE_GRAMS))
    }

private fun unitToGrams(
    value: Double,
    unit: EditorUnit,
    pieceGrams: Double?,
): Double =
    when (unit) {
        EditorUnit.GRAMS -> value
        EditorUnit.OUNCES -> value * GRAMS_PER_OUNCE
        EditorUnit.PIECES -> value * (pieceGrams ?: DEFAULT_PIECE_GRAMS)
    }

private fun formatPieceCount(pieces: Double): String {
    val rounded = (pieces * OUNCE_STEP).roundToInt() / OUNCE_STEP
    return if (rounded == rounded.toInt().toDouble()) rounded.toInt().toString() else rounded.toString()
}
