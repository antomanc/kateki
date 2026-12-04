package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PortionsTest {
    private val chili =
        listOf(
            MealItem(1, "beans", "Fagioli", 800.0, Nutrients(120.0, 8.0, 20.0, 0.5), WeightState.COOKED, NutritionSource.CREA),
            MealItem(
                2,
                "oil",
                "Olio",
                30.0,
                Nutrients(899.0, 0.0, 0.0, 99.9),
                WeightState.AS_SERVED,
                NutritionSource.CREA,
                isAddedFat = true,
            ),
            MealItem(3, "chili", "Peperoncino", 2.0, Nutrients(40.0, 2.0, 7.0, 0.4), WeightState.RAW, NutritionSource.USDA),
        )

    @Test
    fun `one of four servings is a quarter of every item, in whole grams, never below 1 g`() {
        val serving = Portions.scale(chili, Portions.ofServings(4))

        assertThat(serving.map { it.grams }).containsExactly(200.0, 8.0, 1.0).inOrder()
        assertThat(serving.map { it.per100g }).isEqualTo(chili.map { it.per100g })
    }

    @Test
    fun `a weighed portion is its share of the weighed batch`() {
        assertThat(Portions.ofWeights(portionGrams = 380.0, totalGrams = 1520.0)).isWithin(1e-9).of(0.25)
        assertThat(Portions.ofWeights(portionGrams = 400.0, totalGrams = 300.0)).isNull()
        assertThat(Portions.ofWeights(portionGrams = 0.0, totalGrams = 300.0)).isNull()
    }
}
