package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.ShimmerBlock
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion

/**
 * Two or more peer entries consumed together: mono header (`HH:MM–HH:MM › · P · C · F`) with the
 * serif block total right-aligned on the same edge as single rows, followed by equal-rank peer rows
 * bound by a 2 dp vertical left rule. Tapping the header opens the sitting sheet; tapping a peer
 * row opens that entry's own sheet.
 */
@Composable
fun MealSittingBlock(
    sitting: MealSitting,
    selectedSitting: Boolean,
    selectedMealId: Long?,
    showDivider: Boolean,
    onSittingClick: () -> Unit,
    onMealClick: (Long, Long?) -> Unit,
    prelogged: Boolean,
    onClarificationAnswer: (Long, Int) -> Unit,
    onDeleteMeal: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val ruleColor by animateColorAsState(
        if (selectedSitting) colors.accent else colors.rule,
        Motion.settle(),
        label = "sittingRule",
    )
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .drawBehind {
                if (showDivider) {
                    val inset = 10.dp.toPx()
                    drawLine(colors.hairline, Offset(inset, 0f), Offset(size.width - inset, 0f), 1.dp.toPx())
                }
            }.padding(top = 2.dp, bottom = 6.dp),
    ) {
        SittingHeaderRow(
            sitting = sitting,
            selected = selectedSitting && selectedMealId == null,
            onClick = onSittingClick,
        )
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, top = 2.dp, bottom = 2.dp)
                .drawBehind {
                    val stroke = 2.dp.toPx()
                    val vInset = 5.dp.toPx()
                    val height = (size.height - vInset * 2).coerceAtLeast(0f)
                    drawRoundRect(
                        color = ruleColor,
                        topLeft = Offset(0f, vInset),
                        size = Size(stroke, height),
                        cornerRadius = CornerRadius(stroke / 2f),
                    )
                }.padding(start = 10.dp),
        ) {
            sitting.meals.forEach { meal ->
                key(meal.id) {
                    MealRow(
                        peer = true,
                        showDivider = false,
                        prelogged = prelogged,
                        onEdit = { onMealClick(meal.id, it) },
                        meal = meal,
                        selected = meal.id == selectedMealId,
                        onClick = { onMealClick(meal.id, null) },
                        onClarificationAnswer = { option -> onClarificationAnswer(meal.id, option) },
                        onDelete = { onDeleteMeal(meal.id) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SittingHeaderRow(
    sitting: MealSitting,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val range = sittingTimeRange(sitting, formats)
    val openLabel = stringResource(R.string.sitting_open, range)
    val background by animateColorAsState(
        if (selected) colors.selectedRow else colors.selectedRow.copy(alpha = 0f),
        Motion.settle(),
        label = "sittingHead",
    )
    val letters =
        listOf(
            stringResource(R.string.macro_protein_letter) to colors.protein,
            stringResource(R.string.macro_carbs_letter) to colors.carbs,
            stringResource(R.string.macro_fat_letter) to colors.fat,
        )
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .pressScale(onClickLabel = openLabel, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .semantics(mergeDescendants = true) {}
            .testTag("sitting_header_${sitting.key}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    range,
                    style = type.label.copy(fontWeight = FontWeight.Medium),
                    color = colors.ink,
                    maxLines = 1,
                )
                Icon(
                    InkIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(13.dp),
                )
            }
            val macros =
                buildAnnotatedString {
                    appendMacros(sitting.totals, letters, leadingSeparator = false)
                }
            if (macros.isNotEmpty()) {
                Text(
                    macros,
                    style = type.label,
                    color = colors.inkSecondary,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.width(46.dp), contentAlignment = Alignment.CenterEnd) {
            if (sitting.readyMeals.isNotEmpty()) {
                OdometerNumber(sitting.totalKcalRounded, type.rowKcal, colors.ink)
            } else {
                ShimmerBlock(Modifier.size(width = 30.dp, height = 12.dp))
            }
        }
    }
}

internal fun sittingTimeRange(
    sitting: MealSitting,
    formats: Formats,
): String {
    val start = formats.time(sitting.startTime)
    val end = formats.time(sitting.endTime)
    return if (start == end) start else "$start–$end"
}
