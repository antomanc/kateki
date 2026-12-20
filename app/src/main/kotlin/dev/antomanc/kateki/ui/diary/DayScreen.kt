package dev.antomanc.kateki.ui.diary

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.ui.components.InkFullScreen
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.InkScrim
import dev.antomanc.kateki.ui.components.InkSheet
import dev.antomanc.kateki.ui.components.InputDock
import dev.antomanc.kateki.ui.components.InputDockLabels
import dev.antomanc.kateki.ui.components.liftInk
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.components.turnPage
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.plan.dayKindLabel
import dev.antomanc.kateki.ui.shared.ToastAction
import dev.antomanc.kateki.ui.shared.ToastHost
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs

private val CompactGutter = 22.dp
private val WideGutter = 24.dp
private val DockClearance = 104.dp
private const val LEFT_PANE_WEIGHT = 0.45f
private const val RIGHT_PANE_WEIGHT = 0.55f
private val DaySwipeThreshold = 72.dp
private const val DAY_SWIPE_HORIZONTAL_RATIO = 1.5f
private const val DISABLED_ALPHA = 0.35f

/** What the day screen reaches outside itself: settings, plan, trend phase chip, check-in pill and Level 3 limit. */
@Immutable
class DayLinks(
    val openSettings: () -> Unit,
    val openPlan: () -> Unit = {},
    val checkIn: @Composable (Modifier) -> Unit = {},
    val phaseChip: String? = null,
    val openTrend: () -> Unit = {},
    val onOpenCheckIn: (() -> Unit)? = null,
    val level3Notice: (@Composable (Modifier) -> Unit)? = null,
)

/** The day: week strip, compact/sticky hero, hourly timeline, and Quick-Add. Splits 45/55 from 600dp up. */
@Composable
fun DayScreen(
    state: DayUiState,
    actions: DayActions,
    links: DayLinks,
    camera: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    renderSheets: Boolean = true,
) {
    val wide =
        currentWindowAdaptiveInfoV2().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    BackHandler(enabled = state.isSelecting || state.inlineGramEdit != null) {
        if (state.inlineGramEdit != null) {
            actions.timeline.onCancelInlineGramEdit()
        } else {
            actions.timeline.onClearSelection()
        }
    }
    Box(modifier.fillMaxSize().background(KatekiTheme.colors.canvas)) {
        if (!state.isLoaded) return@Box
        if (wide) WideDay(state, actions, links, camera) else CompactDay(state, actions, links, camera, renderSheets)
    }
}

/** Keep a visible meal in place when selection expands the collapsed early hours above it. */
@Composable
private fun rememberLedgerState(state: DayUiState, prefix: Int): LazyListState {
    val selecting = state.isSelecting
    val firstHour =
        state.sittings
            .firstOrNull()
            ?.startTime
            ?.hour ?: 0
    val list = rememberLazyListState(if (selecting) prefix + firstHour else 0)
    val previous = remember(state.date) { mutableStateOf(selecting) }
    SideEffect {
        if (selecting && !previous.value) {
            val visible = list.layoutInfo.visibleItemsInfo
            val anchor = visible.firstOrNull { row -> state.sittings.any { it.key == row.key } }
            val sitting = state.sittings.firstOrNull { it.key == anchor?.key }
            if (anchor != null && sitting != null) {
                list.requestScrollToItem(prefix + sitting.startTime.hour, -anchor.offset)
            }
        }
        previous.value = selecting
    }
    return list
}

