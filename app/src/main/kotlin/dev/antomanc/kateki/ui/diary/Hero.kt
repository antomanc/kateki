package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.ui.components.BarSegment
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.InkProgressBar
import dev.antomanc.kateki.ui.components.MacroRow
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalDate
import kotlin.math.abs

/**
 * Frameless hero: what is left as one large numeral with its unit on the baseline, what was
 * eaten right-aligned above the ink bar, then the three macros.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Hero(
    summary: DaySummary,
    sittings: ImmutableList<MealSitting>,
    selectedSittingKey: String?,
    wide: Boolean,
    gutter: Dp,
    onSegmentClick: (MealSitting) -> Unit,
    modifier: Modifier = Modifier,
    onTargetClick: () -> Unit = {},
    /** Opens the macro closer; null (another day than today) leaves the macros untappable. */
    onMacrosClick: (() -> Unit)? = null,
    /** A one-time line under the macros saying they open the closer. */
    closerHint: Boolean = false,
    onDismissCloserHint: () -> Unit = {},
    /** What the planner's entry says; shown only with [onOpenPlanner] (today). */
    plannerEntry: PlannerEntry = PlannerEntry.New,
    prelogDate: LocalDate? = null,
    onOpenPlanner: (() -> Unit)? = null,
    /** Opens the weekly check-in ritual; shown as a compact pill beside the planner on check-in day. */
    onOpenCheckIn: (() -> Unit)? = null,
    /** Only Level 3 hard-floor notices appear in Diario; Levels 1–2 stay in Andamento. */
    level3Notice: (@Composable (Modifier) -> Unit)? = null,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val target = summary.targets.kcal
    val readySittings = remember(sittings) { sittings.filter { it.readyMeals.isNotEmpty() } }
    val segments =
        remember(readySittings, target) {
            readySittings
                .map { BarSegment(it.primaryId, if (target > 0) it.totalKcalRounded.toFloat() / target else 0f) }
                .toImmutableList()
        }
    val selectedSegmentId = readySittings.firstOrNull { it.key == selectedSittingKey }?.primaryId
    Column(modifier.fillMaxWidth().padding(start = gutter, end = gutter, top = 8.dp, bottom = if (wide) 12.dp else 4.dp)) {
        RemainingBudget(summary.remainingKcal, wide)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            // The target opens the plan; the row keeps a 48dp touch height around the small text,
            // which sits at its foot so it reads as the bar's legend rather than floating above it.
            Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .pressScale(onClickLabel = stringResource(R.string.hero_open_plan), onClick = onTargetClick)
                    .padding(bottom = 6.dp)
                    .testTag("hero_target"),
                verticalAlignment = Alignment.Bottom,
            ) {
                OdometerNumber(summary.consumed.kcal, type.labelMedium, colors.ink)
                Text(" ", style = type.label)
                Text(
                    stringResource(R.string.kcal_of_target, formats.integer(target)),
                    style = type.label,
                    color = colors.inkSecondary,
                    textDecoration = TextDecoration.Underline,
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        InkProgressBar(
            segments = segments,
            selectedMealId = selectedSegmentId,
            description = stringResource(R.string.bar_description, formats.integer(summary.consumed.kcal), formats.integer(target)),
            onSegmentClick = { primaryId ->
                readySittings.firstOrNull { it.primaryId == primaryId }?.let(onSegmentClick)
            },
        )
        // The macros open the closer; at rest only the one-time tip below says so.
        val openCloser = stringResource(R.string.hero_open_closer)
        MacroRow(
            consumed = summary.consumed,
            targets = summary.targets,
            labels = macroLabels(),
            modifier =
                Modifier
                    .heightIn(min = 48.dp)
                    .then(if (onMacrosClick != null) Modifier.pressScale(onClickLabel = openCloser, onClick = onMacrosClick) else Modifier)
                    .testTag("hero_macros"),
        )
        if (onMacrosClick != null) {
            AnimatedVisibility(
                closerHint,
                enter = fadeIn(Motion.settle()),
                exit =
                    fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
            ) {
                CloserHint(onOpen = onMacrosClick, onDismiss = onDismissCloserHint)
            }
        }
        if (onOpenCheckIn != null || onOpenPlanner != null) {
            val steps =
                remember(sittings, prelogDate) {
                    if (prelogDate != null && sittings.all { it.readyMeals.size == it.meals.size }) sittings.scaleSteps() else null
                }
            var weighing by rememberSaveable(prelogDate, steps) { mutableStateOf(false) }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (onOpenCheckIn != null) CheckInEntryPill(onOpenCheckIn)
                if (onOpenPlanner != null) PlannerEntryPill(plannerEntry, onOpenPlanner)
                if (!steps.isNullOrEmpty()) {
                    InkButton(
                        stringResource(if (weighing) R.string.sheet_close else R.string.prep_weigh),
                        { weighing = !weighing },
                        Modifier.testTag("scale_open"),
                        InkButtonKind.SECONDARY,
                    )
                }
                if (prelogDate != null) CopyPrepList(prelogDate, sittings)
            }
            if (weighing && !steps.isNullOrEmpty()) {
                key(prelogDate, steps) { ScaleWalkthrough(steps, onFinish = { weighing = false }) }
            }
        }
        level3Notice?.invoke(Modifier.padding(top = 8.dp))
    }
}

