package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DiaryDisplayPreferences
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.components.FoodIconView
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.InkSheet
import dev.antomanc.kateki.ui.components.MealPhoto
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.StarFilled
import dev.antomanc.kateki.ui.components.liftInk
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.components.rememberSyncedTextFieldState
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalTime

private val QaGutter = 20.dp
private const val INITIAL_USUALS_LIMIT = 4

/**
 * Unified full-screen Quick-Add workspace: constant-geometry header, live remaining-budget strip,
 * single search field, and one staging plate fed by Usuals, food database search, AI estimation,
 * Rapido, and Componi — with zero layout shifts and zero nested segmented switches.
 */
@Composable
internal fun QuickAddScreen(
    state: DayUiState,
    quickAdd: DayOverlay.QuickAdd,
    actions: DayActions,
    onDictate: () -> Unit,
    onCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val haptic = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val still = LocalReducedMotion.current

    var timePickerOpen by remember { mutableStateOf(false) }
    var plateReviewOpen by remember { mutableStateOf(false) }
    val estimateIds = quickAdd.plate.mapNotNull { it.estimate?.id }.toSet()
    var previousEstimates by remember { mutableStateOf(estimateIds) }
    LaunchedEffect(estimateIds) {
        if (estimateIds.any { it !in previousEstimates }) plateReviewOpen = true
        previousEstimates = estimateIds
    }
    var showHistory by remember(state.draft) { mutableStateOf(false) }
    var showAllUsuals by remember { mutableStateOf(false) }

    LaunchedEffect(quickAdd.focusInput) {
        if (quickAdd.focusInput) {
            try {
                focusRequester.requestFocus()
            } catch (_: IllegalStateException) {
                // Focus node may detach during rapid overlay dismissal.
            }
        }
    }
    val parsed = remember(state.draft) { LocalFoodQuery.parse(state.draft) }
    val queryTerm = parsed?.name ?: state.draft.trim()
    val products = remember(state.products) { FoodNameIndex(state.products, FoodMemory::preferredName) }
    val matchingProducts =
        remember(products, queryTerm, parsed?.grams) {
            products.search(queryTerm, 2).map { it.toMealItem(parsed?.grams ?: 100.0) }
        }
    val history = if (state.draftPhoto == null) state.recentFoods else emptyList()
    val plateTotals = quickAdd.plate.plateTotals()
    val dayLabel =
        when (state.date) {
            state.today -> stringResource(R.string.day_today)
            state.today.plusDays(1) -> stringResource(R.string.day_tomorrow)
            else -> formats.dayMonth(state.date)
        }
    val hasQuery = state.draft.isNotBlank()
    val preferred = state.settings.preferredFoods[queryTerm.lowercase()]
    val results =
        remember(history, matchingProducts, state.localResults, quickAdd.stateFilter, preferred, state.localBatch, hasQuery) {
            when {
                !hasQuery -> {
                    history
                }

                state.localBatch -> {
                    state.localResults
                }

                else -> {
                    (history.take(2) + matchingProducts + state.localResults + history.drop(2))
                        .filter { quickAdd.stateFilter == null || it.weightState == quickAdd.stateFilter }
                        .distinctBy { it.foodKey.ifBlank { it.name } }
                        .sortedByDescending { it.foodKey == preferred }
                }
            }
        }
    val pending = hasQuery && state.searchingFoods
    var previous by remember { mutableStateOf(emptyList<MealItem>()) }
    LaunchedEffect(results, pending, hasQuery) {
        if (!pending) previous = if (hasQuery) results else emptyList()
    }
    val shown = if (pending) previous else results
    val resultsList = rememberLazyListState()
    // A keyed food can move down when a new search ranks it differently. Reset the
    // anchor when the query changes and again when the pending results are replaced.
    LaunchedEffect(state.draft, quickAdd.stateFilter, pending, preferred) {
        resultsList.requestScrollToItem(0)
    }
    Box(modifier.fillMaxSize().background(colors.canvas).testTag("quick_add_screen")) {
        Column(Modifier.fillMaxSize()) {
            QuickAddTopBar(
                title = stringResource(R.string.sitting_action_add),
                dayLabel = dayLabel,
                targetTime = quickAdd.targetTime,
                onBack = {
                    keyboard?.hide()
                    actions.onDismissSheet()
                },
                onOpenTime = {
                    keyboard?.hide()
                    timePickerOpen = true
                },
            )
            QuickAddTelemetryStrip(
                summary = state.summary,
                plateTotals = plateTotals,
            )
            QuickAddSearchBar(
                draft = state.draft,
                photo = state.draftPhoto,
                listening = state.isDictating,
                focusRequester = focusRequester,
                onDraftChange = actions::onDraftChange,
                onClearDraft = { actions.onDraftChange("") },
                onDone = { keyboard?.hide() },
                onDictate = onDictate,
                onCamera = {
                    if (quickAdd.estimateRequest != null) actions.onCancelEstimate()
                    onCamera()
                },
                onRemovePhoto = actions::onRemovePhoto,
            )

            if (hasQuery && quickAdd.estimateRequest == null) {
                SearchActions(quickAdd.stateFilter, parsed?.measure, actions.timeline::onQuickAddStateFilter, onEstimate = {
                    keyboard?.hide()
                    actions.onSubmit()
                })
            }
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .imePadding()
                    .testTag("quick_add_results"),
                state = resultsList,
                contentPadding = PaddingValues(start = QaGutter, end = QaGutter, top = 8.dp, bottom = 120.dp),
            ) {
                if (quickAdd.estimateRequest != null) {
                    item("estimating") {
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(InkIcons.Sparkles, null, Modifier.size(20.dp), tint = colors.accent)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(R.string.quick_add_ai_action),
                                style = type.sectionItalic,
                                color = colors.ink,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                stringResource(R.string.time_cancel),
                                style = type.smallMedium,
                                color = colors.accent,
                                modifier =
                                    Modifier
                                        .pressScale(
                                            onClick = actions::onCancelEstimate,
                                        ).padding(vertical = 16.dp)
                                        .testTag("cancel_estimate"),
                            )
                        }
                        EstimateSkeleton(stringResource(R.string.meal_estimating), Modifier.testTag("estimate_skeleton"))
                        Text(
                            stringResource(R.string.quick_add_ai_hint),
                            style = type.small,
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                } else {
                    val offline = quickAdd.offlineInput
                    if (offline != null && offline.text == state.draft.trim() && offline.photoUri == state.draftPhoto) {
                        item("queue") { InkButton(stringResource(R.string.quick_add_queue), actions::onQueueEstimate) }
                    }
                    if (state.localBatch) {
                        item("local_batch") {
                            InkButton(
                                stringResource(R.string.quick_add_all_items),
                                { actions.timeline.onQuickAddStageItems(state.localResults) },
                            )
                        }
                    }
                    if (!hasQuery && history.isNotEmpty()) {
                        item("history") {
                            val more = !showHistory && history.size > 4
                            QuickAddSectionHeader(
                                stringResource(R.string.quick_add_history),
                                if (more) stringResource(R.string.quick_add_filter_all) else null,
                                if (more) ({ showHistory = true }) else null,
                            )
                        }
                    }
                    val visible = if (hasQuery || showHistory) shown else shown.take(4)
                    itemsIndexed(visible, key = { index, item ->
                        when {
                            state.localBatch -> "batch_$index"
                            !hasQuery -> "recent_${item.id}_${item.foodKey}_${item.name}"
                            else -> "food_${item.foodKey.ifBlank { item.name }}"
                        }
                    }) { index, item ->
                        val dose = if (state.localBatch) item.grams else parsed?.doseFor(item.foodKey)
                        DatabaseFoodRow(
                            item = item,
                            display = state.settings.diaryDisplay,
                            enabled = !pending,
                            explicit = dose != null,
                            preference =
                                if (hasQuery && !state.localBatch &&
                                    item in state.localResults
                                ) {
                                    item.foodKey == preferred
                                } else {
                                    null
                                },
                            onPrefer = { actions.timeline.onPreferFood(queryTerm, item.foodKey.takeUnless { it == preferred }) },
                            modifier = Modifier.testTag("local_match_$index"),
                            onChoose = {
                                if (dose != null) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    actions.timeline.onQuickAddStageItem(item.copy(grams = dose))
                                    focusRequester.requestFocus()
                                    keyboard?.show()
                                } else {
                                    actions.timeline.onOpenQuickAddFoodEditor(item)
                                }
                            },
                        )
                    }
                    val matchingPresets =
                        if (hasQuery) filterPresets(state.presets, state.draft) else emptyList()
                    val showEmpty = hasQuery && !pending && visible.isEmpty() && matchingPresets.isEmpty()
                    if (showEmpty && state.draftPhoto == null) {
                        item("empty") {
                            if (quickAdd.stateFilter != null) {
                                InkButton(
                                    stringResource(R.string.quick_add_reset_filter),
                                    { actions.timeline.onQuickAddStateFilter(null) },
                                    kind = InkButtonKind.SECONDARY,
                                    modifier = Modifier.testTag("reset_food_filter"),
                                )
                            } else {
                                Text(
                                    stringResource(R.string.quick_add_db_empty),
                                    style = type.small,
                                    color = colors.inkSecondary,
                                    modifier = Modifier.padding(vertical = 16.dp),
                                )
                            }
                        }
                    }
                    if (hasQuery && matchingPresets.isNotEmpty()) {
                        item(key = "usuals_match_hdr") {
                            QuickAddSectionHeader(
                                title = stringResource(R.string.settings_usuals),
                                filterLabel = null,
                                onFilterClick = null,
                            )
                        }
                        items(matchingPresets, key = { "preset_match_${it.id}" }) { preset ->
                            QuickAddPresetRow(
                                preset = preset,
                                onStage = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    actions.timeline.onQuickAddStageItems(preset.items)
                                },
                            )
                        }
                    }
                    if (!hasQuery) {
                        if (state.draftPhoto != null) {
                            item(key = "ai_photo_action") {
                                AiEstimateRow(
                                    prominent = true,
                                    onClick = {
                                        keyboard?.hide()
                                        actions.onSubmit()
                                    },
                                )
                            }
                        }
                        if (state.presets.isNotEmpty()) {
                            item(key = "usuals_hdr") {
                                val hasMore = state.presets.size > INITIAL_USUALS_LIMIT
                                QuickAddSectionHeader(
                                    title = stringResource(R.string.settings_usuals),
                                    filterLabel =
                                        if (hasMore && !showAllUsuals) {
                                            stringResource(R.string.quick_add_filter_all)
                                        } else {
                                            null
                                        },
                                    onFilterClick =
                                        if (hasMore && !showAllUsuals) {
                                            { showAllUsuals = true }
                                        } else {
                                            null
                                        },
                                )
                            }
                            val shownPresets = if (showAllUsuals) state.presets else state.presets.take(INITIAL_USUALS_LIMIT)
                            items(shownPresets, key = { "preset_${it.id}" }) { preset ->
                                QuickAddPresetRow(
                                    preset = preset,
                                    onStage = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        actions.timeline.onQuickAddStageItems(preset.items)
                                    },
                                )
                            }
                        }
                        if (state.isTodayOrFuture) {
                            item(key = "ideas_section") {
                                Spacer(Modifier.height(if (state.presets.isNotEmpty()) 14.dp else 4.dp))
                                QuickAddSectionHeader(
                                    title = stringResource(R.string.quick_add_ideas_section),
                                    filterLabel = null,
                                    onFilterClick = null,
                                )
                                IdeaNavRow(
                                    icon = InkIcons.Trend,
                                    title = stringResource(R.string.quick_add_rapido_subtitle),
                                    onClick = {
                                        keyboard?.hide()
                                        actions.onOpenMacroCloser()
                                    },
                                    modifier = Modifier.testTag("quick_add_open_rapido"),
                                )
                                val composeSub =
                                    when (val entry = state.plannerEntry) {
                                        PlannerEntry.New -> {
                                            stringResource(R.string.quick_add_componi_subtitle)
                                        }

                                        is PlannerEntry.Draft -> {
                                            entry.kcal?.let { kcal ->
                                                stringResource(R.string.quick_add_componi_resume, formats.integer(kcal))
                                            } ?: stringResource(R.string.quick_add_componi_subtitle)
                                        }
                                    }
                                IdeaNavRow(
                                    icon = InkIcons.Sparkles,
                                    title = composeSub,
                                    showDivider = false,
                                    onClick = {
                                        keyboard?.hide()
                                        actions.planner.onOpenMealPlanner()
                                    },
                                    modifier = Modifier.testTag("quick_add_open_componi"),
                                )
                            }
                        }
                    }
                }
            }
        }

        val shownPlate = rememberLastShown(quickAdd.plate.takeIf { it.isNotEmpty() })
        AnimatedVisibility(
            visible = quickAdd.plate.isNotEmpty(),
            enter = if (still) EnterTransition.None else fadeIn(Motion.ease(180)) + slideInVertically(Motion.ease(220)) { it / 3 },
            exit = if (still) ExitTransition.None else fadeOut(Motion.ease(150)) + slideOutVertically(Motion.ease(150)) { it / 3 },
            modifier = Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding(),
        ) {
            PlateStagingBar(
                entries = shownPlate ?: return@AnimatedVisibility,
                enabled = quickAdd.plate.isNotEmpty() && quickAdd.estimateRequest == null,
                onReview = { plateReviewOpen = true },
                onCommit = actions.timeline::onQuickAddCommitPlate,
            )
        }

        InkSheet(
            visible = timePickerOpen,
            onDismiss = { timePickerOpen = false },
            dismissLabel = stringResource(R.string.sheet_close),
        ) {
            QuickHourPickerSheetContent(
                title = stringResource(R.string.quick_add_time_title),
                selectedHour = quickAdd.targetTime.hour,
                onSelectHour = { hour ->
                    actions.timeline.onQuickAddTimeChange(LocalTime.of(hour, 0))
                    timePickerOpen = false
                },
                onClose = { timePickerOpen = false },
            )
        }

        InkSheet(
            visible = plateReviewOpen && quickAdd.plate.isNotEmpty(),
            onDismiss = { plateReviewOpen = false },
            dismissLabel = stringResource(R.string.sheet_close),
        ) {
            PlateReviewSheetContent(
                entries = quickAdd.plate,
                onRefine = actions::onRefinePlate,
                refining = quickAdd.estimateRequest != null,
                timeline = actions.timeline,
                onGrams = actions.timeline::onPlateGrams,
                onRemove = { id ->
                    actions.timeline.onQuickAddRemoveStaged(id)
                    if (quickAdd.plate.size <= 1) plateReviewOpen = false
                },
                onClear = {
                    actions.timeline.onQuickAddClearPlate()
                    plateReviewOpen = false
                },
                onCommit = {
                    plateReviewOpen = false
                    actions.timeline.onQuickAddCommitPlate()
                },
                onClose = { plateReviewOpen = false },
                onEditEntry = { entry ->
                    plateReviewOpen = false
                    actions.timeline.onOpenQuickAddFoodEditor(entry.item, entry.id)
                },
                display = state.settings.diaryDisplay,
            )
        }
    }
}