@Composable
private fun CompactDay(
    state: DayUiState,
    actions: DayActions,
    links: DayLinks,
    camera: @Composable () -> Unit,
    renderSheets: Boolean = true,
) {
    val listState = rememberLedgerState(state, if (state.isToday && links.onOpenCheckIn == null) 2 else 1)
    val showStickyBudget by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }

    Box(
        Modifier
            .fillMaxSize()
            .dayHorizontalSwipe(state.canGoForward && !state.isSelecting, actions::onPreviousDay, actions::onNextDay),
    ) {
        Column(Modifier.fillMaxSize()) {
            if (state.isSelecting) {
                SelectionTopBar(
                    selectedCount = state.selectedRows.size,
                    onClear = actions.timeline::onClearSelection,
                    onSelectAll = actions.timeline::onToggleSelectAll,
                    modifier = Modifier.statusBarsPadding(),
                )
            } else {
                DayHeader(state, actions, links, CompactGutter, Modifier.statusBarsPadding())
            }
            if (!state.isSelecting) {
                WeekStrip(
                    selectedDate = state.date,
                    today = state.today,
                    loggedDates = state.loggedDates,
                    gutter = CompactGutter,
                    onSelectDate = actions::onOpenDiaryDate,
                )
            }
            // StickyBudgetBar overlays the list top edge so scrolling never shifts LazyColumn.
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().imePadding().testTag("diary_hours"),
                    contentPadding = PaddingValues(bottom = DockClearance),
                ) {
                    item(key = "hero") {
                        val sittings = remember(state.meals) { state.sittings.toImmutableList() }
                        Hero(
                            summary = state.summary,
                            sittings = sittings,
                            selectedSittingKey = state.selectedSittingKey,
                            wide = false,
                            gutter = CompactGutter,
                            onSegmentClick = { sitting ->
                                if (sitting.isGroup) {
                                    actions.sittings.onSittingClick(sitting.key)
                                } else {
                                    actions.onMealClick(sitting.primaryId)
                                }
                            },
                            onTargetClick = links.openPlan,
                            plannerEntry = state.plannerEntry,
                            prelogDate = state.date.takeIf { state.isFuture },
                            onOpenIdeas = null,
                            onOpenCheckIn = if (state.isToday) links.onOpenCheckIn else null,
                            level3Notice = if (state.isToday) links.level3Notice else null,
                        )
                    }
                    if (state.isToday && links.onOpenCheckIn == null) {
                        item(key = "check_in") { links.checkIn(Modifier.padding(horizontal = CompactGutter, vertical = 8.dp)) }
                    }
                    if (state.meals.isEmpty()) {
                        item(key = "empty") {
                            val showOffline = state.isTodayOrFuture && state.settings.ai == null && state.settings.onboardingDone
                            EmptyDay(
                                state.date,
                                state.today,
                                state.hasPreviousDayMeals,
                                actions::onCopyPreviousDay,
                                if (showOffline) ({ actions.timeline.onOpenQuickAdd(state.now, focusInput = true) }) else null,
                            )
                        }
                    }
                    mealLedger(state = state, actions = actions, gutter = CompactGutter)
                }
                StickyBudgetBar(
                    visible = showStickyBudget && !state.isSelecting,
                    summary = state.summary,
                    gutter = CompactGutter,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
        if (state.isSelecting) {
            BulkSelectionBar(
                onMoveHour = { actions.timeline.onToggleQuickMoveHour(true) },
                onTransfer = actions.timeline::onBulkOpenTransfer,
                onSavePreset = actions.timeline::onBulkSaveAsPreset,
                onDelete = actions.timeline::onBulkDeleteSelected,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        } else {
            DayBottomBar(state, actions, showUsuals = true)
        }
        if (renderSheets) DaySheets(state, actions, links, camera)
        if (renderSheets || state.overlay is DayOverlay.None) {
            DayToast(state, actions, links, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun WideDay(
    state: DayUiState,
    actions: DayActions,
    links: DayLinks,
    camera: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .weight(LEFT_PANE_WEIGHT)
                .fillMaxHeight()
                .dayHorizontalSwipe(state.canGoForward && !state.isSelecting, actions::onPreviousDay, actions::onNextDay),
        ) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                DayHeader(state, actions, links, WideGutter, Modifier.statusBarsPadding())
                WeekStrip(
                    selectedDate = state.date,
                    today = state.today,
                    loggedDates = state.loggedDates,
                    gutter = WideGutter,
                    onSelectDate = actions::onOpenDiaryDate,
                )
                val sittings = remember(state.meals) { state.sittings.toImmutableList() }
                Hero(
                    summary = state.summary,
                    sittings = sittings,
                    selectedSittingKey = state.selectedSittingKey,
                    wide = true,
                    gutter = WideGutter,
                    onSegmentClick = { sitting ->
                        if (sitting.isGroup) {
                            actions.sittings.onSittingClick(sitting.key)
                        } else {
                            actions.onMealClick(sitting.primaryId)
                        }
                    },
                    onTargetClick = links.openPlan,
                    plannerEntry = state.plannerEntry,
                    prelogDate = state.date.takeIf { state.isFuture },
                    onOpenIdeas = null,
                    onOpenCheckIn = if (state.isToday) links.onOpenCheckIn else null,
                    level3Notice = if (state.isToday) links.level3Notice else null,
                )
                if (state.isToday && links.onOpenCheckIn == null) {
                    links.checkIn(Modifier.padding(horizontal = WideGutter, vertical = 8.dp))
                }
                if (state.presets.isNotEmpty()) {
                    UsualsSection(
                        presets = state.presets,
                        onQuickAdd = actions::onQuickAdd,
                        onDelete = actions::onDeletePreset,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(KatekiTheme.colors.hairline))
        Box(Modifier.weight(RIGHT_PANE_WEIGHT).fillMaxHeight()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                if (state.isSelecting) {
                    SelectionTopBar(
                        selectedCount = state.selectedRows.size,
                        onClear = actions.timeline::onClearSelection,
                        onSelectAll = actions.timeline::onToggleSelectAll,
                    )
                } else {
                    DiaryTitle(
                        state.sittings.size,
                        Modifier.padding(start = CompactGutter, end = CompactGutter, top = 16.dp, bottom = 6.dp),
                    )
                }
                LazyColumn(
                    Modifier.weight(1f).imePadding().testTag("diary_hours"),
                    state = rememberLedgerState(state, 0),
                    contentPadding = PaddingValues(bottom = DockClearance),
                ) {
                    if (state.meals.isEmpty()) {
                        item(key = "empty") {
                            val showOffline = state.isTodayOrFuture && state.settings.ai == null && state.settings.onboardingDone
                            EmptyDay(
                                state.date,
                                state.today,
                                state.hasPreviousDayMeals,
                                actions::onCopyPreviousDay,
                                if (showOffline) ({ actions.timeline.onOpenQuickAdd(state.now, focusInput = true) }) else null,
                            )
                        }
                    }
                    mealLedger(state = state, actions = actions, gutter = CompactGutter)
                }
            }
            if (state.isSelecting) {
                BulkSelectionBar(
                    onMoveHour = { actions.timeline.onToggleQuickMoveHour(true) },
                    onTransfer = actions.timeline::onBulkOpenTransfer,
                    onSavePreset = actions.timeline::onBulkSaveAsPreset,
                    onDelete = actions.timeline::onBulkDeleteSelected,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            } else {
                DayBottomBar(state, actions, showUsuals = false)
            }
            DaySheets(state, actions, links, camera)
            DayToast(state, actions, links, Modifier.align(Alignment.BottomCenter))
        }
    }
}

private fun Modifier.dayHorizontalSwipe(
    canGoForward: Boolean,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
): Modifier =
    pointerInput(canGoForward, onPreviousDay, onNextDay) {
        val thresholdPx = DaySwipeThreshold.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            var dx = 0f
            var dy = 0f
            var active = true
            while (active) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null || change.isConsumed) {
                    active = false
                } else if (!change.pressed) {
                    if (abs(dx) >= thresholdPx && abs(dx) > abs(dy) * DAY_SWIPE_HORIZONTAL_RATIO) {
                        if (dx > 0f) {
                            onPreviousDay()
                        } else if (canGoForward) {
                            onNextDay()
                        }
                    }
                    active = false
                } else {
                    val delta = change.position - change.previousPosition
                    dx += delta.x
                    dy += delta.y
                }
            }
        }
    }

@Composable
private fun EmptyDay(
    date: LocalDate,
    today: LocalDate,
    hasPreviousDayMeals: Boolean,
    onCopyPreviousDay: () -> Unit,
    onOffline: (() -> Unit)?,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val emptyText =
        when {
            date == today -> R.string.empty_today
            date.isAfter(today) -> R.string.empty_future
            else -> R.string.empty_day
        }
    val copyLabel =
        when (date) {
            today -> R.string.empty_copy_yesterday
            today.plusDays(1) -> R.string.empty_copy_today
            else -> R.string.empty_copy_previous_day
        }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .background(
                colors.sheet,
                androidx.compose.foundation.shape
                    .RoundedCornerShape(16.dp),
            ).padding(18.dp),
    ) {
        Icon(InkIcons.Plate, null, Modifier.size(26.dp), tint = colors.accent)
        Text(stringResource(emptyText), style = type.title, color = colors.ink, modifier = Modifier.padding(top = 12.dp))
        if (!hasPreviousDayMeals && onOffline != null) {
            Text(
                stringResource(R.string.local_example),
                style = type.small,
                color = colors.inkSecondary,
                modifier = Modifier.padding(top = 6.dp),
            )
            Row(
                Modifier.heightIn(min = 48.dp).pressScale(onClick = onOffline).testTag("offline_first_meal"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.local_choose), style = type.smallMedium, color = colors.accent)
                Icon(InkIcons.ChevronRight, null, Modifier.size(16.dp), tint = colors.accent)
            }
        }
        if (hasPreviousDayMeals) {
            val label = stringResource(copyLabel)
            Row(
                Modifier
                    .padding(top = 10.dp)
                    .clip(CircleShape)
                    .border(1.dp, colors.rule, CircleShape)
                    .pressScale(onClickLabel = label, onClick = onCopyPreviousDay)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("copy_yesterday_button"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(InkIcons.Copy, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(label, style = type.small, color = colors.ink)
            }
        }
    }
}

@Composable
private fun DiaryTitle(
    count: Int,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.diary_title) + " " + pluralStringResource(R.plurals.meal_count, count, count)
    Text(
        title,
        style = KatekiTheme.type.sectionItalic,
        color = KatekiTheme.colors.ink,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
internal fun DayHeader(
    state: DayUiState,
    actions: DayActions,
    links: DayLinks,
    gutter: Dp,
    modifier: Modifier = Modifier,
) {
    val jumpLabel = stringResource(R.string.day_jump_today)
    val formats = rememberFormats()
    val type = KatekiTheme.type
    val text = rememberTextMeasurer(cacheSize = 32)
    val relative = listOf(stringResource(R.string.day_today), stringResource(R.string.day_yesterday), stringResource(R.string.day_tomorrow))
    val training = dayKindLabel(DayKind.TRAINING)
    val rest = dayKindLabel(DayKind.REST)
    val density = LocalDensity.current
    val titleWidth =
        remember(text, formats, relative, type) {
            val week = (0L..6L).map { formats.weekday(state.today.plusDays(it)) }
            (week + relative).maxOf { text.measure(it, type.titleItalic).size.width }
        }
    val suffixWidth =
        remember(text, formats, type) {
            (1..12).maxOf { text.measure(formats.dayMonth(state.today.withDayOfMonth(22).withMonth(it)), type.label).size.width }
        }
    val kindWidth =
        remember(text, type, training, rest, density) {
            with(density) {
                maxOf(
                    48.dp,
                    maxOf(text.measure(training, type.label).size.width, text.measure(rest, type.label).size.width).toDp() + 18.dp,
                )
            }
        }
    val phaseWidth =
        links.phaseChip?.let {
            with(density) {
                text
                    .measure(it, type.label)
                    .size.width
                    .toDp() + 22.dp
            }
        } ?: 0.dp
    val controls = phaseWidth + if (state.dayKind != null) kindWidth else 0.dp
    BoxWithConstraints(modifier.fillMaxWidth().padding(start = gutter, end = gutter - 12.dp, top = 8.dp)) {
        val headerWidth = maxWidth
        val dateRoom = headerWidth - 96.dp
        val required = with(density) { (titleWidth + suffixWidth).toDp() } + 10.dp
        val secondRow = controls > 0.dp && controls + with(density) { titleWidth.toDp() } + 4.dp > dateRoom
        val stacked = required + (if (secondRow) 0.dp else controls) > dateRoom
        val chips: @Composable () -> Unit = {
            links.phaseChip?.let { PhaseHeaderChip(it, links.openTrend) }
            state.dayKind?.let { DayKindChip(it, actions::onToggleDayKind, kindWidth) }
        }
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val title =
                    Modifier.weight(1f).heightIn(min = 48.dp).then(
                        if (state.isToday) {
                            Modifier
                        } else {
                            Modifier
                                .pressScale(onClickLabel = jumpLabel, onClick = actions::onJumpToToday)
                                .testTag("day_title_jump_today")
                        },
                    )
                Box(title, contentAlignment = Alignment.CenterStart) {
                    DateHeading(state.date, state.today, stacked, abbreviate = with(density) { titleWidth.toDp() } > dateRoom)
                }
                if (!secondRow) chips()
                if (state.meals.isNotEmpty() && !secondRow && headerWidth >= 320.dp) {
                    HeaderButton(
                        InkIcons.CheckBox,
                        stringResource(R.string.timeline_select_mode),
                        onClick = { actions.timeline.onToggleSelectMeal(state.meals.first().id) },
                    )
                }
                HeaderButton(InkIcons.ChevronLeft, stringResource(R.string.day_previous), onClick = actions::onPreviousDay)
                HeaderButton(
                    InkIcons.ChevronRight,
                    stringResource(R.string.day_next),
                    enabled = state.canGoForward,
                    onClick = actions::onNextDay,
                )
            }
            if (secondRow) FlowRow(Modifier.fillMaxWidth()) { chips() }
        }
    }
}

