package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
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
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.MealPhoto
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.ShimmerBlock
import dev.antomanc.kateki.ui.components.SwipeToRemove
import dev.antomanc.kateki.ui.components.liftInk
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiColors
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.toImmutableList

/**
 * One meal, uncontained: title and kcal, then time and P·C·F in mono. A peer shares the sitting’s time and macros.
 * The trailing column shows kcal and grams. A clarification is one line below.
 */
@Composable
fun MealRow(
    meal: Meal,
    selected: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
    onClarificationAnswer: (Int) -> Unit,
    onDelete: () -> Unit,
    onEdit: (Long) -> Unit,
    prelogged: Boolean,
    modifier: Modifier = Modifier,
    peer: Boolean = false,
) {
    val colors = KatekiTheme.colors
    val background by animateColorAsState(
        if (selected) colors.selectedRow else colors.selectedRow.copy(alpha = 0f),
        if (LocalReducedMotion.current) snap() else Motion.settle(),
        label = "row",
    )
    var expanded by rememberSaveable(meal.id, prelogged) { mutableStateOf(prelogged) }
    SwipeToRemove(
        onRemove = onDelete,
        removeLabel = stringResource(R.string.meal_delete),
        surface = colors.canvas,
        modifier =
            modifier
                .padding(horizontal = if (peer) 0.dp else 12.dp)
                .drawBehind {
                    if (showDivider) {
                        val inset = 10.dp.toPx()
                        drawLine(colors.hairline, Offset(inset, 0f), Offset(size.width - inset, 0f), 1.dp.toPx())
                    }
                },
        trashEndPadding = 10.dp,
        revealInset = 6.dp,
    ) {
        MealRowContent(meal, peer, background, onClick, onClarificationAnswer, expanded, { expanded = !expanded }, onEdit)
    }
}

@Composable
private fun MealRowContent(
    meal: Meal,
    peer: Boolean,
    background: Color,
    onClick: () -> Unit,
    onClarificationAnswer: (Int) -> Unit,
    expanded: Boolean,
    onToggle: () -> Unit,
    onEdit: (Long) -> Unit,
) {
    val pending = meal.state is MealState.Pending
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    // A queued or failed meal with its input kept is estimated again on tap; the row says so to TalkBack.
    val retryable = (meal.state is MealState.Queued || meal.state is MealState.Failed) && meal.input != null
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .pressScale(
                enabled = !pending,
                onClickLabel = if (retryable) stringResource(R.string.ai_check_retry) else null,
                onClick = onClick,
            ).padding(start = if (peer) 2.dp else 10.dp, end = 10.dp)
            .padding(vertical = if (peer) 6.dp else 10.dp),
    ) {
        Row(
            Modifier.heightIn(min = 36.dp).liftInk(meal.state::class),
            verticalAlignment = if (peer) Alignment.CenterVertically else Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    meal.title.ifBlank { stringResource(R.string.meal_photo_title) },
                    style = type.rowTitle,
                    color = if (pending) colors.inkSecondary else colors.ink,
                    maxLines = if (peer) 2 else 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (peer) {
                    peerStatusLine(meal)?.let {
                        Text(it, style = type.label, color = if (meal.state is MealState.Failed) colors.error else colors.inkSecondary)
                    }
                } else {
                    Text(metaLine(meal, colors), style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(top = 4.dp))
                }
            }
            meal.photo?.let {
                Spacer(Modifier.width(10.dp))
                MealPhoto(it, modifier = Modifier.padding(top = if (peer) 0.dp else 2.dp))
            }
            Spacer(Modifier.width(10.dp))
            if (meal.state is MealState.Ready) {
                DiaryAmounts(meal, peer, expanded, onToggle, onEdit)
            } else {
                Box(Modifier.width(46.dp), contentAlignment = Alignment.TopEnd) {
                    if (pending) {
                        ShimmerBlock(Modifier.padding(top = 5.dp).size(width = 30.dp, height = 12.dp))
                    } else if (meal.state is MealState.Failed && retryable) {
                        Icon(
                            InkIcons.Retry,
                            contentDescription = null,
                            tint = colors.ink,
                            modifier = Modifier.padding(top = 3.dp).size(20.dp).testTag("meal_retry_mark"),
                        )
                    }
                }
            }
        }
        DiaryPortions(meal, expanded, onEdit)
        meal.clarification?.let { clarification ->
            val current = clarification.options.firstOrNull { it.isCurrent } ?: clarification.options.first()
            val proteinLetter = stringResource(R.string.macro_protein_letter)
            QuestionAndSwitch(Modifier.fillMaxWidth().padding(top = 9.dp)) {
                Text(clarification.question, style = type.small, color = colors.inkSecondary)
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

@Composable
private fun peerStatusLine(meal: Meal): String? =
    when (meal.state) {
        is MealState.Pending -> stringResource(R.string.meal_estimating)
        is MealState.Queued -> stringResource(R.string.meal_queued)
        is MealState.Failed -> shortErrorLabel(meal.errorReason)
        is MealState.Ready -> null
    }

@Composable
private fun metaLine(
    meal: Meal,
    colors: KatekiColors,
): AnnotatedString {
    val time = rememberFormats().time(meal.time)
    val estimating = stringResource(R.string.meal_estimating)
    val failed = shortErrorLabel(meal.errorReason)
    val queued = stringResource(R.string.meal_queued)
    val letters =
        listOf(
            stringResource(R.string.macro_protein_letter) to colors.protein,
            stringResource(R.string.macro_carbs_letter) to colors.carbs,
            stringResource(R.string.macro_fat_letter) to colors.fat,
        )
    return buildAnnotatedString {
        append(time)
        when (meal.state) {
            is MealState.Pending -> append(" · $estimating")
            is MealState.Queued -> append(" · $queued")
            is MealState.Failed -> append(" · $failed")
            is MealState.Ready -> appendMacros(meal.totals, letters)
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

/**
 * The clarification question beside its switch when both fit on one line; otherwise the question
 * takes the full width above and the switch sits under it on the right, so the question is never
 * cut short.
 */
@Composable
internal fun QuestionAndSwitch(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val (question, switch) = measurables
        val gap = QuestionGap.roundToPx()
        val switchPlaceable = switch.measure(constraints.copy(minWidth = 0))
        val oneLine = question.maxIntrinsicWidth(constraints.maxHeight) + gap + switchPlaceable.width <= constraints.maxWidth
        if (oneLine) {
            val questionPlaceable =
                question.measure(
                    constraints.copy(
                        minWidth = 0,
                        maxWidth =
                            constraints.maxWidth - gap - switchPlaceable.width,
                    ),
                )
            val height = maxOf(questionPlaceable.height, switchPlaceable.height)
            layout(constraints.maxWidth, height) {
                questionPlaceable.place(0, (height - questionPlaceable.height) / 2)
                switchPlaceable.place(constraints.maxWidth - switchPlaceable.width, (height - switchPlaceable.height) / 2)
            }
        } else {
            val questionPlaceable = question.measure(constraints.copy(minWidth = 0))
            val top = questionPlaceable.height + gap
            layout(constraints.maxWidth, top + switchPlaceable.height) {
                questionPlaceable.place(0, 0)
                switchPlaceable.place(constraints.maxWidth - switchPlaceable.width, top)
            }
        }
    }
}

private val QuestionGap = 8.dp