/** Shared top bar for Quick-Add root and its child destinations (`Rapido`, `Componi`). */
@Composable
internal fun QuickAddTopBar(
    title: String?,
    dayLabel: String,
    targetTime: LocalTime,
    onBack: () -> Unit,
    onOpenTime: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(start = 6.dp, end = 12.dp, top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .pressScale(onClickLabel = stringResource(R.string.flow_back), onClick = onBack)
                .testTag("quick_add_back"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(InkIcons.ArrowLeft, contentDescription = null, tint = colors.ink, modifier = Modifier.size(20.dp))
        }
        if (title != null) {
            Text(
                title,
                style = type.titleItalic,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 2.dp),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        Row(
            Modifier
                .heightIn(min = 44.dp)
                .clip(CircleShape)
                .pressScale(onClick = onOpenTime)
                .padding(horizontal = 10.dp)
                .testTag("quick_add_time_pill"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("$dayLabel · ${formats.time(targetTime)}", style = type.labelMedium, color = colors.ink, maxLines = 1)
            Icon(InkIcons.ChevronDown, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(13.dp))
        }
        if (title == null) {
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(48.dp))
        }
    }
}

@Composable
private fun QuickAddSearchBar(
    draft: String,
    photo: String?,
    listening: Boolean,
    focusRequester: FocusRequester,
    onDraftChange: (String) -> Unit,
    onClearDraft: () -> Unit,
    onDone: () -> Unit,
    onDictate: () -> Unit,
    onCamera: () -> Unit,
    onRemovePhoto: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val fieldState = rememberSyncedTextFieldState(draft, onDraftChange)

    Column(Modifier.fillMaxWidth().padding(horizontal = QaGutter, vertical = 8.dp)) {
        if (photo != null) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MealPhoto(photo, size = 36.dp)
                Text(
                    stringResource(R.string.dock_photo_note),
                    style = type.small,
                    color = colors.inkSecondary,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .pressScale(onClickLabel = stringResource(R.string.dock_photo_remove), onClick = onRemovePhoto),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(CircleShape)
                .background(colors.field)
                .border(1.dp, colors.rule, CircleShape)
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(InkIcons.Search, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(17.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (draft.isEmpty()) {
                    Text(
                        stringResource(R.string.quick_add_placeholder),
                        style = type.body,
                        color = colors.placeholder,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    state = fieldState,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = type.body.copy(color = colors.ink),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    onKeyboardAction = { onDone() },
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).testTag("quick_add_input"),
                )
            }
            if (draft.isNotEmpty()) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .pressScale(onClickLabel = stringResource(R.string.sheet_close), onClick = onClearDraft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
                }
            } else {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .pressScale(onClickLabel = stringResource(R.string.dock_dictate), onClick = onDictate),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        InkIcons.Mic,
                        contentDescription = null,
                        tint = if (listening) colors.accent else colors.inkSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .pressScale(onClickLabel = stringResource(R.string.dock_camera), onClick = onCamera),
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.Camera, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun QuickAddSectionHeader(
    title: String,
    filterLabel: String?,
    onFilterClick: (() -> Unit)?,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(top = 12.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = type.sectionItalic, color = colors.ink, modifier = Modifier.weight(1f))
        if (filterLabel != null && onFilterClick != null) {
            Row(
                Modifier
                    .heightIn(min = 32.dp)
                    .clip(CircleShape)
                    .pressScale(onClick = onFilterClick)
                    .padding(horizontal = 6.dp)
                    .testTag("quick_add_filter"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(filterLabel, style = type.label, color = colors.ink)
                Icon(InkIcons.ChevronDown, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(12.dp))
            }
        }
    }
}

@Composable
private fun AiEstimateRow(
    prominent: Boolean,
    measure: String? = null,
    onClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clip(RoundedCornerShape(8.dp))
                .pressScale(onClick = onClick)
                .padding(vertical = 10.dp)
                .testTag("quick_add_ai_action"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(InkIcons.Sparkles, null, Modifier.size(20.dp), tint = colors.accent)
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.quick_add_ai_action),
                    style = if (prominent) type.sectionItalic else type.smallMedium,
                    color = if (prominent) colors.accent else colors.ink,
                )
                if (prominent) {
                    Text(
                        measure ?: stringResource(R.string.quick_add_ai_hint),
                        style = type.label,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
    }
}

@Composable
private fun IdeaNavRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDivider: Boolean = true,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(8.dp))
                .pressScale(onClickLabel = title, onClick = onClick)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(icon, null, Modifier.size(20.dp), tint = colors.accent)
            Text(title, style = type.body, color = colors.ink, modifier = Modifier.weight(1f))
            Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
        }
        if (showDivider) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        }
    }
}

