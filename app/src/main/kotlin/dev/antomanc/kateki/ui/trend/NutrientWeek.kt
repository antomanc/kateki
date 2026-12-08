package dev.antomanc.kateki.ui.trend

import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.NutrientReport
import dev.antomanc.kateki.core.model.NutrientStanding
import dev.antomanc.kateki.core.model.NutrientStatus
import dev.antomanc.kateki.core.model.ReferenceKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlin.math.roundToInt

private const val PERCENT = 100

/**
 * The trend tab's nutrient section, after the last seven days: up to five nutrients worth a look
 * (low, or over a limit), or one line saying all is in range, and the way to every nutrient.
 * Before three complete days it only says how many are still missing.
 */
@Composable
internal fun NutrientWeek(
    report: NutrientReport,
    onOpenAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(modifier.fillMaxWidth().testTag("trend_nutrients")) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                stringResource(R.string.trend_nutrients_section),
                style = type.sectionItalic,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            if (report.daysMissing == 0) {
                Text(stringResource(R.string.trend_nutrients_average, report.days), style = type.label, color = colors.inkSecondary)
            }
        }
        Spacer(Modifier.height(8.dp))
        if (report.daysMissing > 0) {
            Text(
                pluralStringResource(R.plurals.trend_nutrients_waiting, report.daysMissing, report.daysMissing),
                style = type.small,
                color = colors.inkSecondary,
            )
            return@Column
        }
        val watch = report.watch
        if (watch.isEmpty()) {
            // "All in range" only when there is something to rate: AI-only weeks know no nutrient.
            val rated = report.statuses.any { it.reference != null && it.standing != NutrientStanding.UNKNOWN }
            Text(
                stringResource(if (rated) R.string.trend_nutrients_all_fine else R.string.trend_nutrients_no_data),
                style = type.small,
                color = colors.inkSecondary,
            )
        }
        watch.forEach { status -> WatchRow(status) }
        val openLabel = stringResource(R.string.trend_nutrients_open_all)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .heightIn(min = 44.dp)
                .pressScale(onClickLabel = openLabel, onClick = onOpenAll)
                .testTag("trend_nutrients_all"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(openLabel, style = type.small, color = colors.ink, modifier = Modifier.weight(1f))
            Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(14.dp))
        }
    }
}

/** A nutrient worth a look: its average against the reference, a thin bar, and why it is here. */
@Composable
private fun WatchRow(status: NutrientStatus) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(nutrientName(status.nutrient), style = type.body, color = colors.ink, modifier = Modifier.weight(1f))
            Text(amountAgainstReference(status), style = type.label, color = colors.ink)
        }
        Spacer(Modifier.height(4.dp))
        RatioBar(status.ratio ?: 0.0)
        Text(standingText(status), style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(top = 4.dp))
    }
}

/** A 2dp line: the share of the reference reached, capped at the full width. */
@Composable
private fun RatioBar(ratio: Double) {
    val colors = KatekiTheme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .height(2.dp)
            .clip(CircleShape)
            .background(colors.track),
    ) {
        Box(Modifier.fillMaxWidth(ratio.toFloat().coerceIn(0f, 1f)).height(2.dp).background(colors.ink))
    }
}

/** "8,2 / 16 mg" for a target, "2 400 / max 2 000 mg" for a limit. */
@Composable
internal fun amountAgainstReference(status: NutrientStatus): String {
    val formats = rememberFormats()
    val unit = unitSymbol(status.nutrient.unit)
    val value = status.average?.let { formats.amount(it) } ?: return ""
    val reference = status.reference ?: return "$value $unit"
    val amount = formats.amount(reference.amount)
    val target = if (reference.kind == ReferenceKind.LIMIT) stringResource(R.string.nutrient_limit_max, amount) else amount
    return "$value / $target $unit"
}

/** Why a nutrient is worth a look, and what supplements add to it. */
@Composable
internal fun standingText(status: NutrientStatus): String {
    val formats = rememberFormats()
    val ratio = status.ratio ?: 0.0
    val standing =
        when (status.standing) {
            NutrientStanding.LOW -> stringResource(R.string.nutrient_low, (ratio * PERCENT).roundToInt())
            NutrientStanding.OVER_LIMIT -> stringResource(R.string.nutrient_over_limit)
            NutrientStanding.OVER_UPPER_LIMIT -> stringResource(R.string.nutrient_over_upper)
            NutrientStanding.UNKNOWN -> stringResource(R.string.nutrient_unknown, (status.coverage * PERCENT).roundToInt())
            NutrientStanding.ENOUGH, NutrientStanding.UNRATED -> null
        }
    val supplements =
        status.fromSupplements.takeIf { it > 0.0 }?.let {
            stringResource(R.string.nutrient_from_supplements, formats.amount(it) + " " + unitSymbol(status.nutrient.unit))
        }
    return listOfNotNull(standing, supplements).joinToString(" · ")
}

/** The all-nutrients sheet: every nutrient by group, its weekly average and reference, and the sources. */
@Composable
internal fun NutrientSheetContent(
    report: NutrientReport,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 22.dp)
            .padding(top = 6.dp, bottom = 24.dp)
            .testTag("nutrients_sheet"),
    ) {
        Text(
            stringResource(R.string.nutrients_sheet_title),
            style = type.titleItalic,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.nutrients_sheet_subtitle, report.days),
            style = type.small,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
        report.statuses.groupBy { it.nutrient.group }.forEach { (group, statuses) ->
            Text(
                nutrientGroupName(group),
                style = type.sectionItalic,
                color = colors.ink,
                modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
            )
            statuses.forEachIndexed { index, status ->
                if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
                SheetRow(status)
            }
        }
        Text(
            stringResource(R.string.nutrients_sources),
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 20.dp),
        )
    }
}

@Composable
private fun SheetRow(status: NutrientStatus) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val note = standingText(status)
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(nutrientName(status.nutrient), style = type.small, color = colors.ink)
            if (note.isNotEmpty()) Text(note, style = type.label, color = colors.inkSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            amountAgainstReference(status),
            style = type.label,
            color = if (status.standing == NutrientStanding.UNKNOWN) colors.inkSecondary else colors.ink,
        )
    }
}
