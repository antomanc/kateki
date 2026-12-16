package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.TimelineDensity
import dev.antomanc.kateki.core.model.TimelineHoursMode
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
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import java.time.LocalTime
import kotlin.math.roundToInt

private const val FIRST_VISIBLE_HOUR = 6
private const val LAST_VISIBLE_HOUR = 23
private const val DINNER_ANCHOR_HOUR = 20
private const val EMPTY_HOUR_ALPHA = 0.65f
private val TimelineGutter = 18.dp

/** One row in the hourly timeline: either an individual hour slot or a compressed empty range. */
internal sealed interface TimelineSlot {
    val key: String

    data class Hour(
        val hour: Int,
        val meals: List<Meal>,
    ) : TimelineSlot {
        override val key: String get() = "hour_$hour"
    }

    data class CollapsedRange(
        val fromHour: Int,
        val toHour: Int,
    ) : TimelineSlot {
        override val key: String get() = "range_${fromHour}_$toHour"
    }
}

/**
 * Buckets [meals] into hourly slots (`06:00–23:00` plus any logged off-hours). Under
 * [TimelineHoursMode.COLLAPSE_EMPTY], consecutive empty hours fold into expandable ranges while
 * keeping the current hour (on today) and `20:00` (dinner anchor) always exposed for 1-tap logging.
 */
internal fun buildTimelineSlots(
    meals: List<Meal>,
    mode: TimelineHoursMode,
    isToday: Boolean,
    nowHour: Int,
    expandedRanges: Set<String>,
): List<TimelineSlot> {
    val byHour = meals.groupBy { it.time.hour }
    val allHours = ((FIRST_VISIBLE_HOUR..LAST_VISIBLE_HOUR).toSet() + byHour.keys).sorted()
    if (mode == TimelineHoursMode.ALL_HOURS) {
        return allHours.map { hour -> TimelineSlot.Hour(hour, byHour[hour].orEmpty().sortedBy { it.time }) }
    }
    val slots = mutableListOf<TimelineSlot>()
    val run = mutableListOf<Int>()

    fun flush() {
        if (run.isEmpty()) return
        val rangeKey = "range_${run.first()}_${run.last()}"
        if (run.size == 1 || rangeKey in expandedRanges) {
            run.forEach { slots += TimelineSlot.Hour(it, emptyList()) }
        } else {
            slots += TimelineSlot.CollapsedRange(run.first(), run.last())
        }
        run.clear()
    }

    for (hour in allHours) {
        val hourMeals = byHour[hour].orEmpty().sortedBy { it.time }
        val isAnchor = (isToday && hour == nowHour) || hour == DINNER_ANCHOR_HOUR
        if (hourMeals.isNotEmpty() || isAnchor) {
            flush()
            slots += TimelineSlot.Hour(hour, hourMeals)
        } else {
            run += hour
        }
    }
    flush()
    return slots
}

