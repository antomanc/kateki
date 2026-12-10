package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FoodMemoryTest {
    private val pack =
        MealItem(
            1,
            "off_8001234567890",
            "Bevanda di soia · Alpro",
            200.0,
            Nutrients(33.0, 3.3, 0.0, 1.8),
            WeightState.AS_SERVED,
            NutritionSource.OFF,
            false,
            Micronutrients(mapOf(Nutrient.CALCIUM to 120.0)),
        )

    @Test
    fun `fromProduct preserves label macros, nutrients, and pack serving`() {
        val memory = FoodMemory.fromProduct(pack, nowMs = 42L)

        assertThat(memory.canonicalKey).isEqualTo("off_8001234567890")
        assertThat(memory.preferredName).isEqualTo("Bevanda di soia · Alpro")
        assertThat(memory.typicalGrams).isEqualTo(200.0)
        assertThat(memory.per100g).isEqualTo(pack.per100g)
        assertThat(memory.micronutrientsPer100g).isEqualTo(pack.micronutrientsPer100g)
        assertThat(memory.correctionCount).isEqualTo(0)
        assertThat(memory.updatedMs).isEqualTo(42L)
    }

    @Test
    fun `isScannedKey distinguishes scanned products from table and estimated keys`() {
        assertThat(FoodMemory.isScannedKey("off_8001234567890")).isTrue()
        assertThat(FoodMemory.isScannedKey("usda_171413")).isFalse()
        assertThat(FoodMemory.isScannedKey("cur_tofu_plain")).isFalse()
        assertThat(FoodMemory.isScannedKey("ai:torta")).isFalse()
    }
}
