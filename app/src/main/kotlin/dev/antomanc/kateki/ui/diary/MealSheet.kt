package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.MealSittings
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.NutrientIntake
import dev.antomanc.kateki.core.model.reweigh
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.MealPhoto
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.StarFilled
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalTime

private val Gutter = 22.dp
private const val REFINING_ALPHA = 0.4f

/**
 * Unified Food Sheet for both standalone meals and multi-entry sittings: time/range editor, total
 * kcal and macros, collapsed nutrients, direct 1-tap ingredient editing, thumb-zone actions, batch
 * split, and inline AI refine. While a correction runs ([DayOverlay.MealDetail.isRefining]), nothing
 * in the sheet accepts edits.
 */
@Composable
fun MealSheetContent(
    sitting: MealSitting,
    now: LocalTime,
    detail: DayOverlay.MealDetail,
    isSaved: Boolean,
    previousSitting: MealSitting?,
    actions: DayActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val totals = sitting.totals
    val allItems = remember(sitting.meals) { sitting.allItems }
    val intake = remember(allItems) { NutrientIntake.of(allItems) }
    val knownShare = remember(allItems) { NutrientIntake.knownShare(allItems) }
    val isRefining = detail.isRefining
    val editingTime = detail.activePanel == MealPanel.EditingTime
    val singleMeal = if (sitting.isGroup) null else sitting.meals.single()

    val scroll = rememberScrollState()
    Column(modifier.navigationBarsPadding()) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(scroll).padding(bottom = 8.dp)) {
            SheetHeader(
                sitting = sitting,
                singleMeal = singleMeal,
                editingTime = editingTime,
                isRefining = isRefining,
                onToggleTime = { actions.onTogglePanel(MealPanel.EditingTime) },
                onDismiss = actions::onDismissSheet,
            )
            AnimatedVisibility(
                visible = editingTime,
                enter = fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
                exit = fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
            ) {
                InlineTimeEditorPanel(
                    resetKey = "${sitting.key}:$editingTime",
                    initialTime = singleMeal?.time ?: sitting.startTime,
                    now = now,
                    onApply = actions::onUpdateTime,
                    onCancel = { actions.onTogglePanel(MealPanel.EditingTime) },
                    shiftedRangeFor = if (sitting.isGroup) ({ MealSittings.shiftedRange(sitting, it) }) else null,
                    modifier = Modifier.padding(start = Gutter, end = Gutter, top = 4.dp),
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
                if (singleMeal != null) {
                    MealIngredientsList(
                        meal = singleMeal,
                        detail = detail,
                        isRefining = isRefining,
                        actions = actions,
                    )
                } else {
                    SittingEntriesList(
                        sitting = sitting,
                        detail = detail,
                        isRefining = isRefining,
                        actions = actions,
                    )
                }
            }
            if (singleMeal != null) {
                Spacer(Modifier.height(12.dp))
                val moreOpen = detail.activePanel == MealPanel.More
                MealActionsRow(
                    isSaved = isSaved,
                    moreOpen = moreOpen,
                    enabled = !isRefining,
                    onSave = actions::onSaveAsPreset,
                    onTransfer = actions.transfer::onOpenForOpen,
                    onMore = { actions.onTogglePanel(MealPanel.More) },
                    onDelete = actions::onDeleteOpen,
                    modifier = Modifier.padding(horizontal = Gutter - 8.dp),
                )
                AnimatedVisibility(
                    visible = moreOpen,
                    enter = fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
                    exit = fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
                ) {
                    // The scroll range only includes the full panel once expansion finishes.
                    if (moreOpen && transition.currentState == EnterExitState.Visible) {
                        val still = LocalReducedMotion.current
                        LaunchedEffect(Unit) {
                            if (still) scroll.scrollTo(scroll.maxValue) else scroll.animateScrollTo(scroll.maxValue, Motion.settle())
                        }
                    }
                    MoreActionsPanel(
                        previousSitting = previousSitting,
                        enabled = !isRefining,
                        onAddToSitting = { actions.sittings.onAddToSitting(sitting.key) },
                        onStartSplit = { actions.onStartSplit(singleMeal.id) },
                        onJoinPrevious = { actions.sittings.onJoinPreviousSitting(singleMeal.id) },
                        modifier = Modifier.padding(start = Gutter, end = Gutter, top = 4.dp),
                    )
                }
            }
            AnimatedVisibility(
                visible = detail.activePanel == MealPanel.Splitting,
                enter = fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
                exit = fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
            ) {
                val splitMeal =
                    singleMeal
                        ?: sitting.meals.firstOrNull { it.id == detail.splitMealId }
                        ?: sitting.meals.firstOrNull()
                if (splitMeal != null) {
                    MealSplit(
                        items = remember(splitMeal.items) { splitMeal.items.toImmutableList() },
                        onSplit = actions::onSplitMeal,
                        modifier = Modifier.padding(start = Gutter, end = Gutter, top = 12.dp),
                    )
                }
            }
        }
        val refineMeal = singleMeal ?: sitting.meals.firstOrNull { it.id == detail.refineMealId }
        if (refineMeal != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
            if (sitting.isGroup) {
                RefineTargetHeader(
                    title = refineMeal.title.ifBlank { stringResource(R.string.meal_photo_title) },
                    enabled = !isRefining,
                    onClear = { actions.onStartRefine(null) },
                    modifier = Modifier.padding(start = Gutter, end = Gutter - 12.dp, top = 6.dp),
                )
            }
            key(refineMeal.id, detail.correctionRevision) {
                RefineField(
                    meal = refineMeal,
                    refining = isRefining,
                    inSitting = sitting.isGroup,
                    onRefine = actions::onRefine,
                    modifier =
                        Modifier.padding(
                            start = Gutter,
                            end = Gutter,
                            top = if (sitting.isGroup) 4.dp else 10.dp,
                            bottom = 14.dp,
                        ),
                )
            }
        } else if (sitting.isGroup) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
            SittingActionsRow(
                isSaved = isSaved,
                hasReady = sitting.readyMeals.isNotEmpty(),
                enabled = !isRefining,
                onAdd = { actions.sittings.onAddToSitting(sitting.key) },
                onSave = actions::onSaveAsPreset,
                onTransfer = actions.transfer::onOpenForOpen,
                onDelete = actions::onDeleteOpen,
                modifier = Modifier.padding(horizontal = Gutter - 6.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun SheetHeader(
    sitting: MealSitting,
    singleMeal: Meal?,
    editingTime: Boolean,
    isRefining: Boolean,
    onToggleTime: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val heading =
        singleMeal?.title?.ifBlank { stringResource(R.string.meal_photo_title) }
            ?: stringResource(R.string.sitting_sheet_heading)
    val timeText = singleMeal?.let { formats.time(it.time) } ?: sittingTimeRange(sitting, formats)
    val timeLabel = stringResource(if (singleMeal != null) R.string.meal_time_edit else R.string.sitting_time_edit)
    val timeTag = if (singleMeal != null) "meal_time_button" else "sitting_time_button"
    val countMeta =
        if (singleMeal != null) {
            pluralStringResource(R.plurals.ingredient_count, singleMeal.items.size, singleMeal.items.size)
        } else {
            pluralStringResource(R.plurals.sitting_entry_count, sitting.meals.size, sitting.meals.size)
        }

    Row(Modifier.padding(start = Gutter, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(heading, style = type.title, color = colors.ink)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .pressScale(enabled = !isRefining, onClickLabel = timeLabel, onClick = onToggleTime)
                        .testTag(timeTag),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (editingTime) colors.fill else Color.Transparent)
                            .border(1.dp, if (editingTime) colors.accent else colors.rule, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            InkIcons.Clock,
                            contentDescription = null,
                            tint = if (editingTime) colors.accent else colors.inkSecondary,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            timeText,
                            style = type.label,
                            color = if (editingTime) colors.accent else colors.ink,
                        )
                    }
                }
                Text(
                    " · $countMeta",
                    style = type.label,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp).weight(1f, fill = false),
                )
            }
        }
        val close = stringResource(R.string.sheet_close)
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .pressScale(onClickLabel = close, onClick = onDismiss)
                .semantics { contentDescription = close },
            contentAlignment = Alignment.Center,
        ) {
            Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun MealIngredientsList(
    meal: Meal,
    detail: DayOverlay.MealDetail,
    isRefining: Boolean,
    actions: DayActions,
) {
    meal.items.forEachIndexed { index, item ->
        val expandedItem = detail.expandedItem
        val expanded =
            expandedItem != null && expandedItem.itemId == item.id && (expandedItem.mealId == meal.id || expandedItem.mealId == 0L)
        key(meal.id, item.id) {
            IngredientRow(
                item = item,
                expanded = expanded,
                showDivider = index > 0,
                enabled = !isRefining,
                editingExactGrams = expanded && expandedItem.editingExactGrams,
                onClick = { actions.onItemClick(meal.id, item.id) },
                onEditExactGrams = { actions.onItemEditExactGrams(meal.id, item.id) },
                onRemove = { actions.onRemoveItem(meal.id, item.id) },
                onGramsChange = { actions.onGramsChange(meal.id, item.id, it) },
                onGramsSettle = { actions.onGramsSettle(meal.id, item.id) },
                onTransfer = { actions.transfer.onOpenForItem(meal.id, item.id) },
            )
        }
    }
}

@Composable
private fun SittingEntriesList(
    sitting: MealSitting,
    detail: DayOverlay.MealDetail,
    isRefining: Boolean,
    actions: DayActions,
) {
    val colors = KatekiTheme.colors
    sitting.meals.forEachIndexed { index, meal ->
        key(meal.id) {
            Column(Modifier.fillMaxWidth()) {
                if (index > 0) {
                    Box(
                        Modifier
                            .padding(start = Gutter, end = Gutter, top = 2.dp)
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(colors.hairline),
                    )
                }
                val menuExpanded = detail.expandedEntryMenuMealId == meal.id
                SittingEntrySubheader(
                    meal = meal,
                    menuExpanded = menuExpanded,
                    enabled = !isRefining,
                    onToggleMenu = { actions.onToggleEntryMenu(meal.id) },
                    modifier = Modifier.padding(top = 2.dp),
                )
                AnimatedVisibility(
                    visible = menuExpanded,
                    enter = fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
                    exit = fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
                ) {
                    EntryActionsMenu(
                        meal = meal,
                        enabled = !isRefining,
                        onStartRefine = { actions.onStartRefine(meal.id) },
                        onStartSplit = { actions.onStartSplit(meal.id) },
                        onCopy = { actions.transfer.onOpenForMeal(meal.id) },
                        onDetach = { actions.sittings.onDetachMeal(meal.id) },
                        onDelete = { actions.onDeleteMeal(meal.id) },
                        modifier = Modifier.padding(start = Gutter, end = Gutter, bottom = 4.dp),
                    )
                }
                when (meal.state) {
                    is MealState.Ready -> {
                        MealIngredientsList(meal = meal, detail = detail, isRefining = isRefining, actions = actions)
                    }

                    is MealState.Pending, is MealState.Queued, is MealState.Failed -> {
                        NonReadyEntryRow(
                            meal = meal,
                            enabled = !isRefining,
                            onRetry = { actions.onMealClick(meal.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SittingEntrySubheader(
    meal: Meal,
    menuExpanded: Boolean,
    enabled: Boolean,
    onToggleMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val title = meal.title.ifBlank { stringResource(R.string.meal_photo_title) }
    val soleSameName =
        meal.state is MealState.Ready && meal.items.size == 1 &&
            meal.items
                .single()
                .name
                .equals(title, ignoreCase = true)
    val label = if (soleSameName) formats.time(meal.time) else "$title · ${formats.time(meal.time)}"
    val actionsDesc = stringResource(R.string.sheet_entry_actions, title)

    Row(
        modifier.fillMaxWidth().padding(start = Gutter, end = Gutter - 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        meal.photo?.let {
            MealPhoto(it, size = 28.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            label,
            style = type.label,
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (menuExpanded) colors.fill else Color.Transparent)
                .pressScale(enabled = enabled, onClickLabel = actionsDesc, onClick = onToggleMenu)
                .semantics { contentDescription = actionsDesc }
                .testTag("entry_more_${meal.id}"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                InkIcons.More,
                contentDescription = null,
                tint = if (menuExpanded) colors.ink else colors.inkSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun EntryActionsMenu(
    meal: Meal,
    enabled: Boolean,
    onStartRefine: () -> Unit,
    onStartSplit: () -> Unit,
    onCopy: () -> Unit,
    onDetach: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val ready = meal.state is MealState.Ready
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (ready) {
            QuietActionChip(stringResource(R.string.sheet_entry_refine), enabled = enabled, onClick = onStartRefine)
            QuietActionChip(stringResource(R.string.sheet_action_split_batch), enabled = enabled, onClick = onStartSplit)
            QuietActionChip(stringResource(R.string.sheet_entry_copy), enabled = enabled, onClick = onCopy)
        }
        QuietActionChip(
            label = stringResource(R.string.sitting_separate),
            enabled = enabled,
            onClick = onDetach,
            modifier = Modifier.testTag("sitting_detach_${meal.id}"),
        )
        QuietActionChip(
            label = stringResource(R.string.meal_delete),
            enabled = enabled,
            onClick = onDelete,
            textColor = colors.error,
        )
    }
}

@Composable
private fun QuietActionChip(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color = KatekiTheme.colors.ink,
    icon: ImageVector? = null,
) {
    val colors = KatekiTheme.colors
    Box(
        modifier
            .heightIn(min = 48.dp)
            .pressScale(enabled = enabled, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier
                .clip(CircleShape)
                .border(1.dp, colors.rule, CircleShape)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = textColor, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = KatekiTheme.type.label, color = textColor, maxLines = 1)
        }
    }
}

@Composable
private fun NonReadyEntryRow(
    meal: Meal,
    enabled: Boolean,
    onRetry: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val pending = meal.state is MealState.Pending
    val retryable = (meal.state is MealState.Queued || meal.state is MealState.Failed) && meal.input != null
    val status =
        when (meal.state) {
            is MealState.Pending -> stringResource(R.string.meal_estimating)
            is MealState.Queued -> stringResource(R.string.meal_queued)
            is MealState.Failed -> shortErrorLabel(meal.errorReason)
            is MealState.Ready -> ""
        }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .pressScale(
                enabled = enabled && !pending,
                onClickLabel = if (retryable) stringResource(R.string.ai_check_retry) else null,
                onClick = onRetry,
            ).padding(horizontal = Gutter, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            status,
            style = type.small,
            color = if (meal.state is MealState.Failed) colors.error else colors.inkSecondary,
            modifier = Modifier.weight(1f),
        )
        if (retryable) {
            Icon(InkIcons.Retry, contentDescription = null, tint = colors.ink, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun MoreActionsPanel(
    previousSitting: MealSitting?,
    enabled: Boolean,
    onAddToSitting: () -> Unit,
    onStartSplit: () -> Unit,
    onJoinPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val formats = rememberFormats()
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        QuietActionChip(
            label = stringResource(R.string.sheet_action_add_food),
            enabled = enabled,
            onClick = onAddToSitting,
            icon = InkIcons.Plus,
        )
        QuietActionChip(
            label = stringResource(R.string.sheet_action_split_batch),
            enabled = enabled,
            onClick = onStartSplit,
            icon = InkIcons.Portions,
        )
        if (previousSitting != null) {
            QuietActionChip(
                label = stringResource(R.string.sitting_join_previous, formats.time(previousSitting.startTime)),
                enabled = enabled,
                onClick = onJoinPrevious,
                textColor = colors.inkSecondary,
                icon = InkIcons.Plus,
                modifier = Modifier.testTag("meal_join_previous"),
            )
        }
    }
}

/**
 * Single-meal footer actions: save usual, copy/move across days, More (add to meal, split batch,
 * join previous sitting), and delete.
 */
@Composable
private fun MealActionsRow(
    isSaved: Boolean,
    moreOpen: Boolean,
    enabled: Boolean,
    onSave: () -> Unit,
    onTransfer: () -> Unit,
    onMore: () -> Unit,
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
            icon = InkIcons.Copy,
            label = stringResource(R.string.sheet_action_copy),
            description = stringResource(R.string.sheet_copy_move),
            tint = colors.ink,
            enabled = enabled,
            onClick = onTransfer,
            modifier = Modifier.testTag("meal_transfer_button"),
        )
        SheetAction(
            icon = InkIcons.More,
            label = stringResource(R.string.sheet_action_more),
            description = stringResource(R.string.sheet_action_more),
            tint = colors.ink,
            enabled = enabled,
            selected = moreOpen,
            onClick = onMore,
            modifier = Modifier.testTag("meal_more_button"),
        )
        SheetAction(
            icon = InkIcons.Trash,
            label = null,
            description = stringResource(R.string.meal_delete),
            tint = colors.inkSecondary,
            enabled = enabled,
            onClick = onDelete,
        )
    }
}

@Composable
private fun SittingActionsRow(
    isSaved: Boolean,
    hasReady: Boolean,
    enabled: Boolean,
    onAdd: () -> Unit,
    onSave: () -> Unit,
    onTransfer: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val addLabel = stringResource(R.string.sitting_action_add)
        Box(
            Modifier
                .height(48.dp)
                .pressScale(enabled = enabled, onClickLabel = addLabel, onClick = onAdd)
                .testTag("sitting_add_button"),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier
                    .height(38.dp)
                    .clip(CircleShape)
                    .background(colors.primaryButton)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(InkIcons.Plus, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(addLabel, style = KatekiTheme.type.small, color = colors.canvas, maxLines = 1)
            }
        }
        SheetAction(
            icon = if (isSaved) InkIcons.StarFilled else InkIcons.Star,
            label = stringResource(R.string.sheet_action_preset),
            description = stringResource(if (isSaved) R.string.sheet_saved_preset else R.string.sheet_save_preset),
            tint = if (isSaved) colors.accent else colors.ink,
            enabled = enabled && hasReady && !isSaved,
            onClick = onSave,
        )
        SheetAction(
            icon = InkIcons.Copy,
            label = stringResource(R.string.sheet_action_copy),
            description = stringResource(R.string.sheet_copy_move),
            tint = colors.ink,
            enabled = enabled && hasReady,
            onClick = onTransfer,
            modifier = Modifier.testTag("sitting_transfer_button"),
        )
        SheetAction(
            icon = InkIcons.Trash,
            label = null,
            description = stringResource(R.string.meal_delete),
            tint = colors.inkSecondary,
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
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    Row(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) KatekiTheme.colors.fill else Color.Transparent)
            .pressScale(enabled = enabled, onClickLabel = description, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 8.dp)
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
private fun RefineTargetHeader(
    title: String,
    enabled: Boolean,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val close = stringResource(R.string.sheet_close)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.sheet_refine_target, title),
            style = KatekiTheme.type.label,
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .pressScale(enabled = enabled, onClickLabel = close, onClick = onClear)
                .semantics { contentDescription = close },
            contentAlignment = Alignment.Center,
        ) {
            Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(15.dp))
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
