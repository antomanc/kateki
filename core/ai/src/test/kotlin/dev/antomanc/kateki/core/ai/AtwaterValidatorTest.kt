package dev.antomanc.kateki.core.ai

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import org.junit.Test

class AtwaterValidatorTest {
    private fun item(
        per100g: Nutrients,
        source: NutritionSource,
    ) = MealItem(1, "k", "food", 100.0, per100g, WeightState.AS_SERVED, source)

    @Test
    fun `rejects an item whose macros exceed 102 g per 100 g, whatever the source`() {
        val corrupt = item(Nutrients(500.0, 60.0, 40.0, 10.0), NutritionSource.USDA)

        val result = AtwaterValidator.validate(listOf(corrupt))

        assertThat(result.items).isEmpty()
        assertThat(result.rejected).containsExactly(corrupt)
    }

    @Test
    fun `normalizes the kcal of an AI estimate that strays more than 15 percent`() {
        // 4 * 10 + 4 * 20 + 9 * 5 = 165 kcal; 250 is 34 % off.
        val estimate = item(Nutrients(250.0, 10.0, 20.0, 5.0), NutritionSource.AI_ESTIMATE)

        val result = AtwaterValidator.validate(listOf(estimate))

        assertThat(
            result.items
                .single()
                .per100g.kcal,
        ).isWithin(1e-9).of(165.0)
    }

    @Test
    fun `leaves an Open Food Facts item within 15 percent as it is`() {
        val label = item(Nutrients(180.0, 10.0, 20.0, 5.0), NutritionSource.OFF)

        assertThat(AtwaterValidator.validate(listOf(label)).items.single()).isEqualTo(label)
    }

    @Test
    fun `keeps the published kcal of verified tables`() {
        // Red wine: alcohol makes kcal far exceed 4P + 4C + 9F, and that is correct.
        val wine = item(Nutrients(85.0, 0.07, 2.61, 0.0), NutritionSource.USDA)

        assertThat(AtwaterValidator.validate(listOf(wine)).items.single()).isEqualTo(wine)
    }
}
