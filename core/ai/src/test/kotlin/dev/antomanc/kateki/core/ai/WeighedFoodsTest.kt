package dev.antomanc.kateki.core.ai

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.WeighedFood
import dev.antomanc.kateki.core.model.WeighedFoods
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.model.reweigh
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalTime

class WeighedFoodsTest {
    private val label =
        MealItem(
            1,
            "off_42",
            "Tofu Verde",
            100.0,
            Nutrients(128.0, 14.0, 0.0, 8.0),
            WeightState.AS_SERVED,
            NutritionSource.OFF,
            micronutrientsPer100g = Micronutrients(mapOf(Nutrient.CALCIUM to 123.0)),
        )
    private val oats = label.copy(id = 2L, name = "Oats", foodKey = "oats", source = NutritionSource.USDA, weightState = WeightState.RAW)
    private val diet = DietPreferences(DietaryProfile.VEGAN)
    private val meal = Meal(9L, LocalTime.NOON, "Bowl", MealState.Ready(listOf(label, oats)), photo = "photo")

    private fun shortcut(vararg products: MealItem) =
        PresetShortcut(
            object : PersonalFoods {
                override suspend fun memories(limit: Int) = products.map { FoodMemory.fromProduct(it, 0) }.take(limit)

                override suspend fun presets() = listOf(Preset(7, "Oats", listOf(oats)), Preset(9, "Bowl", meal.items))
            },
            SequentialIds(20),
        )

    @Test
    fun largeCataloguesStillResolvePresetsAndDetectLateCollisions() =
        runTest {
            val products = Array(501) { label.copy(foodKey = "off_$it", name = "Tofu $it") }
            val input = MealInput("100g Tofu 500 + 40g Oats")
            assertThat(shortcut(*products).match(input)?.items).hasSize(2)
            assertThat(shortcut(*products, label.copy(foodKey = "off_other", name = "Tofu 500")).match(input)).isNull()
        }

    @Test
    fun weighedLabelsKeepFineControlsForCookingFats() =
        runTest {
            val butter = label.copy(name = "Burro", per100g = Nutrients(746.0, 1.0, 1.0, 82.0))
            val oil = label.copy(foodKey = "off_oil", name = "Olio EVO", per100g = Nutrients(900.0, 0.0, 0.0, 100.0))
            val result = checkNotNull(shortcut(butter, oil).match(MealInput("35g Burro + 28g Olio EVO + 45g Oats")))
            assertThat(result.items.map { it.isAddedFat }).containsExactly(true, true, false).inOrder()
        }

    @Test
    fun exactWeighedLabelsAndSingleFoodPresetsWorkWithoutAProvider() =
        runTest {
            val offline = ConfiguredEstimationEngine({ null }, shortcut(label)) { error("no provider") }
            val result = offline.estimate(MealInput("  110,5 g TOFU VERDE + Oats 42g"), diet)
            assertThat(result.items).containsExactly(label.copy(id = 20, grams = 110.5), oats.copy(id = 21, grams = 42.0)).inOrder()
            assertThat(result.photo).isNull()
            assertThat(result.items.first().micronutrients[Nutrient.CALCIUM]).isWithin(1e-6).of(135.915)
            assertThat(offline.estimate(MealInput("Bowl"), diet).items).hasSize(2)
        }

    @Test
    fun ambiguousNamesRecipesMediaAndProseAreNeverPartlyResolved() =
        runTest {
            val pantry = shortcut(label)
            val text = "100g Tofu Verde"
            val inputs =
                listOf(
                    MealInput(text, photoUri = "plate"),
                    MealInput(text, audioUri = "voice"),
                    MealInput("50 g Bowl"),
                    MealInput("125 g tofu"),
                    MealInput("100g tofu verde + 25g soy"),
                    MealInput("100 g Tofu Verde 50g"),
                    MealInput("100g tofu verde +"),
                    MealInput("50 g Oats cooked"),
                )
            for (input in inputs) assertThat(pantry.match(input)).isNull()
            val collision = shortcut(label, label.copy(foodKey = "off_999"))
            assertThat(collision.match(MealInput(text))).isNull()
        }

    @Test
    fun completionOnlyFillsAResolvableLastNameAndPreservesTheScaleReading() {
        val pantry = WeighedFoods(listOf(Preset(7, "Oats", listOf(oats))), listOf(FoodMemory.fromProduct(label, 0)))
        val query = "35g Oats + To 125,5g"
        val choice = pantry.completions(query, checkNotNull(WeighedFood.parse(query))).single()
        assertThat(choice.text).isEqualTo("35g Oats + Tofu Verde 125,5g")
        val unknown = "35g Mystery + To 125g"
        assertThat(pantry.completions(unknown, checkNotNull(WeighedFood.parse(unknown)))).isEmpty()
    }

    @Test
    fun onlyExplicitDecimalGramsWithinBounds() {
        for (invalid in listOf("0g oil", "10 ml juice", "1.200g bread", "1,200g bread", "-2g salt", "3001g oats", "20g")) {
            assertThat(WeighedFood.parse(invalid)).isNull()
        }
        assertThat(WeighedFood.parse("Olio 0.5g; 3000 g soup\n10\u202fg Oats"))
            .containsExactly(WeighedFood("Olio", 0.5), WeighedFood("soup", 3000.0), WeighedFood("Oats", 10.0))
            .inOrder()
    }

    @Test
    fun offlineCorrectionDoesNotRegenerateOrLoseOtherItems() =
        runTest {
            val offline = ConfiguredEstimationEngine({ error("No key read") }) { error("No requests") }
            val corrected = offline.refine(meal, "Tofu Verde 123,5g", diet)
            assertThat(corrected.items).containsExactly(label.copy(grams = 123.5), oats).inOrder()
            assertThat(corrected.photo).isEqualTo(meal.photo)
            assertThat(meal.reweigh("Oats 25g + Oats 35g")).isNull()
            assertThat(meal.withItems(listOf(label, label.copy(id = 3))).reweigh("Tofu Verde 45g")).isNull()
        }
}
