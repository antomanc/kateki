package dev.antomanc.kateki.ui.trend

import dev.antomanc.kateki.core.model.WeightTrendPoint
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class WeightScrubTest {
    @Test
    fun `dragging back and forth across a gap ticks once per change of weigh-in`() {
        val start = LocalDate.of(2026, 12, 1)
        val end = start.plusDays(10)
        val points = listOf(start, end).map { WeightTrendPoint(it, 70.0, 70.0) }
        var selected: LocalDate? = null
        val ticks =
            ((10 downTo 0) + (0..10))
                .flatMap { day ->
                    List(3) { start.plusDays(day.toLong()) }
                }.mapNotNull { date ->
                    changedWeighIn(points, selected, date)?.also { selected = it }
                }
        assertEquals(listOf(start, end), ticks)
        assertEquals(null, changedWeighIn(emptyList(), null, start))
    }
}
