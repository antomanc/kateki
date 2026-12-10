package dev.antomanc.kateki.ui.diary

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.PlannedBarcodeProduct
import dev.antomanc.kateki.core.model.remaining
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.ListeningButton
import dev.antomanc.kateki.ui.components.MealPhoto
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.ShimmerBlock
import dev.antomanc.kateki.ui.components.StarFilled
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.components.rememberSyncedTextFieldState
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.shared.DigitsField
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.roundToInt

/** The sheet's title on one line, and close. */
@Composable
internal fun PlannerHeader(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Row(modifier.padding(start = PlannerGutter, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.planner_title),
            style = KatekiTheme.type.titleItalic,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        IconAction(InkIcons.Close, stringResource(R.string.sheet_close), onClose, tint = colors.inkSecondary)
    }
}

/**
 * Free, the rest of today, or numbers of one's own, with what the choice means on one quiet line;
 * "Ricomincia" at the switch's end once the draft holds something to start over from.
 */
@Composable
internal fun PlannerTarget(
    summary: DaySummary,
    planner: DayOverlay.MealPlanner,
    actions: PlannerActions,
    modifier: Modifier = Modifier,
    isToday: Boolean = true,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val mode = planner.draft.target.mode
    val segments =
        persistentListOf(
            Segment(stringResource(R.string.planner_mode_free)),
            Segment(stringResource(R.string.planner_mode_remaining)),
            Segment(stringResource(R.string.planner_mode_custom)),
        )
    Column(modifier.fillMaxWidth()) {
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            SegmentedSwitch(
                segments = segments,
                selectedIndex = mode.ordinal,
                onSelect = { actions.onPlannerTargetModeChange(MealPlanTargetMode.entries[it]) },
                showCheck = false,
                enabled = !planner.isPlanning,
                modifier = Modifier.testTag("planner_target"),
            )
            if (planner.canReset) {
                InkButton(
                    stringResource(R.string.planner_reset),
                    actions::onPlannerReset,
                    kind = InkButtonKind.TEXT,
                    modifier = Modifier.testTag("planner_reset"),
                )
            }
        }
        val fieldsModifier = Modifier.padding(top = 10.dp)
        val letters = macroLetters()
        val left = summary.remainingKcal
        val line =
            when {
                mode == MealPlanTargetMode.CUSTOM -> {
                    null
                }

                left <= 0 -> {
                    buildAnnotatedString { append(stringResource(R.string.planner_day_full)) }
                }

                mode == MealPlanTargetMode.FREE -> {
                    val lineRes = if (isToday) R.string.planner_free_line else R.string.planner_free_line_day
                    buildAnnotatedString { append(stringResource(lineRes, formats.integer(left))) }
                }

                else -> {
                    buildAnnotatedString {
                        append(stringResource(R.string.planner_remaining_line, formats.integer(left)))
                        appendMacrosUnbroken(summary.remaining, letters)
                    }
                }
            }
        if (line != null) {
            Text(line, style = type.label, color = colors.inkSecondary, modifier = fieldsModifier)
        } else {
            CustomTargetFields(planner, actions, fieldsModifier)
        }
    }
}

