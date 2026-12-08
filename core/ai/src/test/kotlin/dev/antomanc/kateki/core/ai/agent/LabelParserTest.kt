package dev.antomanc.kateki.core.ai.agent

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import org.junit.Test

class LabelParserTest {
    private fun label(
        column: Number = 100,
        nutrients: String = "[]",
        extra: String = "",
    ) = """
        Here it is: ```json
        {"readable":true,"name":"Crackers integrali","brand":"Forno Rossi","column_grams":$column,
        "kcal":420,"protein":11,"carbs":68,"fat":10,"nutrients":$nutrients,"serving_grams":30,"diet_class":"PLANT"$extra}
        ```
        """.trimIndent()

    @Test
    fun `a per 100 g column is read as printed`() {
        val read = LabelParser.parse(label())!!

        assertThat(read.name).isEqualTo("Crackers integrali")
        assertThat(read.brand).isEqualTo("Forno Rossi")
        assertThat(read.per100g).isEqualTo(Nutrients(420.0, 11.0, 68.0, 10.0))
        assertThat(read.servingGrams).isEqualTo(30.0)
        assertThat(read.dietClass).isEqualTo(DietClass.PLANT)
        assertThat(read.micronutrientsPer100g.isEmpty()).isTrue()
    }

    @Test
    fun `a per serving column is scaled to 100 g, nutrients included`() {
        val read = LabelParser.parse(label(column = 40, nutrients = """[{"key":"fiber","amount":2}]"""))!!

        assertThat(read.per100g.kcal).isWithin(1e-9).of(1050.0)
        assertThat(read.per100g.protein).isWithin(1e-9).of(27.5)
        assertThat(read.micronutrientsPer100g[Nutrient.FIBER]).isWithin(1e-9).of(5.0)
    }

    @Test
    fun `salt becomes sodium unless sodium is printed too`() {
        val salt = LabelParser.parse(label(nutrients = """[{"key":"salt","amount":1.25}]"""))!!
        assertThat(salt.micronutrientsPer100g[Nutrient.SODIUM]).isWithin(1e-9).of(500.0)

        val both = LabelParser.parse(label(nutrients = """[{"key":"salt","amount":1.25},{"key":"sodium","amount":480}]"""))!!
        assertThat(both.micronutrientsPer100g[Nutrient.SODIUM]).isEqualTo(480.0)
    }

    @Test
    fun `only printed rows are kept, a printed zero included, misreads left unknown`() {
        val rows =
            """[{"key":"sugars","amount":0},{"key":"saturated_fat","amount":-1},{"key":"fiber","amount":140},
            {"key":"calcium","amount":"120"},{"key":"unobtainium","amount":3}]"""
        val read = LabelParser.parse(label(nutrients = rows))!!

        assertThat(read.micronutrientsPer100g.amounts).containsExactly(Nutrient.SUGARS, 0.0, Nutrient.CALCIUM, 120.0)
    }

    @Test
    fun `an unreadable label, a missing column or a nameless product is no label`() {
        assertThat(LabelParser.parse(label().replace("\"readable\":true", "\"readable\":false"))).isNull()
        assertThat(LabelParser.parse(label(column = 0))).isNull()
        assertThat(LabelParser.parse("sorry, I cannot read it")).isNull()
        assertThat(LabelParser.parse(label().replace("Crackers integrali", "").replace("Forno Rossi", ""))).isNull()
    }

    @Test
    fun `a label that does not say it is readable, or leaves out energy or a macro, is no label`() {
        assertThat(LabelParser.parse(label().replace("\"readable\":true,", ""))).isNull()
        assertThat(LabelParser.parse(label().replace("\"kcal\":420,", ""))).isNull()
        assertThat(LabelParser.parse(label().replace("\"fat\":10,", ""))).isNull()
        assertThat(LabelParser.parse(label().replace("\"protein\":11", "\"protein\":null"))).isNull()
    }

    @Test
    fun `printed zero macros are kept as zero`() {
        val zeros = """"kcal":0,"protein":0,"carbs":0,"fat":0"""
        val read = LabelParser.parse(label().replace(""""kcal":420,"protein":11,"carbs":68,"fat":10""", zeros))!!

        assertThat(read.per100g).isEqualTo(Nutrients(0.0, 0.0, 0.0, 0.0))
    }

    @Test
    fun `a missing name falls back to the brand, an odd diet class to omnivore, no serving to null`() {
        val read =
            LabelParser.parse(
                label()
                    .replace(
                        "Crackers integrali",
                        "",
                    ).replace("\"PLANT\"", "\"KETO\"")
                    .replace("\"serving_grams\":30", "\"serving_grams\":0"),
            )!!

        assertThat(read.name).isEqualTo("Forno Rossi")
        assertThat(read.dietClass).isEqualTo(DietClass.OMNIVORE)
        assertThat(read.servingGrams).isNull()
    }

    @Test
    fun `the schema offers every nutrient key plus salt`() {
        assertThat(LabelSchema.nutrientList).contains("sodium (mg)")
        assertThat(LabelSchema.nutrientList).contains("vitamin_d (µg)")
        assertThat(LabelSchema.nutrientList).endsWith("salt (g)")
    }
}
