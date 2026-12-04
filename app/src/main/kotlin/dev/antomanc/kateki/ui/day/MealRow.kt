package dev.antomanc.kateki.ui.day

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.ui.components.MealPhoto
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.ShimmerBlock
import dev.antomanc.kateki.ui.components.SwipeToRemove
import dev.antomanc.kateki.ui.components.photoResource
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiColors
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.toImmutableList
import kotlin.math.roundToInt

/**
 * One meal, uncontained: title and kcal, then time and P·C·F in mono. The 36 dp photo slot is
 * always reserved so both edges of the list stay straight. A clarification is one line below.
 */
@Composable
fun MealRow(
    meal: Meal,
    selected: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
    onClarificationAnswer: (Int) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val background by animateColorAsState(
        if (selected) colors.selectedRow else colors.selectedRow.copy(alpha = 0f),
        Motion.settle(),
        label = "row",
    )
    val pending = meal.status == MealStatus.PENDING
    SwipeToRemove(
        onRemove = onDelete,
        removeLabel = stringResource(R.string.meal_delete),
        surface = colors.canvas,
        modifier =
            modifier
                .padding(horizontal = 12.dp)
                .drawBehind {
                    if (showDivider) {
                        val inset = 10.dp.toPx()
                        drawLine(colors.hairline, Offset(inset, 0f), Offset(size.width - inset, 0f), 1.dp.toPx())
                    }
                },
        trashEndPadding = 10.dp,
        revealInset = 6.dp,
    ) {
        MealRowContent(meal, pending, background, onClick, onClarificationAnswer)
    }
}

@Composable
private fun MealRowContent(
    meal: Meal,
    pending: Boolean,
    background: Color,
    onClick: () -> Unit,
    onClarificationAnswer: (Int) -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .pressScale(enabled = !pending, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    meal.title,
                    style = type.rowTitle,
                    color = if (pending) colors.inkSecondary else colors.ink,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(metaLine(meal, colors), style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(top = 4.dp))
                if (meal.status == MealStatus.READY && meal.items.isNotEmpty()) {
                    Text(
                        ingredientLine(meal),
                        style = type.small,
                        color = colors.inkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.width(36.dp).padding(top = 2.dp)) {
                photoResource(meal.photo)?.let { MealPhoto(it) }
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.width(46.dp), contentAlignment = Alignment.TopEnd) {
                if (pending) {
                    ShimmerBlock(Modifier.padding(top = 5.dp).size(width = 30.dp, height = 12.dp))
                } else {
                    OdometerNumber(meal.totalKcalRounded, type.rowKcal, colors.ink)
                }
            }
        }
        meal.clarification?.let { clarification ->
            val current = clarification.options.firstOrNull { it.isCurrent } ?: clarification.options.first()
            val proteinLetter = stringResource(R.string.macro_protein_letter)
            Row(Modifier.fillMaxWidth().padding(top = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    clarification.question,
                    style = type.small,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                SegmentedSwitch(
                    segments =
                        clarification.options
                            .map {
                                Segment(
                                    it.label,
                                    clarificationHint(current, it, proteinLetter),
                                )
                            }.toImmutableList(),
                    selectedIndex = clarification.options.indexOf(current),
                    onSelect = onClarificationAnswer,
                )
            }
        }
    }
}

/**
 * What the estimate is made of, grams first: "50 g fiocchi d'avena · 200 g bevanda di soia".
 * Portions are where an estimate goes wrong, so they stay readable without opening the meal.
 */
private fun ingredientLine(meal: Meal): String =
    meal.items.joinToString(" · ") { item -> "${item.grams.roundToInt()}\u00A0g ${item.name.lowercaseFirst()}" }

@Composable
private fun metaLine(
    meal: Meal,
    colors: KatekiColors,
): AnnotatedString {
    val time = rememberFormats().time(meal.time)
    val estimating = stringResource(R.string.meal_estimating)
    val failed = stringResource(R.string.meal_failed)
    val letters =
        listOf(
            stringResource(R.string.macro_protein_letter) to colors.protein,
            stringResource(R.string.macro_carbs_letter) to colors.carbs,
            stringResource(R.string.macro_fat_letter) to colors.fat,
        )
    return buildAnnotatedString {
        append(time)
        when (meal.status) {
            MealStatus.PENDING -> append(" · $estimating")
            MealStatus.ERROR -> append(" · $failed")
            MealStatus.READY -> appendMacros(meal.totals, letters)
        }
    }
}

/** Appends " · 15 P · 42 C · 8 F", skipping macros that round to zero. */
fun AnnotatedString.Builder.appendMacros(
    totals: RoundedNutrients,
    letters: List<Pair<String, Color>>,
    leadingSeparator: Boolean = true,
) {
    var first = !leadingSeparator
    listOf(totals.protein, totals.carbs, totals.fat).zip(letters).forEach { (value, letter) ->
        if (value <= 0) return@forEach
        if (!first) append(" · ")
        first = false
        append("$value ")
        withStyle(SpanStyle(color = letter.second, fontWeight = FontWeight.Medium)) { append(letter.first) }
    }
}
