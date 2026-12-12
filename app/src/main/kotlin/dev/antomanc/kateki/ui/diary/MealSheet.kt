package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.NutrientIntake
import dev.antomanc.kateki.core.model.reweigh
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.StarFilled
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalDate
import java.time.LocalTime

private val Gutter = 22.dp
private const val REFINING_ALPHA = 0.4f
private const val TIME_STEP_MINUTES = 15L

/**
 * Meal detail: itemized ingredients with grams, state and source; ruler, time editor, offline add, preset, refine.
 * At most one panel ([MealPanel]) is open, and while a correction runs ([DayOverlay.MealDetail.isRefining])
 * nothing in the sheet takes an edit.
 */
@Composable
fun MealSheetContent(
    meal: Meal,
    today: LocalDate,
    viewed: LocalDate,
    detail: DayOverlay.MealDetail,
    showHint: Boolean,
    isSaved: Boolean,
    actions: DayActions,
    modifier: Modifier = Modifier,
    /** True when the viewed day is in the future: Repeat logs onto that day instead of today. */
    isFuture: Boolean = false,
    /** Non-null when [meal] belongs to a multi-entry sitting; shows breadcrumb and Detach. */
    parentSitting: MealSitting? = null,
    /** Non-null when [meal] is standalone and preceded by another sitting on the same day. */
    previousSitting: MealSitting? = null,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val totals = meal.totals
    val intake = remember(meal.items) { NutrientIntake.of(meal.items) }
    val knownShare = remember(meal.items) { NutrientIntake.knownShare(meal.items) }
    val isRefining = detail.isRefining
    val expandedItemId = detail.expandedItem?.itemId
    val editingTime = detail.activePanel == MealPanel.EditingTime
    val scheduling = detail.activePanel == MealPanel.Scheduling

    // The correction field is the sheet's footer: it stays put under the scrolling body instead of
    // being cut in half by the sheet's edge.
    Column(modifier.navigationBarsPadding()) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 6.dp)) {
            if (parentSitting != null) {
                SittingBreadcrumbRow(
                    sitting = parentSitting,
                    enabled = !isRefining,
                    onOpenSitting = { actions.sittings.onSittingClick(parentSitting.key) },
                    onDetach = { actions.sittings.onDetachMeal(meal.id) },
                    modifier = Modifier.padding(start = Gutter, end = Gutter, top = 4.dp, bottom = 4.dp),
                )
            }
            Row(Modifier.padding(start = Gutter, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(meal.title.ifBlank { stringResource(R.string.meal_photo_title) }, style = type.title, color = colors.ink)
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        val editTimeLabel = stringResource(R.string.meal_time_edit)
                        Text(
                            formats.time(meal.time),
                            style = type.label,
                            color = if (editingTime) colors.accent else colors.inkSecondary,
                            modifier =
                                Modifier
                                    .pressScale(enabled = !isRefining, onClickLabel = editTimeLabel) {
                                        actions.onTogglePanel(MealPanel.EditingTime)
                                    }.testTag("meal_time_button"),
                        )
                        Text(
                            " · " + pluralStringResource(R.plurals.ingredient_count, meal.items.size, meal.items.size),
                            style = type.label,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        ScheduleLink(scheduling, !isRefining) { actions.onTogglePanel(MealPanel.Scheduling) }
                    }
                }
                val close = stringResource(R.string.sheet_close)
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressScale(onClickLabel = close, onClick = actions::onDismissSheet)
                        .semantics { contentDescription = close },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(20.dp))
                }
            }
            if (scheduling) {
                ScheduleDays(today, viewed, meal.time, actions::onScheduleMeal, Modifier.padding(horizontal = Gutter))
            }
            AnimatedVisibility(
                visible = editingTime,
                enter = fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
                exit = fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
            ) {
                MealTimeEditor(
                    time = meal.time,
                    onTimeChange = actions::onUpdateMealTime,
                    onDone = { actions.onTogglePanel(MealPanel.EditingTime) },
                    modifier = Modifier.padding(start = Gutter, end = Gutter, top = 10.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(
                    start = Gutter,
                    end = Gutter,
                    top = 14.dp,
                    bottom = if (intake.amounts.isEmpty()) 14.dp else 4.dp,
                ),
                verticalAlignment = Alignment.Bottom,
            ) {
                OdometerNumber(totals.kcal, type.headline, colors.ink, Modifier.alignByBaseline())
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.kcal_unit),
                    style = type.label,
                    color = colors.inkSecondary,
                    modifier = Modifier.alignByBaseline(),
                )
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
            MealNutrients(
                intake = intake,
                knownShare = knownShare,
                expanded = detail.activePanel == MealPanel.Nutrients,
                onToggle = { actions.onTogglePanel(MealPanel.Nutrients) },
                modifier = Modifier.padding(start = Gutter, end = Gutter, bottom = 10.dp),
            )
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
                            enabled = !isRefining,
                            onClick = { actions.onItemClick(item.id) },
                            onRemove = { actions.onRemoveItem(item.id) },
                            onGramsChange = { actions.onGramsChange(meal.id, item.id, it) },
                            onGramsSettle = { actions.onGramsSettle(meal.id, item.id) },
                        )
                    }
                }
            }
            // Steps aside while a ruler is open, and for good once the user has used a gesture.
            AnimatedVisibility(
                visible = showHint && expandedItemId == null,
                enter = fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
                exit = fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(
                    stringResource(R.string.sheet_hint),
                    style = type.small,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(start = Gutter, end = Gutter, top = 14.dp, bottom = 2.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            val splitting = detail.activePanel == MealPanel.Splitting
            MealActionsRow(
                isSaved = isSaved,
                isFuture = isFuture,
                enabled = !isRefining,
                onSave = actions::onSaveAsPreset,
                onRepeat = actions::onRepeatMeal,
                onSplit = { actions.onTogglePanel(MealPanel.Splitting) },
                onDelete = { actions.onDeleteMeal(meal.id) },
                modifier = Modifier.padding(horizontal = Gutter - 8.dp),
            )
            if (parentSitting == null && previousSitting != null && !splitting) {
                JoinPreviousRow(
                    previous = previousSitting,
                    enabled = !isRefining,
                    onJoin = { actions.sittings.onJoinPreviousSitting(meal.id) },
                    modifier = Modifier.padding(start = Gutter, end = Gutter, top = 4.dp),
                )
            }
            AnimatedVisibility(
                visible = splitting,
                enter = fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
                exit = fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
            ) {
                MealSplit(
                    items = remember(meal.items) { meal.items.toImmutableList() },
                    onSplit = actions::onSplitMeal,
                    modifier = Modifier.padding(start = Gutter, end = Gutter, top = 12.dp),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        key(meal.id, detail.correctionRevision) {
            RefineField(
                meal = meal,
                refining = isRefining,
                inSitting = parentSitting != null,
                onRefine = actions::onRefine,
                modifier = Modifier.padding(start = Gutter, end = Gutter, top = 10.dp, bottom = 14.dp),
            )
        }
    }
}

@Composable
private fun SittingBreadcrumbRow(
    sitting: MealSitting,
    enabled: Boolean,
    onOpenSitting: () -> Unit,
    onDetach: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val range = sittingTimeRange(sitting, formats)
    val crumbLabel = stringResource(R.string.sitting_breadcrumb, range, formats.integer(sitting.totalKcalRounded))
    val detachLabel = stringResource(R.string.sitting_separate)
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .height(48.dp)
                .pressScale(enabled = enabled, onClickLabel = crumbLabel, onClick = onOpenSitting)
                .testTag("meal_sitting_breadcrumb"),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(colors.canvas)
                    .border(1.dp, colors.hairline, CircleShape)
                    .padding(start = 8.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(InkIcons.ChevronLeft, contentDescription = null, tint = colors.accent, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(crumbLabel, style = type.label, color = colors.ink, maxLines = 1)
            }
        }
        Box(
            Modifier
                .height(48.dp)
                .pressScale(enabled = enabled, onClickLabel = detachLabel, onClick = onDetach)
                .testTag("meal_detach_button"),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, colors.rule, RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 5.dp),
            ) {
                Text(detachLabel, style = type.label, color = colors.inkSecondary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun JoinPreviousRow(
    previous: MealSitting,
    enabled: Boolean,
    onJoin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val label = stringResource(R.string.sitting_join_previous, formats.time(previous.startTime))
    Box(
        modifier
            .height(48.dp)
            .pressScale(enabled = enabled, onClickLabel = label, onClick = onJoin)
            .testTag("meal_join_previous"),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier
                .clip(CircleShape)
                .border(1.dp, colors.rule, CircleShape)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(InkIcons.Plus, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = type.label, color = colors.inkSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun MealTimeEditor(
    time: LocalTime,
    onTimeChange: (LocalTime) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val earlierLabel = stringResource(R.string.meal_time_earlier)
    val laterLabel = stringResource(R.string.meal_time_later)
    val doneLabel = stringResource(R.string.meal_time_done)
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TimeStepButton(InkIcons.Minus, earlierLabel, "time_earlier") { onTimeChange(time.minusMinutes(TIME_STEP_MINUTES)) }
        Text(formats.time(time), style = type.macro, color = colors.ink)
        TimeStepButton(InkIcons.Plus, laterLabel, "time_later") { onTimeChange(time.plusMinutes(TIME_STEP_MINUTES)) }
        Spacer(Modifier.weight(1f))
        Text(
            doneLabel,
            style = type.small,
            color = colors.ink,
            modifier =
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .pressScale(onClickLabel = doneLabel, onClick = onDone)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun TimeStepButton(
    icon: ImageVector,
    description: String,
    tag: String,
    onClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .border(1.dp, colors.rule, CircleShape)
            .pressScale(onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = colors.ink, modifier = Modifier.size(15.dp))
    }
}

/**
 * Meal-wide actions, evenly spaced: keep as a usual, log again today, split a batch, delete.
 * Delete is a bare icon, quiet on purpose: the undo toast, not a dialog, is the safety net.
 */
@Composable
private fun MealActionsRow(
    isSaved: Boolean,
    isFuture: Boolean,
    enabled: Boolean,
    onSave: () -> Unit,
    onRepeat: () -> Unit,
    onSplit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        SheetAction(
            icon = if (isSaved) InkIcons.StarFilled else InkIcons.Star,
            label = stringResource(R.string.sheet_action_preset),
            description = stringResource(if (isSaved) R.string.sheet_saved_preset else R.string.sheet_save_preset),
            tint = if (isSaved) colors.accent else colors.ink,
            enabled = enabled && !isSaved,
            onClick = onSave,
        )
        SheetAction(
            InkIcons.Repeat,
            stringResource(R.string.sheet_action_repeat),
            stringResource(if (isFuture) R.string.sheet_repeat_day else R.string.sheet_repeat),
            colors.ink,
            enabled = enabled,
            onClick = onRepeat,
        )
        SheetAction(
            icon = InkIcons.Portions,
            label = stringResource(R.string.sheet_action_split),
            description = stringResource(R.string.split_title),
            tint = colors.ink,
            enabled = enabled,
            onClick = onSplit,
        )
        SheetAction(
            InkIcons.Trash,
            null,
            stringResource(R.string.meal_delete),
            colors.inkSecondary,
            enabled = enabled,
            onClick = onDelete,
        )
    }
}

@Composable
private fun SheetAction(
    icon: ImageVector,
    label: String?,
    description: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .pressScale(enabled = enabled, onClickLabel = description, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 6.dp)
            .widthIn(min = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        if (label != null) {
            Spacer(Modifier.width(6.dp))
            Text(label, style = KatekiTheme.type.small, color = KatekiTheme.colors.ink, maxLines = 1)
        }
    }
}

@Composable
private fun RefineField(
    meal: Meal,
    refining: Boolean,
    inSitting: Boolean,
    onRefine: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val field = rememberTextFieldState()
    val text = field.text.toString()
    val placeholder = stringResource(if (inSitting) R.string.sheet_refine_entry_placeholder else R.string.sheet_refine_placeholder)
    val send = stringResource(R.string.sheet_refine_send)

    fun submit() {
        if (text.isNotBlank() && !refining) {
            onRefine(text)
        }
    }
    val reading = remember(meal, text) { meal.reweigh(text)?.checkedReading() }
    Column(modifier) {
        if (reading != null && !refining) LocalReading(reading)
        Row(
            Modifier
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
            AnimatedVisibility(text.isNotBlank() && !refining, enter = fadeIn(Motion.settle()), exit = fadeOut(Motion.settle())) {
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
}