/** Compact check-in pill on today's hero, keeping meals above the fold at 360dp. */
@Composable
private fun CheckInEntryPill(
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val label = stringResource(R.string.diary_checkin_pill)
    Box(
        modifier
            .heightIn(min = 48.dp)
            .pressScale(role = Role.Button, onClick = onOpen)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .testTag("diary_checkin_pill"),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier
                .clip(CircleShape)
                .border(1.dp, colors.ink, CircleShape)
                .padding(start = 12.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = KatekiTheme.type.small, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "Programma pasto", or today's draft with its kcal: a quiet ruled pill, never the accent. */
@Composable
private fun PlannerEntryPill(
    entry: PlannerEntry,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val formats = rememberFormats()
    val label =
        when (entry) {
            PlannerEntry.New -> {
                stringResource(R.string.planner_entry_new)
            }

            is PlannerEntry.Draft -> {
                entry.kcal?.let { stringResource(R.string.planner_entry_draft_kcal, formats.integer(it)) }
                    ?: stringResource(R.string.planner_entry_draft)
            }
        }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .pressScale(role = Role.Button, onClick = onOpen)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .testTag("planner_entry"),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier
                .clip(CircleShape)
                .border(1.dp, colors.rule, CircleShape)
                .padding(start = 12.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(InkIcons.Plate, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = KatekiTheme.type.small, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "Tap the macros…": opens the closer itself, or goes away for good with its ×. */
@Composable
private fun CloserHint(
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val dismiss = stringResource(R.string.closer_hint_dismiss)
    Row(Modifier.fillMaxWidth().padding(top = 2.dp).testTag("closer_hint"), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.closer_hint),
            style = KatekiTheme.type.small,
            color = colors.inkSecondary,
            modifier =
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .pressScale(onClickLabel = stringResource(R.string.hero_open_closer), onClick = onOpen)
                    .wrapContentHeight(Alignment.CenterVertically),
        )
        Box(
            Modifier
                .size(48.dp)
                .pressScale(onClickLabel = dismiss, onClick = onDismiss)
                .semantics { contentDescription = dismiss }
                .testTag("closer_hint_dismiss"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(14.dp))
        }
    }
}

/**
 * The unit is anchored to the paper rather than the final digit. Measure both phrases up
 * front: going from 1,000 to 999 to 0 and over budget must never reflow the diary underneath.
 */
@Composable
internal fun RemainingBudget(
    remaining: Int,
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    val type = KatekiTheme.type
    val colors = KatekiTheme.colors
    val numeral = if (wide) type.displayWide else type.display
    val left = stringResource(R.string.kcal_left)
    val over = stringResource(R.string.kcal_over)
    val unit = if (remaining < 0) over else left
    val formats = rememberFormats()
    val measure = rememberTextMeasurer()
    val amount = abs(remaining)
    val sample = formats.integer(amount.coerceAtLeast(8888))
    val digits =
        remember(measure, numeral, sample.length) {
            sample.sumOf { measure.measure(it.toString(), numeral).size.width }
        }
    val suffix =
        remember(
            measure,
            left,
            over,
            type,
        ) { maxOf(measure.measure(left, type.small).size.width, measure.measure(over, type.small).size.width) }
    BoxWithConstraints(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        val density = LocalDensity.current
        val available = constraints.maxWidth
        val stack = digits + suffix + with(density) { 10.dp.roundToPx() } > available
        if (stack) {
            // At large text sizes the number gets the whole line, never a clipped last digit.
            val factor = minOf(1f, (available - sample.length).coerceAtLeast(1).toFloat() / digits.coerceAtLeast(1))
            val fitted = numeral.copy(fontSize = numeral.fontSize * factor, lineHeight = numeral.lineHeight * factor)
            Column {
                OdometerNumber(amount, fitted, colors.ink)
                Text(unit, style = type.small, color = colors.inkSecondary)
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                OdometerNumber(amount, numeral, colors.ink, Modifier.alignBy(LastBaseline))
                Text(unit, style = type.small, color = colors.inkSecondary, modifier = Modifier.alignBy(LastBaseline))
            }
        }
    }
}
