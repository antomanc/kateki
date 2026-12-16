package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.MealSittings
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.persistentListOf
import java.time.LocalDate
import java.time.LocalTime

private val TransferGutter = 22.dp
private const val DAYS_PER_WEEK = 7L
private const val DISABLED_ALPHA = 0.35f

/**
 * Unified Copy / Move view hosted inside the diary's bottom sheet: mode switch, navigable 7-day
 * calendar strip (unbounded past, up to `+7` future), optional destination sitting list for
 * single ingredients, tactile [TimePickerSection], and a sticky confirm button.
 */
@Composable
internal fun MealTransferSheetContent(
    transfer: DayOverlay.MealTransfer,
    today: LocalDate,
    now: LocalTime,
    actions: DayActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val maxDate = remember(today) { today.plusDays(DayUiState.MAX_FUTURE_DAYS) }
    val maxWeekStart = remember(today) { maxDate.minusDays(DAYS_PER_WEEK - 1L) }
    val weekDays = remember(transfer.weekStart) { (0L until DAYS_PER_WEEK).map { transfer.weekStart.plusDays(it) } }
    val canMove =
        when (val subject = transfer.subject) {
            is TransferSubject.Sitting -> subject.canMove
            is TransferSubject.MealBatch -> subject.canMove
            else -> true
        }
    val contextLine = transferContextLine(transfer.subject, formats)

    Column(modifier.navigationBarsPadding()) {
        TransferHeader(
            contextLine = contextLine,
            onBack = actions.transfer::onBack,
            onClose = actions::onDismissSheet,
        )
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 12.dp),
        ) {
            SegmentedSwitch(
                segments =
                    persistentListOf(
                        Segment(stringResource(R.string.transfer_mode_copy)),
                        Segment(stringResource(R.string.transfer_mode_move)),
                    ),
                selectedIndex = if (transfer.mode == TransferMode.COPY) 0 else 1,
                onSelect = { index ->
                    actions.transfer.onModeChange(if (index == 0) TransferMode.COPY else TransferMode.MOVE)
                },
                showCheck = false,
                enabled = canMove || transfer.mode == TransferMode.MOVE,
                modifier = Modifier.padding(start = TransferGutter, end = TransferGutter, top = 4.dp).testTag("transfer_mode_switch"),
            )
            WeekHeaderRow(
                weekStart = transfer.weekStart,
                weekEnd = weekDays.last(),
                canGoForward = transfer.weekStart.isBefore(maxWeekStart),
                onPreviousWeek = actions.transfer::onPreviousWeek,
                onNextWeek = actions.transfer::onNextWeek,
                modifier = Modifier.padding(start = TransferGutter, end = TransferGutter - 12.dp, top = 8.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = TransferGutter - 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                weekDays.forEach { day ->
                    val withinHorizon = !day.isAfter(maxDate)
                    val sameDayBlocked =
                        transfer.mode == TransferMode.MOVE &&
                            transfer.subject !is TransferSubject.SingleItem &&
                            transfer.subject !is TransferSubject.MealBatch &&
                            day == transfer.subject.sourceDate
                    TransferDayCell(
                        date = day,
                        isToday = day == today,
                        enabled = withinHorizon && !sameDayBlocked,
                        active = day in transfer.selectedDates,
                        formats = formats,
                        onClick = { actions.transfer.onToggleDate(day) },
                        modifier = Modifier.weight(1f).testTag("transfer_day_$day"),
                    )
                }
            }
            val showDestinations =
                transfer.subject is TransferSubject.SingleItem &&
                    transfer.selectedDates.size == 1 &&
                    transfer.targetDaySittings.isNotEmpty()
            AnimatedVisibility(
                visible = showDestinations,
                enter = fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
                exit = fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
            ) {
                Column(Modifier.padding(top = 12.dp)) {
                    Text(
                        stringResource(R.string.transfer_destination_label),
                        style = type.label,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(horizontal = TransferGutter, vertical = 4.dp),
                    )
                    DestinationRow(
                        title = stringResource(R.string.transfer_destination_new),
                        meta = null,
                        kcalText = null,
                        selected = transfer.itemDestination is ItemDestination.NewMeal,
                        onClick = { actions.transfer.onSelectItemDestination(ItemDestination.NewMeal) },
                        modifier = Modifier.testTag("transfer_dest_new"),
                    )
                    transfer.targetDaySittings.forEach { sitting ->
                        Box(
                            Modifier
                                .padding(horizontal = TransferGutter)
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(colors.hairline),
                        )
                        val isSelected =
                            (transfer.itemDestination as? ItemDestination.ExistingSitting)?.sittingKey == sitting.key
                        DestinationRow(
                            title = MealSittings.presetName(sitting),
                            meta = sittingTimeRange(sitting, formats),
                            kcalText = stringResource(R.string.transfer_kcal, formats.integer(sitting.totalKcalRounded)),
                            selected = isSelected,
                            onClick = {
                                actions.transfer.onSelectItemDestination(
                                    ItemDestination.ExistingSitting(
                                        sittingKey = sitting.key,
                                        anchorMealId = sitting.primaryId,
                                        groupId = sitting.groupId,
                                        time = sitting.endTime,
                                    ),
                                )
                            },
                            modifier = Modifier.testTag("transfer_dest_${sitting.key}"),
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = transfer.itemDestination is ItemDestination.NewMeal,
                enter = fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
                exit = fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
            ) {
                Column(Modifier.padding(start = TransferGutter, end = TransferGutter, top = 12.dp)) {
                    Text(
                        stringResource(R.string.transfer_time_label),
                        style = type.label,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    TimePickerSection(
                        time = transfer.targetTime,
                        now = now,
                        onTimeChange = actions.transfer::onTimeChange,
                        shiftedRangePreview =
                            (transfer.subject as? TransferSubject.Sitting)?.let {
                                MealSittings.shiftedRange(it.sitting, transfer.targetTime)
                            },
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        InkButton(
            label = confirmLabel(transfer, today, formats),
            onClick = actions.transfer::onConfirm,
            enabled = transfer.selectedDates.isNotEmpty(),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = TransferGutter, vertical = 12.dp)
                    .testTag("transfer_confirm"),
        )
    }
}

@Composable
private fun TransferHeader(
    contextLine: String,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val backLabel = stringResource(R.string.transfer_back)
    val closeLabel = stringResource(R.string.sheet_close)
    Row(
        Modifier.fillMaxWidth().padding(start = 10.dp, end = 12.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .pressScale(onClickLabel = backLabel, onClick = onBack)
                .semantics { contentDescription = backLabel }
                .testTag("transfer_back"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(InkIcons.ChevronLeft, contentDescription = null, tint = colors.ink, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(stringResource(R.string.transfer_title), style = type.titleItalic, color = colors.ink)
            Text(
                contextLine,
                style = type.small,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .pressScale(onClickLabel = closeLabel, onClick = onClose)
                .semantics { contentDescription = closeLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun WeekHeaderRow(
    weekStart: LocalDate,
    weekEnd: LocalDate,
    canGoForward: Boolean,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val formats = rememberFormats()
    val rangeLabel =
        if (weekStart.month == weekEnd.month) {
            "${weekStart.dayOfMonth}–${formats.dayMonth(weekEnd)}"
        } else {
            "${formats.dayMonth(weekStart)} – ${formats.dayMonth(weekEnd)}"
        }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            rangeLabel,
            style = KatekiTheme.type.label,
            color = KatekiTheme.colors.inkSecondary,
            modifier = Modifier.weight(1f),
        )
        WeekArrowButton(
            icon = InkIcons.ChevronLeft,
            description = stringResource(R.string.transfer_week_previous),
            enabled = true,
            onClick = onPreviousWeek,
            modifier = Modifier.testTag("transfer_week_prev"),
        )
        WeekArrowButton(
            icon = InkIcons.ChevronRight,
            description = stringResource(R.string.transfer_week_next),
            enabled = canGoForward,
            onClick = onNextWeek,
            modifier = Modifier.testTag("transfer_week_next"),
        )
    }
}

@Composable
private fun WeekArrowButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .pressScale(enabled = enabled, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (enabled) colors.inkSecondary else colors.inkSecondary.copy(alpha = DISABLED_ALPHA),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun TransferDayCell(
    date: LocalDate,
    isToday: Boolean,
    enabled: Boolean,
    active: Boolean,
    formats: Formats,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val target = if (active) colors.fill else colors.fill.copy(alpha = 0f)
    val wash by animateColorAsState(target, Motion.settle(), label = "transferDate")
    val ink =
        when {
            !enabled -> colors.placeholder
            active -> colors.accent
            else -> colors.ink
        }
    val dotColor =
        when {
            !isToday -> Color.Transparent
            active -> colors.accent
            else -> colors.inkSecondary
        }
    val description = "${formats.weekday(date)} ${formats.dayMonth(date)}"
    Column(
        modifier
            .heightIn(min = 52.dp)
            .background(if (LocalReducedMotion.current) target else wash, RoundedCornerShape(8.dp))
            .pressScale(enabled = enabled, onClickLabel = description, onClick = onClick)
            .semantics {
                contentDescription = description
                selected = active
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(formats.shortWeekday(date), style = KatekiTheme.type.label, color = ink, maxLines = 1, softWrap = false)
        Text(date.dayOfMonth.toString(), style = KatekiTheme.type.labelMedium, color = ink, maxLines = 1, softWrap = false)
        Box(
            Modifier
                .padding(top = 3.dp)
                .size(4.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
    }
}

@Composable
private fun DestinationRow(
    title: String,
    meta: String?,
    kcalText: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .pressScale(role = Role.RadioButton, onClickLabel = title, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = TransferGutter, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = type.body, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (meta != null) {
                Text(meta, style = type.label, color = colors.inkSecondary)
            }
        }
        if (kcalText != null) {
            Spacer(Modifier.width(8.dp))
            Text(kcalText, style = type.label, color = colors.inkSecondary)
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Icon(InkIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun transferContextLine(
    subject: TransferSubject,
    formats: Formats,
): String =
    when (subject) {
        is TransferSubject.SingleMeal -> {
            val title = subject.meal.title.ifBlank { stringResource(R.string.meal_photo_title) }
            "$title · ${stringResource(R.string.transfer_kcal, formats.integer(subject.meal.totalKcalRounded))}"
        }

        is TransferSubject.Sitting -> {
            val range = sittingTimeRange(subject.sitting, formats)
            val entries = pluralStringResource(R.plurals.sitting_entry_count, subject.sitting.meals.size, subject.sitting.meals.size)
            "$range · $entries · ${stringResource(R.string.transfer_kcal, formats.integer(subject.sitting.totalKcalRounded))}"
        }

        is TransferSubject.SingleItem -> {
            "${subject.item.name} · ${formats.portion(subject.item.grams)}"
        }

        is TransferSubject.MealBatch -> {
            val count = pluralStringResource(R.plurals.sitting_entry_count, subject.meals.size, subject.meals.size)
            val totalKcal = subject.meals.sumOf { it.totalKcalRounded }
            "$count · ${stringResource(R.string.transfer_kcal, formats.integer(totalKcal))}"
        }
    }

@Composable
private fun confirmLabel(
    transfer: DayOverlay.MealTransfer,
    today: LocalDate,
    formats: Formats,
): String =
    when {
        transfer.selectedDates.isEmpty() -> {
            stringResource(
                if (transfer.mode == TransferMode.COPY) R.string.transfer_pick_days else R.string.transfer_pick_day,
            )
        }

        transfer.selectedDates.size > 1 -> {
            stringResource(
                R.string.transfer_confirm_copy_multi,
                formats.time(transfer.targetTime),
                transfer.selectedDates.size,
            )
        }

        else -> {
            val targetDate = transfer.selectedDates.single()
            val dayLabel = dayLabel(targetDate, today, formats)
            when (val dest = transfer.itemDestination) {
                is ItemDestination.ExistingSitting -> {
                    val res =
                        if (transfer.mode == TransferMode.COPY) {
                            R.string.transfer_confirm_copy_into
                        } else {
                            R.string.transfer_confirm_move_into
                        }
                    stringResource(res, dayLabel, formats.time(dest.time))
                }

                ItemDestination.NewMeal -> {
                    val res =
                        if (transfer.mode == TransferMode.COPY) {
                            R.string.transfer_confirm_copy_one
                        } else {
                            R.string.transfer_confirm_move_one
                        }
                    stringResource(res, dayLabel, formats.time(transfer.targetTime))
                }
            }
        }
    }

@Composable
private fun dayLabel(
    date: LocalDate,
    today: LocalDate,
    formats: Formats,
): String =
    when (date) {
        today -> stringResource(R.string.day_today)
        today.minusDays(1) -> stringResource(R.string.day_yesterday)
        today.plusDays(1) -> stringResource(R.string.day_tomorrow)
        else -> formats.dayMonth(date)
    }
