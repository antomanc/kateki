package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PortionLearningTest {
    private val oil =
        MealItem(
            1,
            "olive_oil",
            "Olio EVO",
            10.0,
            Nutrients(884.0, 0.0, 0.0, 100.0),
            WeightState.AS_SERVED,
            NutritionSource.USDA,
            true,
            Micronutrients(mapOf(Nutrient.VITAMIN_E to 14.4)),
        )

    @Test
    fun `the first correction sets the portion`() {
        val memory = PortionLearning.learn(null, oil, observedGrams = 5.0, nowMs = 1)

        assertThat(memory.typicalGrams).isEqualTo(5.0)
        assertThat(memory.correctionCount).isEqualTo(1)
        assertThat(memory.preferredName).isEqualTo("Olio EVO")
        assertThat(memory.micronutrientsPer100g).isEqualTo(oil.micronutrientsPer100g)
    }

    @Test
    fun `later corrections average in, then each counts a quarter`() {
        val observations = listOf(10.0, 20.0, 30.0, 40.0, 0.0)

        val memory = observations.fold(null as FoodMemory?) { acc, grams -> PortionLearning.learn(acc, oil, grams, 0) }!!

        // 10 → (10+20)/2 = 15 → 15 + 15/3 = 20 → 20 + 20/4 = 25 → 25 − 25/4 = 18.75
        assertThat(memory.typicalGrams).isWithin(1e-9).of(18.75)
        assertThat(memory.correctionCount).isEqualTo(5)
    }

    @Test
    fun `a removal teaches the portion toward zero`() {
        val once = PortionLearning.learn(null, oil, 10.0, 0)

        assertThat(PortionLearning.learn(once, oil, 0.0, 0).typicalGrams).isEqualTo(5.0)
    }
}
