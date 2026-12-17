package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.ui.components.FoodIconView
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.MealPhoto
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.ShimmerBlock
import dev.antomanc.kateki.ui.components.SourceBadge
import dev.antomanc.kateki.ui.components.SwipeToRemove
import dev.antomanc.kateki.ui.components.liftInk
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalTime
import kotlin.math.roundToInt

private val LedgerGutter = 22.dp
private val GramSlotWidth = 72.dp

private const val HALF_TURN = 180f
private val TimeWidth = 56.dp

/** Time is a navigation axis. Independent sittings in the same hour retain their own add targets. */
internal fun LazyListScope.mealLedger(
    state: DayUiState,
    actions: DayActions,
    gutter: Dp = LedgerGutter,
) {
    val byHour = state.sittings.groupBy { it.startTime.hour }
    val start = byHour.keys.minOrNull() ?: if (state.isToday) minOf(state.now.hour, 7) else 7
    if (!state.isSelecting && start > 0) {
        item(key = "earlier_hours") {
            var expanded by rememberSaveable(state.date) { mutableStateOf(false) }
            val formats = rememberFormats()
            Row(
                Modifier
                    .timeAxis(gutter)
                    .heightIn(min = 48.dp)
                    .pressScale { expanded = !expanded }
                    .testTag("earlier_hours"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(TimeWidth), contentAlignment = Alignment.Center) {
                    Icon(
                        InkIcons.ChevronDown,
                        null,
                        Modifier
                            .background(KatekiTheme.colors.canvas)
                            .size(18.dp)
                            .rotate(if (expanded) HALF_TURN else 0f),
                        tint = KatekiTheme.colors.inkSecondary,
                    )
                }
                val action = stringResource(if (expanded) R.string.timeline_collapse_range else R.string.timeline_expand_range)
                Text(
                    "$action · ${formats.time(LocalTime.MIDNIGHT)} – ${formats.time(LocalTime.of(start - 1, 0))}",
                    style = KatekiTheme.type.label,
                    color = KatekiTheme.colors.inkSecondary,
                )
            }
            if (expanded) {
                for (hour in 0 until start) FreeHour(hour, actions, gutter)
            }
        }
    }
    for (hour in start..LocalTime.MAX.hour) {
        val sittings = byHour[hour].orEmpty()
        if (sittings.isEmpty() && !state.isSelecting) {
            item(key = "free_$hour") { FreeHour(hour, actions, gutter) }
        }
        sittings.forEach { sitting ->
            item(key = sitting.key) {
                SittingLedgerEntry(sitting, state, actions, gutter)
            }
        }
    }
}

@Composable
private fun FreeHour(hour: Int, actions: DayActions, gutter: Dp) {
    val time = LocalTime.of(hour, 0)
    Row(Modifier.timeAxis(gutter), verticalAlignment = Alignment.CenterVertically) {
        val label = stringResource(R.string.timeline_add_at_hour, rememberFormats().time(time))
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .pressScale(onClickLabel = label) {
                    actions.timeline.onOpenQuickAdd(time, focusInput = true)
                }.testTag("free_hour_$hour"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HourMark(time, active = false)
            AddMark(label, active = false)
        }
    }
}