/** Renders the hourly timeline inside the diary [LazyColumn]. */
internal fun LazyListScope.hourlyTimeline(
    state: DayUiState,
    actions: DayActions,
    slots: List<TimelineSlot>,
    expandedFoldedMeals: Set<Long>,
    onToggleFoldedMeal: (Long) -> Unit,
    onExpandRange: (String) -> Unit,
) {
    items(slots, key = { it.key }) { slot ->
        when (slot) {
            is TimelineSlot.CollapsedRange -> {
                CollapsedHoursRow(
                    fromHour = slot.fromHour,
                    toHour = slot.toHour,
                    onClick = { onExpandRange(slot.key) },
                    modifier = Modifier.animateItem(),
                )
            }

            is TimelineSlot.Hour -> {
                val isCurrentHour = state.isToday && slot.hour == state.now.hour
                if (slot.meals.isEmpty()) {
                    EmptyHourRow(
                        hour = slot.hour,
                        isNow = isCurrentHour,
                        enabled = !state.isSelecting,
                        onAdd = { actions.timeline.onOpenQuickAdd(LocalTime.of(slot.hour, 0)) },
                        modifier = Modifier.animateItem(),
                    )
                } else {
                    PopulatedHourBlock(
                        hour = slot.hour,
                        meals = slot.meals.toImmutableList(),
                        isNow = isCurrentHour,
                        state = state,
                        actions = actions,
                        expandedFoldedMeals = expandedFoldedMeals.toImmutableSet(),
                        onToggleFoldMeal = onToggleFoldedMeal,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

@Composable
private fun CollapsedHoursRow(
    fromHour: Int,
    toHour: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val rangeText = "${formats.time(LocalTime.of(fromHour, 0))} – ${formats.time(LocalTime.of(toHour, 0))}"
    val expandLabel = stringResource(R.string.timeline_expand_range)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .pressScale(onClickLabel = "$expandLabel $rangeText", onClick = onClick)
            .padding(horizontal = TimelineGutter, vertical = 4.dp)
            .testTag("collapsed_range_${fromHour}_$toHour"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(rangeText, style = type.label, color = colors.inkSecondary)
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .drawBehind {
                    drawLine(
                        color = colors.rule,
                        start = Offset(0f, 0f),
                        end = Offset(size.width, 0f),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                    )
                },
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(expandLabel, style = type.label, color = colors.inkSecondary)
            Icon(InkIcons.ChevronDown, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
private fun EmptyHourRow(
    hour: Int,
    isNow: Boolean,
    enabled: Boolean,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val timeText = formats.time(LocalTime.of(hour, 0))
    val addLabel = stringResource(R.string.timeline_add_at_hour, timeText)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .pressScale(enabled = enabled, onClickLabel = addLabel, onClick = onAdd)
            .padding(start = TimelineGutter, end = 12.dp)
            .testTag("timeline_empty_hour_$hour"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (isNow) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(colors.accent))
            }
            Text(
                text = if (isNow) "$timeText · ${stringResource(R.string.timeline_now_badge)}" else timeText,
                style = if (isNow) type.labelMedium else type.label,
                color = if (isNow) colors.accent else colors.inkSecondary,
                modifier = Modifier.alpha(if (isNow) 1f else EMPTY_HOUR_ALPHA),
            )
        }
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(if (isNow) colors.accent.copy(alpha = 0.35f) else colors.hairline),
        )
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .border(1.dp, if (isNow) colors.rule else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                InkIcons.Plus,
                contentDescription = null,
                tint = if (isNow) colors.ink else colors.inkSecondary,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PopulatedHourBlock(
    hour: Int,
    meals: ImmutableList<Meal>,
    isNow: Boolean,
    state: DayUiState,
    actions: DayActions,
    expandedFoldedMeals: ImmutableSet<Long>,
    onToggleFoldMeal: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val haptic = LocalHapticFeedback.current
    val readyMeals = meals.filter { it.state is MealState.Ready }
    val totals = NutritionCalculator.consumed(readyMeals)
    val timeText = formats.time(LocalTime.of(hour, 0))
    val addLabel = stringResource(R.string.timeline_add_at_hour, timeText)
    val allHourSelected = meals.isNotEmpty() && meals.all { it.id in state.selectedMealIds }
    val reduced = LocalReducedMotion.current
    val ruleColor by animateColorAsState(
        targetValue = if (isNow) colors.accent else colors.rule,
        animationSpec = if (reduced) snap() else Motion.settle(),
        label = "hourRule",
    )
    val letters = macroLetters()

    Column(
        modifier
            .fillMaxWidth()
            .drawBehind {
                drawLine(colors.hairline, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            }.padding(start = TimelineGutter, end = 12.dp, top = 8.dp, bottom = 10.dp)
            .testTag("timeline_hour_$hour"),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        if (state.isSelecting) actions.timeline.onToggleSelectHour(hour)
                    },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        actions.timeline.onToggleSelectHour(hour)
                    },
                ).padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AnimatedVisibility(
                visible = state.isSelecting,
                enter = if (reduced) EnterTransition.None else fadeIn(Motion.settle()),
                exit = if (reduced) ExitTransition.None else fadeOut(Motion.settle()),
            ) {
                SelectionCircle(selected = allHourSelected)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (isNow) Box(Modifier.size(6.dp).clip(CircleShape).background(colors.accent))
                Text(timeText, style = type.labelMedium, color = if (isNow) colors.accent else colors.ink)
            }
            val macroLine = buildAnnotatedString { appendMacros(totals, letters, leadingSeparator = false) }
            Text(
                text = macroLine,
                style = type.label,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (readyMeals.isNotEmpty()) {
                OdometerNumber(totals.kcal, type.rowKcal, colors.ink)
            } else {
                ShimmerBlock(Modifier.size(width = 30.dp, height = 12.dp))
            }
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .border(1.dp, colors.rule, CircleShape)
                    .pressScale(enabled = !state.isSelecting, onClickLabel = addLabel) {
                        actions.timeline.onOpenQuickAdd(LocalTime.of(hour, 0))
                    }.testTag("timeline_add_hour_$hour"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.Plus, contentDescription = null, tint = colors.ink, modifier = Modifier.size(15.dp))
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp)
                .drawBehind {
                    val stroke = 2.dp.toPx()
                    val vInset = 4.dp.toPx()
                    val h = (size.height - vInset * 2).coerceAtLeast(0f)
                    drawRoundRect(
                        color = ruleColor,
                        topLeft = Offset(0f, vInset),
                        size = Size(stroke, h),
                        cornerRadius = CornerRadius(stroke / 2f),
                    )
                }.padding(start = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            meals.forEach { meal ->
                key(meal.id) {
                    TimelineMealEntry(
                        meal = meal,
                        state = state,
                        actions = actions,
                        isFoldedExpanded = meal.id in expandedFoldedMeals,
                        onToggleFold = { onToggleFoldMeal(meal.id) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimelineMealEntry(
    meal: Meal,
    state: DayUiState,
    actions: DayActions,
    isFoldedExpanded: Boolean,
    onToggleFold: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val haptic = LocalHapticFeedback.current
    val reduced = LocalReducedMotion.current
    val density = state.settings.diaryDisplay.density
    val selected =
        meal.id in state.selectedMealIds ||
            meal.id == state.selectedMealId ||
            (state.selectedSittingKey != null && state.sittingForMeal(meal.id)?.key == state.selectedSittingKey)
    val bg by animateColorAsState(
        targetValue =
            if (meal.id in state.selectedMealIds) {
                colors.fill
            } else if (selected) {
                colors.selectedRow
            } else {
                Color.Transparent
            },
        animationSpec = if (reduced) snap() else Motion.settle(),
        label = "mealCardBg",
    )
    val letters = macroLetters()
    val pending = meal.state is MealState.Pending
    val ready = meal.state is MealState.Ready
    val singleItem = if (ready) meal.items.singleOrNull() else null
    val isFoldedMode = density == TimelineDensity.FOLDED && !state.isFuture
    val showIngredients = ready && singleItem == null && (!isFoldedMode || isFoldedExpanded)
    val showMacros = density == TimelineDensity.WITH_MACROS

    SwipeToRemove(
        onRemove = { actions.onDeleteMeal(meal.id) },
        removeLabel = stringResource(R.string.meal_delete),
        surface = colors.canvas,
        enabled = !state.isSelecting && !pending,
        trashEndPadding = 8.dp,
        revealInset = 4.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(bg)
                .combinedClickable(
                    enabled = !pending,
                    onClick = {
                        if (state.isSelecting) {
                            actions.timeline.onToggleSelectMeal(meal.id)
                        } else if (isFoldedMode && singleItem == null && ready) {
                            onToggleFold()
                        } else {
                            actions.onMealClick(meal.id)
                        }
                    },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        actions.timeline.onToggleSelectMeal(meal.id)
                    },
                ).padding(horizontal = 6.dp, vertical = 5.dp)
                .testTag("timeline_meal_${meal.id}"),
        ) {
            Row(
                Modifier.fillMaxWidth().liftInk(meal.state::class),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AnimatedVisibility(
                    visible = state.isSelecting,
                    enter = if (reduced) EnterTransition.None else fadeIn(Motion.settle()),
                    exit = if (reduced) ExitTransition.None else fadeOut(Motion.settle()),
                ) {
                    SelectionCircle(selected = meal.id in state.selectedMealIds)
                }
                meal.photo?.let {
                    MealPhoto(it, size = 34.dp)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = meal.title.ifBlank { stringResource(R.string.meal_photo_title) },
                        style = type.rowTitle,
                        color = if (pending) colors.inkSecondary else colors.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    when (meal.state) {
                        is MealState.Pending -> {
                            Text(stringResource(R.string.meal_estimating), style = type.label, color = colors.inkSecondary)
                        }

                        is MealState.Queued -> {
                            Text(stringResource(R.string.meal_queued), style = type.label, color = colors.inkSecondary)
                        }

                        is MealState.Failed -> {
                            Text(shortErrorLabel(meal.errorReason), style = type.label, color = colors.error)
                        }

                        is MealState.Ready -> {
                            if (singleItem != null) {
                                if (showMacros) {
                                    val statePrefix =
                                        singleItem.weightState
                                            .badge()
                                            ?.lowercase()
                                            ?.let { "$it · " }
                                            .orEmpty()
                                    Text(
                                        text =
                                            buildAnnotatedString {
                                                append(statePrefix)
                                                appendMacros(meal.totals, letters, leadingSeparator = false)
                                            },
                                        style = type.label,
                                        color = colors.inkSecondary,
                                        maxLines = 1,
                                    )
                                }
                            } else {
                                val count = pluralStringResource(R.plurals.ingredient_count, meal.items.size, meal.items.size)
                                val meta =
                                    buildAnnotatedString {
                                        append("${formats.time(meal.time)} · $count")
                                        if (isFoldedMode) appendMacros(meal.totals, letters, leadingSeparator = true)
                                    }
                                Text(meta, style = type.label, color = colors.inkSecondary, maxLines = 1)
                            }
                        }
                    }
                }

                if (singleItem != null) {
                    val editing =
                        state.inlineGramEdit?.let { it.mealId == meal.id && it.itemId == singleItem.id } == true
                    InlineGramControl(
                        mealId = meal.id,
                        item = singleItem,
                        editing = editing,
                        enabled = !state.isSelecting,
                        actions = actions,
                    )
                }

                if (ready) {
                    if (isFoldedMode && singleItem == null) {
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .pressScale(onClickLabel = stringResource(R.string.sheet_action_more)) { actions.onMealClick(meal.id) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                InkIcons.More,
                                contentDescription = null,
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    OdometerNumber(meal.totalKcalRounded, type.itemKcal, colors.ink)
                } else if (pending) {
                    ShimmerBlock(Modifier.size(width = 28.dp, height = 12.dp))
                } else if (meal.state is MealState.Failed && meal.input != null) {
                    Icon(InkIcons.Retry, contentDescription = null, tint = colors.ink, modifier = Modifier.size(18.dp))
                }
            }

            AnimatedVisibility(
                visible = showIngredients,
                enter = if (reduced) EnterTransition.None else fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
                exit = if (reduced) ExitTransition.None else fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
            ) {
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    meal.items.forEach { item ->
                        key(meal.id, item.id) {
                            val editing =
                                state.inlineGramEdit?.let { it.mealId == meal.id && it.itemId == item.id } == true
                            TimelineIngredientLine(
                                mealId = meal.id,
                                item = item,
                                showMacros = showMacros,
                                editing = editing,
                                enabled = !state.isSelecting,
                                actions = actions,
                            )
                        }
                    }
                }
            }

            meal.clarification?.let { clarification ->
                val current = clarification.options.firstOrNull { it.isCurrent } ?: clarification.options.first()
                val proteinLetter = stringResource(R.string.macro_protein_letter)
                QuestionAndSwitch(Modifier.fillMaxWidth().padding(top = 8.dp)) {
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
}

@Composable
private fun TimelineIngredientLine(
    mealId: Long,
    item: MealItem,
    showMacros: Boolean,
    editing: Boolean,
    enabled: Boolean,
    actions: DayActions,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val letters = macroLetters()
    val stateText = item.weightState.badge()?.lowercase()
    val isEstimate = item.source == NutritionSource.AI_ESTIMATE
    val rounded = item.nutrients.rounded()

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = enabled) { actions.onMealClick(mealId, item.id) }
            .padding(vertical = 2.dp)
            .testTag("diary_ingredient_${mealId}_${item.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    item.name,
                    style = type.small,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (stateText != null) {
                    Text(stateText, style = type.badge, color = colors.inkSecondary)
                }
                if (isEstimate) {
                    SourceBadge(item.source.badge())
                }
            }
            if (showMacros) {
                val macros = buildAnnotatedString { appendMacros(rounded, letters, leadingSeparator = false) }
                if (macros.isNotEmpty()) {
                    Text(macros, style = type.badge, color = colors.inkSecondary, modifier = Modifier.padding(top = 1.dp))
                }
            }
        }
        InlineGramControl(
            mealId = mealId,
            item = item,
            editing = editing,
            enabled = enabled,
            actions = actions,
        )
        val formats = rememberFormats()
        Box(Modifier.widthIn(min = 34.dp), contentAlignment = Alignment.CenterEnd) {
            Text(
                formats.integer(item.nutrients.kcal.roundToInt()),
                style = type.label,
                color = colors.inkSecondary,
            )
        }
    }
}

@Composable
private fun InlineGramControl(
    mealId: Long,
    item: MealItem,
    editing: Boolean,
    enabled: Boolean,
    actions: DayActions,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    if (editing) {
        ExactGramsField(
            initialGrams = item.grams,
            label = stringResource(R.string.item_grams_input, item.name),
            onPreview = { actions.timeline.onInlineGramChange(mealId, item.id, it) },
            onCommit = { actions.timeline.onCommitInlineGramEdit(mealId, item.id) },
        )
    } else {
        Box(
            Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(colors.sheet)
                .border(1.dp, colors.rule, RoundedCornerShape(7.dp))
                .pressScale(enabled = enabled, onClickLabel = stringResource(R.string.item_grams_input, item.name)) {
                    actions.timeline.onStartInlineGramEdit(mealId, item.id)
                }.padding(horizontal = 8.dp, vertical = 4.dp)
                .testTag("timeline_gram_${mealId}_${item.id}"),
            contentAlignment = Alignment.Center,
        ) {
            Text(formats.portion(item.grams), style = type.label, color = colors.ink)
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

/** Contextual selection top header replacing [DayHeader] while multi-selecting meals. */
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
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("selection_top_bar"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(48.dp)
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
                .heightIn(min = 48.dp)
                .pressScale(onClick = onSelectAll)
                .padding(horizontal = 12.dp)
                .testTag("selection_all_btn"),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.timeline_select_all), style = type.labelMedium, color = colors.accent)
        }
    }
}

/** Fixed contextual action bar at the bottom during multi-select mode. */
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
            .testTag("bulk_action_bar"),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.rule))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BulkActionButton(
                icon = InkIcons.Clock,
                label = stringResource(R.string.timeline_bulk_move_hour),
                tint = colors.ink,
                onClick = onMoveHour,
                modifier = Modifier.weight(1f).testTag("bulk_move_hour"),
            )
            BulkActionButton(
                icon = InkIcons.Copy,
                label = stringResource(R.string.timeline_bulk_transfer),
                tint = colors.ink,
                onClick = onTransfer,
                modifier = Modifier.weight(1f).testTag("bulk_transfer"),
            )
            BulkActionButton(
                icon = InkIcons.Star,
                label = stringResource(R.string.timeline_bulk_usual),
                tint = colors.ink,
                onClick = onSavePreset,
                modifier = Modifier.weight(1f).testTag("bulk_save_usual"),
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
            .clip(RoundedCornerShape(10.dp))
            .pressScale(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(label, style = KatekiTheme.type.badge, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Fast 1-tap hour picker sheet for moving multi-selected meals (or switching Quick-Add's target hour). */
@Composable
internal fun QuickHourPickerSheetContent(
    title: String,
    selectedHour: Int?,
    onSelectHour: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 18.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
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
        Spacer(Modifier.height(10.dp))
        QuickHourGrid(
            selectedHour = selectedHour,
            onSelectHour = onSelectHour,
        )
    }
}
