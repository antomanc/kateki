package dev.antomanc.kateki.ui.trend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeightAxisTest {
    @Test
    fun `a flat week gets half kilo lines around it`() {
        val axis = WeightAxis.of(lowestKg = 74.8, highestKg = 75.1)
        assertEquals(0.5, axis.step, 0.0)
        assertEquals(listOf(74.0, 74.5, 75.0, 75.5), axis.ticks)
        assertEquals(1, axis.decimals)
    }

    @Test
    fun `a few kilos lost switch to whole kilos`() {
        val axis = WeightAxis.of(lowestKg = 71.3, highestKg = 73.6)
        assertEquals(1.0, axis.step, 0.0)
        assertEquals(listOf(71.0, 72.0, 73.0, 74.0), axis.ticks)
        assertEquals(0, axis.decimals)
    }

    @Test
    fun `every reading stays inside the scale`() {
        val axis = WeightAxis.of(lowestKg = 80.0, highestKg = 87.95)
        assertTrue(axis.min < 80.0 && axis.max > 87.95)
        assertTrue(axis.ticks.size <= 5)
    }
}
