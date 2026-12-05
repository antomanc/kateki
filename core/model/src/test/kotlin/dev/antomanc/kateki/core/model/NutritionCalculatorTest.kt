package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalTime

class NutritionCalculatorTest {
    private var nextId = 1L

    private fun item(
        grams: Double,
        kcal: Double,
        protein: Double = 0.0,
        carbs: Double = 0.0,
        fat: Double = 0.0,
    ) = MealItem(
        id = nextId++,
        foodKey = "f$nextId",
        name = "food",
        grams = grams,
        per100g = Nutrients(kcal, protein, carbs, fat),
        weightState = WeightState.AS_SERVED,
        source = NutritionSource.CURATED,
    )

    private fun meal(
        vararg items: MealItem,
        status: MealStatus = MealStatus.READY,
    ) = Meal(id = nextId++, time = LocalTime.NOON, title = "m", items = items.toList(), status = status)

    @Test
    fun `item contribution is grams over 100 times per-100g`() {
        val oil = item(grams = 10.0, kcal = 899.0, fat = 99.9)

        assertThat(oil.nutrients.kcal).isWithin(1e-9).of(89.9)
        assertThat(oil.nutrients.fat).isWithin(1e-9).of(9.99)
    }

    @Test
    fun `meal total rounds the exact sum once, not each item`() {
        val items = listOf(item(100.0, 0.4), item(100.0, 0.4), item(100.0, 0.4))

        assertThat(NutritionCalculator.mealTotals(items).kcal).isEqualTo(1)
    }

    @Test
    fun `day consumed is the sum of rounded meal totals, so the list adds up to the hero`() {
        // Each meal is 100.6 kcal: shown as 101, so the day must show 202, not round(201.2) = 201.
        val meals = listOf(meal(item(100.0, 100.6)), meal(item(100.0, 100.6)))

        val summary = NutritionCalculator.summary(meals, Targets(kcal = 2300, protein = 1, carbs = 1, fat = 1))

        assertThat(summary.consumed.kcal).isEqualTo(meals.sumOf { it.totalKcalRounded })
        assertThat(summary.consumed.kcal).isEqualTo(202)
        assertThat(summary.remainingKcal).isEqualTo(2300 - 202)
    }

    @Test
    fun `macros follow the same sum-of-rounded rule`() {
        val meals = listOf(meal(item(100.0, 10.0, protein = 2.5)), meal(item(100.0, 10.0, protein = 2.5)))

        assertThat(NutritionCalculator.consumed(meals).protein).isEqualTo(6)
    }

    @Test
    fun `pending and failed meals do not count`() {
        val meals =
            listOf(
                meal(item(100.0, 300.0)),
                meal(item(100.0, 500.0), status = MealStatus.PENDING),
                meal(item(100.0, 700.0), status = MealStatus.ERROR),
            )

        assertThat(NutritionCalculator.consumed(meals).kcal).isEqualTo(300)
    }

    @Test
    fun `remaining goes negative when over target`() {
        val summary = NutritionCalculator.summary(listOf(meal(item(100.0, 2500.0))), Targets(2300, 140, 264, 76))

        assertThat(summary.remainingKcal).isEqualTo(-200)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `diet notes are one line`() {
        DietPreferences(DietaryProfile.VEGAN, notes = "soy\noat")
    }
}
