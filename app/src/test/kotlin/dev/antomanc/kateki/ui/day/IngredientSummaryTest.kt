package dev.antomanc.kateki.ui.day

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class IngredientSummaryTest {
    private val names = listOf("pasta di semola", "pesto vegano", "olio EVO")

    private fun fitting(maxChars: Int): (String) -> Boolean = { it.length <= maxChars }

    @Test
    fun `everything fits, no count`() {
        assertThat(summarizeNames(names, fitting(100))).isEqualTo(NameSummary("pasta di semola, pesto vegano, olio EVO", 0))
    }

    @Test
    fun `keeps whole names and counts the rest`() {
        // "pasta di semola, pesto vegano +1" is 32 characters.
        assertThat(summarizeNames(names, fitting(32))).isEqualTo(NameSummary("pasta di semola, pesto vegano", 1))
    }

    @Test
    fun `the first name always shows, with the count`() {
        assertThat(summarizeNames(names, fitting(5))).isEqualTo(NameSummary("pasta di semola", 2))
    }

    @Test
    fun `a single name has no count`() {
        assertThat(summarizeNames(listOf("mela"), fitting(1))).isEqualTo(NameSummary("mela", 0))
    }
}
