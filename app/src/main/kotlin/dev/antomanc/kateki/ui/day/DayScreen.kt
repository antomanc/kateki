package dev.antomanc.kateki.ui.day

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.InkScrim
import dev.antomanc.kateki.ui.components.InkSheet
import dev.antomanc.kateki.ui.components.InkToast
import dev.antomanc.kateki.ui.components.InkToastContent
import dev.antomanc.kateki.ui.components.InputDock
import dev.antomanc.kateki.ui.components.InputDockLabels
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

private val CompactGutter = 22.dp
private val WideGutter = 24.dp
private val DockClearance = 132.dp
private const val LEFT_PANE_WEIGHT = 0.4f
private const val RIGHT_PANE_WEIGHT = 0.6f
private val ActionToastDuration = 4200.milliseconds
private val ToastDuration = 2400.milliseconds
private val DaySwipeThreshold = 72.dp
private const val DAY_SWIPE_HORIZONTAL_RATIO = 1.5f

/** The day: hero, diary and dock. Splits 40/60 from the medium width class up (unfolded foldables, tablets). */
@Composable
fun DayScreen(
    state: DayUiState,
    actions: DayActions,
    settingsSlots: SettingsSlots,
    camera: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val wide =
        currentWindowAdaptiveInfoV2().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    state.toast?.let { toast ->
        LaunchedEffect(toast.id) {
            delay(if (toast.action != null) ActionToastDuration else ToastDuration)
            actions.onToastTimeout(toast.id)
        }
    }
    Box(modifier.fillMaxSize().background(KatekiTheme.colors.canvas)) {
        // Blank paper until real data arrives, so the odometer never rolls from the empty placeholder.
        if (!state.isLoaded) return@Box
        if (wide) WideDay(state, actions, settingsSlots, camera) else CompactDay(state, actions, settingsSlots, camera)
    }
}

