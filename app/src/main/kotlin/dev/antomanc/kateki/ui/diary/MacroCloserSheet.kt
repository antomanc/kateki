package dev.antomanc.kateki.ui.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.CloserPortion
import dev.antomanc.kateki.core.model.CloserSource
import dev.antomanc.kateki.core.model.CloserSuggestion
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.MacroCloser
import dev.antomanc.kateki.core.model.MacroFocus
import dev.antomanc.kateki.core.model.MacroGap
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

private val Gutter = 22.dp

/**
 * The macro closer: what is left of the day on one quiet line, the macro to close, and a
 * hairline-separated list of portions that close it, each logged with one tap.
 */
@Composable
fun MacroCloserSheetContent(
    summary: DaySummary,
    closer: DayOverlay.MacroCloser,
    actions: DayActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val letters = macroLetters().toImmutableList()
    val gap = MacroGap.of(summary)
    val focusNames =
        persistentListOf(
            stringResource(R.string.macro_protein_name),
            stringResource(R.string.macro_carbs_name),
            stringResource(R.string.macro_fat_name),
        )

    Column(modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
        Row(Modifier.padding(start = Gutter, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.closer_title), style = type.titleItalic, color = colors.ink, modifier = Modifier.weight(1f))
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
        Text(
            buildAnnotatedString {
                append(stringResource(R.string.closer_remaining, formats.integer(gap.kcal.coerceAtLeast(0))))
                appendMacros(RoundedNutrients(gap.kcal, gap.protein, gap.carbs, gap.fat), letters)
            },
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.padding(horizontal = Gutter),
        )
        SegmentedSwitch(
            segments = focusNames.map { Segment(it) }.toImmutableList(),
            selectedIndex = closer.focus.ordinal,
            onSelect = { actions.onMacroCloserFocusChange(MacroFocus.entries[it]) },
            showCheck = false,
            modifier = Modifier.padding(start = Gutter, end = Gutter, top = 14.dp, bottom = 8.dp),
        )
        // Ranking takes a few milliseconds: while it runs the list is simply not there yet.
        val ready = closer.suggestions as? CloserSuggestions.Ready ?: return@Column
        if (ready.items.isEmpty()) {
            Text(
                when {
                    summary.remainingKcal < MacroCloser.MIN_KCAL -> {
                        stringResource(R.string.closer_empty_kcal, formats.integer(MacroCloser.MIN_KCAL))
                    }

                    gap.of(closer.focus) <= 0 -> {
                        stringResource(R.string.closer_empty_met, focusNames[closer.focus.ordinal])
                    }

                    else -> {
                        stringResource(R.string.closer_empty_none)
                    }
                },
                style = type.small,
                color = colors.inkSecondary,
                modifier = Modifier.padding(horizontal = Gutter, vertical = 14.dp),
            )
        }
        ready.items.forEachIndexed { index, suggestion ->
            CloserRow(
                suggestion = suggestion,
                focus = closer.focus,
                letters = letters,
                showDivider = index > 0,
                onLog = { actions.onLogCloserSuggestion(index) },
                modifier = Modifier.testTag("closer_row_$index"),
            )
        }
        PlannerLink(actions.planner::onOpenMealPlanner, Modifier.padding(top = 10.dp))
    }
}

/** Below the portions, a way to the planner when a single food is not what the day needs. */
@Composable
private fun PlannerLink(
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val link = stringResource(R.string.planner_title)
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .padding(horizontal = Gutter)
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.hairline),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .pressScale(onClickLabel = link, onClick = onOpen)
                .padding(horizontal = Gutter)
                .testTag("closer_planner_link"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.closer_planner_prompt),
                style = type.small,
                color = colors.inkSecondary,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(link, style = type.small, color = colors.ink)
            Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun CloserRow(
    suggestion: CloserSuggestion,
    focus: MacroFocus,
    letters: ImmutableList<Pair<String, Color>>,
    showDivider: Boolean,
    onLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val description = stringResource(R.string.closer_add, suggestion.title)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .drawBehind {
                if (showDivider) {
                    drawLine(colors.hairline, Offset(10.dp.toPx(), 0f), Offset(size.width - 10.dp.toPx(), 0f), 1.dp.toPx())
                }
            }.clip(RoundedCornerShape(12.dp))
            .pressScale(onClickLabel = description, onClick = onLog)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(suggestion.title, style = type.rowTitle, color = colors.ink, maxLines = 2)
            Text(
                closerMeta(suggestion, focus, letters),
                style = type.label,
                color = colors.inkSecondary,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(32.dp).border(1.dp, colors.rule, CircleShape), contentAlignment = Alignment.Center) {
            Icon(InkIcons.Plus, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
        }
    }
}

/** "180 g · +28 P · 240 kcal · curated": the portion, what it brings to the focus, its energy, its source. */
@Composable
private fun closerMeta(
    suggestion: CloserSuggestion,
    focus: MacroFocus,
    letters: ImmutableList<Pair<String, Color>>,
): AnnotatedString {
    val formats = rememberFormats()
    val portion =
        when (val p = suggestion.portion) {
            is CloserPortion.Grams -> "${formats.integer(p.grams)} ${stringResource(R.string.unit_g)}"
            is CloserPortion.Serving -> stringResource(if (p.share < 1.0) R.string.closer_serving_half else R.string.closer_serving_whole)
        }
    val source =
        when (val s = suggestion.source) {
            is CloserSource.PersonalPreset, is CloserSource.PersonalFood -> stringResource(R.string.source_preset)
            is CloserSource.DatabaseFood -> s.food.source.badge()
        }
    val totals = suggestion.totals
    val brought =
        when (focus) {
            MacroFocus.PROTEIN -> totals.protein
            MacroFocus.CARBS -> totals.carbs
            MacroFocus.FAT -> totals.fat
        }
    val letter = letters[focus.ordinal]
    val kcal = "${formats.integer(totals.kcal)} ${stringResource(R.string.kcal_unit)}"
    return buildAnnotatedString {
        append("$portion · +$brought ")
        withStyle(SpanStyle(color = letter.second, fontWeight = FontWeight.Medium)) { append(letter.first) }
        append(" · $kcal · $source")
    }
}
