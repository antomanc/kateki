package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.MealSittings
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.NutrientIntake
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.MealPhoto
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.StarFilled
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import java.time.LocalTime

private val SittingGutter = 22.dp

/**
 * Combined sheet for a multi-entry sitting: time range editor, total kcal and macros, expandable
 * combined nutrients, peer entries (tap to edit one entry, or detach it), and whole-sitting actions
 * (+ Add, Save as Preset, Copy/Move, Delete).
 */
@Composable
fun SittingSheetContent(
    sitting: MealSitting,
    now: LocalTime,
    detail: DayOverlay.SittingDetail,
    isSaved: Boolean,
    actions: DayActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val range = sittingTimeRange(sitting, formats)
    val totals = sitting.totals
    val allItems = remember(sitting.meals) { sitting.allItems }
    val intake = remember(allItems) { NutrientIntake.of(allItems) }
    val knownShare = remember(allItems) { NutrientIntake.knownShare(allItems) }
    val editingTime = detail.activePanel == SittingPanel.EditingTime

    Column(modifier.navigationBarsPadding()) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Row(Modifier.padding(start = SittingGutter, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.sitting_sheet_heading), style = type.title, color = colors.ink)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val editTimeLabel = stringResource(R.string.sitting_time_edit)
                        Box(
                            Modifier
                                .heightIn(min = 48.dp)
                                .pressScale(onClickLabel = editTimeLabel) {
                                    actions.sittings.onToggleSittingPanel(SittingPanel.EditingTime)
                                }.testTag("sitting_time_button"),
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
                                    range,
                                    style = type.label,
                                    color = if (editingTime) colors.accent else colors.ink,
                                )
                            }
                        }
                        val entriesText = pluralStringResource(R.plurals.sitting_entry_count, sitting.meals.size, sitting.meals.size)
                        val itemsText = pluralStringResource(R.plurals.ingredient_count, allItems.size, allItems.size)
                        Text(
                            " · $entriesText · $itemsText",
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
                        .pressScale(onClickLabel = close, onClick = actions::onDismissSheet)
                        .semantics { contentDescription = close },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(20.dp))
                }
            }
            AnimatedVisibility(
                visible = editingTime,
                enter = fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
                exit = fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
            ) {
                InlineTimeEditorPanel(
                    resetKey = "${sitting.key}:$editingTime",
                    initialTime = sitting.startTime,
                    now = now,
                    onApply = actions.sittings::onUpdateSittingTime,
                    onCancel = { actions.sittings.onToggleSittingPanel(SittingPanel.EditingTime) },
                    shiftedRangeFor = { MealSittings.shiftedRange(sitting, it) },
                    modifier = Modifier.padding(start = SittingGutter, end = SittingGutter, top = 4.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(
                    start = SittingGutter,
                    end = SittingGutter,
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
                expanded = detail.activePanel == SittingPanel.Nutrients,
                onToggle = { actions.sittings.onToggleSittingPanel(SittingPanel.Nutrients) },
                modifier = Modifier.padding(start = SittingGutter, end = SittingGutter, bottom = 10.dp),
            )
            Box(
                Modifier
                    .padding(horizontal = SittingGutter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.hairline),
            )
            sitting.meals.forEachIndexed { index, meal ->
                SittingEntryRow(
                    meal = meal,
                    showDivider = index > 0,
                    onOpen = { actions.onMealClick(meal.id) },
                    onDetach = { actions.sittings.onDetachMeal(meal.id) },
                )
            }
            Spacer(Modifier.height(12.dp))
            SittingActionsRow(
                isSaved = isSaved,
                hasReady = sitting.readyMeals.isNotEmpty(),
                onAdd = { actions.sittings.onAddToSitting(sitting.key) },
                onSave = actions.sittings::onSaveSittingAsPreset,
                onTransfer = actions.transfer::onOpenForSitting,
                onDelete = actions.sittings::onDeleteSitting,
                modifier = Modifier.padding(horizontal = SittingGutter - 6.dp),
            )
        }
    }
}

@Composable
private fun SittingEntryRow(
    meal: Meal,
    showDivider: Boolean,
    onOpen: () -> Unit,
    onDetach: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val pending = meal.state is MealState.Pending
    val detachLabel = stringResource(R.string.sitting_separate)
    Column(Modifier.fillMaxWidth()) {
        if (showDivider) {
            Box(
                Modifier
                    .padding(horizontal = SittingGutter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.hairline),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = SittingGutter, end = SittingGutter - 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .pressScale(enabled = !pending, onClick = onOpen)
                    .padding(vertical = 4.dp, horizontal = 2.dp)
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
            ) {
                meal.photo?.let {
                    MealPhoto(it, size = 32.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        meal.title.ifBlank { stringResource(R.string.meal_photo_title) },
                        style = type.rowTitle,
                        color = if (pending) colors.inkSecondary else colors.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta =
                        when (meal.state) {
                            is MealState.Ready -> {
                                formats.time(meal.time) + " · " +
                                    pluralStringResource(R.plurals.ingredient_count, meal.items.size, meal.items.size)
                            }

                            is MealState.Pending -> {
                                formats.time(meal.time) + " · " + stringResource(R.string.meal_estimating)
                            }

                            is MealState.Queued -> {
                                formats.time(meal.time) + " · " + stringResource(R.string.meal_queued)
                            }

                            is MealState.Failed -> {
                                formats.time(meal.time) + " · " + shortErrorLabel(meal.errorReason)
                            }
                        }
                    Text(meta, style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(top = 3.dp))
                }
            }
            if (meal.state is MealState.Ready) {
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    OdometerNumber(meal.totalKcalRounded, type.rowKcal, colors.ink)
                    if (meal.items.isNotEmpty()) {
                        Text("${formats.decimal(meal.items.sumOf { it.grams })} g", style = type.label, color = colors.inkSecondary)
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .height(48.dp)
                    .pressScale(onClickLabel = detachLabel, onClick = onDetach)
                    .testTag("sitting_detach_${meal.id}"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, colors.rule, RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                ) {
                    Text(detachLabel, style = type.label, color = colors.inkSecondary, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SittingActionsRow(
    isSaved: Boolean,
    hasReady: Boolean,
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
                .pressScale(onClickLabel = addLabel, onClick = onAdd)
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
        SittingActionButton(
            icon = if (isSaved) InkIcons.StarFilled else InkIcons.Star,
            label = stringResource(R.string.sheet_action_preset),
            description = stringResource(if (isSaved) R.string.sheet_saved_preset else R.string.sheet_save_preset),
            tint = if (isSaved) colors.accent else colors.ink,
            enabled = hasReady && !isSaved,
            onClick = onSave,
        )
        SittingActionButton(
            icon = InkIcons.Copy,
            label = stringResource(R.string.sheet_action_copy),
            description = stringResource(R.string.sheet_copy_move),
            tint = colors.ink,
            enabled = hasReady,
            onClick = onTransfer,
            modifier = Modifier.testTag("sitting_transfer_button"),
        )
        SittingActionButton(
            icon = InkIcons.Trash,
            label = null,
            description = stringResource(R.string.meal_delete),
            tint = colors.inkSecondary,
            enabled = true,
            onClick = onDelete,
        )
    }
}

@Composable
private fun SittingActionButton(
    icon: ImageVector,
    label: String?,
    description: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .pressScale(enabled = enabled, onClickLabel = description, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 6.dp)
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
