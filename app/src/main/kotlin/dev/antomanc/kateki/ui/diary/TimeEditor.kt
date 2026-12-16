package dev.antomanc.kateki.ui.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.coroutines.flow.drop
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.Locale

private const val MINUTES_PER_HOUR = 60
private const val HOURS_PER_DAY = 24
private const val MAX_HOUR = 23
private const val MAX_MINUTE = 59
private const val TIME_DIGITS = 2

private val QuickTimeSlots =
    listOf(
        LocalTime.of(8, 0) to "0800",
        LocalTime.of(13, 0) to "1300",
        LocalTime.of(16, 30) to "1630",
        LocalTime.of(20, 0) to "2000",
    )

private val GridHours = (6..23).toList()
private val QuarterMinutes = listOf(0, 15, 30, 45)
private const val HOURS_PER_ROW = 6

private val TwoDigitsOnly =
    InputTransformation.maxLengthReject(TIME_DIGITS).then {
        if (!asCharSequence().all(Char::isDigit)) revertAllChanges()
    }

private val LocalTimeSaver: Saver<LocalTime, Int> =
    Saver(
        save = { it.hour * MINUTES_PER_HOUR + it.minute },
        restore = { total ->
            val clamped = total.coerceIn(0, HOURS_PER_DAY * MINUTES_PER_HOUR - 1)
            LocalTime.of(clamped / MINUTES_PER_HOUR, clamped % MINUTES_PER_HOUR)
        },
    )

/**
 * Tactile time picker combining an exact-input readout pill, quick time-of-day jump chips
 * (including Now), and the horizontal [TimeRuler]. Used both inline (meal/sitting sheets) and
 * inside [MealTransferSheetContent].
 */
@Composable
internal fun TimePickerSection(
    time: LocalTime,
    now: LocalTime,
    onTimeChange: (LocalTime) -> Unit,
    modifier: Modifier = Modifier,
    shiftedRangePreview: Pair<LocalTime, LocalTime>? = null,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val normalizedNow = remember(now) { now.truncatedTo(ChronoUnit.MINUTES) }
    val normalizedTime = remember(time) { time.truncatedTo(ChronoUnit.MINUTES) }
    var editingExact by remember { mutableStateOf(false) }

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (editingExact) {
                ExactTimeField(
                    initialTime = normalizedTime,
                    onCommit = { committed ->
                        editingExact = false
                        onTimeChange(committed)
                    },
                )
            } else {
                val exactLabel = stringResource(R.string.time_exact_input)
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .pressScale(onClickLabel = exactLabel) { editingExact = true }
                        .testTag("time_readout_pill"),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.fill)
                            .border(1.dp, colors.rule, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(formats.time(normalizedTime), style = type.macro, color = colors.ink)
                        Spacer(Modifier.width(6.dp))
                        Icon(InkIcons.Edit, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(13.dp))
                    }
                }
            }
            if (shiftedRangePreview != null && shiftedRangePreview.first != shiftedRangePreview.second) {
                Text(
                    "${formats.time(shiftedRangePreview.first)}–${formats.time(shiftedRangePreview.second)}",
                    style = type.label,
                    color = colors.inkSecondary,
                    maxLines = 1,
                )
            }
        }
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            QuickTimeSlots.forEach { (slotTime, tagSuffix) ->
                TimeQuickChip(
                    label = formats.time(slotTime),
                    selected = normalizedTime == slotTime,
                    onClick = {
                        editingExact = false
                        onTimeChange(slotTime)
                    },
                    modifier = Modifier.testTag("time_chip_$tagSuffix"),
                )
            }
            TimeQuickChip(
                label = stringResource(R.string.time_chip_now),
                selected = normalizedTime == normalizedNow,
                onClick = {
                    editingExact = false
                    onTimeChange(normalizedNow)
                },
                modifier = Modifier.testTag("time_chip_now"),
            )
        }
        QuickHourGrid(
            selectedHour = normalizedTime.hour,
            onSelectHour = { hour ->
                editingExact = false
                onTimeChange(LocalTime.of(hour, normalizedTime.minute))
            },
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            QuarterMinutes.forEach { minute ->
                val label = String.format(Locale.US, ":%02d", minute)
                TimeQuickChip(
                    label = label,
                    selected = normalizedTime.minute == minute,
                    onClick = {
                        editingExact = false
                        onTimeChange(LocalTime.of(normalizedTime.hour, minute))
                    },
                    modifier = Modifier.weight(1f).testTag("time_minute_$minute"),
                )
            }
        }
    }
}

