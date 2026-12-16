package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.QuickAddTelemetryMode
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.model.isLocalAddedFat
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.InkSheet
import dev.antomanc.kateki.ui.components.MealPhoto
import dev.antomanc.kateki.ui.components.SourceBadge
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.components.rememberSyncedTextFieldState
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.ImmutableList
import java.time.LocalTime
import kotlin.math.roundToInt

private val QaGutter = 18.dp
private val PortionPresets = listOf(50.0, 100.0, 150.0, 200.0, 250.0)

/**
 * The diary's single full-screen add workspace: unifies 0-token database search (with live
 * dual-layer macro telemetry and MacroFactor-style staging plate), AI free-form estimation,
 * voice, camera/barcode, Usuals, MacroCloser (`Rapido`), and AI Meal Planner (`Componi`).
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
    val focus = remember { FocusRequester() }
    var timePickerOpen by remember { mutableStateOf(false) }
    var plateReviewOpen by remember { mutableStateOf(false) }
    var expandedKey by remember(state.draft) { mutableStateOf<String?>(null) }
    var expandedGrams by remember(state.draft) { mutableDoubleStateOf(100.0) }

    val parsedQuery = remember(state.draft) { LocalFoodQuery.parse(state.draft) }
    val reading = rememberReading(state)
    val matchingPresets = remember(state.presets, state.draft) { filterPresets(state.presets, state.draft) }
    val matchingProducts =
        remember(state.products, parsedQuery) {
            val q = parsedQuery?.name ?: return@remember emptyList()
            state.products
                .filter { FoodMemory.isScannedKey(it.canonicalKey) && it.preferredName.contains(q, ignoreCase = true) }
                .take(4)
                .map { mem ->
                    MealItem(
                        id = 0L,
                        foodKey = mem.canonicalKey,
                        name = mem.preferredName,
                        grams = parsedQuery.grams,
                        per100g = mem.per100g,
                        weightState = mem.weightState,
                        source = NutritionSource.OFF,
                        isAddedFat = mem.per100g.isLocalAddedFat(mem.preferredName),
                        micronutrientsPer100g = mem.micronutrientsPer100g,
                    )
                }
        }

    // Live totals combining staged plate items + any currently expanded item preview.
    val previewTotals =
        remember(quickAdd.plate, expandedKey, expandedGrams, state.localResults, matchingProducts) {
            val baseItems = quickAdd.plate.map { it.item }
            val extra =
                expandedKey?.let { key ->
                    (state.localResults + matchingProducts)
                        .firstOrNull { "${it.foodKey}:${it.name}" == key }
                        ?.copy(grams = expandedGrams)
                }
            val all = if (extra != null) baseItems + extra else baseItems
            if (all.isEmpty()) {
                RoundedNutrients.ZERO
            } else {
                val n = all.fold(dev.antomanc.kateki.core.model.Nutrients.ZERO) { acc, item -> acc + item.nutrients }
                n.rounded()
            }
        }

    LaunchedEffect(quickAdd.focusInput) {
        if (quickAdd.focusInput) focus.requestFocus()
    }

    Box(modifier.fillMaxSize().background(colors.canvas).testTag("quick_add_screen")) {
        Column(Modifier.fillMaxSize()) {
            QuickAddHeader(
                dayLabel = dayTitle(state.date, state.today, formats),
                targetTime = quickAdd.targetTime,
                telemetryMode = state.settings.diaryDisplay.quickAddTelemetry,
                onBack = actions::onDismissSheet,
                onOpenTime = { timePickerOpen = true },
                onCycleTelemetry = actions.timeline::onCycleQuickAddTelemetry,
            )
            QuickAddTelemetryStrip(
                summary = state.summary,
                plateTotals = previewTotals,
                mode = state.settings.diaryDisplay.quickAddTelemetry,
            )
            QuickAddSearchHeader(
                draft = state.draft,
                photo = state.draftPhoto,
                listening = state.isDictating,
                parsedQuery = parsedQuery,
                stateFilter = quickAdd.stateFilter,
                focusRequester = focus,
                onDraftChange = actions::onDraftChange,
                onClearDraft = { actions.onDraftChange("") },
                onSubmitAi = actions::onSubmit,
                onDictate = onDictate,
                onCamera = onCamera,
                onRemovePhoto = actions::onRemovePhoto,
                onStateFilter = actions.timeline::onQuickAddStateFilter,
                onOpenCloser = actions::onOpenMacroCloser,
                onOpenPlanner = actions.planner::onOpenMealPlanner,
                showIdeasTabs = state.isTodayOrFuture,
            )

            val bottomPad = if (quickAdd.plate.isNotEmpty()) 88.dp else 20.dp
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = QaGutter, end = QaGutter, top = 8.dp, bottom = bottomPad),
            ) {
                if (reading is LocalDraft.Exact) {
                    item(key = "exact_reading") {
                        LocalReading(reading.totals, remaining = state.summary.remainingKcal - reading.totals.kcal)
                        Spacer(Modifier.height(8.dp))
                    }
                } else if (reading is LocalDraft.Choices) {
                    item(key = "exact_choices") {
                        LocalChoices(reading, actions::onDraftChange)
                        Spacer(Modifier.height(8.dp))
                    }
                }

                if (state.draft.isNotBlank()) {
                    item(key = "ai_banner") {
                        AiEstimateBanner(
                            query = state.draft.trim(),
                            onClick = actions::onSubmit,
                        )
                    }
                    if (matchingProducts.isNotEmpty()) {
                        item(key = "saved_hdr") {
                            SectionHeader(
                                title = stringResource(R.string.quick_add_saved_section),
                                trailing = matchingProducts.size.toString(),
                            )
                        }
                        itemsIndexed(matchingProducts, key = { idx, item -> "saved_${item.foodKey}_$idx" }) { _, item ->
                            val rowKey = "${item.foodKey}:${item.name}"
                            DatabaseFoodRow(
                                item = item,
                                targetTime = quickAdd.targetTime,
                                expanded = expandedKey == rowKey,
                                expandedGrams = expandedGrams,
                                onToggleExpand = {
                                    if (expandedKey == rowKey) {
                                        expandedKey = null
                                    } else {
                                        expandedKey = rowKey
                                        expandedGrams = item.grams
                                    }
                                },
                                onGramsChange = { expandedGrams = it },
                                onStage = { grams ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    expandedKey = null
                                    actions.timeline.onQuickAddStageItem(item.copy(grams = grams))
                                },
                                onLogSingle = { grams ->
                                    expandedKey = null
                                    actions.timeline.onQuickAddLogSingle(item.copy(grams = grams))
                                },
                            )
                        }
                    }
                    item(key = "db_hdr") {
                        SectionHeader(
                            title = stringResource(R.string.quick_add_db_section),
                            trailing = state.localResults.size.toString(),
                        )
                    }
                    if (state.localResults.isEmpty()) {
                        item(key = "db_empty") {
                            Text(
                                stringResource(R.string.quick_add_db_empty),
                                style = type.small,
                                color = colors.inkSecondary,
                                modifier = Modifier.padding(vertical = 18.dp),
                            )
                        }
                    } else {
                        itemsIndexed(state.localResults, key = { idx, item -> "db_${item.foodKey}_$idx" }) { index, item ->
                            val rowKey = "${item.foodKey}:${item.name}"
                            DatabaseFoodRow(
                                item = item,
                                targetTime = quickAdd.targetTime,
                                expanded = expandedKey == rowKey,
                                expandedGrams = expandedGrams,
                                onToggleExpand = {
                                    if (expandedKey == rowKey) {
                                        expandedKey = null
                                    } else {
                                        expandedKey = rowKey
                                        expandedGrams = item.grams
                                    }
                                },
                                onGramsChange = { expandedGrams = it },
                                onStage = { grams ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    expandedKey = null
                                    actions.timeline.onQuickAddStageItem(item.copy(grams = grams))
                                },
                                onLogSingle = { grams ->
                                    expandedKey = null
                                    actions.timeline.onQuickAddLogSingle(item.copy(grams = grams))
                                },
                                modifier = Modifier.testTag("local_result_$index"),
                            )
                        }
                    }
                } else {
                    if (matchingPresets.isNotEmpty()) {
                        item(key = "usuals_hdr") {
                            SectionHeader(
                                title = stringResource(R.string.usual_title),
                                trailing = matchingPresets.size.toString(),
                            )
                        }
                        items(matchingPresets, key = { "preset_${it.id}" }) { preset ->
                            QuickAddPresetRow(
                                preset = preset,
                                onClick = { actions.onQuickAdd(preset.id) },
                            )
                        }
                    }
                    item(key = "quick_examples") {
                        Spacer(Modifier.height(10.dp))
                        SectionHeader(title = stringResource(R.string.quick_add_quick_searches), trailing = null)
                        val examples = stringResource(R.string.quick_add_category_chips).split('|')
                        FlowRow(
                            Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            examples.forEach { sample ->
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.dp, colors.rule, RoundedCornerShape(8.dp))
                                        .pressScale(onClick = { actions.onDraftChange(sample) })
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(sample, style = type.label, color = colors.inkSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }

        val still = LocalReducedMotion.current
        AnimatedVisibility(
            visible = quickAdd.plate.isNotEmpty(),
            enter = if (still) EnterTransition.None else fadeIn(Motion.settle()) + slideInVertically(Motion.settle()) { it / 2 },
            exit = if (still) ExitTransition.None else fadeOut(Motion.settle()) + slideOutVertically(Motion.settle()) { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        ) {
            PlateStagingBar(
                entries = quickAdd.plate,
                targetTime = quickAdd.targetTime,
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
                targetTime = quickAdd.targetTime,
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
            )
        }
    }
}

@Composable
private fun QuickAddHeader(
    dayLabel: String,
    targetTime: LocalTime,
    telemetryMode: QuickAddTelemetryMode,
    onBack: () -> Unit,
    onOpenTime: () -> Unit,
    onCycleTelemetry: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val modeLabel =
        stringResource(
            when (telemetryMode) {
                QuickAddTelemetryMode.BOTH -> R.string.quick_add_telemetry_both
                QuickAddTelemetryMode.REMAINING -> R.string.quick_add_telemetry_remaining
                QuickAddTelemetryMode.MEAL_ONLY -> R.string.quick_add_telemetry_meal
            },
        )
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 12.dp, top = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .pressScale(onClickLabel = stringResource(R.string.sheet_close), onClick = onBack)
                    .testTag("quick_add_back"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.ArrowLeft, contentDescription = null, tint = colors.ink, modifier = Modifier.size(20.dp))
            }
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(colors.sheet)
                    .border(1.dp, colors.rule, CircleShape)
                    .pressScale(onClick = onOpenTime)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("quick_add_time_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(InkIcons.Clock, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(13.dp))
                Text("$dayLabel · ${formats.time(targetTime)}", style = type.labelMedium, color = colors.ink, maxLines = 1)
                Icon(InkIcons.ChevronDown, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(12.dp))
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .clip(CircleShape)
                    .border(1.dp, colors.rule, CircleShape)
                    .pressScale(onClick = onCycleTelemetry)
                    .padding(horizontal = 9.dp, vertical = 5.dp)
                    .testTag("quick_add_telemetry_toggle"),
            ) {
                Text(modeLabel, style = type.badge, color = colors.inkSecondary, maxLines = 1)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
    }
}

@Composable
private fun QuickAddSearchHeader(
    draft: String,
    photo: String?,
    listening: Boolean,
    parsedQuery: LocalFoodQuery?,
    stateFilter: WeightState?,
    focusRequester: FocusRequester,
    onDraftChange: (String) -> Unit,
    onClearDraft: () -> Unit,
    onSubmitAi: () -> Unit,
    onDictate: () -> Unit,
    onCamera: () -> Unit,
    onRemovePhoto: () -> Unit,
    onStateFilter: (WeightState?) -> Unit,
    onOpenCloser: () -> Unit,
    onOpenPlanner: () -> Unit,
    showIdeasTabs: Boolean,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val fieldState = rememberSyncedTextFieldState(draft, onDraftChange)

    Column(Modifier.fillMaxWidth()) {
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
                            .size(36.dp)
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
                    .heightIn(min = 46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.field)
                    .border(1.dp, if (listening) colors.accent else colors.rule, RoundedCornerShape(14.dp))
                    .padding(start = 12.dp, end = 6.dp),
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
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        onKeyboardAction = { onSubmitAi() },
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).testTag("quick_add_input"),
                    )
                }
                if (draft.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .pressScale(onClick = onClearDraft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(15.dp))
                    }
                } else {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .pressScale(onClickLabel = stringResource(R.string.dock_dictate), onClick = onDictate),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            InkIcons.Mic,
                            contentDescription = null,
                            tint = if (listening) colors.accent else colors.inkSecondary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .pressScale(onClickLabel = stringResource(R.string.dock_camera), onClick = onCamera),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(InkIcons.Camera, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(17.dp))
                    }
                }
                if (draft.isNotBlank() || photo != null) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(colors.primaryButton)
                            .pressScale(onClickLabel = stringResource(R.string.dock_send), onClick = onSubmitAi)
                            .testTag("quick_add_send"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(InkIcons.ArrowUp, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(16.dp))
                    }
                }
            }

            if (parsedQuery != null) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        FilterChip(
                            label = stringResource(R.string.quick_add_filter_all),
                            selected = stateFilter == null,
                            onClick = { onStateFilter(null) },
                        )
                        FilterChip(
                            label = stringResource(R.string.state_cooked),
                            selected = stateFilter == WeightState.COOKED,
                            onClick = { onStateFilter(WeightState.COOKED) },
                        )
                        FilterChip(
                            label = stringResource(R.string.state_raw),
                            selected = stateFilter == WeightState.RAW,
                            onClick = { onStateFilter(WeightState.RAW) },
                        )
                    }
                    Text(
                        stringResource(R.string.quick_add_portion_label, formats.portion(parsedQuery.grams)),
                        style = type.labelMedium,
                        color = colors.accent,
                    )
                }
            } else if (showIdeasTabs) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickModePill(
                        icon = InkIcons.Star,
                        label = stringResource(R.string.quick_add_tab_usuals),
                        selected = true,
                        onClick = {},
                        modifier = Modifier.weight(1f),
                    )
                    QuickModePill(
                        icon = InkIcons.Bolt,
                        label = stringResource(R.string.ideas_tab_quick),
                        selected = false,
                        onClick = onOpenCloser,
                        modifier = Modifier.weight(1f),
                    )
                    QuickModePill(
                        icon = InkIcons.Sparkles,
                        label = stringResource(R.string.ideas_tab_compose),
                        selected = false,
                        onClick = onOpenPlanner,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
    }
}

@Composable
private fun FilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    Box(
        Modifier
            .clip(CircleShape)
            .background(if (selected) colors.fill else Color.Transparent)
            .border(1.dp, if (selected) colors.accent else colors.rule, CircleShape)
            .pressScale(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(label, style = KatekiTheme.type.label, color = if (selected) colors.ink else colors.inkSecondary)
    }
}

@Composable
private fun QuickModePill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Row(
        modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) colors.fill else Color.Transparent)
            .border(1.dp, if (selected) colors.ink else colors.rule, RoundedCornerShape(9.dp))
            .pressScale(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) colors.ink else colors.inkSecondary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, style = KatekiTheme.type.smallMedium, color = if (selected) colors.ink else colors.inkSecondary, maxLines = 1)
    }
}

@Composable
private fun AiEstimateBanner(
    query: String,
    onClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.sheet)
            .border(1.dp, colors.rule, RoundedCornerShape(12.dp))
            .pressScale(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("quick_add_ai_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(InkIcons.Sparkles, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.quick_add_ai_estimate, query),
                style = type.smallMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(stringResource(R.string.quick_add_ai_hint), style = type.label, color = colors.inkSecondary)
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    trailing: String?,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title.uppercase(), style = type.badge, color = colors.inkSecondary)
        if (trailing != null) Text(trailing, style = type.badge, color = colors.inkSecondary)
    }
}

@Composable
private fun DatabaseFoodRow(
    item: MealItem,
    targetTime: LocalTime,
    expanded: Boolean,
    expandedGrams: Double,
    onToggleExpand: () -> Unit,
    onGramsChange: (Double) -> Unit,
    onStage: (Double) -> Unit,
    onLogSingle: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val letters = macroLetters()
    val rounded = item.nutrients.rounded()
    val stateText = item.weightState.badge()?.lowercase()

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .pressScale(onClick = onToggleExpand)
                .padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        item.name,
                        style = type.presetTitle,
                        color = colors.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    SourceBadge(item.source.badge())
                }
                val macroLine =
                    buildAnnotatedString {
                        if (stateText != null) append("$stateText · ")
                        appendMacros(rounded, letters, leadingSeparator = false)
                    }
                Text(
                    macroLine,
                    style = type.label,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(colors.sheet)
                    .border(1.dp, colors.rule, RoundedCornerShape(7.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(formats.portion(item.grams), style = type.label, color = colors.ink)
            }
            Text(
                formats.integer(rounded.kcal),
                style = type.itemKcal,
                color = colors.ink,
                modifier = Modifier.width(36.dp),
            )
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.sheet)
                    .border(1.dp, colors.rule, CircleShape)
                    .pressScale(onClickLabel = stringResource(R.string.quick_add_add_to_plate)) { onStage(item.grams) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.Plus, contentDescription = null, tint = colors.ink, modifier = Modifier.size(16.dp))
            }
        }

        val still = LocalReducedMotion.current
        var presetSeq by remember { mutableIntStateOf(0) }
        AnimatedVisibility(
            visible = expanded,
            enter = if (still) EnterTransition.None else fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
            exit = if (still) ExitTransition.None else fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.sheet)
                    .border(1.dp, colors.rule, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val previewRounded = item.copy(grams = expandedGrams).nutrients.rounded()
                    Text(
                        "${formats.integer(previewRounded.kcal)} ${stringResource(R.string.kcal_unit)}",
                        style = type.rowKcal,
                        color = colors.ink,
                    )
                    key(presetSeq) {
                        ExactGramsField(
                            initialGrams = expandedGrams,
                            label = stringResource(R.string.item_grams_input, item.name),
                            onPreview = { onGramsChange(it ?: item.grams) },
                            onCommit = { onStage(expandedGrams) },
                        )
                    }
                }
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PortionPresets.forEach { presetGrams ->
                        val active = expandedGrams.roundToInt() == presetGrams.roundToInt()
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) colors.fill else Color.Transparent)
                                .border(1.dp, if (active) colors.accent else colors.rule, RoundedCornerShape(8.dp))
                                .pressScale(
                                    onClick = {
                                        onGramsChange(presetGrams)
                                        presetSeq++
                                    },
                                ).padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Text(formats.portion(presetGrams), style = type.label, color = if (active) colors.ink else colors.inkSecondary)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InkButton(
                        label = stringResource(R.string.quick_add_add_to_plate),
                        onClick = { onStage(expandedGrams) },
                        kind = InkButtonKind.SECONDARY,
                        modifier = Modifier.weight(1f),
                    )
                    InkButton(
                        label = stringResource(R.string.quick_add_log_now),
                        onClick = { onLogSingle(expandedGrams) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
    }
}

@Composable
private fun QuickAddPresetRow(
    preset: Preset,
    onClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val letters = macroLetters()
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .pressScale(onClickLabel = stringResource(R.string.usual_add, preset.name), onClick = onClick)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(preset.name, style = type.presetTitle, color = colors.ink)
                val macros = buildAnnotatedString { appendMacros(preset.totals, letters, leadingSeparator = false) }
                if (macros.isNotEmpty()) {
                    Text(macros, style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Text(formats.integer(preset.totals.kcal), style = type.itemKcal, color = colors.ink)
            Box(
                Modifier.size(32.dp).clip(CircleShape).border(1.dp, colors.rule, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.Plus, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
    }
}

@Composable
private fun PlateStagingBar(
    entries: ImmutableList<PlateEntry>,
    targetTime: LocalTime,
    onReview: () -> Unit,
    onCommit: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val letters = macroLetters()
    val kcalUnit = stringResource(R.string.kcal_unit)
    val totals =
        remember(entries) {
            entries.fold(dev.antomanc.kateki.core.model.Nutrients.ZERO) { acc, e -> acc + e.item.nutrients }.rounded()
        }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.sheet)
            .border(1.dp, colors.rule, RoundedCornerShape(16.dp))
            .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
            .testTag("quick_add_plate_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f).pressScale(onClick = onReview)) {
            Text(
                stringResource(R.string.quick_add_plate_title, entries.size) + " ›",
                style = type.smallMedium,
                color = colors.ink,
            )
            val summaryText =
                buildAnnotatedString {
                    append("${formats.integer(totals.kcal)} $kcalUnit")
                    appendMacros(totals, letters, leadingSeparator = true)
                }
            Text(
                summaryText,
                style = type.label,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        InkButton(
            label = stringResource(R.string.quick_add_plate_commit, formats.time(targetTime)),
            onClick = onCommit,
            modifier = Modifier.testTag("quick_add_plate_commit"),
        )
    }
}

@Composable
private fun PlateReviewSheetContent(
    entries: ImmutableList<PlateEntry>,
    targetTime: LocalTime,
    onRemove: (Long) -> Unit,
    onClear: () -> Unit,
    onCommit: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 18.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.quick_add_plate_title, entries.size),
                style = type.sectionItalic,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier.size(44.dp).clip(CircleShape).pressScale(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
            }
        }
        val kcalUnit = stringResource(R.string.kcal_unit)
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            entries.forEach { entry ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(entry.item.name, style = type.body, color = colors.ink)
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
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .pressScale(onClickLabel = stringResource(R.string.item_remove)) { onRemove(entry.id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(InkIcons.Close, contentDescription = null, tint = colors.error, modifier = Modifier.size(16.dp))
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InkButton(
                label = stringResource(R.string.quick_add_plate_clear),
                onClick = onClear,
                kind = InkButtonKind.SECONDARY,
                modifier = Modifier.weight(1f),
            )
            InkButton(
                label = stringResource(R.string.quick_add_plate_commit, formats.time(targetTime)),
                onClick = onCommit,
                modifier = Modifier.weight(1.4f),
            )
        }
    }
}
