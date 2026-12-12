package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle

@Composable
internal fun ScheduleLink(active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val ink = if (active) KatekiTheme.colors.accent else KatekiTheme.colors.inkSecondary
    val label = stringResource(R.string.schedule_days)
    Row(
        Modifier
            .pressScale(enabled = enabled, onClickLabel = label, onClick = onClick)
            .padding(start = 12.dp)
            .testTag("schedule"),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(InkIcons.Copy, null, Modifier.size(14.dp), tint = ink)
        Text(stringResource(R.string.schedule_copy), style = KatekiTheme.type.label, color = ink)
    }
}

@Composable
internal fun ScheduleDays(
    today: LocalDate,
    viewed: LocalDate,
    time: LocalTime,
    onConfirm: (Set<LocalDate>) -> Unit,
    modifier: Modifier = Modifier,
) {
    // One bit per day of the eight-day window, saved across folding.
    var selection by rememberSaveable(today, viewed) { mutableIntStateOf(0) }
    val formats = rememberFormats()
    val days = (0L..DayUiState.MAX_FUTURE_DAYS).map { today.plusDays(it) }
    Column(modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        days.indices.chunked(DAYS_PER_ROW).forEach { offsets ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                offsets.forEach { index ->
                    val bit = 1 shl index
                    ScheduleDay(
                        days[index],
                        days[index] != viewed,
                        selection and bit != 0,
                        { selection = selection xor bit },
                        Modifier.weight(1f).testTag("schedule_day_$index"),
                    )
                }
            }
        }
        val dates = days.filterIndexed { index, date -> date != viewed && selection and (1 shl index) != 0 }.toSet()
        InkButton(
            if (dates.isEmpty()) {
                stringResource(
                    R.string.schedule_days,
                )
            } else {
                stringResource(R.string.schedule_confirm, formats.time(time), dates.size)
            },
            { onConfirm(dates) },
            Modifier.fillMaxWidth().testTag("schedule_confirm"),
            kind = InkButtonKind.SECONDARY,
            enabled = dates.isNotEmpty(),
        )
    }
}

@Composable
private fun ScheduleDay(date: LocalDate, enabled: Boolean, active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = KatekiTheme.colors
    val formats = rememberFormats()
    val target = if (active) colors.fill else colors.fill.copy(alpha = 0f)
    val wash by animateColorAsState(target, Motion.settle(), label = "date")
    val ink =
        when {
            !enabled -> colors.placeholder
            active -> colors.accent
            else -> colors.ink
        }
    val label = "${formats.weekday(date)} ${formats.dayMonth(date)}"
    Column(
        modifier
            .heightIn(min = 48.dp)
            .background(if (LocalReducedMotion.current) target else wash, RoundedCornerShape(8.dp))
            .pressScale(enabled = enabled, onClick = onClick)
            .semantics {
                contentDescription = label
                selected = active
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(date.dayOfWeek.getDisplayName(TextStyle.SHORT, formats.locale), style = KatekiTheme.type.label, color = ink)
        Text(formats.dayMonth(date), style = KatekiTheme.type.labelMedium, color = ink)
    }
}

private const val DAYS_PER_ROW = 4