/** Fast 6-column hour grid (`06`–`23`): 1 tap picks an hour with zero ruler scrubbing. */
@Composable
internal fun QuickHourGrid(
    selectedHour: Int?,
    onSelectHour: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GridHours.chunked(HOURS_PER_ROW).forEach { rowHours ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowHours.forEach { hour ->
                    val selected = hour == selectedHour
                    val label = String.format(Locale.US, "%02d:00", hour)
                    val shortLabel = String.format(Locale.US, "%02d", hour)
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) colors.fill else Color.Transparent)
                            .border(1.dp, if (selected) colors.accent else colors.rule, RoundedCornerShape(9.dp))
                            .semantics { this.selected = selected }
                            .pressScale(role = Role.RadioButton, onClickLabel = label) { onSelectHour(hour) }
                            .testTag("hour_grid_$hour"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            shortLabel,
                            style = if (selected) type.labelMedium else type.label,
                            color = if (selected) colors.ink else colors.inkSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Inline time editor panel for [MealSheetContent]. Keeps a local draft
 * while scrubbing or tapping chips and commits once when Apply is tapped.
 */
@Composable
internal fun InlineTimeEditorPanel(
    resetKey: Any,
    initialTime: LocalTime,
    now: LocalTime,
    onApply: (LocalTime) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    shiftedRangeFor: ((LocalTime) -> Pair<LocalTime, LocalTime>)? = null,
) {
    val normalizedInitial = remember(initialTime) { initialTime.truncatedTo(ChronoUnit.MINUTES) }
    var draft by rememberSaveable(resetKey, stateSaver = LocalTimeSaver) { mutableStateOf(normalizedInitial) }
    val rangePreview = remember(draft, shiftedRangeFor) { shiftedRangeFor?.invoke(draft) }

    Column(modifier.fillMaxWidth()) {
        TimePickerSection(
            time = draft,
            now = now,
            onTimeChange = { draft = it.truncatedTo(ChronoUnit.MINUTES) },
            shiftedRangePreview = rangePreview,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InkButton(
                label = stringResource(R.string.time_cancel),
                onClick = onCancel,
                kind = InkButtonKind.TEXT,
                modifier = Modifier.testTag("time_cancel"),
            )
            Spacer(Modifier.width(8.dp))
            InkButton(
                label = stringResource(R.string.time_apply),
                onClick = { onApply(draft) },
                enabled = draft != normalizedInitial,
                modifier = Modifier.testTag("time_apply"),
            )
        }
    }
}

@Composable
private fun TimeQuickChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Box(
        modifier
            .heightIn(min = 48.dp)
            .semantics { this.selected = selected }
            .pressScale(role = Role.RadioButton, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(if (selected) colors.fill else Color.Transparent)
                .border(1.dp, colors.rule, RoundedCornerShape(9.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                style = KatekiTheme.type.label,
                color = if (selected) colors.ink else colors.inkSecondary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun ExactTimeField(
    initialTime: LocalTime,
    onCommit: (LocalTime) -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val initialHour = String.format(Locale.US, "%02d", initialTime.hour)
    val initialMinute = String.format(Locale.US, "%02d", initialTime.minute)
    val hourState = rememberTextFieldState(initialHour, TextRange(0, initialHour.length))
    val minuteState = rememberTextFieldState(initialMinute, TextRange(0, initialMinute.length))
    val hourFocus = remember { FocusRequester() }
    val minuteFocus = remember { FocusRequester() }
    val hourLabel = stringResource(R.string.time_exact_hour_cd)
    val minuteLabel = stringResource(R.string.time_exact_minute_cd)
    val doneLabel = stringResource(R.string.meal_time_done)

    LaunchedEffect(Unit) { hourFocus.requestFocus() }
    LaunchedEffect(Unit) {
        snapshotFlow { hourState.text.toString() }
            .drop(1)
            .collect { text ->
                if (text.length == TIME_DIGITS) minuteFocus.requestFocus()
            }
    }

    fun submit() {
        val hour =
            hourState.text
                .toString()
                .toIntOrNull()
                ?.coerceIn(0, MAX_HOUR) ?: initialTime.hour
        val minute =
            minuteState.text
                .toString()
                .toIntOrNull()
                ?.coerceIn(0, MAX_MINUTE) ?: initialTime.minute
        onCommit(LocalTime.of(hour, minute))
    }

    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(colors.field)
                .border(1.dp, colors.accent, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                state = hourState,
                inputTransformation = TwoDigitsOnly,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = type.macro.copy(color = colors.ink, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                onKeyboardAction = { minuteFocus.requestFocus() },
                modifier =
                    Modifier
                        .widthIn(min = 32.dp)
                        .width(34.dp)
                        .focusRequester(hourFocus)
                        .semantics { contentDescription = hourLabel }
                        .testTag("exact_time_hour"),
            )
            Text(":", style = type.macro, color = colors.inkSecondary, modifier = Modifier.padding(horizontal = 2.dp))
            BasicTextField(
                state = minuteState,
                inputTransformation = TwoDigitsOnly,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = type.macro.copy(color = colors.ink, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                onKeyboardAction = { submit() },
                modifier =
                    Modifier
                        .widthIn(min = 32.dp)
                        .width(34.dp)
                        .focusRequester(minuteFocus)
                        .semantics { contentDescription = minuteLabel }
                        .testTag("exact_time_minute"),
            )
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(colors.ink)
                    .pressScale(onClickLabel = doneLabel, onClick = ::submit)
                    .testTag("exact_time_done"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.Check, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(14.dp))
            }
        }
    }
}
