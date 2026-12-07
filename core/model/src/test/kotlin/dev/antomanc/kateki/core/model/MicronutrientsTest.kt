package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MicronutrientsTest {
    private fun item(
        grams: Double,
        kcal: Double,
        micros: Map<Nutrient, Double> = emptyMap(),
    ) = MealItem(
        id = 1,
        foodKey = "f",
        name = "food",
        grams = grams,
        per100g = Nutrients(kcal, 0.0, 0.0, 0.0),
        weightState = WeightState.AS_SERVED,
        source = NutritionSource.USDA,
        micronutrientsPer100g = Micronutrients(micros),
    )

    @Test
    fun `an item's nutrients scale with its grams like the macros`() {
        val lentils = item(grams = 200.0, kcal = 116.0, micros = mapOf(Nutrient.IRON to 3.3, Nutrient.FIBER to 7.9))

        assertThat(lentils.micronutrients[Nutrient.IRON]!!).isWithin(1e-9).of(6.6)
        assertThat(lentils.micronutrients[Nutrient.FIBER]!!).isWithin(1e-9).of(15.8)
        assertThat(lentils.micronutrients[Nutrient.CALCIUM]).isNull()
    }

    @Test
    fun `a total sums only the items that know a nutrient, and says how much energy they carry`() {
        val lentils = item(grams = 200.0, kcal = 116.0, micros = mapOf(Nutrient.IRON to 3.3))
        val estimate = item(grams = 100.0, kcal = 168.0)

        val intake = NutrientIntake.of(listOf(lentils, estimate))

        assertThat(intake[Nutrient.IRON]!!).isWithin(1e-9).of(6.6)
        assertThat(intake.coverage(Nutrient.IRON)).isWithin(1e-9).of(232.0 / 400.0)
        // Nobody knows calcium: unknown, not zero.
        assertThat(intake[Nutrient.CALCIUM]).isNull()
        assertThat(intake.coverage(Nutrient.CALCIUM)).isEqualTo(0.0)
    }

    @Test
    fun `totals add up across meals and days`() {
        val breakfast = NutrientIntake.of(listOf(item(grams = 250.0, kcal = 40.0, micros = mapOf(Nutrient.CALCIUM to 120.0))))
        val lunch = NutrientIntake.of(listOf(item(grams = 100.0, kcal = 360.0)))

        val day = breakfast + lunch

        assertThat(day[Nutrient.CALCIUM]!!).isWithin(1e-9).of(300.0)
        assertThat(day.kcal).isWithin(1e-9).of(460.0)
        assertThat(day.coverage(Nutrient.CALCIUM)).isWithin(1e-9).of(100.0 / 460.0)
    }

    @Test
    fun `energy-free items cover themselves fully`() {
        val coffee = NutrientIntake.of(listOf(item(grams = 30.0, kcal = 0.0, micros = mapOf(Nutrient.CAFFEINE to 212.0))))

        assertThat(coffee.coverage(Nutrient.CAFFEINE)).isEqualTo(1.0)
    }

    @Test
    fun `cooking restates every nutrient by the same density factor`() {
        assertThat(WeightConversion.densityFactor(WeightState.RAW, WeightState.COOKED, 2.5)!!).isWithin(1e-9).of(0.4)
        assertThat(WeightConversion.densityFactor(WeightState.COOKED, WeightState.RAW, 2.5)!!).isWithin(1e-9).of(2.5)
        assertThat(WeightConversion.densityFactor(WeightState.RAW, WeightState.RAW, null)).isEqualTo(1.0)
        assertThat(WeightConversion.densityFactor(WeightState.RAW, WeightState.COOKED, null)).isNull()
    }

    @Test
    fun `stored keys round-trip, and an unknown key is ignored`() {
        Nutrient.entries.forEach { assertThat(Nutrient.fromKey(it.key)).isEqualTo(it) }
        assertThat(Nutrient.fromKey("iodine")).isNull()
        assertThat(Nutrient.entries.map { it.key }).containsNoDuplicates()
    }
}