@Composable
private fun DateHeading(date: LocalDate, today: LocalDate, stacked: Boolean, abbreviate: Boolean) {
    val formats = rememberFormats()
    val title = dayTitle(date, today, formats)
    val subtitle = formats.dayMonth(date)
    val label = if (abbreviate) formats.shortWeekday(date) else title
    val modifier =
        Modifier.turnPage(date.toEpochDay().toInt()).clearAndSetSemantics {
            heading()
            contentDescription = "$title · $subtitle"
        }
    if (stacked) {
        Column(modifier) {
            Text(label, style = KatekiTheme.type.titleItalic, color = KatekiTheme.colors.ink)
            Text(subtitle, style = KatekiTheme.type.label, color = KatekiTheme.colors.inkSecondary)
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(label, style = KatekiTheme.type.titleItalic, color = KatekiTheme.colors.ink, modifier = Modifier.alignByBaseline())
            Text(subtitle, style = KatekiTheme.type.label, color = KatekiTheme.colors.inkSecondary, modifier = Modifier.alignByBaseline())
        }
    }
}

@Composable
private fun PhaseHeaderChip(
    label: String,
    onOpen: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val openLabel = stringResource(R.string.diary_phase_chip_cd, label)
    Box(
        Modifier
            .height(48.dp)
            .pressScale(role = Role.Button, onClickLabel = openLabel, onClick = onOpen)
            .padding(end = 4.dp)
            .testTag("diary_phase_chip"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .clip(CircleShape)
                .border(1.dp, colors.rule, CircleShape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = KatekiTheme.type.label, color = colors.inkSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun DayKindChip(
    kind: DayKind,
    onToggle: () -> Unit,
    slot: Dp,
) {
    val colors = KatekiTheme.colors
    val training = kind == DayKind.TRAINING
    val label = dayKindLabel(kind)
    val description = stringResource(R.string.day_kind_toggle_cd, label)
    Box(
        Modifier
            .height(48.dp)
            .width(slot)
            .semantics { toggleableState = ToggleableState(training) }
            .pressScale(role = Role.Switch, onClickLabel = description, onClick = onToggle)
            .testTag("day_kind_toggle")
            .liftInk(kind),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .clip(CircleShape)
                .border(1.dp, if (training) colors.ink else colors.rule, CircleShape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                style = KatekiTheme.type.label,
                color = if (training) colors.ink else colors.inkSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun HeaderButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val colors = KatekiTheme.colors
    Box(
        Modifier.size(44.dp).pressScale(enabled = enabled, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (enabled) colors.inkSecondary else colors.inkSecondary.copy(alpha = DISABLED_ALPHA),
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun BoxScope.DayBottomBar(
    state: DayUiState,
    actions: DayActions,
    showUsuals: Boolean,
) {
    val edit = state.inlineGramEdit
    if (edit != null) {
        val item =
            state.meals
                .find { it.id == edit.mealId }
                ?.items
                ?.find { it.id == edit.itemId } ?: return
        androidx.compose.runtime.key(edit.mealId, edit.itemId) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .imePadding()
                    .background(KatekiTheme.colors.sheet)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        item.name,
                        style = KatekiTheme.type.body,
                        color = KatekiTheme.colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${item.nutrients.rounded().kcal} ${stringResource(R.string.kcal_unit)}",
                        style = KatekiTheme.type.label,
                        color = KatekiTheme.colors.inkSecondary,
                    )
                }
                ExactGramsField(
                    initialGrams = item.grams,
                    pieceGrams = CountedFood.gramsFor(item.foodKey),
                    label = stringResource(R.string.item_grams_input, item.name),
                    onPreview = { actions.timeline.onInlineGramChange(edit.mealId, item.id, it) },
                    onCommit = { actions.timeline.onCommitInlineGramEdit(edit.mealId, item.id) },
                )
            }
        }
        return
    }
    val context = LocalContext.current
    val microphone =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) actions.onDictate() else actions.onDictationDenied()
        }
    val cameraPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) actions.onOpenCamera() else actions.onCameraDenied()
        }
    val openCamera = {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            actions.onOpenCamera()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }
    val dictate = {
        val allowed = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (allowed || state.isDictating) actions.onDictate() else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }

    LaunchedEffect(state.quickLog) {
        when (state.quickLog) {
            QuickLog.WRITE -> actions.timeline.onOpenQuickAdd(state.now, focusInput = true)
            QuickLog.DICTATE -> dictate()
            QuickLog.CAMERA -> openCamera()
            null -> return@LaunchedEffect
        }
        actions.onQuickLogHandled()
    }

    // Keep the inline dock active when a share/draft/dictation is already in flight on the diary.
    val hasDraft = state.draft.isNotEmpty() || state.draftPhoto != null || state.isDictating
    val inlineDockActive = hasDraft && state.overlay is DayOverlay.None && state.resumablePlate.isEmpty()
    if (inlineDockActive) {
        InlineLegacyDock(state, actions, showUsuals, dictate, openCamera)
    } else {
        FloatingQuickAddPill(
            resumablePlate = state.resumablePlate,
            onOpen = {
                actions.timeline.onOpenQuickAdd(
                    targetTime = state.resumablePlateTime ?: state.now,
                    focusInput = state.resumablePlate.isEmpty(),
                )
            },
            onClearPlate = actions.timeline::onQuickAddClearPlate,
            onDictate = {
                actions.timeline.onOpenQuickAdd(state.resumablePlateTime ?: state.now, focusInput = false)
                dictate()
            },
            onCamera = {
                actions.timeline.onOpenQuickAdd(state.resumablePlateTime ?: state.now, focusInput = false)
                openCamera()
            },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }
}

@Composable
private fun FloatingQuickAddPill(
    resumablePlate: kotlinx.collections.immutable.ImmutableList<PlateEntry>,
    onOpen: () -> Unit,
    onClearPlate: () -> Unit,
    onDictate: () -> Unit,
    onCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val hasPlate = resumablePlate.isNotEmpty()
    val plateKcal =
        remember(resumablePlate) {
            resumablePlate.plateTotals().kcal
        }
    Box(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, colors.canvas.copy(alpha = 0.85f), colors.canvas)))
            .padding(start = 12.dp, end = 12.dp, top = 22.dp, bottom = 10.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(CircleShape)
                .background(colors.primaryButton)
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pressScale(onClickLabel = stringResource(R.string.timeline_quick_add_bar), onClick = onOpen)
                    .testTag("quick_add_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    if (hasPlate) InkIcons.Plate else InkIcons.Plus,
                    contentDescription = null,
                    tint = colors.canvas,
                    modifier = Modifier.size(22.dp),
                )
                val label =
                    if (hasPlate) {
                        "${stringResource(R.string.quick_add_plate_title, resumablePlate.size)} · " +
                            "${formats.integer(plateKcal)} ${stringResource(R.string.kcal_unit)}"
                    } else {
                        stringResource(R.string.quick_add_placeholder)
                    }
                Text(
                    label,
                    style = if (hasPlate) type.smallMedium else type.body,
                    color = colors.canvas,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (hasPlate) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressScale(onClickLabel = stringResource(R.string.quick_add_plate_clear), onClick = onClearPlate),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(InkIcons.Close, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(17.dp))
                }
            } else {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressScale(onClickLabel = stringResource(R.string.dock_dictate), onClick = onDictate),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(InkIcons.Mic, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(19.dp))
                }
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pressScale(onClickLabel = stringResource(R.string.dock_camera), onClick = onCamera),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(InkIcons.Camera, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(19.dp))
                }
            }
        }
    }
}

