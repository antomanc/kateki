package dev.antomanc.kateki.core.ai

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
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

    private fun label(
        per100g: Nutrients,
        vararg nutrients: Pair<Nutrient, Double>,
    ) = item(per100g, NutritionSource.OFF).copy(micronutrientsPer100g = Micronutrients(nutrients.toMap()))

    private fun kcalOf(item: MealItem) =
        AtwaterValidator
            .validate(listOf(item))
            .items
            .single()
            .per100g.kcal

    @Test
    fun `keeps a label whose energy its fibre explains`() {
        // A fibre bar: 4 * 20 + 4 * 20 + 9 * 10 = 250, plus 2 kcal for each of 25 g of fibre.
        val bar = label(Nutrients(300.0, 20.0, 20.0, 10.0), Nutrient.FIBER to 25.0)

        assertThat(kcalOf(bar)).isWithin(1e-9).of(300.0)
    }

    @Test
    fun `keeps a label whose carbs are sweeteners worth almost nothing`() {
        // Erythritol: 100 g of carbohydrate as polyols, 0 kcal on the label.
        val sweetener = label(Nutrients(0.0, 0.0, 100.0, 0.0))

        assertThat(kcalOf(sweetener)).isWithin(1e-9).of(0.0)
    }

    @Test
    fun `keeps a label whose energy its alcohol explains`() {
        // 4 * 0.5 + 4 * 3.5 = 16 kcal from macros, 7 kcal for each of 3.9 g of alcohol.
        val drink = label(Nutrients(43.0, 0.5, 3.5, 0.0), Nutrient.ALCOHOL to 3.9)

        assertThat(kcalOf(drink)).isWithin(1e-9).of(43.0)
    }

    @Test
    fun `converts a label whose kilojoules were typed as kilocalories`() {
        val slip = label(Nutrients(165.0 * 4.184, 10.0, 20.0, 5.0))

        assertThat(kcalOf(slip)).isWithin(1e-6).of(165.0)
    }

    @Test
    fun `replaces a label energy nothing on it explains`() {
        val corrupt = label(Nutrients(900.0, 10.0, 20.0, 5.0))

        assertThat(kcalOf(corrupt)).isWithin(1e-9).of(165.0)
    }

    @Test
    fun `replaces a label energy below what its protein and fat carry`() {
        // 4 * 20 + 9 * 10 = 170 kcal from protein and fat alone; 210 with the carbs.
        val corrupt = label(Nutrients(50.0, 20.0, 10.0, 10.0))

        assertThat(kcalOf(corrupt)).isWithin(1e-9).of(210.0)
    }

    @Test
    fun `a fibre figure beyond what 100 g can hold explains no energy`() {
        // 400 g of fibre per 100 g is a slip: at most 75 g fit beside 25 g of carbs.
        val corrupt = label(Nutrients(1000.0, 0.0, 25.0, 0.0), Nutrient.FIBER to 400.0)

        assertThat(kcalOf(corrupt)).isWithin(1e-9).of(100.0)
    }

    @Test
    fun `checking a label twice changes nothing`() {
        val labels =
            listOf(
                label(Nutrients(485.344, 0.0, 25.0, 0.0)),
                label(Nutrients(165.0 * 4.184, 10.0, 20.0, 5.0)),
                label(Nutrients(43.0, 0.5, 3.5, 0.0), Nutrient.ALCOHOL to 3.9),
                label(Nutrients(900.0, 10.0, 20.0, 5.0)),
            )

        labels.forEach { label ->
            val once = AtwaterValidator.validate(listOf(label)).items.single()
            assertThat(AtwaterValidator.validate(listOf(once)).items.single()).isEqualTo(once)
        }
    }

    @Test
    fun `keeps the published kcal of verified tables`() {
        // Red wine: alcohol makes kcal far exceed 4P + 4C + 9F, and that is correct.
        val wine = item(Nutrients(85.0, 0.07, 2.61, 0.0), NutritionSource.USDA)

        assertThat(AtwaterValidator.validate(listOf(wine)).items.single()).isEqualTo(wine)
    }

    @Test
    fun repairsKilojoulesWithFibreOrAlcoholWithoutReinterpretingClippedExtras() {
        val bar = label(Nutrients(753.12, 10.0, 20.0, 0.0), Nutrient.FIBER to 30.0)
        val wine = label(Nutrients(43.3 * 4.184, 0.5, 3.5, 0.0), Nutrient.ALCOHOL to 3.9)
        val corrupt = label(Nutrients(250.0 * 4.184, 0.0, 25.0, 0.0), Nutrient.FIBER to 400.0)
        assertThat(kcalOf(bar)).isWithin(1e-6).of(180.0)
        assertThat(kcalOf(wine)).isWithin(1e-6).of(43.3)
        assertThat(kcalOf(corrupt)).isEqualTo(100.0)
        assertThat(kcalOf(bar.copy(per100g = bar.per100g.copy(kcal = 180.0)))).isEqualTo(180.0)
        assertThat(AtwaterValidator.checked(bar.per100g.copy(kcal = Double.POSITIVE_INFINITY), NutritionSource.OFF)).isNull()
    }
}