/** Kcal and the three macros as typed; a field left empty asks nothing of its number. */
@Composable
private fun CustomTargetFields(
    planner: DayOverlay.MealPlanner,
    actions: PlannerActions,
    modifier: Modifier = Modifier,
) {
    val letters = macroLetters()
    val names =
        listOf(
            stringResource(R.string.macro_protein_name),
            stringResource(R.string.macro_carbs_name),
            stringResource(R.string.macro_fat_name),
        )
    val macros =
        listOf(
            Triple(PlannerTargetField.PROTEIN, planner.customProtein, 0),
            Triple(PlannerTargetField.CARBS, planner.customCarbs, 1),
            Triple(PlannerTargetField.FAT, planner.customFat, 2),
        )
    val enabled = !planner.isPlanning
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TargetNumber(
            label = stringResource(R.string.kcal_unit),
            tone = KatekiTheme.colors.inkSecondary,
            text = planner.customKcal,
            description = stringResource(R.string.planner_custom_kcal),
            enabled = enabled,
            imeAction = ImeAction.Next,
            onTextChange = { actions.onPlannerCustomFieldChange(PlannerTargetField.KCAL, it) },
            modifier = Modifier.weight(KCAL_WEIGHT).testTag("planner_custom_kcal"),
        )
        macros.forEach { (field, text, index) ->
            TargetNumber(
                label = letters[index].first,
                tone = letters[index].second,
                text = text,
                description = stringResource(R.string.planner_custom_macro, names[index]),
                enabled = enabled,
                imeAction = if (index == macros.lastIndex) ImeAction.Done else ImeAction.Next,
                onTextChange = { actions.onPlannerCustomFieldChange(field, it) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private const val KCAL_WEIGHT = 1.3f

@Composable
private fun TargetNumber(
    label: String,
    tone: Color,
    text: String,
    description: String,
    enabled: Boolean,
    imeAction: ImeAction,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(label, style = KatekiTheme.type.labelMedium, color = tone, modifier = Modifier.padding(start = 10.dp, bottom = 4.dp))
        DigitsField(
            text = text,
            onTextChange = onTextChange,
            enabled = enabled,
            horizontalPadding = 10.dp,
            imeAction = imeAction,
            modifier = Modifier.semantics { contentDescription = description },
        )
    }
}

/** The target moved under a plan made for the old one: it stays until the person asks to recalculate. */
@Composable
internal fun StaleTarget(
    onRecalculate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.planner_stale),
            style = KatekiTheme.type.small,
            color = KatekiTheme.colors.inkSecondary,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        InkButton(
            stringResource(R.string.planner_recalculate),
            onRecalculate,
            kind = InkButtonKind.SECONDARY,
            modifier = Modifier.testTag("planner_recalculate"),
        )
    }
}

/** A turn with the AI (a still shimmer under reduced motion), or why the last one failed. */
@Composable
internal fun PlannerStatusLine(
    status: MealPlannerStatus,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    when (status) {
        MealPlannerStatus.Idle -> {}

        MealPlannerStatus.Planning -> {
            Column(modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag("planner_planning")) {
                Text(stringResource(R.string.planner_planning), style = type.small, color = colors.inkSecondary)
                ShimmerBlock(Modifier.padding(top = 10.dp).fillMaxWidth(SHIMMER_LONG).height(8.dp))
                ShimmerBlock(Modifier.padding(top = 8.dp).fillMaxWidth(SHIMMER_SHORT).height(8.dp))
            }
        }

        is MealPlannerStatus.Error -> {
            val fixInSettings = status.reason == EstimationErrorReason.NOT_CONFIGURED || status.reason == EstimationErrorReason.AUTH
            Row(
                modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag("planner_error"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(plannerErrorText(status.reason), style = type.small, color = colors.error, modifier = Modifier.weight(1f))
                if (fixInSettings) {
                    InkButton(stringResource(R.string.toast_open_settings), onOpenSettings, kind = InkButtonKind.TEXT)
                }
            }
        }
    }
}

private const val SHIMMER_LONG = 0.72f
private const val SHIMMER_SHORT = 0.46f

@Composable
private fun plannerErrorText(reason: EstimationErrorReason): String =
    stringResource(
        when (reason) {
            EstimationErrorReason.NOT_CONFIGURED -> R.string.planner_error_not_configured
            EstimationErrorReason.AUTH -> R.string.error_auth
            EstimationErrorReason.RATE_LIMIT -> R.string.error_rate_limit
            EstimationErrorReason.OFFLINE -> R.string.planner_error_offline
            EstimationErrorReason.TIMEOUT -> R.string.planner_error_timeout
            EstimationErrorReason.PROVIDER -> R.string.planner_error_provider
            EstimationErrorReason.UNREADABLE -> R.string.planner_error_unreadable
        },
    )

/** Packs scanned for the next turn: each can be locked at its serving or let go. */
@Composable
internal fun ScannedProducts(
    planner: DayOverlay.MealPlanner,
    actions: PlannerActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Column(modifier.fillMaxWidth()) {
        planner.draft.scannedProducts.forEach { product ->
            Box(
                Modifier
                    .padding(horizontal = PlannerGutter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.hairline),
            )
            ScannedRow(product, enabled = !planner.isPlanning, actions)
        }
    }
}

@Composable
private fun ScannedRow(
    product: PlannedBarcodeProduct,
    enabled: Boolean,
    actions: PlannerActions,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val item = product.item
    val meta =
        listOf(
            "${formats.integer(item.grams.roundToInt())} ${stringResource(R.string.unit_g)}",
            "${formats.integer(item.nutrients.kcal.roundToInt())} ${stringResource(R.string.kcal_unit)}",
            item.source.badge(),
        ).joinToString(" · ")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = PlannerGutter, end = PlannerGutter - 12.dp)
            .testTag("planner_scanned_${product.barcode}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(item.name, style = type.body, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(meta, style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(top = 3.dp))
        }
        PinToggle(IngredientPin(product.pinned) { actions.onPlannerToggleScannedPin(product.barcode) }, item.name, enabled)
        IconAction(
            InkIcons.Close,
            stringResource(R.string.planner_remove_product, item.name),
            { actions.onPlannerRemoveScannedProduct(product.barcode) },
            tint = colors.inkSecondary,
            enabled = enabled,
        )
    }
}