@Composable
private fun SearchActions(
    filter: WeightState?,
    measure: String?,
    onFilter: (WeightState?) -> Unit,
    onEstimate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = QaGutter), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("quick_add_ai_action")
                    .pressScale(onClick = onEstimate),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(InkIcons.Sparkles, null, Modifier.size(18.dp), tint = colors.accent)
                Text(
                    stringResource(R.string.quick_add_ai_action),
                    style = type.smallMedium,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (measure != null) Text(measure, style = type.label, color = colors.inkSecondary, maxLines = 1)
            }
            val label =
                when (filter) {
                    WeightState.COOKED -> R.string.state_cooked
                    WeightState.RAW -> R.string.state_raw
                    else -> R.string.quick_add_filter_label
                }
            Row(
                Modifier.heightIn(min = 48.dp).testTag("quick_add_filter").pressScale {
                    onFilter(
                        when (filter) {
                            null -> WeightState.COOKED
                            WeightState.COOKED -> WeightState.RAW
                            else -> null
                        },
                    )
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringResource(label), style = type.smallMedium, color = if (filter == null) colors.inkSecondary else colors.accent)
                Icon(InkIcons.ChevronDown, null, Modifier.size(14.dp), tint = colors.inkSecondary)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = QaGutter)
                .height(1.dp)
                .background(colors.rule),
        )
    }
}