@Composable
private fun CompactDay(
    state: DayUiState,
    actions: DayActions,
    settingsSlots: SettingsSlots,
    camera: @Composable () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .dayHorizontalSwipe(state.isToday, actions::onPreviousDay, actions::onNextDay),
    ) {
        Column(Modifier.fillMaxSize()) {
            DayHeader(state, actions, CompactGutter, Modifier.statusBarsPadding())
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = DockClearance)) {
                item(key = "hero") {
                    Hero(
                        summary = state.summary,
                        meals = state.meals,
                        selectedMealId = state.selectedMealId,
                        wide = false,
                        gutter = CompactGutter,
                        onSegmentClick = actions::onMealClick,
                        showTrend = state.settings.adaptive.showTrendOnDay,
                        trendWeightKg = state.metabolic?.latestEwmaKg,
                        hasProposal = state.metabolic?.proposal != null,
                        onOpenTrend = actions::onOpenTrend,
                    )
                }
                diary(state, actions)
            }
        }
        Dock(state, actions, showUsuals = true)
        Sheets(state, actions, settingsSlots, camera)
        Toast(state, actions, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun WideDay(
    state: DayUiState,
    actions: DayActions,
    settingsSlots: SettingsSlots,
    camera: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .weight(LEFT_PANE_WEIGHT)
                .fillMaxHeight()
                .dayHorizontalSwipe(state.isToday, actions::onPreviousDay, actions::onNextDay),
        ) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                DayHeader(state, actions, WideGutter, Modifier.statusBarsPadding())
                Hero(
                    summary = state.summary,
                    meals = state.meals,
                    selectedMealId = state.selectedMealId,
                    wide = true,
                    gutter = WideGutter,
                    onSegmentClick = actions::onMealClick,
                    showTrend = state.settings.adaptive.showTrendOnDay,
                    trendWeightKg = state.metabolic?.latestEwmaKg,
                    hasProposal = state.metabolic?.proposal != null,
                    onOpenTrend = actions::onOpenTrend,
                )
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
                DiaryTitle(state.meals.size, Modifier.padding(start = CompactGutter, end = CompactGutter, top = 18.dp, bottom = 6.dp))
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = DockClearance)) {
                    diary(state, actions)
                }
            }
            Dock(state, actions, showUsuals = false)
            Sheets(state, actions, settingsSlots, camera)
            Toast(state, actions, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/**
 * Horizontal day navigation that yields to child horizontal gestures (such as [SwipeToRemove]):
 * if any child consumes the drag, this gesture steps aside.
 */
private fun Modifier.dayHorizontalSwipe(
    isToday: Boolean,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
): Modifier =
    pointerInput(isToday, onPreviousDay, onNextDay) {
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
                        } else if (!isToday) {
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

private fun LazyListScope.diary(
    state: DayUiState,
    actions: DayActions,
) {
    if (state.meals.isEmpty()) {
        item(key = "empty") { EmptyDay(state.isToday, state.hasPreviousDayMeals, actions::onCopyPreviousDay) }
        return
    }
    itemsIndexed(state.meals, key = { _, meal -> meal.id }) { index, meal ->
        MealRow(
            meal = meal,
            selected = meal.id == state.selectedMealId,
            showDivider = index > 0,
            onClick = { actions.onMealClick(meal.id) },
            onClarificationAnswer = { option -> actions.onClarificationAnswer(meal.id, option) },
            onDelete = { actions.onDeleteMeal(meal.id) },
            modifier = Modifier.animateItem(),
        )
    }
}

@Composable
private fun EmptyDay(
    isToday: Boolean,
    hasPreviousDayMeals: Boolean,
    onCopyPreviousDay: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(Modifier.padding(horizontal = CompactGutter, vertical = 18.dp)) {
        Text(
            stringResource(if (isToday) R.string.empty_today else R.string.empty_day),
            style = type.body,
            color = colors.inkSecondary,
        )
        if (hasPreviousDayMeals) {
            val label = stringResource(R.string.empty_copy_yesterday)
            Row(
                Modifier
                    .padding(top = 14.dp)
                    .clip(CircleShape)
                    .border(1.dp, colors.rule, CircleShape)
                    .pressScale(onClickLabel = label, onClick = onCopyPreviousDay)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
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
private fun DayHeader(
    state: DayUiState,
    actions: DayActions,
    gutter: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val jumpLabel = stringResource(R.string.day_jump_today)
    Row(
        modifier.fillMaxWidth().padding(start = gutter, end = gutter - 12.dp, top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .then(
                    if (!state.isToday) {
                        Modifier
                            .pressScale(onClickLabel = jumpLabel, onClick = actions::onJumpToToday)
                            .testTag("day_title_jump_today")
                    } else {
                        Modifier
                    },
                ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                dayTitle(state.date, state.today, formats),
                style = type.titleItalic,
                color = colors.ink,
                maxLines = 1,
                modifier = Modifier.alignByBaseline().semantics { heading() },
            )
            Text(
                formats.dayMonth(state.date),
                style = type.label,
                color = colors.inkSecondary,
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
        }
        state.dayKind?.let { kind -> DayKindChip(kind, actions::onToggleDayKind) }
        HeaderButton(InkIcons.ChevronLeft, stringResource(R.string.day_previous), onClick = actions::onPreviousDay)
        HeaderButton(InkIcons.ChevronRight, stringResource(R.string.day_next), enabled = !state.isToday, onClick = actions::onNextDay)
        HeaderButton(InkIcons.Settings, stringResource(R.string.settings_open), onClick = actions::onOpenSettings)
    }
}

@Composable
private fun DayKindChip(
    kind: DayKind,
    onToggle: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val training = kind == DayKind.TRAINING
    val label = stringResource(if (training) R.string.day_kind_training else R.string.day_kind_rest)
    val description = stringResource(R.string.day_kind_toggle_cd, label)
    Box(
        Modifier
            .size(width = 48.dp, height = 48.dp)
            .pressScale(role = Role.Switch, onClickLabel = description, onClick = onToggle)
            .testTag("day_kind_toggle"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .clip(CircleShape)
                .border(1.dp, if (training) colors.accent else colors.rule, CircleShape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                style = KatekiTheme.type.label,
                color = if (training) colors.accent else colors.inkSecondary,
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
        Modifier.size(48.dp).pressScale(enabled = enabled, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (enabled) colors.inkSecondary else colors.inkSecondary.copy(alpha = DISABLED_ALPHA),
            modifier = Modifier.size(20.dp),
        )
    }
}

private const val DISABLED_ALPHA = 0.35f

@Composable
private fun BoxScope.Dock(
    state: DayUiState,
    actions: DayActions,
    showUsuals: Boolean,
) {
    // While the composer is open the page behind it is veiled and inert; a tap closes it.
    var composing by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val formats = rememberFormats()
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
    val fieldFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(state.quickLog) {
        when (state.quickLog) {
            QuickLog.WRITE -> {
                fieldFocus.requestFocus()
                keyboard?.show()
            }

            QuickLog.DICTATE -> {
                dictate()
            }

            QuickLog.CAMERA -> {
                openCamera()
            }

            null -> {
                return@LaunchedEffect
            }
        }
        actions.onQuickLogHandled()
    }
    val filteredPresets = remember(state.presets, state.draft) { filterPresets(state.presets, state.draft) }
    val placeholder =
        if (state.isToday) {
            stringResource(R.string.dock_placeholder)
        } else {
            stringResource(R.string.dock_placeholder_day, formats.dayMonth(state.date))
        }
    InkScrim(visible = composing, onDismiss = { focusManager.clearFocus() }, dismissLabel = stringResource(R.string.sheet_close))
    InputDock(
        value = state.draft,
        onValueChange = actions::onDraftChange,
        onSend = actions::onSubmit,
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
            if (showUsuals && filteredPresets.isNotEmpty()) {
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

/**
 * Toasts live in the pane with the diary and the sheets and draw above both, so a confirmation
 * shows where the hand is (on the ruler in an open sheet, on a swiped row), just above the dock.
 */
@Composable
private fun Toast(
    state: DayUiState,
    actions: DayActions,
    modifier: Modifier = Modifier,
) {
    val toast = state.toast
    val content =
        toast?.let {
            InkToastContent(
                key = it.id,
                message = it.message.text(),
                actionLabel =
                    when (it.action) {
                        ToastAction.UNDO -> stringResource(R.string.toast_undo)
                        ToastAction.OPEN_SETTINGS -> stringResource(R.string.toast_open_settings)
                        null -> null
                    },
            )
        }
    InkToast(content = content, onAction = actions::onToastAction, modifier = modifier.navigationBarsPadding().padding(bottom = 84.dp))
}

@Composable
private fun Sheets(
    state: DayUiState,
    actions: DayActions,
    settingsSlots: SettingsSlots,
    camera: @Composable () -> Unit,
) {
    val dismiss = stringResource(R.string.sheet_close)
    val meal = rememberLast(state.openMeal)
    InkSheet(visible = state.openMeal != null, onDismiss = actions::onDismissSheet, dismissLabel = dismiss) {
        meal?.let {
            MealSheetContent(
                meal = it,
                expandedItemId = state.expandedItemId,
                showHint = !state.settings.knowsItemGestures,
                isSaved = state.isOpenMealSaved,
                isRefining = state.isRefining,
                actions = actions,
            )
        }
    }
    InkSheet(
        visible = state.sheet is DaySheet.FoodSearch,
        onDismiss = actions::onCloseFoodSearch,
        dismissLabel = dismiss,
        topInset = 72.dp,
    ) {
        FoodSearchSheetContent(state.foodSearchQuery, state.foodSearchResults, actions)
    }
    InkSheet(visible = state.sheet == DaySheet.Settings, onDismiss = actions::onDismissSheet, dismissLabel = dismiss, topInset = 48.dp) {
        SettingsSheetContent(
            settings = state.settings,
            actions = actions,
            slots = settingsSlots,
            presets = state.presets,
            onRenamePreset = actions::onRenamePreset,
            onDeletePreset = actions::onDeletePreset,
        )
    }
    InkSheet(visible = state.sheet == DaySheet.Trend, onDismiss = actions::onDismissSheet, dismissLabel = dismiss, topInset = 48.dp) {
        state.metabolic?.let { snapshot ->
            TrendSheetContent(
                snapshot = snapshot,
                targetKcal = state.summary.targets.kcal,
                onLogWeight = actions::onLogWeight,
                onApplyProposal = actions::onApplyTargetProposal,
            )
        }
    }
    InkSheet(visible = state.sheet == DaySheet.Camera, onDismiss = actions::onDismissSheet, dismissLabel = dismiss, topInset = 48.dp) {
        camera()
    }
    InkSheet(
        visible = state.showOnboarding,
        onDismiss = { actions.onCompleteOnboarding(openSettings = false) },
        dismissLabel = dismiss,
        topInset = 72.dp,
    ) {
        OnboardingSheetContent(state.settings, actions, actions)
    }
}

/** Keeps showing the last non-null meal while its sheet animates out. */
@Composable
private fun rememberLast(meal: Meal?): Meal? {
    val holder = remember { LastMeal() }
    if (meal != null) holder.value = meal
    return holder.value
}

private class LastMeal {
    var value: Meal? = null
}
