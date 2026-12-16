package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.ImmutableSet
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

private const val WEEK_LENGTH = 7L
private const val DISABLED_DAY_ALPHA = 0.35f

/**
 * Compact 7-day calendar strip directly beneath the diary header: 1-tap day switching across the
 * week containing [selectedDate] with subtle ink dots marking days that already hold meals.
 */
@Composable
internal fun WeekStrip(
    selectedDate: LocalDate,
    today: LocalDate,
    loggedDates: ImmutableSet<LocalDate>,
    gutter: Dp,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val maxDate = remember(today) { today.plusDays(DayUiState.MAX_FUTURE_DAYS) }
    val weekStart =
        remember(selectedDate) {
            selectedDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        }
    val days = remember(weekStart) { (0L until WEEK_LENGTH).map { weekStart.plusDays(it) } }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = gutter - 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            days.forEach { day ->
                val enabled = !day.isAfter(maxDate)
                WeekDayCell(
                    date = day,
                    isSelected = day == selectedDate,
                    isToday = day == today,
                    hasMeals = day in loggedDates,
                    enabled = enabled,
                    onClick = { onSelectDate(day) },
                    modifier = Modifier.weight(1f).testTag("week_day_$day"),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
    }
}

@Composable
private fun WeekDayCell(
    date: LocalDate,
    isSelected: Boolean,
    isToday: Boolean,
    hasMeals: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val still = LocalReducedMotion.current
    val background by animateColorAsState(
        targetValue = if (isSelected) colors.fill else Color.Transparent,
        animationSpec = if (still) snap() else Motion.settle(),
        label = "weekCellBg",
    )
    val dayNumberColor =
        when {
            isToday -> colors.accent
            isSelected -> colors.ink
            else -> colors.ink
        }
    val dotColor =
        when {
            !hasMeals -> Color.Transparent
            isSelected -> colors.ink
            else -> colors.inkSecondary
        }
    Column(
        modifier
            .alpha(if (enabled) 1f else DISABLED_DAY_ALPHA)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .semantics { selected = isSelected }
            .pressScale(enabled = enabled, role = Role.Tab, onClickLabel = formats.dayMonth(date), onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            formats.shortWeekday(date).uppercase(),
            style = type.badge,
            color = if (isSelected) colors.ink else colors.inkSecondary,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            date.dayOfMonth.toString(),
            style = if (isSelected || isToday) type.labelMedium.copy(fontWeight = FontWeight.SemiBold) else type.labelMedium,
            color = dayNumberColor,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Box(Modifier.size(4.dp).clip(CircleShape).background(dotColor))
    }
}