@Composable
private fun DatabaseFoodRow(
    item: MealItem,
    display: DiaryDisplayPreferences,
    enabled: Boolean,
    explicit: Boolean,
    preference: Boolean?,
    onPrefer: () -> Unit,
    onChoose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val rounded = item.nutrients.rounded()
    val letters = macroLetters()
    val label = if (explicit) stringResource(R.string.quick_add_add_to_plate) else stringResource(R.string.item_grams_input, item.name)
    Column(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .pressScale(enabled = enabled, onClickLabel = label, onClick = onChoose)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FoodIconView(item = item, display = display, size = 28.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.name, style = type.body, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val macros =
                    buildAnnotatedString {
                        append(formats.portion(item.grams))
                        appendMacros(rounded, letters, leadingSeparator = true, compact = true)
                    }
                Text(macros, style = type.label, color = colors.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (preference != null) {
                val action = stringResource(if (preference) R.string.quick_add_forget else R.string.quick_add_prefer)
                Box(
                    Modifier.size(40.dp).pressScale(enabled = enabled, onClickLabel = action, onClick = onPrefer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (preference) InkIcons.StarFilled else InkIcons.Star,
                        action,
                        Modifier.size(16.dp),
                        tint = if (preference) colors.accent else colors.inkSecondary,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(formats.integer(rounded.kcal), style = type.itemKcal, color = colors.ink)
                Text(item.source.badge(), style = type.label, color = colors.inkSecondary, maxLines = 1)
            }
            Icon(if (explicit) InkIcons.Plus else InkIcons.ChevronRight, null, Modifier.size(16.dp), tint = colors.accent)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = 38.dp)
                .height(1.dp)
                .background(colors.hairline),
        )
    }
}

@Composable
private fun QuickAddPresetRow(
    preset: Preset,
    onStage: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .pressScale(onClick = onStage)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                preset.name,
                style = type.presetTitle,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(formats.integer(preset.totals.kcal), style = type.itemKcal, color = colors.inkSecondary)
            Box(
                Modifier.size(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.Plus, contentDescription = null, tint = colors.ink, modifier = Modifier.size(18.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
    }
}

@Composable
internal fun PlateStagingBar(
    entries: ImmutableList<PlateEntry>,
    onReview: () -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val kcalUnit = stringResource(R.string.kcal_unit)
    val totals =
        remember(entries) {
            entries.plateTotals()
        }
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.sheet)
            .testTag("quick_add_plate_bar"),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .pressScale(enabled = enabled, onClick = onReview)
                    .heightIn(min = 48.dp)
                    .liftInk(entries.size),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    stringResource(R.string.quick_add_plate_title, entries.size) + " ›",
                    style = type.smallMedium,
                    color = colors.ink,
                )
                val letters = macroLetters()
                Text(
                    buildAnnotatedString {
                        append("${formats.integer(totals.kcal)} $kcalUnit")
                        appendMacros(totals, letters)
                    },
                    style = type.label,
                    color = colors.inkSecondary,
                )
            }
            val needsReview = entries.any { it.estimate != null }
            InkButton(
                label = stringResource(if (needsReview) R.string.meal_review else R.string.quick_add_plate_commit_short),
                onClick = if (needsReview) onReview else onCommit,
                enabled = enabled,
                modifier = Modifier.testTag("quick_add_plate_commit"),
            )
        }
    }
}