@Composable
private fun BoxScope.InlineLegacyDock(
    state: DayUiState,
    actions: DayActions,
    showUsuals: Boolean,
    dictate: () -> Unit,
    openCamera: () -> Unit,
) {
    var composing by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val formats = rememberFormats()
    val fieldFocus = remember { FocusRequester() }
    val reading = rememberReading(state)
    val filteredPresets =
        remember(state.presets, state.draft, showUsuals, reading) {
            if (reading == null && showUsuals) filterPresets(state.presets, state.draft) else null
        }
    val placeholder =
        when {
            state.isToday -> stringResource(R.string.dock_placeholder)
            state.isFuture -> stringResource(R.string.dock_placeholder_future, formats.dayMonth(state.date))
            else -> stringResource(R.string.dock_placeholder_day, formats.dayMonth(state.date))
        }
    InkScrim(visible = composing, onDismiss = { focusManager.clearFocus() }, dismissLabel = stringResource(R.string.sheet_close))
    InputDock(
        value = state.draft,
        onValueChange = actions::onDraftChange,
        onSend = {
            actions.timeline.onOpenQuickAdd(state.resumablePlateTime ?: state.now, focusInput = false)
            actions.onSubmit()
        },
        onDictate = dictate,
        onCamera = openCamera,
        labels =
            InputDockLabels(
                placeholder = placeholder,
                dictate = stringResource(R.string.dock_dictate),
                camera = stringResource(R.string.dock_camera),
                send = stringResource(R.string.dock_send),
                listening = stringResource(R.string.dock_listening),
                stopDictation = stringResource(R.string.dock_stop_dictation),
                photoNote = stringResource(R.string.dock_photo_note),
                removePhoto = stringResource(R.string.dock_photo_remove),
            ),
        listening = state.isDictating,
        photo = state.draftPhoto,
        onRemovePhoto = actions::onRemovePhoto,
        modifier = Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding(),
        onOpenChange = { composing = it },
        fieldFocus = fieldFocus,
        suggestions =
            if (reading is LocalDraft.Exact) {
                { LocalReading(reading.totals, remaining = state.summary.remainingKcal - reading.totals.kcal) }
            } else if (reading is LocalDraft.Choices) {
                { LocalChoices(reading, actions::onDraftChange) }
            } else if (state.localResults.isNotEmpty()) {
                {
                    ScaleResults(state.localResults, onLog = {
                        actions.onLogLocal(state.draft, it)
                        focusManager.clearFocus()
                    })
                }
            } else if (filteredPresets != null && filteredPresets.isNotEmpty()) {
                {
                    UsualChips(
                        filteredPresets,
                        onQuickAdd = { presetId ->
                            actions.onQuickAdd(presetId)
                            focusManager.clearFocus()
                        },
                    )
                }
            } else {
                null
            },
    )
}

