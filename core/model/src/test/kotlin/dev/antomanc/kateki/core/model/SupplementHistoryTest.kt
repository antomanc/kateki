package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class SupplementHistoryTest {
    private val thursday = LocalDate.of(2026, 12, 3)
    private val monday = LocalDate.of(2026, 11, 30)
    private val d3 = Supplement(1, "D3", mapOf(Nutrient.VITAMIN_D to 25.0), setOf(DayOfWeek.MONDAY), since = monday)
    private var next = 100L

    private fun save(
        list: List<Supplement>,
        id: Long?,
        name: String = "D3",
        doses: Map<Nutrient, Double> = d3.doses,
        days: Set<DayOfWeek> = d3.days,
        today: LocalDate = thursday,
    ) = SupplementHistory.save(list, id, name, doses, days, today) { next++ }

    @Test
    fun `a new schedule starts today and the old one ends yesterday`() {
        val saved = save(listOf(d3), d3.id, days = emptySet())

        assertThat(saved)
            .containsExactly(
                d3.copy(until = thursday.minusDays(1)),
                Supplement(100, "D3", d3.doses, emptySet(), since = thursday),
            ).inOrder()
        // Tuesday and Wednesday stay without the daily dose.
        assertThat(saved.count { it.takenOn(thursday.minusDays(2)) }).isEqualTo(0)
    }

    @Test
    fun `a new name alone, or a change on the day it was added, edits in place`() {
        assertThat(save(listOf(d3), d3.id, name = "D3 forte")).containsExactly(d3.copy(name = "D3 forte"))
        val todays = d3.copy(since = thursday)
        assertThat(save(listOf(todays), d3.id, days = emptySet())).containsExactly(todays.copy(days = emptySet()))
    }

    @Test
    fun `stopping keeps the days it was taken, and one added today just goes`() {
        assertThat(SupplementHistory.stop(listOf(d3), d3.id, thursday)).containsExactly(d3.copy(until = thursday.minusDays(1)))
        assertThat(SupplementHistory.stop(listOf(d3.copy(since = thursday)), d3.id, thursday)).isEmpty()
    }

    @Test
    fun `ended supplements go once the week no longer sees them`() {
        val ended = d3.copy(until = monday)

        assertThat(SupplementHistory.stop(listOf(ended), 9, monday.plusDays(8))).containsExactly(ended)
        assertThat(SupplementHistory.stop(listOf(ended), 9, monday.plusDays(9))).isEmpty()
    }
}
