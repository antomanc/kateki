package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong

/** The days a [WeightCanvas] and its [EnergyLane] share, [start] to [end] inclusive. */
@Immutable
data class ChartDateRange(
    val start: LocalDate,
    val end: LocalDate,
)

/** Room on the right of both charts for their mono value labels, so their days line up. */
internal val ChartLabelColumn = 38.dp
internal val ChartPlotStart = 6.dp

/** Days map linearly from [left] (the range's start) to [right] (its end). */
internal class DateX(
    private val range: ChartDateRange,
    width: Float,
    density: Density,
) {
    val left = with(density) { ChartPlotStart.toPx() }
    val right = (width - with(density) { ChartLabelColumn.toPx() }).coerceAtLeast(left + 1f)
    private val days =
        ChronoUnit.DAYS
            .between(range.start, range.end)
            .coerceAtLeast(1L)
            .toFloat()

    /** Width of one day on the plot. */
    val day: Float get() = (right - left) / days

    fun of(date: LocalDate): Float = left + ChronoUnit.DAYS.between(range.start, date) / days * (right - left)

    fun dateAt(px: Float): LocalDate {
        val offset = ((px - left) / (right - left) * days).roundToLong().coerceIn(0L, days.toLong())
        return range.start.plusDays(offset)
    }
}

/**
 * Tap or slide sideways to pick a day of [range]: a tick per day crossed, the pick reported to
 * [onSelectDate]. Vertical drags pass through to the scrolling page.
 */
@Composable
internal fun rememberDateScrub(
    range: ChartDateRange,
    selectedDate: LocalDate?,
    onSelectDate: (LocalDate) -> Unit,
): Modifier {
    val haptics = LocalInkHaptics.current
    val current by rememberUpdatedState(selectedDate)
    val select by rememberUpdatedState(onSelectDate)
    return remember(range, haptics) {
        val pick = { date: LocalDate ->
            if (date != current) {
                haptics.tick()
                select(date)
            }
        }
        Modifier
            .pointerInput(range) {
                detectTapGestures(onPress = { pick(DateX(range, size.width.toFloat(), this).dateAt(it.x)) })
            }.pointerInput(range) {
                detectHorizontalDragGestures(onDragStart = { pick(DateX(range, size.width.toFloat(), this).dateAt(it.x)) }) { change, _ ->
                    pick(DateX(range, size.width.toFloat(), this).dateAt(change.position.x))
                }
            }
    }
}
