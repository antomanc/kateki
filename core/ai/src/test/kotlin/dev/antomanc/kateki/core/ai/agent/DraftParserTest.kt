package dev.antomanc.kateki.core.ai.agent

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.Nutrients
import org.junit.Test

class DraftParserTest {
    private fun read(
        grams: Int,
        values: String,
    ): DraftItem =
        DraftParser
            .parse(
                """{"meal_title":"x","items":[{"name":"Food","search":"food","grams":$grams,"per_100g":$values}],
                "clarification":{"question":"","options":[]}}""",
            )!!
            .items
            .single()

    @Test
    fun `values written for a whole portion are per 100 g before lookup and matching read them`() {
        val item = read(300, """{"kcal":480,"protein":15,"carbs":90,"fat":12}""")

        assertThat(checkNotNull(item.per100g).kcal).isWithin(1e-9).of(160.0)
        assertThat(checkNotNull(item.per100g).carbs).isWithin(1e-9).of(30.0)
    }

    @Test
    fun `a real fat at 902 kcal stays as written`() {
        assertThat(read(200, """{"kcal":902,"protein":0,"carbs":0,"fat":100}""").per100g).isEqualTo(Nutrients(902.0, 0.0, 0.0, 100.0))
    }

    @Test
    fun `energy above any food on a small portion falls back to the macros' energy`() {
        assertThat(read(100, """{"kcal":1000,"protein":0,"carbs":0,"fat":100}""").per100g!!.kcal).isWithin(1e-9).of(900.0)
    }
}