/** Keep the plan among the usuals (the star fills in the accent once kept), and the one decision: log it. */
@Composable
internal fun PlannerFinalActions(
    isSaved: Boolean,
    enabled: Boolean,
    onSave: () -> Unit,
    onLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val description = stringResource(if (isSaved) R.string.sheet_saved_preset else R.string.sheet_save_preset)
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Row(
                Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .pressScale(enabled = enabled && !isSaved, onClickLabel = description, onClick = onSave)
                    .semantics(mergeDescendants = true) { contentDescription = description }
                    .padding(horizontal = 8.dp)
                    .testTag("planner_save"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (isSaved) InkIcons.StarFilled else InkIcons.Star,
                    contentDescription = null,
                    tint = if (isSaved) colors.accent else colors.ink,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.sheet_action_preset),
                    style = KatekiTheme.type.small,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        InkButton(stringResource(R.string.planner_log), onLog, enabled = enabled, modifier = Modifier.testTag("planner_log"))
    }
}

/**
 * The turn being written: a photo for this turn only, words typed or dictated, the camera for a
 * photo or a barcode, and send. Asks for the microphone and camera permissions as the dock does.
 */
@Composable
internal fun PlannerComposer(
    planner: DayOverlay.MealPlanner,
    listening: Boolean,
    actions: DayActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val plan = actions.planner
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val planning = planner.isPlanning
    val microphone =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) plan.onPlannerDictate() else actions.onDictationDenied()
        }
    val cameraPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) plan.onPlannerOpenCamera() else actions.onCameraDenied()
        }
    val dictate = {
        val allowed = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (allowed || listening) plan.onPlannerDictate() else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }
    val openCamera = {
        focusManager.clearFocus()
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            plan.onPlannerOpenCamera()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }
    val send = {
        plan.onPlannerSubmit()
        focusManager.clearFocus()
    }
    val placeholder =
        when {
            listening -> stringResource(R.string.dock_listening)
            planner.draft.proposal == null -> stringResource(R.string.planner_placeholder)
            else -> stringResource(R.string.planner_placeholder_refine)
        }
    val photo = planner.photoUri
    // A pill while it holds one line; longer lists grow it to three, the buttons staying at the foot.
    val shape = RoundedCornerShape(26.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.field)
            .border(1.dp, colors.rule, shape)
            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
    ) {
        if (photo != null) {
            val remove = stringResource(R.string.dock_photo_remove)
            Row(Modifier.padding(top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(48.dp)
                        .pressScale(enabled = !planning, onClickLabel = remove, onClick = plan::onPlannerRemovePhoto)
                        .semantics { contentDescription = remove }
                        .testTag("planner_photo"),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box {
                        MealPhoto(photo, size = 40.dp)
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(2.dp)
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(colors.ink),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(InkIcons.Close, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(9.dp))
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            BasicTextField(
                state = rememberSyncedTextFieldState(planner.instruction, plan::onPlannerInstructionChange),
                enabled = !planning,
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = COMPOSER_MAX_LINES),
                textStyle = type.body.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                onKeyboardAction = { if (planner.canSubmit) send() },
                modifier = Modifier.weight(1f).semantics { contentDescription = placeholder }.testTag("planner_field"),
                decorator = { field ->
                    Box(Modifier.heightIn(min = 44.dp).padding(vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                        if (planner.instruction.isEmpty()) {
                            Text(placeholder, style = type.body, color = colors.placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        field()
                    }
                },
            )
            if (listening) {
                ListeningButton(stringResource(R.string.dock_stop_dictation), dictate, Modifier.size(44.dp))
            } else {
                IconAction(InkIcons.Mic, stringResource(R.string.dock_dictate), dictate, size = 44.dp, enabled = !planning)
                IconAction(InkIcons.Camera, stringResource(R.string.dock_camera), openCamera, size = 44.dp, enabled = !planning)
            }
            AnimatedVisibility(
                visible = planner.canSubmit && !listening,
                enter = fadeIn(Motion.settle()) + scaleIn(Motion.settle(), initialScale = 0.6f),
                exit = fadeOut(Motion.settle()) + scaleOut(Motion.settle(), targetScale = 0.6f),
            ) {
                val sendLabel = stringResource(R.string.planner_send)
                Box(
                    Modifier
                        .padding(start = 2.dp, top = 1.dp, bottom = 1.dp)
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(colors.ink)
                        .pressScale(onClickLabel = sendLabel, onClick = send)
                        .semantics { contentDescription = sendLabel }
                        .testTag("planner_send"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(InkIcons.ArrowUp, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

private const val COMPOSER_MAX_LINES = 3

/** A bare icon with a round touch target, as in the sheet headers and the dock. */
@Composable
private fun IconAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = KatekiTheme.colors.ink,
    size: Dp = 48.dp,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .pressScale(enabled = enabled, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (enabled) tint else tint.copy(alpha = DISABLED_ICON_ALPHA),
            modifier = Modifier.size(20.dp),
        )
    }
}

private const val DISABLED_ICON_ALPHA = 0.35f