@Composable
private fun Modifier.timeAxis(gutter: Dp): Modifier {
    val rule = KatekiTheme.colors.rule
    return fillMaxWidth().padding(start = gutter - 14.dp, end = gutter - 8.dp).drawBehind {
        val x = TimeWidth.toPx() / 2
        drawLine(rule, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
    }
}

@Composable
private fun HourMark(time: LocalTime, active: Boolean) {
    val colors = KatekiTheme.colors
    Text(
        rememberFormats().time(time.withMinute(0)),
        style = KatekiTheme.type.labelMedium,
        color = if (active) colors.ink else colors.inkSecondary,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier =
            Modifier
                .widthIn(min = TimeWidth)
                .background(if (active) colors.fill else colors.field, CircleShape)
                .padding(vertical = 5.dp),
    )
}

@Composable
private fun AddMark(label: String, active: Boolean) {
    val colors = KatekiTheme.colors
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Icon(
            InkIcons.Plus,
            label,
            Modifier
                .size(26.dp)
                .background(if (active) colors.accent.copy(alpha = 0.13f) else colors.field, CircleShape)
                .padding(4.dp),
            tint = if (active) colors.accent else colors.inkSecondary,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SittingLedgerEntry(sitting: MealSitting, state: DayUiState, actions: DayActions, gutter: Dp) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val haptic = LocalHapticFeedback.current
    val addLabel = stringResource(R.string.timeline_add_at_hour, formats.time(sitting.endTime))
    val selectableIds = sitting.meals.filter { it.status != MealStatus.PENDING }.map { it.id }
    val allSelected = selectableIds.isNotEmpty() && selectableIds.all { it in state.selectedMealIds }
    val toggle = {
        val missing = selectableIds.filterNot { it in state.selectedMealIds }
        (if (allSelected) selectableIds else missing).forEach(actions.timeline::onToggleSelectMeal)
    }
    val open = {
        if (state.isSelecting) toggle() else actions.sittings.onSittingClick(sitting.key)
    }
    val header =
        Modifier.heightIn(min = 48.dp).combinedClickable(
            enabled = selectableIds.isNotEmpty(),
            onClick = open,
            onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                toggle()
            },
        )
    Column(Modifier.timeAxis(gutter)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(header, contentAlignment = Alignment.Center) {
                HourMark(sitting.startTime, active = true)
            }
            if (state.isSelecting) {
                Box(Modifier.size(48.dp).pressScale(onClick = toggle), contentAlignment = Alignment.Center) {
                    SelectionCircle(selected = allSelected)
                }
            } else {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .pressScale(onClickLabel = addLabel) {
                            actions.timeline.onOpenQuickAdd(sitting.endTime, focusInput = false, anchorId = sitting.primaryId)
                        }.testTag("ledger_add_${sitting.primaryId}"),
                ) {
                    AddMark(addLabel, active = true)
                }
            }
            if (sitting.readyMeals.isNotEmpty()) {
                val letters = macroLetters()
                val headerLabel =
                    sitting.meals
                        .firstOrNull { meal ->
                            val items = meal.items
                            val isDistinctGroup = sitting.meals.size > 1 && items.singleOrNull()?.name != meal.title
                            meal.title.isNotBlank() && (items.size > 1 || isDistinctGroup)
                        }?.title
                Row(
                    Modifier.weight(1f).then(header),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (headerLabel != null) {
                        Text(
                            headerLabel,
                            style = type.sectionItalic.copy(fontSize = type.body.fontSize),
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    val hasMacros = sitting.totals.protein > 0 || sitting.totals.carbs > 0 || sitting.totals.fat > 0
                    Column(horizontalAlignment = Alignment.End) {
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            OdometerNumber(sitting.totalKcalRounded, type.smallMedium, colors.ink)
                            Text(
                                stringResource(R.string.kcal_unit),
                                style = type.label,
                                color = colors.inkSecondary,
                            )
                        }
                        if (hasMacros) {
                            val macros =
                                buildAnnotatedString { appendMacros(sitting.totals, letters, leadingSeparator = false, includeZero = true) }
                            Text(
                                macros,
                                style = type.label,
                                color = colors.inkSecondary,
                                modifier = Modifier.testTag("sitting_macros_${sitting.primaryId}"),
                            )
                        }
                    }
                }
            }
        }
        sitting.meals.forEachIndexed { index, meal ->
            key(meal.id) {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(TimeWidth), contentAlignment = Alignment.Center) {
                        if (meal.time != sitting.startTime.withMinute(0) && (index == 0 || sitting.meals[index - 1].time != meal.time)) {
                            Text(
                                formats.time(meal.time),
                                style = type.rulerLabel,
                                color = colors.inkSecondary,
                                modifier = Modifier.background(colors.canvas).padding(vertical = 4.dp),
                            )
                        }
                    }
                    LedgerMealRow(meal, state, actions, sitting.isGroup, Modifier.weight(1f).padding(start = 4.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LedgerMealRow(
    meal: Meal,
    state: DayUiState,
    actions: DayActions,
    inGroup: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val haptic = LocalHapticFeedback.current
    val reduced = LocalReducedMotion.current
    val display = state.settings.diaryDisplay
    val pending = meal.state is MealState.Pending
    val ready = meal.state is MealState.Ready
    val isSelected =
        meal.id in state.selectedMealIds ||
            meal.id == state.selectedMealId ||
            (state.selectedSittingKey != null && state.sittingForMeal(meal.id)?.key == state.selectedSittingKey)
    val bg by animateColorAsState(
        targetValue =
            when {
                meal.id in state.selectedMealIds -> colors.accent.copy(alpha = 0.13f)
                isSelected -> colors.selectedRow
                else -> Color.Transparent
            },
        animationSpec = if (reduced) snap() else Motion.settle(),
        label = "ledgerMealBg",
    )

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .testTag("timeline_meal_${meal.id}"),
    ) {
        if (ready && meal.items.isNotEmpty()) {
            meal.items.forEachIndexed { itemIdx, item ->
                key(meal.id, item.id) {
                    val photo = meal.photo.takeIf { itemIdx == 0 && meal.items.size == 1 }
                    SwipeToRemove(
                        onRemove = {
                            if (meal.items.size <= 1) {
                                actions.onDeleteMeal(meal.id)
                            } else {
                                actions.onRemoveItem(meal.id, item.id)
                            }
                        },
                        removeLabel = stringResource(R.string.item_remove),
                        surface = colors.canvas,
                        enabled = !state.isSelecting,
                        trashEndPadding = 4.dp,
                        revealInset = 4.dp,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)),
                    ) {
                        Box(Modifier.fillMaxWidth().background(bg)) {
                            TimelineFoodRow(
                                mealId = meal.id,
                                item = item,
                                photo = photo,
                                display = display,
                                state = state,
                                inGroup = inGroup,
                                isSelected = meal.id in state.selectedMealIds,
                                actions = actions,
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    actions.timeline.onToggleSelectMeal(meal.id)
                                },
                            )
                        }
                    }
                }
            }
        } else {
            SwipeToRemove(
                onRemove = { actions.onDeleteMeal(meal.id) },
                removeLabel = stringResource(R.string.meal_delete),
                surface = colors.canvas,
                enabled = !state.isSelecting && !pending,
                trashEndPadding = 4.dp,
                revealInset = 4.dp,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .combinedClickable(
                            enabled = !pending,
                            onClick = {
                                if (state.isSelecting) {
                                    actions.timeline.onToggleSelectMeal(meal.id)
                                } else {
                                    actions.onMealClick(meal.id)
                                }
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                actions.timeline.onToggleSelectMeal(meal.id)
                            },
                        ).padding(horizontal = 8.dp, vertical = 8.dp)
                        .liftInk(meal.state::class),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    meal.photo?.let { MealPhoto(it, size = 32.dp) }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = meal.title.ifBlank { stringResource(R.string.meal_photo_title) },
                            style = type.body,
                            color = if (pending) colors.inkSecondary else colors.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        when (meal.state) {
                            is MealState.Pending -> {
                                PendingMacros(Modifier.padding(top = 5.dp))
                            }

                            is MealState.Review -> {
                                Text(stringResource(R.string.meal_review), style = type.smallMedium, color = colors.accent)
                            }

                            is MealState.Queued -> {
                                Text(
                                    stringResource(R.string.meal_queued),
                                    style = type.label,
                                    color = colors.inkSecondary,
                                )
                            }

                            is MealState.Failed -> {
                                Text(shortErrorLabel(meal.errorReason), style = type.label, color = colors.error)
                            }

                            is MealState.Ready -> {}
                        }
                    }
                    when {
                        pending -> {
                            ShimmerBlock(Modifier.size(width = 30.dp, height = 13.dp))
                        }

                        meal.state is MealState.Failed && meal.input != null -> {
                            Icon(InkIcons.Retry, contentDescription = null, tint = colors.ink, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        meal.clarification?.let { clarification ->
            val current = clarification.options.firstOrNull { it.isCurrent } ?: clarification.options.first()
            val proteinLetter = stringResource(R.string.macro_protein_letter)
            QuestionAndSwitch(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 6.dp)) {
                Text(clarification.question, style = type.small, color = colors.inkSecondary)
                SegmentedSwitch(
                    segments =
                        clarification.options
                            .map { Segment(it.label, clarificationHint(current, it, proteinLetter)) }
                            .toImmutableList(),
                    selectedIndex = clarification.options.indexOf(current),
                    onSelect = { actions.onClarificationAnswer(meal.id, it) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimelineFoodRow(
    mealId: Long,
    item: MealItem,
    photo: String?,
    display: dev.antomanc.kateki.core.model.DiaryDisplayPreferences,
    state: DayUiState,
    inGroup: Boolean,
    isSelected: Boolean,
    actions: DayActions,
    onLongClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val reduced = LocalReducedMotion.current
    val letters = macroLetters()
    val isEstimate = item.source == NutritionSource.AI_ESTIMATE
    val openEditor = {
        if (state.isSelecting) {
            actions.timeline.onToggleSelectMeal(mealId)
        } else {
            actions.timeline.onOpenFoodEditor(mealId, item.id, focusQuantity = false)
        }
    }
    val openQuickEdit = {
        if (state.isSelecting) {
            actions.timeline.onToggleSelectMeal(mealId)
        } else {
            actions.timeline.onOpenFoodEditor(mealId, item.id, focusQuantity = true)
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = openEditor, onLongClick = onLongClick)
            .padding(horizontal = 8.dp, vertical = 7.dp)
            .testTag("diary_ingredient_${mealId}_${item.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        if (inGroup) {
            AnimatedVisibility(
                visible = state.isSelecting,
                enter = if (reduced) EnterTransition.None else fadeIn(Motion.settle()),
                exit = if (reduced) ExitTransition.None else fadeOut(Motion.settle()),
            ) {
                SelectionCircle(selected = isSelected)
            }
        }
        if (!state.isSelecting || !inGroup) {
            if (photo != null) {
                MealPhoto(photo, size = 30.dp)
            } else {
                FoodIconView(item = item, display = display, size = 28.dp)
            }
        }
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    item.name,
                    style = type.body,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isEstimate) {
                    SourceBadge(item.source.badge())
                }
            }
            val roundedItem = item.nutrients.rounded()
            val meta =
                buildAnnotatedString {
                    val hasMacros = roundedItem.protein > 0 || roundedItem.carbs > 0 || roundedItem.fat > 0
                    if (display.showRowMacros && hasMacros) {
                        appendMacros(roundedItem, letters, leadingSeparator = false, includeZero = true)
                    }
                    if (display.showRowQuantity) {
                        if (length > 0) append("  ·  ")
                        append(formats.portion(item.grams).replace(' ', '\u00a0'))
                    }
                }
            if (meta.isNotEmpty()) {
                Text(
                    meta,
                    style = type.label,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (state.isFuture) {
            val editing = state.inlineGramEdit?.let { it.mealId == mealId && it.itemId == item.id } == true
            InlinePlainGram(
                mealId = mealId,
                item = item,
                editing = editing,
                enabled = !state.isSelecting,
                actions = actions,
            )
        }
        Text(
            formats.integer(item.nutrients.kcal.roundToInt()),
            style = type.rowKcal,
            color = colors.ink,
            modifier = Modifier.widthIn(min = 32.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
        if (display.showQuickEditPencil && !state.isSelecting) {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .pressScale(onClick = openQuickEdit)
                    .testTag("diary_pencil_${mealId}_${item.id}"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.Edit, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/**
 * Plain, right-aligned, subtly underlined amount occupying a fixed width slot so tapping to edit
 * inline never shifts the ingredient name horizontally.
 */
@Composable
private fun InlinePlainGram(
    mealId: Long,
    item: MealItem,
    editing: Boolean,
    enabled: Boolean,
    actions: DayActions,
) {
    val colors = KatekiTheme.colors
    val formats = rememberFormats()
    Box(
        Modifier.width(GramSlotWidth).heightIn(min = 48.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        val amountText = formats.portion(item.grams)
        Box(
            Modifier
                .heightIn(min = 48.dp)
                .pressScale(
                    enabled = enabled,
                    onClickLabel = stringResource(R.string.item_grams_input, item.name),
                ) { actions.timeline.onStartInlineGramEdit(mealId, item.id) }
                .padding(horizontal = 4.dp)
                .testTag("timeline_gram_${mealId}_${item.id}"),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Text(
                text = amountText,
                style = KatekiTheme.type.label,
                color = if (editing) colors.accent else colors.ink,
                maxLines = 1,
                modifier =
                    Modifier
                        .drawBehind {
                            drawLine(
                                color = colors.rule,
                                start = Offset(0f, size.height + 1.dp.toPx()),
                                end = Offset(size.width, size.height + 1.dp.toPx()),
                                strokeWidth = 1.dp.toPx(),
                            )
                        },
            )
        }
    }
}

@Composable
private fun SelectionCircle(selected: Boolean) {
    val colors = KatekiTheme.colors
    Box(
        Modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(if (selected) colors.accent else Color.Transparent)
            .border(1.5.dp, if (selected) colors.accent else colors.rule, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(InkIcons.Check, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(12.dp))
        }
    }
}

/** Contextual top bar replacing [DayHeader] while multi-select is active. */
@Composable
internal fun SelectionTopBar(
    selectedCount: Int,
    onClear: () -> Unit,
    onSelectAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 10.dp, end = 16.dp, top = 4.dp, bottom = 4.dp)
            .testTag("selection_top_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .pressScale(onClickLabel = stringResource(R.string.sheet_close), onClick = onClear),
            contentAlignment = Alignment.Center,
        ) {
            Icon(InkIcons.Close, contentDescription = null, tint = colors.ink, modifier = Modifier.size(20.dp))
        }
        Text(
            stringResource(R.string.timeline_selected_count, selectedCount),
            style = type.body.copy(fontWeight = FontWeight.Medium),
            color = colors.ink,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier
                .heightIn(min = 38.dp)
                .clip(CircleShape)
                .pressScale(onClick = onSelectAll)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.timeline_select_all), style = type.labelMedium, color = colors.accent)
        }
    }
}

/** Fixed bottom action dock during multi-select mode. */
@Composable
internal fun BulkSelectionBar(
    onMoveHour: () -> Unit,
    onTransfer: () -> Unit,
    onSavePreset: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.sheet)
            .navigationBarsPadding()
            .testTag("bulk_selection_bar"),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .height(1.dp)
                .background(colors.hairline),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BulkActionButton(
                icon = InkIcons.Clock,
                label = stringResource(R.string.timeline_bulk_move_hour),
                tint = colors.ink,
                onClick = onMoveHour,
                modifier = Modifier.weight(0.75f).testTag("bulk_move_hour"),
            )
            BulkActionButton(
                icon = InkIcons.Copy,
                label = stringResource(R.string.timeline_bulk_transfer),
                tint = colors.ink,
                onClick = onTransfer,
                modifier = Modifier.weight(1.35f).testTag("bulk_transfer"),
            )
            BulkActionButton(
                icon = InkIcons.Star,
                label = stringResource(R.string.timeline_bulk_usual),
                tint = colors.ink,
                onClick = onSavePreset,
                modifier = Modifier.weight(1f).testTag("bulk_usual"),
            )
            BulkActionButton(
                icon = InkIcons.Trash,
                label = stringResource(R.string.timeline_bulk_delete),
                tint = colors.error,
                onClick = onDelete,
                modifier = Modifier.weight(1f).testTag("bulk_delete"),
            )
        }
    }
}

@Composable
private fun BulkActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .pressScale(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(
            label,
            style = KatekiTheme.type.label,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Compact sheet showing quick time presets plus the 6-column 06–23 hour grid. */
@Composable
internal fun QuickHourPickerSheetContent(
    title: String,
    selectedHour: Int?,
    onSelectHour: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 18.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = type.sectionItalic, color = colors.ink, modifier = Modifier.weight(1f))
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .pressScale(onClickLabel = stringResource(R.string.sheet_close), onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
            }
        }
        QuickHourGrid(selectedHour = selectedHour, onSelectHour = onSelectHour)
    }
}
