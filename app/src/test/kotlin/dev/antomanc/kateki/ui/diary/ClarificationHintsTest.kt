package dev.antomanc.kateki.ui.diary

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.ClarificationOption
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import org.junit.Test

class ClarificationHintsTest {
    private fun item(
        grams: Double,
        per100g: Nutrients,
    ) = MealItem(1, "x", "x", grams, per100g, WeightState.AS_SERVED, NutritionSource.CREA)

    private val soy = Nutrients(kcal = 33.0, protein = 3.3, carbs = 0.6, fat = 1.8)
    private val oat = Nutrients(kcal = 45.0, protein = 0.6, carbs = 7.0, fat = 1.5)
    private val oil = Nutrients(kcal = 899.0, protein = 0.0, carbs = 0.0, fat = 99.9)

    @Test
    fun `protein delta wins when it moves by 3 g or more`() {
        val current = ClarificationOption("Soia", isCurrent = true, items = listOf(item(200.0, soy)))
        val other = ClarificationOption("Avena", isCurrent = false, items = listOf(item(200.0, oat)))
        assertThat(clarificationHint(current, other, "P")).isEqualTo("−5P")
    }

    @Test
    fun `kcal delta otherwise, signed`() {
        val current = ClarificationOption("1 c.", isCurrent = true, items = listOf(item(10.0, oil)))
        val more = ClarificationOption("2 c.", isCurrent = false, items = listOf(item(20.0, oil)))
        val none = ClarificationOption("Senza", isCurrent = false, items = emptyList())
        assertThat(clarificationHint(current, more, "P")).isEqualTo("+90")
        assertThat(clarificationHint(current, none, "P")).isEqualTo("−90")
    }

    @Test
    fun `current answer has no hint`() {
        val current = ClarificationOption("Soia", isCurrent = true, items = listOf(item(200.0, soy)))
        assertThat(clarificationHint(current, current, "P")).isNull()
    }
}
