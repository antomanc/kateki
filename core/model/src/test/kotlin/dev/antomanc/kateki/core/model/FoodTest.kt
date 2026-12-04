package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FoodTest {
    @Test
    fun `each profile allows its own class and the narrower ones`() {
        val allowed =
            DietaryProfile.entries.associateWith { profile -> DietClass.entries.filter(profile::allows) }

        assertThat(allowed[DietaryProfile.VEGAN]).containsExactly(DietClass.PLANT)
        assertThat(allowed[DietaryProfile.VEGETARIAN]).containsExactly(DietClass.PLANT, DietClass.VEGETARIAN)
        assertThat(allowed[DietaryProfile.PESCATARIAN])
            .containsExactly(DietClass.PLANT, DietClass.VEGETARIAN, DietClass.PESCATARIAN)
        assertThat(allowed[DietaryProfile.OMNIVORE]).containsExactlyElementsIn(DietClass.entries)
    }

    @Test
    fun `cooked grams convert to raw through the yield factor and back`() {
        val raw = WeightConversion.grams(230.0, WeightState.COOKED, WeightState.RAW, yieldFactor = 2.3)

        assertThat(raw).isWithin(1e-9).of(100.0)
        assertThat(WeightConversion.grams(100.0, WeightState.RAW, WeightState.COOKED, 2.3)).isWithin(1e-9).of(230.0)
    }

    @Test
    fun `a portion keeps its energy when restated in the other state`() {
        val dryPasta = Nutrients(371.0, 13.0, 74.7, 1.5)
        val yieldFactor = 2.348

        val cooked = WeightConversion.per100g(dryPasta, WeightState.RAW, WeightState.COOKED, yieldFactor)!!
        val cookedGrams = WeightConversion.grams(80.0, WeightState.RAW, WeightState.COOKED, yieldFactor)!!

        assertThat(cooked.kcal).isWithin(0.1).of(158.0)
        assertThat(cooked.kcal * cookedGrams / 100.0).isWithin(1e-9).of(dryPasta.kcal * 0.8)
    }

    @Test
    fun `no conversion without a yield factor or across as-served`() {
        assertThat(WeightConversion.grams(100.0, WeightState.RAW, WeightState.COOKED, null)).isNull()
        assertThat(WeightConversion.grams(100.0, WeightState.AS_SERVED, WeightState.RAW, 2.0)).isNull()
        assertThat(WeightConversion.grams(100.0, WeightState.COOKED, WeightState.COOKED, null)).isEqualTo(100.0)
    }
}