@Composable
fun DayToast(
    state: DayUiState,
    actions: DayActions,
    links: DayLinks,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 84.dp,
) {
    ToastHost(
        toast = state.toast,
        onTimeout = actions::onToastTimeout,
        modifier = modifier,
        bottomPadding = bottomPadding,
        onAction = { toastId, action ->
            if (action == ToastAction.OPEN_SETTINGS) links.openSettings()
            actions.onToastAction(toastId)
        },
    )
}

@Composable
internal fun DaySheets(
    state: DayUiState,
    actions: DayActions,
    links: DayLinks,
    camera: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val dismiss = stringResource(R.string.sheet_close)
    val microphone =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) actions.onDictate() else actions.onDictationDenied()
        }
    val cameraPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) actions.onOpenCamera() else actions.onCameraDenied()
        }
    val openCamera = {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            actions.onOpenCamera()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }
    val dictate = {
        val allowed = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (allowed || state.isDictating) actions.onDictate() else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }

    // 1. Single full-screen Quick-Add workspace (0-token DB + live visual bars + Plate + AI).
    val quickAdd = state.overlay as? DayOverlay.QuickAdd
    if (quickAdd?.reviewId != null) {
        InkSheet(visible = true, onDismiss = actions::onDismissSheet, dismissLabel = stringResource(R.string.sheet_close)) {
            PlateReviewSheetContent(
                entries = quickAdd.plate,
                timeline = actions.timeline,
                onGrams = actions.timeline::onPlateGrams,
                onRemove = { id ->
                    if (quickAdd.plate.size == 1) actions.onDismissSheet() else actions.timeline.onQuickAddRemoveStaged(id)
                },
                onClear = {
                    actions.onDismissSheet()
                    actions.onDeleteMeal(quickAdd.reviewId)
                },
                onCommit = actions.timeline::onQuickAddCommitPlate,
                onClose = actions::onDismissSheet,
                onRefine = actions::onRefinePlate,
                refining = quickAdd.estimateRequest != null,
                display = state.settings.diaryDisplay,
            )
        }
    }

    val currentQuickAdd = quickAdd?.takeIf { it.reviewId == null }
    val shownQuickAdd = rememberLastShown(currentQuickAdd)
    InkFullScreen(
        visible = currentQuickAdd != null,
        onDismiss = actions::onDismissSheet,
    ) {
        shownQuickAdd?.let { qa ->
            QuickAddScreen(
                state = state,
                quickAdd = qa,
                actions = actions,
                onDictate = dictate,
                onCamera = openCamera,
            )
        }
    }

    // 1b. Unified single-food editor (from Diary food row OR Quick-Add search/plate).
    val currentFoodEditor = state.overlay as? DayOverlay.FoodEditor
    val shownFoodEditor = rememberLastShown(currentFoodEditor)
    InkFullScreen(
        visible = currentFoodEditor != null,
        onDismiss = actions::onDismissSheet,
    ) {
        shownFoodEditor?.let { editor ->
            FoodEditorScreen(
                state = state,
                editor = editor,
                actions = actions,
            )
        }
    }

    // 2. Compact Meal Inspector & Transfer picker (fixed thumb-zone action dock).
    val currentLayer =
        when (val overlay = state.overlay) {
            is DayOverlay.MealDetail -> {
                state.openSitting?.let { sitting ->
                    val previous = if (!sitting.isGroup) state.previousSittingFor(sitting.primaryId) else null
                    MealSheetLayer.FoodLayer(sitting, overlay, state.isOpenSaved, previous)
                }
            }

            is DayOverlay.MealTransfer -> {
                MealSheetLayer.TransferLayer(overlay)
            }

            else -> {
                null
            }
        }
    val shownLayer = rememberLastShown(currentLayer)
    InkSheet(visible = currentLayer != null, onDismiss = actions::onDismissSheet, dismissLabel = dismiss) {
        val still = LocalReducedMotion.current
        shownLayer?.let { layer ->
            AnimatedContent(
                targetState = layer,
                transitionSpec = {
                    if (still) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn(Motion.settle()) togetherWith fadeOut(Motion.settle())
                    }
                },
                contentKey = { it.key },
                label = "meal_sheet_layer",
            ) { target ->
                when (target) {
                    is MealSheetLayer.FoodLayer -> {
                        MealSheetContent(
                            sitting = target.sitting,
                            now = state.now,
                            detail = target.detail,
                            isSaved = target.isSaved,
                            previousSitting = target.previousSitting,
                            actions = actions,
                        )
                    }

                    is MealSheetLayer.TransferLayer -> {
                        MealTransferSheetContent(
                            transfer = target.transfer,
                            today = state.today,
                            now = state.now,
                            actions = actions,
                        )
                    }
                }
            }
        }
    }

    // 3. Full-screen Meal Ideas (MacroCloser + AI Meal Planner) — no sheet scroll/keyboard conflicts!
    val ideasLayer =
        when (val overlay = state.overlay) {
            is DayOverlay.MacroCloser -> MealIdeasLayer.CloserLayer(overlay)
            is DayOverlay.MealPlanner -> MealIdeasLayer.PlannerLayer(overlay)
            else -> null
        }
    val shownIdeas = rememberLastShown(ideasLayer)
    InkFullScreen(
        visible = ideasLayer != null,
        onDismiss = actions::onDismissSheet,
    ) {
        shownIdeas?.let {
            MealIdeasSheetContent(
                summary = state.summary,
                layer = it,
                isSaved = state.isPlanSaved,
                listening = state.isDictating,
                actions = actions,
                onOpenSettings = links.openSettings,
                isToday = state.isToday,
                quickAddSession = state.quickAddSession,
                date = state.date,
                today = state.today,
            )
        }
    }

    // 4. Lightweight 1-sec hour grid picker for bulk "Move time" in multi-select mode.
    InkSheet(
        visible = state.quickMoveHourOpen,
        onDismiss = { actions.timeline.onToggleQuickMoveHour(false) },
        dismissLabel = dismiss,
    ) {
        QuickHourPickerSheetContent(
            title = stringResource(R.string.timeline_pick_hour_title),
            selectedHour = null,
            onSelectHour = { hour -> actions.timeline.onBulkMoveTime(LocalTime.of(hour, 0)) },
            onClose = { actions.timeline.onToggleQuickMoveHour(false) },
        )
    }

    InkSheet(visible = state.overlay is DayOverlay.Camera, onDismiss = actions::onDismissSheet, dismissLabel = dismiss, topInset = 48.dp) {
        camera()
    }
}

private sealed interface MealSheetLayer {
    val key: String

    data class FoodLayer(
        val sitting: dev.antomanc.kateki.core.model.MealSitting,
        val detail: DayOverlay.MealDetail,
        val isSaved: Boolean,
        val previousSitting: dev.antomanc.kateki.core.model.MealSitting?,
    ) : MealSheetLayer {
        override val key: String get() = "food:${sitting.key}"
    }

    data class TransferLayer(
        val transfer: DayOverlay.MealTransfer,
    ) : MealSheetLayer {
        override val key: String get() = "transfer"
    }
}

@Composable
private fun <T : Any> rememberLastShown(open: T?): T? {
    val holder = remember { LastShown<T>() }
    if (open != null) holder.value = open
    return holder.value
}

private class LastShown<T : Any> {
    var value: T? = null
}