@Composable
internal fun PlateReviewSheetContent(
    entries: ImmutableList<PlateEntry>,
    timeline: PlateActions,
    onGrams: (Long, Double) -> Unit,
    onRemove: (Long) -> Unit,
    onClear: () -> Unit,
    onCommit: () -> Unit,
    onClose: () -> Unit,
    onRefine: ((Long, String) -> Unit)? = null,
    refining: Boolean = false,
    onEditEntry: ((PlateEntry) -> Unit)? = null,
    display: DiaryDisplayPreferences = DiaryDisplayPreferences(),
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val letters = macroLetters()
    val kcalUnit = stringResource(R.string.kcal_unit)
    val totals =
        remember(entries) {
            entries.plateTotals()
        }
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 18.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.quick_add_plate_title, entries.size),
                    style = type.sectionItalic,
                    color = colors.ink,
                )
                val macroSummary =
                    buildAnnotatedString {
                        append("${formats.integer(totals.kcal)} $kcalUnit")
                        appendMacros(totals, letters, leadingSeparator = true)
                    }
                Text(macroSummary, style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(top = 2.dp))
            }
            Box(
                Modifier.size(48.dp).clip(CircleShape).pressScale(onClickLabel = stringResource(R.string.sheet_close), onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            entries.mealBatches().forEach { batch ->
                val estimate = batch.first().estimate
                val question = estimate?.clarification
                if (question != null && batch.canAnswer()) {
                    val current = question.options.firstOrNull { it.isCurrent } ?: question.options.first()
                    val protein = stringResource(R.string.macro_protein_letter)
                    QuestionAndSwitch(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(question.question, style = type.body, color = colors.ink)
                        SegmentedSwitch(
                            segments =
                                question.options
                                    .map {
                                        Segment(
                                            it.label,
                                            clarificationHint(current, it, protein),
                                        )
                                    }.toImmutableList(),
                            selectedIndex = batch.first().answer ?: question.options.indexOf(current),
                            onSelect = { timeline.onPlateAnswer(estimate.id, it) },
                        )
                    }
                }
            }
            if (refining) EstimateSkeleton(stringResource(R.string.meal_estimating))
            entries.forEach { entry ->
                androidx.compose.runtime.key(entry.id) {
                    var editing by remember { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FoodIconView(item = entry.item, display = display, size = 26.dp)
                        Column(
                            Modifier.weight(1f).pressScale(onClickLabel = stringResource(R.string.item_grams_input, entry.item.name)) {
                                if (onEditEntry != null && !editing) onEditEntry(entry) else editing = !editing
                            },
                        ) {
                            Text(entry.item.name, style = type.body, color = colors.ink)
                            Text(entry.item.source.badge(), style = type.label, color = colors.inkSecondary)
                            Text(
                                "${formats.portion(entry.item.grams)} · ${formats.integer(
                                    entry.item.nutrients
                                        .rounded()
                                        .kcal,
                                )} $kcalUnit",
                                style = type.label,
                                color = colors.inkSecondary,
                            )
                        }
                        if (editing) {
                            val original = remember { entry.item.grams }
                            ExactGramsField(
                                initialGrams = original,
                                pieceGrams = CountedFood.gramsFor(entry.item.foodKey),
                                label = stringResource(R.string.item_grams_input, entry.item.name),
                                onPreview = { onGrams(entry.id, it ?: original) },
                                onCommit = { editing = false },
                            )
                        } else {
                            Icon(
                                InkIcons.Edit,
                                stringResource(R.string.item_grams_input, entry.item.name),
                                Modifier.size(48.dp).pressScale { editing = true }.padding(15.dp),
                                tint = colors.inkSecondary,
                            )
                        }
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .pressScale(onClickLabel = stringResource(R.string.item_remove)) { onRemove(entry.id) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(InkIcons.Close, contentDescription = null, tint = colors.error, modifier = Modifier.size(16.dp))
                        }
                    }
                    if (editing) PlateReplacement(entry, timeline) { editing = false }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
                }
            }
            if (onRefine != null) {
                entries.mealBatches().forEach { batch ->
                    val estimate = batch.first().estimate ?: return@forEach
                    androidx.compose.runtime.key(estimate.id, batch.first().id) {
                        if (batch.size != entries.size) Text(estimate.title, style = type.sectionItalic, color = colors.ink)
                        RefineField(
                            estimate.markReady(batch.map { it.item }),
                            refining,
                            false,
                            { onRefine(estimate.id, it) },
                            Modifier.padding(top = 12.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InkButton(
                enabled = !refining,
                label = stringResource(R.string.quick_add_plate_clear),
                onClick = onClear,
                kind = InkButtonKind.SECONDARY,
                modifier = Modifier.weight(1f),
            )
            InkButton(
                label = stringResource(R.string.quick_add_plate_commit_short),
                enabled = !refining,
                onClick = onCommit,
                modifier = Modifier.weight(1.4f),
            )
        }
    }
}

@Composable
private fun PlateReplacement(entry: PlateEntry, timeline: PlateActions, onDone: () -> Unit) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val field =
        androidx.compose.foundation.text.input
            .rememberTextFieldState()
    val term = field.text.toString()
    var results by remember { mutableStateOf(emptyList<MealItem>()) }
    LaunchedEffect(term) {
        results = emptyList()
        if (term.length >= 2) {
            kotlinx.coroutines.delay(SEARCH_SETTLE_MS)
            results = timeline.plateAlternatives(term)
        }
    }
    BasicTextField(
        state = field,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = type.body.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.accent),
        modifier = Modifier.fillMaxWidth().background(colors.field, RoundedCornerShape(8.dp)).padding(12.dp),
        decorator = { inner ->
            if (term.isEmpty()) Text(stringResource(R.string.quick_add_replace), style = type.body, color = colors.inkSecondary)
            inner()
        },
    )
    results.forEach { candidate ->
        Text(
            candidate.name,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .pressScale {
                        timeline.onReplacePlateItem(entry.id, candidate)
                        onDone()
                    }.padding(vertical = 14.dp),
            color = colors.ink,
            style = type.body,
        )
    }
}

private fun FoodMemory.toMealItem(grams: Double): MealItem =
    MealItem(
        id = 0L,
        name = preferredName,
        grams = grams,
        per100g = per100g,
        weightState = weightState,
        source = NutritionSource.OFF,
        foodKey = dietKey,
        micronutrientsPer100g = micronutrientsPer100g,
    )
